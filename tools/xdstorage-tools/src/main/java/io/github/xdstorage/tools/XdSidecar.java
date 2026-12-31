package io.github.xdstorage.tools;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.agent.XdAgentJson;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * AGENTSIDECAR (docs/tasks/2.3.0/13): the READ-ONLY HTTP sidecar over one open storage —
 * the polyglot and agent access to a base without Java at all. A NEW VERB of the existing
 * tools jar (zero new artifacts), a thin HTTP wrapper over XdAgentStore's statics and the
 * indexed load: /health, /model, /inspect, /export, /query. The write endpoints are
 * deliberately out of scope — the read-only memory surface is the product (the write-side
 * decision is the separate task 27).
 *
 * <p>The engine's exclusive lock is held by THIS process for its lifetime: the sidecar is
 * the base's one seat (the one-writer contract — it only reads, but the seat is the
 * seat). The shutdown = the process kill or the folder lock release at the exit.</p>
 *
 * <p>The trust boundary inherited: a class parameter resolves ONLY against the declared
 * classes of the opened folder; anything else answers the JSON error naming the declared
 * set. The exit contract: 0 = the server ran and stopped, 2 = the usage error, 1 = the
 * failure (the open refused, the port taken).</p>
 */
public final class XdSidecar {

    private XdSidecar() {
    }

    /** The process entry: {@code xdstorage sidecar <folder> [--port N] [--bind ADDR] [--write]}.
     *  The bind defaults to the LOOPBACK — the base is not on the network by default;
     *  --bind names the address for the deliberate remote cases. */
    public static int run(final String[] args) {
        String folder = null;
        int port = 8080;
        String bindAddress = "127.0.0.1";
        boolean write = false;
        boolean allowExport = false;
        boolean ftsEnabled = true;
        for (int i = 0; i < args.length; i++) {
            final String arg = args[i];
            if ("--write".equals(arg)) {
                write = true;
            } else if ("--allow-export".equals(arg)) {
                // MEMORY-MCP: the full-class dump is OFF for the agents by default;
                // the operator's hatch for the audits (the owner's own flag).
                allowExport = true;
            } else if ("--no-fts".equals(arg)) {
                // THE FTS SWITCH (the collab fts-disable-switch): the deployments
                // that never use the text search open with the machinery OFF —
                // the writes skip the embeds and the term catalogues entirely.
                ftsEnabled = false;
            } else if (arg.startsWith("--bind=")) {
                bindAddress = arg.substring("--bind=".length());
            } else if ("--bind".equals(arg)) {
                if (i + 1 >= args.length) {
                    System.err.println("usage: xdstorage sidecar <folder> [--port N]"
                            + " [--bind ADDR] [--write] [--no-fts]");
                    return 2;
                }
                i++;
                bindAddress = args[i];
            } else if (arg.startsWith("--port=")) {
                try {
                    port = Integer.parseInt(arg.substring("--port=".length()));
                } catch (final NumberFormatException badPort) {
                    System.err.println("usage: xdstorage sidecar <folder> [--port N]");
                    return 2;
                }
            } else if ("--port".equals(arg)) {
                if (i + 1 >= args.length) {
                    System.err.println("usage: xdstorage sidecar <folder> [--port N]");
                    return 2;
                }
                i++;
                try {
                    port = Integer.parseInt(args[i]);
                } catch (final NumberFormatException badPort) {
                    System.err.println("usage: xdstorage sidecar <folder> [--port N]");
                    return 2;
                }
            } else if (arg.startsWith("--")) {
                System.err.println("unknown option: " + arg);
                return 2;
            } else if (folder == null) {
                folder = arg;
            } else {
                System.err.println("usage: xdstorage sidecar <folder> [--port N]");
                return 2;
            }
        }
        if (folder == null) {
            System.err.println("usage: xdstorage sidecar <folder> [--port N]");
            return 2;
        }
        final Serving serving = start(folder, port, write, bindAddress, allowExport, ftsEnabled);
        if (serving == null) {
            return 1;
        }
        System.out.println("xdstorage sidecar serving " + folder + " on port "
                + serving.server.getAddress().getPort() + " ("
                + (write ? "WRITE UNLOCKED" : "read-only") + "; the lock held by this process)");
        // the graceful death: SIGTERM/exit closes the server and releases the seat cleanly
        final Thread cleanup = new Thread(() -> {
            serving.server.stop(0);
            serving.storage.shutdown();
            System.out.println("xdstorage sidecar stopped");
        });
        Runtime.getRuntime().addShutdownHook(cleanup);
        final Object forever = new Object();
        try {
            synchronized (forever) {
                forever.wait();
            }
        } catch (final InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        serving.server.stop(0);
        serving.storage.shutdown();
        Runtime.getRuntime().removeShutdownHook(cleanup);
        return 0;
    }

    /** The opened storage + the started server — the holder lets the pins stop both. */
    static final class Serving {
        final HttpServer server;
        final IXdFileStorage storage;
        final boolean writeUnlocked;

        Serving(final HttpServer server, final IXdFileStorage storage) {
            this(server, storage, false);
        }

        Serving(final HttpServer server, final IXdFileStorage storage, final boolean writeUnlocked) {
            this.server = server;
            this.storage = storage;
            this.writeUnlocked = writeUnlocked;
        }
    }

    /** The write-mode entry: the same server, the write surface unlocked. MULTIREAD: the
     *  DEFAULT = the read-only mount (no seat — the owner's GUI keeps working beside it);
     *  --write = the seat-holder mode (the writes need the exclusive seat). */
    static Serving start(final String folder, final int port, final boolean writeUnlocked,
                         final String bindAddress) {
        return start(folder, port, writeUnlocked, bindAddress, false, true);
    }

    /** The start with the export policy: allowExport=true re-opens the full-class dump
     *  (the operator's audit hatch; the agents' surface runs with it OFF). */
    static Serving start(final String folder, final int port, final boolean writeUnlocked,
                         final String bindAddress, final boolean allowExport) {
        return start(folder, port, writeUnlocked, bindAddress, allowExport, true);
    }

    /** The start with the FTS switch: ftsEnabled=false opens the storage with
     *  the full-text machinery OFF (the writes skip the embeds and the term
     *  catalogues; the search/status refuse honestly). The deployments that
     *  never use the text search pay nothing (the collab fts-disable-switch). */
    static Serving start(final String folder, final int port, final boolean writeUnlocked,
                         final String bindAddress, final boolean allowExport,
                         final boolean ftsEnabled) {
        // SIDELOAD: the JDK HttpServer answers with Nagle ON unless this property is set BEFORE
        // its classes load — every request then waits on the client's delayed ACK (~40–75 ms:
        // a by-id /read measured 75 ms instead of 1.5 ms). The launchers set it (43 SIDEWALL);
        // the documented `java -jar xdstorage-tools.jar sidecar` did not. An explicit operator
        // value still wins.
        if (System.getProperty("sun.net.httpserver.nodelay") == null) {
            System.setProperty("sun.net.httpserver.nodelay", "true");
        }
        final IXdFileStorage opened;
        try {
            // THE INTEROP MODEL BOOTSTRAP (the collab task api-interop-write-relay,
            // layer 2): the sidecar declares its own interop classes at open — the
            // bridge deployments never write them (the MCP mount is MULTIREAD), so
            // the first-save declaration never fires and the trust gate refused
            // them everywhere, leaving the coordination log unwritable from every
            // surface. The declarative path (XdStorageConfig.declareModelClasses):
            // the classes join MODEL.yaml at the open and stay through the
            // save-time refreshes — no canary records, no refresh races.
            // SKILL ENTRY RIDES THE SAME BOOTSTRAP (the owner's catch 2026-12-31:
            // the units-of-records class the docs promised — invisible in every
            // base that never saved a skill, the first-save declaration never
            // fires). Same declarative path: no canary records, no refresh races.
            final XdStorageConfig config = writeUnlocked
                    ? XdStorageConfig.builder().daemonWorkerThreads(true)
                            .declareModelClasses(io.github.xdstorage.model.AgentInterOpLogEntry.class,
                                    io.github.xdstorage.model.AgentInterOpMemoryEntry.class,
                                    io.github.xdstorage.model.SkillEntry.class)
                            .ftsEnabled(ftsEnabled).build()
                    : XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true)
                            .ftsEnabled(ftsEnabled).build();
            opened = XdStorageProvider.newOrGetFileStorage("xdsidecar-" + (writeUnlocked ? "rw-" : "ro-")
                    + Integer.toHexString(folder.hashCode()), folder, config);
        } catch (final Exception openFailure) {
            System.err.println("the open refused: " + openFailure.getMessage());
            return null;
        }
        final IXdFileStorage storage = opened;
        HttpServer created = null;
        try {
            created = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
        } catch (final IOException bindFailure) {
            storage.shutdown();
            System.err.println("cannot bind " + bindAddress + ":" + port + ": " + bindFailure.getMessage());
        }
        if (created == null) {
            return null;
        }
        final HttpServer server = created;
        final String baseFolder = folder;
        // 85-S3: THE ADMISSION CONTROL — the dispatcher previously ran every request
        // inline (runnable -> runnable.run()) and com.sun's internal dispatch queue
        // grew WITHOUT BOUND: at 128 clients a quarter of the requests timed out and
        // 148 writes committed after their client had given up (the external load
        // test). Now: the bounded queue; the full queue runs the task on the
        // dispatcher itself (CallerRuns) — the accept loop blocks, the kernel backlog
        // bounds the newcomers; the handler answers the saturated state with the
        // honest 503 + Retry-After (see handle).
        final int queueCap = queueCapProperty();
        final java.util.concurrent.ThreadPoolExecutor exec = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(queueCap),
                new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        server.createContext("/", exchange -> handle(exchange, storage, baseFolder, writeUnlocked,
                allowExport, exec));
        server.setExecutor(exec);
        server.start();
        return new Serving(server, storage, writeUnlocked);
    }

    /** 85-S3: the queue capacity — the system property override, the default 100. */
    private static int queueCapProperty() {
        try {
            final String v = System.getProperty("xdstorage.sidecar.queue-cap");
            if (v != null && !v.isBlank()) {
                return Math.max(4, Integer.parseInt(v.trim()));
            }
        } catch (final NumberFormatException ignored) {
            // the default stands
        }
        return 100;
    }

    /** 85-S3: the saturation verdict — the queue depth at 4/5 of the cap.
     *  Package-visible for the pin. */
    static boolean saturated(final java.util.concurrent.ThreadPoolExecutor exec) {
        final int size = exec.getQueue().size();
        final int cap = size + exec.getQueue().remainingCapacity();   // the ArrayBlockingQueue capacity
        return size * 5 >= cap * 4;
    }

    /** The read-only default: the write surface locked, the loopback bind. */
    static Serving start(final String folder, final int port) {
        return start(folder, port, false, "127.0.0.1");
    }

    /** One HTTP exchange: the route, the JSON answer, the status codes. */
    private static void handle(final HttpExchange exchange, final IXdFileStorage storage,
                               final String folder, final boolean writeUnlocked,
                               final boolean allowExport,
                               final java.util.concurrent.ThreadPoolExecutor exec) throws IOException {
        final String method = exchange.getRequestMethod();
        final String path = exchange.getRequestURI().getPath();
        final Map<String, String> params = queryParams(exchange.getRequestURI().getQuery());
        String reply;
        int status = 200;
        // TASK 17 B1: THE OBSERVABILITY COUNTERS — the per-path hits, the errors,
        // the write durations; the /metrics route reads them. The admission
        // bypass (below) keeps /health AND /metrics served even when saturated:
        // the observability probes must never back off with the service.
        final long startedNs = System.nanoTime();
        ROUTE_HITS.computeIfAbsent(path, k -> new java.util.concurrent.atomic.AtomicLong())
                .incrementAndGet();
        REQ_TOTAL.incrementAndGet();
        // 85-S3: THE ADMISSION — the saturated server answers 503 + Retry-After
        // immediately instead of queueing the request into the silent wait (the
        // external load test: the unbounded queue drove the max latency to 51 s at
        // 32 clients). /health stays served — the liveness probe must never back off.
        if (exec != null && saturated(exec) && !"/health".equals(path) && !"/metrics".equals(path)) {
            exchange.getResponseHeaders().set("Retry-After", "2");
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            final byte[] busy = error("the server is saturated — the queue is near its cap;"
                    + " retry after ~2 seconds (or send fewer parallel requests)").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, busy.length);
            try (final OutputStream out = exchange.getResponseBody()) {
                out.write(busy);
            }
            return;
        }
        try {
            if ("/write".equals(path)) {
                if (!writeUnlocked) {
                    status = 403;
                    reply = error("the write surface is locked — restart the sidecar with --write");
                } else if (!"POST".equals(method)) {
                    status = 405;
                    reply = error("POST only");
                } else {
                    // 85-S3: THE IDEMPOTENCY KEY — the retry after a timeout must not
                    // create a twin: the same key = the same stored answer (the
                    // acknowledged write executes once). No key = the legacy behavior.
                    final Map<String, Object> body = readBody(exchange);
                    final String idemKey = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                    if (idemKey != null && !idemKey.trim().isEmpty()) {
                        sweepIdempotency();
                        final Stored[] holder = new Stored[1];
                        final boolean[] replayed = {false};
                        IDEMPOTENCY.compute(idemKey.trim(), (k, existing) -> {
                            if (existing != null) {
                                replayed[0] = true;
                                holder[0] = existing;
                                return existing;
                            }
                            try {
                                holder[0] = executeWrite(storage, folder, body);
                                return holder[0];
                            } catch (final Exception executionFailure) {
                                throw new IdempotentFailure(executionFailure);   // nothing stored on failure
                            }
                        });
                        if (replayed[0]) {
                            exchange.getResponseHeaders().set("Idempotent-Replay", "true");
                        }
                        status = holder[0].status;
                        reply = holder[0].reply;
                    } else {
                        final Stored stored = executeWrite(storage, folder, body);
                        status = stored.status;
                        reply = stored.reply;
                    }
                }
            } else if ("/vector".equals(path)) {
                // 86 VECTOR: the semantic search — the POST body {"class": "...",
                // "vector": [...], "k": 5} (the vector = the application model's
                // output; the engine never computes the embeddings)
                final Map<String, Object> body = readBody(exchange);
                final String className = (String) body.get("class");
                final Object rawVector = body.get("vector");
                final int k = body.get("k") == null ? 5 : Integer.parseInt(String.valueOf(body.get("k")));
                if (className == null || !(rawVector instanceof List)) {
                    status = 400;
                    reply = error("/vector needs class + vector (the float array) [k]");
                } else {
                    final List<?> raw = (List<?>) rawVector;
                    final float[] vector = new float[raw.size()];
                    for (int i = 0; i < raw.size(); i++) {
                        vector[i] = Float.parseFloat(String.valueOf(raw.get(i)));
                    }
                    try {
                        reply = XdAgentStore.toJson(XdAgentAccess.findNearest(storage, folder, className,
                                vector, Math.min(Math.max(k, 1), 1000)));
                    } catch (final IllegalArgumentException named) {
                        status = 400;
                        reply = error(named.getMessage());
                    }
                }
            } else if ("/labels".equals(path)) {
                final String className = params.get("class");
                if (className == null) {
                    status = 400;
                    reply = error("the 'class' parameter is required for /labels");
                } else {
                    // MEMORY-MCP: min_count filters the singleton noise — the
                    // orientation map answers with the counts and the filter applied.
                    int minCount = 1;
                    try {
                        minCount = Integer.parseInt(params.getOrDefault("min_count", "1").trim());
                    } catch (final NumberFormatException ignored) {
                        // the default stands
                    }
                    reply = XdAgentStore.toJson(XdMemoryOps.tagCounts(storage, folder, className,
                            Math.max(minCount, 1)));
                }
            } else if ("/search".equals(path)) {
                // MEMORY-MCP: the text/tag search — the server-side scan, the small
                // answer (the caller never pulls the full export to grep it).
                final String className = params.get("class");
                if (className == null) {
                    status = 400;
                    reply = error("/search needs class + (tags=a,b | text=... [fields=slug,description,body]"
                            + " [limit=N]) — the tags path is the indexed one");
                } else {
                    int limit = 30;
                    try {
                        limit = Integer.parseInt(params.getOrDefault("limit", "30").trim());
                    } catch (final NumberFormatException ignored) {
                        // the default stands
                    }
                    reply = XdAgentStore.toJson(XdMemoryOps.search(storage, folder, className,
                            params.get("labels"), params.get("text"), params.get("fields"),
                            Math.min(Math.max(limit, 1), 200)));
                }
            } else if ("/fts".equals(path)) {
                // 47 FTS: the ranked full-text search (the trie; the OR default,
                // mode=and = every word must match; index = the FTS-index scope).
                // 80 KBFRICTION F2: the class OPTIONAL — the omitted = the
                // cross-class union over the FTS-declared classes
                final String className = params.get("class");
                final String q = params.get("q");
                if (q == null) {
                    status = 400;
                    reply = error("/fts needs q [class=<name>|all] [limit=N] [mode=and|or] [index=<fts-index>]");
                } else {
                    int limit = 30;
                    try {
                        limit = Integer.parseInt(params.getOrDefault("limit", "30").trim());
                    } catch (final NumberFormatException ignored) {
                        // the default stands
                    }
                    final boolean and = "and".equalsIgnoreCase(params.getOrDefault("mode", "or").trim());
                    reply = XdAgentStore.toJson(XdAgentAccess.fullTextSearch(storage, folder,
                            className, params.get("index"), q, Math.min(Math.max(limit, 1), 200), and));
                }
            } else if ("/tasks".equals(path)) {
                // THE TASKS ROUTE (the collab task-read-hydration follow-through,
                // the bridge-parity fix: the MCP memory_tasks relayed here — the
                // route must carry the SAME semantics as the local dispatch: the
                // hydration + the board histogram; the raw /query shape = the
                // silent loss of both, live-caught 2026-12-30)
                reply = XdAgentStore.toJson(XdMemoryOps.tasks(storage, folder,
                        params.get("status"), params.get("train"), params.get("hydrate")));
            } else if ("/fts-status".equals(path)) {
                // 47 FTS: the class's full-text state (BUILT/MISSING, the fields)
                final String className = params.get("class");
                if (className == null) {
                    status = 400;
                    reply = error("/fts-status needs class");
                } else {
                    reply = XdAgentStore.toJson(XdAgentAccess.fullTextStatus(storage, folder, className));
                }
            } else if ("/list".equals(path)) {
                // QWENFIXES #10/A: the small-class list — all the records of a
                // reference class (ProjectEntry, SkillEntry), no pagination.
                final String className = params.get("class");
                if (className == null) {
                    status = 400;
                    reply = error("/list needs class (for the big classes use /range)");
                } else {
                    reply = XdAgentStore.toJson(XdAgentAccess.listClass(storage, folder, className, 500));
                }
            } else if ("/read".equals(path)) {
                // MEMORY-MCP: the direct id read — no slug lookup, no export scan.
                final String className = params.get("class");
                final String id = params.get("id");
                if (className == null || id == null) {
                    status = 400;
                    reply = error("/read needs class + id (the slug form = /query?class=…&index=by_slug&value=…)");
                } else {
                    try {
                        reply = XdAgentStore.toJson(XdMemoryOps.readById(storage, folder, className,
                                Long.parseLong(id.trim())));
                    } catch (final NumberFormatException badId) {
                        // QWENFIXES #10: the STRING ids are legitimate (ProjectEntry
                        // "common") — fall through to the string-equality read
                        try {
                            reply = XdAgentStore.toJson(XdMemoryOps.readById(storage, folder,
                                    className, id.trim()));
                        } catch (final Exception stringReadFailure) {
                            status = 400;
                            reply = error("the read failed for id '" + id + "': "
                                    + stringReadFailure.getMessage());
                        }
                    }
                }
            } else if ("/document".equals(path) && !"POST".equals(method)) {
                // 60-KBMCP: THE DEEP READ — the document by slug/id with the paragraphs
                // hydrated (the shallow renders = the paragraph shells, the deep = the
                // title+body maps; the body rides the answer deliberately).
                final String slug = params.get("slug");
                final String id = params.get("id");
                if (slug == null && id == null) {
                    status = 400;
                    reply = error("/document needs slug or id (GET = the deep read)");
                } else {
                    // 78 AGENTUX: the paragraph window; 80 F1b: the char window
                    reply = XdAgentStore.toJson(XdKbOps.readDocument(storage, folder, slug,
                            id == null ? null : Long.valueOf(id.trim()),
                            params.get("paragraph_from") == null ? null
                                    : Integer.valueOf(params.get("paragraph_from").trim()),
                            params.get("paragraph_limit") == null ? null
                                    : Integer.valueOf(params.get("paragraph_limit").trim()),
                            params.get("char_offset") == null ? null
                                    : Integer.valueOf(params.get("char_offset").trim()),
                            params.get("char_limit") == null ? null
                                    : Integer.valueOf(params.get("char_limit").trim()),
                            params.getOrDefault("include_images", "metadata")));
                }
            } else if ("/doc-update".equals(path)) {
                // 60-KBMCP: THE SEMANTIC UPDATE (memory_update's twin) — the append to
                // the last paragraph + the labels; the seat-side route for the bridge.
                if (!writeUnlocked) {
                    status = 403;
                    reply = error("the write surface is locked — restart the sidecar with --write");
                } else if (!"POST".equals(method)) {
                    status = 405;
                    reply = error("POST only");
                } else {
                    final Map<String, Object> body = readBody(exchange);
                    reply = XdAgentStore.toJson(XdKbOps.docUpdate(storage, folder,
                            String.valueOf(body.getOrDefault("slug", "")),
                            body.get("append_body") == null ? null : String.valueOf(body.get("append_body")),
                            body.get("add_labels") == null ? null : String.valueOf(body.get("add_labels"))));
                }
            } else if ("/document".equals(path) || "/link".equals(path) || "/acceptance".equals(path)
                    || "/task-add".equals(path) || "/task-update".equals(path)) {
                // 60-KBMCP: the KB write verbs — the gated POSTs (the twins of the
                // memory_write / memory_link_add / memory_acceptance / memory_task_add /
                // memory_task_update MCP tools).
                // POST /document = the create; POST /link = the edge; POST
                // /acceptance = the checklist op {op: add|toggle, ...}; POST
                // /task-update = the semantic task update (2026-12-23: the body/labels/
                // status of a LIVING task had no verb — the Qwen reminder gap).
                if (!writeUnlocked) {
                    status = 403;
                    reply = error("the write surface is locked — restart the sidecar with --write");
                } else if (!"POST".equals(method)) {
                    status = 405;
                    reply = error("POST only");
                } else {
                    final Map<String, Object> body = readBody(exchange);
                    if ("/document".equals(path)) {
                        reply = XdAgentStore.toJson(XdKbOps.docWrite(storage, folder, body));
                    } else if ("/link".equals(path)) {
                        reply = XdAgentStore.toJson(XdKbOps.linkAdd(storage, folder, body));
                    } else if ("/task-add".equals(path)) {
                        reply = XdAgentStore.toJson(XdKbOps.taskAdd(storage, folder, body));
                    } else if ("/task-update".equals(path)) {
                        reply = XdAgentStore.toJson(XdKbOps.taskUpdate(storage, folder, body));
                    } else {
                        reply = XdAgentStore.toJson(XdKbOps.acceptance(storage, folder, body));
                    }
                }
            } else if ("/range".equals(path)) {
                // MEMORY-MCP: the id window — the overview slice without the full export.
                final String className = params.get("class");
                final String fromId = params.get("from_id");
                final String toId = params.get("to_id");
                if (className == null || fromId == null || toId == null) {
                    status = 400;
                    reply = error("/range needs class + from_id + to_id ([limit=N], the cap 200)");
                } else {
                    try {
                        int limit = 50;
                        try {
                            limit = Integer.parseInt(params.getOrDefault("limit", "50").trim());
                        } catch (final NumberFormatException ignored) {
                            // the default stands
                        }
                        reply = XdAgentStore.toJson(XdMemoryOps.readRange(storage, folder, className,
                                Long.parseLong(fromId.trim()), Long.parseLong(toId.trim()),
                                Math.min(Math.max(limit, 1), 200)));
                    } catch (final NumberFormatException badId) {
                        status = 400;
                        reply = error("from_id/to_id must be numbers");
                    }
                }
            } else if ("/recent".equals(path)) {
                // MEMORY-MCP: the newest records first (the id order).
                final String className = params.get("class");
                if (className == null) {
                    status = 400;
                    reply = error("/recent needs class ([n=N], 1..100, the default 10)");
                } else {
                    int n = 10;
                    try {
                        n = Integer.parseInt(params.getOrDefault("n", "10").trim());
                    } catch (final NumberFormatException ignored) {
                        // the default stands
                    }
                    reply = XdAgentStore.toJson(XdMemoryOps.recent(storage, folder, className,
                            Math.min(Math.max(n, 1), 100)));
                }
            } else if ("/health".equals(path)) {
                reply = health(storage, folder, writeUnlocked);
            } else if ("/metrics".equals(path)) {
                reply = metrics(folder);
            } else if ("/model".equals(path)) {
                reply = model(folder);
            } else if ("/inspect".equals(path)) {
                // TOOLSERG T-3: the same parity enrichment the CLI inspect serves —
                // the TME9 miss self-reports on the agent surface too. THE PARAGRAPH
                // INTEGRITY (the collab kb-paragraph-hash-implementation slice 2):
                // the walk rides the explicit inspect call — the wounds (the empty
                // bodies, the hash substitutions, the dangling links) name their
                // documents; the open never breaks on the findings.
                final Map<String, Object> inspectAnswer = XdToolsCli.enrichParity(
                        XdAgentStore.inspect(java.nio.file.Paths.get(folder)));
                try {
                    inspectAnswer.put("paragraphIntegrity",
                            XdParagraphIntegrity.walk(storage, folder));
                } catch (final Exception integrityFailure) {
                    final Map<String, Object> skip = new java.util.LinkedHashMap<>();
                    skip.put("applicable", Boolean.FALSE);
                    skip.put("reason", "the walk failed: " + integrityFailure.getMessage());
                    inspectAnswer.put("paragraphIntegrity", skip);
                }
                reply = XdAgentStore.toJson(inspectAnswer);
            } else if ("/export".equals(path)) {
                // MEMORY-MCP: the full-class dump is OFF by default — it floods the
                // agent context; the questions are served by /search /read /range
                // /recent /labels. The operator's audits: restart with --allow-export.
                if (!allowExport) {
                    status = 403;
                    reply = error("storage_export is disabled on this sidecar — ask the cheap"
                            + " family instead: /search?class=&tags=|text= , /read?class=&id= ,"
                            + " /range?class=&from_id=&to_id= , /recent?class=&n= ,"
                            + " /labels?class=&min_count= (the operator re-enables the dump with"
                            + " --allow-export)");
                } else {
                    final String className = params.get("class");
                    if (className == null) {
                        status = 400;
                        reply = error("the 'class' parameter is required for /export");
                    } else {
                        reply = XdAgentStore.toJson(XdAgentAccess.exportClass(storage, folder, className));
                    }
                }
            } else if ("/query".equals(path)) {
                final String className = params.get("class");
                final String indexName = params.get("index");
                final String value = params.get("value");
                final String labelsCsv = params.get("labels");
                if (className == null || (indexName == null && labelsCsv == null)
                        || (indexName != null && value == null)) {
                    status = 400;
                    reply = error("/query needs class + index + value (the indexed seek)"
                            + " or class + tags=a,b (the tag filter)");
                } else if (indexName != null) {
                    reply = XdAgentStore.toJson(XdAgentAccess.query(storage, folder, className,
                            indexName, params.getOrDefault("op", "EQUALS"), value));
                } else {
                    reply = XdAgentStore.toJson(XdAgentAccess.queryByLabels(storage, folder, className, labelsCsv));
                }
            } else {
                status = 404;
                reply = error("no such endpoint: " + path + " — /health /metrics /model"
                        + " /inspect /export /query /tasks /vector" + (writeUnlocked ? " /write" : ""));
            }
        } catch (final IdempotentFailure idem) {
            // 85-S3: unwrap — the real failure decides the answer, nothing was stored
            status = 400;
            reply = honestError(path, idem.getCause());
        } catch (final Exception failure) {
            // 85-S5: THE ERROR HYGIENE — the internal exception families (the raw
            // RuntimeException/NPE/IndexOutOfBounds shapes) do not speak for the API:
            // the honest generic rides in the response, the detail goes to the server
            // log. The deliberate refusals (the IllegalArgumentException family + the
            // engine's named XdStorage exceptions) keep their messages.
            status = 400;
            reply = honestError(path, failure);
        }
        if (status >= 400) {
            REQ_ERRORS.incrementAndGet();
        }
        if ("/write".equals(path) && status == 200) {
            // the write latency accounting: the count + the total ms → the avg on
            // /metrics (the honest cheap signal; the p99 histogram = the future)
            WRITE_COUNT.incrementAndGet();
            WRITE_MS_TOTAL.addAndGet((System.nanoTime() - startedNs) / 1_000_000L);
        }
        final byte[] body = reply.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (final OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /** THE OBSERVABILITY COUNTERS (task 17 B1). */
    private static final java.util.concurrent.ConcurrentMap<String, java.util.concurrent.atomic.AtomicLong> ROUTE_HITS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong REQ_TOTAL =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong REQ_ERRORS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong WRITE_COUNT =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong WRITE_MS_TOTAL =
            new java.util.concurrent.atomic.AtomicLong();
    private static final long SIDECAR_STARTED_AT = System.currentTimeMillis();

    /** TASK 17 B1: THE /metrics SURFACE — the counters, the write latency
     *  (the count + the total ms → the honest avg; the p99 histogram = the
     *  future), the per-class journal sizes (the FOLD-LAG PROXY: the growing
     *  journal = the writes awaiting the next fold — the exact delta count
     *  needs the engine exposure = the follow-up). The cheap always-safe data
     *  only: no verify walk, no model parse. */
    private static String metrics(final String folder) {
        final Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("uptimeMs", System.currentTimeMillis() - SIDECAR_STARTED_AT);
        final Map<String, Object> counters = new java.util.LinkedHashMap<>();
        counters.put("total", REQ_TOTAL.get());
        counters.put("errors", REQ_ERRORS.get());
        final Map<String, Long> byRoute = new java.util.LinkedHashMap<>();
        for (final Map.Entry<String, java.util.concurrent.atomic.AtomicLong> e
                : ROUTE_HITS.entrySet()) {
            byRoute.put(e.getKey(), e.getValue().get());
        }
        counters.put("byRoute", byRoute);
        m.put("counters", counters);
        final Map<String, Object> write = new java.util.LinkedHashMap<>();
        final long wc = WRITE_COUNT.get();
        write.put("count", wc);
        write.put("avgMs", wc == 0 ? 0
                : Math.round(WRITE_MS_TOTAL.get() / (double) wc));
        m.put("write", write);
        // THE JOURNALS: the per-class journal directory sizes (the fold-lag proxy)
        final Map<String, Object> journals = new java.util.LinkedHashMap<>();
        try {
            final java.nio.file.Path data = java.nio.file.Paths.get(folder, "data");
            if (java.nio.file.Files.isDirectory(data)) {
                try (final java.util.stream.Stream<java.nio.file.Path> classes =
                        java.nio.file.Files.list(data)) {
                    classes.filter(java.nio.file.Files::isDirectory).forEach(cl -> {
                        final java.nio.file.Path journal = cl.resolve("journal");
                        if (java.nio.file.Files.isDirectory(journal)) {
                            long bytes = 0;
                            try (final java.util.stream.Stream<java.nio.file.Path> files =
                                    java.nio.file.Files.walk(journal)) {
                                bytes = files.filter(java.nio.file.Files::isRegularFile)
                                        .mapToLong(f -> {
                                            try {
                                                return java.nio.file.Files.size(f);
                                            } catch (final IOException sizeFailure) {
                                                return 0L;
                                            }
                                        }).sum();
                            } catch (final IOException walkFailure) {
                                bytes = -1;
                            }
                            journals.put(cl.getFileName().toString(), bytes);
                        }
                    });
                }
            }
        } catch (final IOException journalWalkFailure) {
            journals.put("error", "the journal walk failed: "
                    + journalWalkFailure.getMessage());
        }
        m.put("journalBytes", journals);
        return XdAgentStore.toJson(m);
    }

    private static String health(final IXdFileStorage storage, final String folder,
                                 final boolean writeUnlocked) {
        final Map<String, Object> map = new HashMap<>();
        map.put("ok", Boolean.TRUE);
        map.put("folder", folder);
        map.put("version", storage.getVersion());
        // THE HONEST MODE LABEL: the --write seat-holder vs the read-only default —
        // the agents read health to learn the surface, the stale "read-only" label
        // lied about the unlocked write endpoint
        map.put("write", writeUnlocked ? "WRITE UNLOCKED" : "read-only");
        final Map<String, Object> model = XdAgentStore.describe(java.nio.file.Paths.get(folder));
        map.put("classes", model == null ? Integer.valueOf(0) : Integer.valueOf(
                model.get("classes") instanceof List ? ((List<?>) model.get("classes")).size() : 0));
        // THE BASE DECLARATIVE CONTRACT (the owner's order 2026-12-30): the purpose
        // rides the health answer; the absence warns loudly, never a silent blank
        try {
            final String purpose = XdBaseContract.purposeOf(storage, folder);
            map.put("base_purpose", purpose != null ? purpose : XdBaseContract.purposeWarning());
        } catch (final Exception purposeFailure) {
            map.put("base_purpose", XdBaseContract.purposeWarning());
        }
        return XdAgentStore.toJson(map);
    }

    private static String model(final String folder) {
        final Map<String, Object> model = XdAgentStore.describe(java.nio.file.Paths.get(folder));
        if (model == null) {
            return error("no MODEL.yaml in " + folder + " — the model appears after the first"
                    + " open with the entity classes on the classpath");
        }
        return XdAgentStore.toJson(model);
    }

    private static String exportClass(final IXdFileStorage storage, final String folder,
                                      final String className) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final Collection<?> records = storage.load(cl, tx);
            final List<Map<String, Object>> out = new ArrayList<>();
            for (final Object record : records) {
                out.add(recordMap(cl, record));
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("count", Long.valueOf(out.size()));
            answer.put("records", out);
            return XdAgentStore.toJson(answer);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    private static String query(final IXdFileStorage storage, final String folder,
                                final String className, final String indexName,
                                final String op, final String rawValue) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final Object value = coerceIdLike(rawValue, op);
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final io.github.xdstorage.search.query.XdStorageSearchQuery query;
            if ("IN".equalsIgnoreCase(op) && rawValue.contains(",")) {
                final List<Object> values = new ArrayList<>();
                for (final String part : rawValue.split(",")) {
                    values.add(coerceIdLike(part.trim(), "EQUALS"));
                }
                query = new io.github.xdstorage.search.query.XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.IN, values), null);
            } else if ("EQUALS".equalsIgnoreCase(op)) {
                query = new io.github.xdstorage.search.query.XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value), null);
            } else {
                throw new IllegalArgumentException("the op must be EQUALS or IN (the engine's indexed set)"
                        + ", got: " + op);
            }
            final Collection<?> found = storage.load(cl, indexName, query, tx);
            final List<Map<String, Object>> out = new ArrayList<>();
            for (final Object record : found) {
                out.add(recordMap(cl, record));
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("index", indexName);
            answer.put("op", op.toUpperCase(java.util.Locale.ROOT));
            answer.put("value", rawValue);
            answer.put("count", Long.valueOf(out.size()));
            answer.put("records", out);
            return XdAgentStore.toJson(answer);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** The TRUST GATE: the class must be declared in the folder's MODEL.yaml. */
    private static Class<?> trustedClass(final String folder, final String className)
            throws ClassNotFoundException {
        final Map<String, Object> model = XdAgentStore.describe(java.nio.file.Paths.get(folder));
        final Object classes = model == null ? null : model.get("classes");
        if (classes instanceof List) {
            for (final Object entry : (List<?>) classes) {
                if (entry instanceof Map) {
                    final Map<?, ?> declared = (Map<?, ?>) entry;
                    final Object fqcn = declared.get("class");
                    if (className.equals(fqcn)
                            || fqcn != null && (fqcn.toString().equals(className)
                            || fqcn.toString().endsWith("." + className))) {
                        if (declared.get("note") != null) {
                            throw new IllegalArgumentException("the class '" + fqcn + "' is declared in"
                                    + " this base but is NOT on the sidecar's classpath — restart the"
                                    + " sidecar with the application's entity classes on it");
                        }
                        try {
                            return Class.forName(fqcn.toString());
                        } catch (final ClassNotFoundException absent) {
                            // the declared-but-not-on-classpath case: the honest recipe, not a bare FQCN
                            throw new IllegalArgumentException("the class '" + fqcn + "' is declared in"
                                    + " this base but is NOT on the sidecar's classpath — restart the"
                                    + " sidecar with the application's entity classes on it");
                        }
                    }
                }
            }
        }
        throw new IllegalArgumentException("the class '" + className + "' is not declared in this"
                + " base's model — the trust gate opens the declared classes only"
                + (classes instanceof List ? " (declared: " + declaredNames((List<?>) classes) + ")" : ""));
    }

    private static String declaredNames(final List<?> classes) {
        final StringBuilder names = new StringBuilder();
        for (final Object entry : classes) {
            if (entry instanceof Map) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(((Map<?, ?>) entry).get("class"));
            }
        }
        return names.toString();
    }

    /** The id-shaped value: a Long when it parses, else the raw string (the String ids stay). */
    private static Object coerceIdLike(final String raw, final String op) {
        try {
            return Long.valueOf(raw);
        } catch (final NumberFormatException notANumber) {
            return raw;
        }
    }

    /** The record's fields as a map. THE FIELD NAMES come from the MODEL class — the loaded
     *  record's own class is the engine's RUNTIME WRAPPER whose declared fields are its
     *  internals (reference__/storage/lock__), not the model's; the VALUES read through the
     *  getters (the wrapper's delegating overrides). The references render shallow as
     *  Class#id — the records stay token-cheap. */
    private static Map<String, Object> recordMap(final Class<?> modelClass, final Object record) {
        final Map<String, Object> map = new HashMap<>();
        for (final Field f : modelClass.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            Object value;
            try {
                value = record.getClass().getMethod("get" + cap).invoke(record);
            } catch (final Exception noGetter) {
                try {
                    value = record.getClass().getMethod("is" + cap).invoke(record);
                } catch (final Exception noIs) {
                    value = null;
                }
            }
            map.put(f.getName(), renderShallow(value));
        }
        return map;
    }

    /** The JSON-safe shallow value: the scalars as-is, the collections as the counts, the references as Class#id. */
    private static Object renderShallow(final Object value) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean) {
            return value;
        }
        if (value.getClass().isEnum()) {
            return ((Enum<?>) value).name();
        }
        if (value instanceof java.time.temporal.Temporal) {
            return String.valueOf(value);
        }
        if (value instanceof Collection) {
            final List<Object> items = new ArrayList<>();
            for (final Object item : (Collection<?>) value) {
                items.add(renderShallow(item));
            }
            return items;
        }
        final Object id = nestedId(value);
        if (id != null) {
            return value.getClass().getSimpleName() + "#" + id;
        }
        return String.valueOf(value);
    }

    /** The id of a reference shell (any object carrying an @XdStorageObjectId field), else null. */
    private static Object nestedId(final Object reference) {
        for (final Field f : reference.getClass().getDeclaredFields()) {
            for (final java.lang.annotation.Annotation a : f.getAnnotations()) {
                if (a.annotationType().getSimpleName().equals("XdStorageObjectId")) {
                    f.setAccessible(true);
                    try {
                        return f.get(reference);
                    } catch (final IllegalAccessException inaccessible) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /** 85-S3: the /write execution (the op validation, the batch/single branch)
     *  extracted so the idempotency wrapper runs it exactly once per key. */
    private static Stored executeWrite(final IXdFileStorage storage, final String folder,
                                       final Map<String, Object> body) throws Exception {
        final String op = (String) body.get("op");
        if (op == null) {
            throw new IllegalArgumentException("the write body needs op (save/update/delete)");
        }
        final String className = (String) body.get("class");
        if (className == null) {
            throw new IllegalArgumentException("the write body needs class");
        }
        // SIDEBATCH 45 (docs/tasks/2.3.0/45): the batch form — the
        // "records" array = ONE engine transaction (the A-6 deferred-index
        // batch save); the single-record shape falls through below unchanged.
        Object rawRecords = body.get("records");
        if (rawRecords instanceof String && !((String) rawRecords).isBlank()) {
            try {
                rawRecords = XdAgentJson.parse((String) rawRecords);
            } catch (final Exception ignored) {
                // the honest refusal below names the shape
            }
        }
        final String reply;
        if (rawRecords instanceof List) {
            if (!"save".equals(op) && !"create".equals(op)) {
                throw new IllegalArgumentException(
                        "the batch form supports op=save only, got: " + op);
            }
            final long t0 = System.nanoTime();
            reply = XdAgentStore.toJson(XdAgentAccess.writeBatch(storage, folder, className,
                    batchRecords(rawRecords)));
            System.err.println("[SW-TIME] batch-write=" + (System.nanoTime() - t0) / 1_000_000 + "ms");
        } else {
            @SuppressWarnings("unchecked")
            Object rawFields = body.get("fields");
            if (rawFields instanceof String && !((String) rawFields).isBlank()) {
                try {
                    rawFields = io.github.xdstorage.agent.XdAgentJson.parse((String) rawFields);
                } catch (final Exception ignored) {
                    // the honest refusal below names the shape
                }
            }
            final Map<String, Object> fields = rawFields instanceof Map
                    ? (Map<String, Object>) rawFields : new HashMap<String, Object>();
            final long t0 = System.nanoTime();
            reply = XdAgentStore.toJson(XdAgentAccess.write(storage, folder, op, className,
                    body.get("id"), fields, body.get("guard")));
            System.err.println("[SW-TIME] write=" + (System.nanoTime() - t0) / 1_000_000 + "ms");
        }
        return new Stored(200, reply);
    }

    /** 85-S3: the idempotency record — the acknowledged answer stored per key. */
    static final class Stored {
        final int status;
        final String reply;
        final long at = System.currentTimeMillis();

        Stored(final int status, final String reply) {
            this.status = status;
            this.reply = reply;
        }
    }

    /** 85-S3: the wrapper that lets the compute-lambda carry the checked failure
     *  out — the failed attempt stores nothing, the retry re-executes honestly. */
    static final class IdempotentFailure extends RuntimeException {
        IdempotentFailure(final Throwable cause) {
            super(cause);
        }
    }

    /** 85-S3: the idempotency store — the acknowledged /write answers keyed by the
     *  client's Idempotency-Key header. In-memory by design: the window is
     *  per-process (the restart clears it — outside a running client's retry
     *  window). The cap + the TTL sweep bound the memory. */
    private static final Map<String, Stored> IDEMPOTENCY = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int IDEMPOTENCY_CAP = 10_000;
    private static final long IDEMPOTENCY_TTL_MS = 15 * 60_000L;

    private static void sweepIdempotency() {
        if (IDEMPOTENCY.size() < IDEMPOTENCY_CAP) {
            return;
        }
        final long cutoff = System.currentTimeMillis() - IDEMPOTENCY_TTL_MS;
        IDEMPOTENCY.values().removeIf(stored -> stored.at < cutoff);
        if (IDEMPOTENCY.size() >= IDEMPOTENCY_CAP) {
            // still over the cap (a flood of fresh keys): drop the oldest third
            IDEMPOTENCY.entrySet().stream()
                    .sorted(java.util.Map.Entry.comparingByValue(
                            (final Stored a, final Stored b) -> Long.compare(a.at, b.at)))
                    .limit(IDEMPOTENCY_CAP / 3)
                    .forEach(e -> IDEMPOTENCY.remove(e.getKey()));
        }
    }

    /** 85-S5: the honest error answer — the named refusals keep their messages;
     *  the internal leaks (the raw toString/NPE/IndexOutOfBounds shapes) render the
     *  generic honest text with the detail in the server log. */
    private static String honestError(final String path, final Throwable failure) {
        final String message = failure.getMessage();
        // THE DISCRIMINATOR = THE MESSAGE QUALITY, not the exception type: the
        // engine's honest refusals ride various types (the batch veto rides
        // IllegalStateException — hiding it broke the contract pin), so a present
        // descriptive message passes; the message-less leaks (the NPE family) and
        // the Throwable-toString junk render the generic text, the detail logged.
        if (message != null && !message.isBlank() && !message.startsWith("java.")) {
            return error(message);
        }
        System.err.println("[SW-ERROR] " + path + ": " + failure);
        return error("the request failed inside the storage layer — check the request shape"
                + " (a valid JSON body, the declared class, the existing id); the detail is in the server log");
    }

    /** SIDEBATCH 45: the batch payload's "records" entries coerced to the field
     * maps — a non-object entry refuses loudly, naming the shape. */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> batchRecords(final Object rawRecords) {
        final List<Map<String, Object>> records = new ArrayList<>();
        for (final Object item : (List<?>) rawRecords) {
            if (!(item instanceof Map)) {
                throw new IllegalArgumentException(
                        "the batch 'records' entries must be JSON objects (the field maps)");
            }
            records.add((Map<String, Object>) item);
        }
        return records;
    }

    private static String error(final String message) {
        final Map<String, Object> map = new HashMap<>();
        map.put("error", message);
        return XdAgentStore.toJson(map);
    }

    /** The POST body as a map. */
    private static Map<String, Object> readBody(final HttpExchange exchange) throws IOException {
        final StringBuilder body = new StringBuilder();
        try (final BufferedReader reader = new BufferedReader(
                new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                body.append(line);
            }
        }
        // 85-S5: the empty body = the honest refusal (the raw parse answered the
        // internal «Index 0…» leak the external load test reported)
        if (body.toString().isBlank()) {
            throw new IllegalArgumentException(
                    "the request body is empty — this endpoint expects a JSON object");
        }
        final Object parsed = XdAgentJson.parse(body.toString());
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("the write body must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        final Map<String, Object> map = (Map<String, Object>) parsed;
        return map;
    }

    private static Map<String, String> queryParams(final String query) {
        final Map<String, String> params = new HashMap<>();
        if (query == null) {
            return params;
        }
        for (final String pair : query.split("&")) {
            final int eq = pair.indexOf('=');
            if (eq > 0) {
                params.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return params;
    }

}
