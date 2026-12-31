package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.agent.XdAgentJson;
import io.github.xdstorage.agent.XdAgentStore;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCPGATE (docs/tasks/2.3.0/26): the Model Context Protocol server over stdio — a NEW VERB
 * of the existing tools jar ({@code xdstorage mcp <folder> [--write]}), zero new artifacts,
 * zero dependencies (the JSON-RPC 2.0 envelope hand-rolled over XdAgentStore's JSON).
 *
 * <p>The agent runtime spawns this process and speaks one JSON-RPC message per line:
 * initialize → tools/list → tools/call. The tools = the storage surfaces
 * (describe/inspect/query/export/health) with {@code storage_write} present ONLY when the
 * server was spawned with {@code --write} (AGENTWRITE 27, the gated CRUD on the declared
 * classes). The trust gate inherited from XdAgentAccess: a class resolves against the
 * DECLARED classes of the base only. A notification (no id) answers nothing; a garbage
 * line = the -32700 parse error; an unknown tool/method = -32601; the tool-level failures
 * = the result with {@code isError:true} and the message in the content. The read-only
 * default. The exit: the stdin EOF = 0.</p>
 */
public final class XdMcp {

    private XdMcp() {
    }

    /** The process entry: {@code xdstorage mcp <folder> [--write]}. */
    public static int run(final String[] args) {
        String folder = null;
        boolean write = false;
        for (final String arg : args) {
            if ("--write".equals(arg)) {
                write = true;
            } else if (arg.startsWith("-")) {
                System.err.println("unknown option: " + arg);
                return 2;
            } else if (folder == null) {
                folder = arg;
            } else {
                System.err.println("usage: xdstorage mcp <folder> [--write]");
                return 2;
            }
        }
        if (folder == null) {
            System.err.println("usage: xdstorage mcp <folder> [--write]");
            return 2;
        }
        final Session session = new Session(folder, write);
        // THE REPLY ENCODING: UTF-8 whatever the platform default is (see protocolStdout).
        final PrintStream stdout = protocolStdout();
        try (final BufferedReader stdin = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (true) {
                final String line = stdin.readLine();
                if (line == null) {
                    break;
                }
                final String reply = session.process(line);
                if (reply != null) {
                    stdout.println(reply);
                }
            }
        } catch (final java.io.IOException ioFailure) {
            System.err.println("the session failed: " + ioFailure.getMessage());
            return 1;
        } finally {
            session.close();
        }
        return 0;
    }

    /**
     * The reply stream: UTF-8 over the process's own stdout, flushed on every reply.
     * {@code System.out} follows the platform default charset - cp1251 on a localized Windows
     * under JDK 17 - while the requests are read as UTF-8; a client that decodes strictly could
     * not parse even the initialize answer, the tool texts carry non-ASCII. The stream stays
     * open: the process ends after the last reply.
     */
    static PrintStream protocolStdout() {
        try {
            return new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 8192),
                    true, StandardCharsets.UTF_8.name());
        } catch (final java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 is always available", impossible);
        }
    }

    /** The testable session core: one JSON-RPC line in, one reply line out (null = silent). */
    static final class Session {

        private static final String PROTOCOL_VERSION = "2024-11-05";

        private final IXdFileStorage storage;
        private final String folder;
        private final boolean writeUnlocked;
        private final String writeProxyUrl;

        Session(final String folder, final boolean write) {
            this(folder, write, System.getenv("MCP_WRITE_URL"));
        }

        /** The testable ctor: the explicit relay URL (the production reads the env). */
        Session(final String folder, final boolean write, final String proxyUrl) {
            this.folder = folder;
            this.writeUnlocked = write;
            // MULTIREAD + THE SEAT-FRIENDLY WRITE PROXY: --write takes the seat,
            // UNLESS MCP_WRITE_URL is set — then this server stays a read-only
            // mount and storage_write relays the gated payload to the
            // seat-holder's /write (the same contract, the same audit, NO second
            // writer competing for the seat).
            this.writeProxyUrl = proxyUrl;
            final boolean seatHolder = write
                    && (writeProxyUrl == null || writeProxyUrl.isEmpty());
            final XdStorageConfig config = seatHolder
                    ? XdStorageConfig.builder().daemonWorkerThreads(true).build()
                    : XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true).build();
            this.storage = XdStorageProvider.newOrGetFileStorage(
                    "xdmcp-" + (seatHolder ? "rw-" : "ro-") + Integer.toHexString(folder.hashCode()),
                    folder, config);
        }

        void close() {
            storage.shutdown();
        }

        /** One JSON-RPC line in, the reply line out; null when the message is a notification. */
        String process(final String line) {
            Object parsed;
            try {
                parsed = XdAgentJson.parse(line);
            } catch (final Exception badJson) {
                return error(null, -32700, "the parse error: the line is not valid JSON");
            }
            if (!(parsed instanceof Map)) {
                return error(null, -32700, "the parse error: the message is not an object");
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> message = (Map<String, Object>) parsed;
            final Object id = message.get("id");
            if (id == null) {
                return null; // the notification: answer nothing
            }
            final String method = String.valueOf(message.get("method"));
            try {
                switch (method) {
                    case "initialize":
                        return ok(id, initializeResult());
                    case "tools/list":
                        return ok(id, toolsList());
                    case "tools/call":
                        try {
                            return ok(id, toolsCall(message.get("params")));
                        } catch (final ToolNotFound absent) {
                            return error(id, -32601, absent.getMessage());
                        } catch (final Exception toolFailure) {
                            // the tool RAN and refused — the tool-level error per the MCP convention
                            final Map<String, Object> contentItem = new HashMap<>();
                            contentItem.put("type", "text");
                            contentItem.put("text", String.valueOf(toolFailure.getMessage()));
                            final Map<String, Object> result = new HashMap<>();
                            result.put("content", java.util.Collections.singletonList(contentItem));
                            result.put("isError", Boolean.TRUE);
                            return ok(id, result);
                        }
                    default:
                        return error(id, -32601, "the method not found: " + method);
                }
            } catch (final Exception protocolFailure) {
                return error(id, -32602, String.valueOf(protocolFailure.getMessage()));
            }
        }

        private Map<String, Object> initializeResult() {
            final Map<String, Object> capabilities = new HashMap<>();
            capabilities.put("tools", new HashMap<String, Object>());
            final Map<String, Object> serverInfo = new HashMap<>();
            serverInfo.put("name", "xdstorage-mcp");
            serverInfo.put("version", storage.getVersion());
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("protocolVersion", PROTOCOL_VERSION);
            result.put("capabilities", capabilities);
            result.put("serverInfo", serverInfo);
            // THE AGENT ORIENTATION (MCP `instructions` — the field the clients surface
            // to the model): THE FULL API DESCRIPTION WOVEN INTO THE HANDSHAKE (the
            // owner's ask 2026-12-28) — the rendered apiMap: the structure with the
            // counts and the index names, the tool families, the how-tos, the FTS
            // guide, the traps. ONE SOURCE: the render reads THE SAME apiMap() the
            // storage_api_map tool serves — no drift possible. The fallback = the
            // compact static cycle below (the model-less folder or the map failure).
            try {
                result.put("instructions", renderInstructions(apiMap()));
            } catch (final Exception mapFailure) {
                final boolean playbook = playbookPresent();
                result.put("instructions",
                        "XdStorage knowledge base: the human-readable records in one folder. "
                        + "THE CYCLE: (1) memory_labels — the orientation map, start every "
                        + "knowledge question there; (2) memory_search (labels/text) or "
                        + "storage_fulltext_search (the word-level search, the RU/EN stemming); "
                        + "(3) memory_read {slug} — the whole document with the paragraphs. "
                        + (playbook
                                ? "THIS BASE CARRIES ITS OWN PLAYBOOK: memory_read {slug:\"kb-playbook\"} "
                                + "— read it first on an unfamiliar base. "
                                : "No playbook record in this base — storage_api_map {} = the "
                                + "one-call orientation: the structure, the indexes, the how-to. ")
                        + "The tasks: memory_tasks "
                        + "(no arguments = the OPEN working set). The backlinks: memory_links "
                        + "{slug, dir:\"to\"}. The writes (memory_write/update/link_add/"
                        + "task_add/acceptance) are GATED: they exist only when the server "
                        + "runs with --write; a read-only server refuses them honestly. "
                        + "THE NO-SURPRISE CONTRACTS: memory_search text = the WORD-LEVEL AND "
                        + "over slug/description/labels only — the BODIES live in "
                        + "storage_fulltext_search; the FTS answers = the compact CARDS "
                        + "(id/title/words/sentences, never the body) — the deep read = "
                        + "memory_read by the id; a ZERO with a hint is honest — follow the "
                        + "hint (the zero often means the wrong class: the searchable text "
                        + "may live on the mirror class, e.g. DocumentEntry.searchText covers "
                        + "the paragraph bodies); indexedPartial=true on a hit = that "
                    + "document's field is indexed only to its maxChars prefix — the "
                    + "mid-body words may be missing, memory_read delivers the full text; "
                    + "the FTS stems are inflection-aware, NOT typo-tolerant (a typo "
                    + "matches only within the Damerau tier of its length). "
                    + "Ask small: one memory_read per question, never the full export.");
            }
            return result;
        }

        /** THE HANDSHAKE RENDER: the apiMap rendered as the model-readable text —
         *  the structure line per class (the counts, the index names, the FTS
         *  names), the tool families with the when-lines, and the full how-tos
         *  (the search, the fts essentials, the read, the write, the traps). THE
         *  SAME SOURCE as the storage_api_map tool — the handshake and the tool
         *  cannot disagree. */
        private String renderInstructions(final Map<String, Object> map) {
            final StringBuilder sb = new StringBuilder(4096);
            sb.append("XDSTORAGE API — the connection-time map"
                    + " (the live machine-readable version = storage_api_map {}):\n\n");
            // THE ESSENTIALS FIRST (the model-agnostic handshake, the owner's
            // «должно работать на любой модели»): the purpose + the 3-step
            // protocol + the state model — the first paragraph carries the
            // critical orientation. ANY model reading the first 500 chars knows:
            // what this base is, how to read, how to write, how to coordinate.
            if (map.get("base_purpose") != null) {
                sb.append("THIS BASE: ").append(map.get("base_purpose")).append("\n");
            }
            if (map.get("collab") instanceof Map) {
                final Map<?, ?> cl = (Map<?, ?>) map.get("collab");
                if (cl.get("state_model") != null) {
                    sb.append("THE PROTOCOL: ").append(cl.get("state_model")).append("\n");
                }
                if (cl.get("fts") != null && !String.valueOf(cl.get("fts")).contains("enabled")) {
                    sb.append("FTS: ").append(cl.get("fts")).append("\n");
                }
            }
            sb.append("THE 3-STEP CYCLE: (1) memory_labels — the orientation;"
                    + " (2) memory_search or storage_fulltext_search — find the slug;"
                    + " (3) memory_read — the whole document. Write: memory_write"
                    + " {slug, body, labels}. Tasks: memory_task_add/update."
                    + " Details below.\n\n");
            final Map<?, ?> api = (Map<?, ?>) map.get("api");
            sb.append("STRUCTURE: ");
            if (api.get("classes") instanceof List) {
                for (final Object row : (List<?>) api.get("classes")) {
                    final Map<?, ?> cm = (Map<?, ?>) row;
                    sb.append(cm.get("class")).append(" (").append(cm.get("count"))
                            .append(" recs");
                    if (cm.get("indexes") instanceof List && !((List<?>) cm.get("indexes")).isEmpty()) {
                        sb.append(";");
                        for (final Object idxRow : (List<?>) cm.get("indexes")) {
                            final Map<?, ?> im = (Map<?, ?>) idxRow;
                            sb.append(" ").append(im.get("name")).append("(")
                                    .append(im.get("fields"));
                            if ("true".equals(String.valueOf(im.get("unique")))) {
                                sb.append(", unique");
                            }
                            sb.append(")");
                        }
                    }
                    final Map<?, ?> ft = (Map<?, ?>) cm.get("fulltext");
                    if (ft != null && ft.get("index_name") != null) {
                        sb.append("; fts \"").append(ft.get("index_name")).append("\" on ")
                                .append(ft.get("fields"));
                    }
                    sb.append("). ");
                }
            }
            sb.append("\n\n");
            if (map.get("tool_families") instanceof List) {
                for (final Object famRow : (List<?>) map.get("tool_families")) {
                    final Map<?, ?> fm = (Map<?, ?>) famRow;
                    sb.append("TOOLS — ").append(fm.get("family")).append(": ");
                    final List<?> tools = (List<?>) fm.get("tools");
                    for (int i = 0; i < tools.size(); i++) {
                        sb.append(i > 0 ? ", " : "").append(((Map<?, ?>) tools.get(i)).get("name"));
                    }
                    sb.append(".\n").append(fm.get("when")).append("\n");
                }
                sb.append("\n");
            }
            sb.append("HOW TO SEARCH: ").append(map.get("how_to_search")).append("\n\n");
            if (map.get("fts") instanceof Map) {
                final Map<?, ?> fts = (Map<?, ?>) map.get("fts");
                sb.append("FULL-TEXT (fts): ").append(fts.get("what_it_is"))
                        .append(" PARAMETERS: ");
                if (fts.get("parameters") instanceof List) {
                    for (final Object p : (List<?>) fts.get("parameters")) {
                        sb.append(p).append("; ");
                    }
                }
                sb.append("RANKING: ").append(fts.get("ranking")).append(" HONESTY: ");
                if (fts.get("honesty_rules") instanceof List) {
                    for (final Object r : (List<?>) fts.get("honesty_rules")) {
                        sb.append(r).append("; ");
                    }
                }
                sb.append("EXAMPLES: ");
                if (fts.get("examples") instanceof List) {
                    for (final Object e : (List<?>) fts.get("examples")) {
                        sb.append(e).append(" | ");
                    }
                }
                sb.append("\n\n");
            }
            sb.append("HOW TO READ: ").append(map.get("how_to_read")).append("\n\n");
            sb.append("HOW TO WRITE: ").append(map.get("how_to_write")).append("\n\n");
            sb.append("TRAPS: ").append(map.get("traps")).append("\n");
            // THE BASE DECLARATIVE CONTRACT: the purpose first (WHAT this base is
            // for), the collaboration pointers second (HOW to work together)
            if (map.get("base_purpose") != null) {
                sb.append("THE BASE PURPOSE: ").append(map.get("base_purpose")).append("\n\n");
            }
            if (map.get("collab") instanceof Map) {
                final Map<?, ?> collab = (Map<?, ?>) map.get("collab");
                sb.append("THE COLLABORATION: the state model — ")
                        .append(collab.get("state_model")).append(". ");
                if (Boolean.TRUE.equals(collab.get("api_guide"))) {
                    sb.append("THE API GUIDE: memory_read {slug:\"api-guide\"}. ");
                }
                if (Boolean.TRUE.equals(collab.get("collab_protocol"))) {
                    sb.append("THE COLLAB PROTOCOL: memory_read {slug:\"collab-protocol\"}.");
                }
                if (!Boolean.TRUE.equals(collab.get("collab_protocol"))
                        || !Boolean.TRUE.equals(collab.get("api_guide"))) {
                    sb.append("(the standard guides absent — the base-init flow creates"
                            + " them).");
                }
                sb.append("\n\n");
            if (map.get("models") instanceof List) {
                final List<?> models = (List<?>) map.get("models");
                final StringBuilder ml = new StringBuilder();
                int undeclared = 0;
                for (final Object mo : models) {
                    final Map<?, ?> mm = (Map<?, ?>) mo;
                    if (!Boolean.TRUE.equals(mm.get("in_base"))) {
                        undeclared++;
                        ml.append(mm.get("class")).append(" — ")
                                .append(mm.get("capability")).append("; ");
                    }
                }
                if (undeclared > 0) {
                    sb.append("IN THE JAR, NOT YET IN THIS BASE (").append(undeclared)
                            .append("): ").append(ml)
                            .append("the first save on any surface declares the class.")
                            .append("\n\n");
                }
            }
            }
            // THE CAPABILITY VISIBILITY render: the jar's model classes not yet in
            // the base — named in the handshake so the agent sees the full set
            if (map.get("models") instanceof List) {
                final List<?> models = (List<?>) map.get("models");
                final StringBuilder ml = new StringBuilder();
                int undeclared = 0;
                for (final Object mo : models) {
                    final Map<?, ?> mm = (Map<?, ?>) mo;
                    if (!Boolean.TRUE.equals(mm.get("in_base"))) {
                        undeclared++;
                        ml.append(mm.get("class")).append(" — ")
                                .append(mm.get("capability")).append("; ");
                    }
                }
                if (undeclared > 0) {
                    sb.append("IN THE JAR, NOT YET IN THIS BASE (").append(undeclared)
                            .append("): ").append(ml)
                            .append("the first save on any surface declares the class.\n\n");
                }
            }
            sb.append("PLAYBOOK: ").append(map.get("playbook"));
            return sb.toString();
        }

        private Map<String, Object> toolsList() {
            final List<Map<String, Object>> tools = new ArrayList<>();
            // THE ONE-CALL ORIENTATION (the owner's ask 2026-12-28): the FIRST tool —
            // an agent connecting to an unfamiliar base calls it once and gets the
            // honest map, no guesswork, no describe+fts_status self-assembly
            tools.add(tool("storage_api_map", "THE ONE-CALL ORIENTATION — call this FIRST on an"
                    + " unfamiliar base: every class with its record count, id type, the search"
                    + " indexes (name → fields, unique), the fulltext indexes (the INDEX NAME"
                    + " usable in storage_fulltext_search index=, the fields, the maxChars"
                    + " limits), the enum values, and the curated HOW-TO — the search paths,"
                    + " the write discipline, the honest traps", null));
            tools.add(tool("storage_describe", "the model inventory of the base: the classes,"
                    + " the fields, the types, the indexes", null));
            tools.add(tool("storage_inspect", "the survey: the per-class counts and the index entries", null));
            tools.add(tool("storage_query", "the indexed search (EQUALS, or IN over the comma-separated values)",
                    new String[] {"class", "index", "op", "value"}, new String[] {"class"}));
            // 47 FTS: the full-text family — the search + the state probe
            tools.add(tool("storage_fulltext_search", "THE FULL-TEXT search (47 FTS): the ranked hits"
                    + " over the @XdStorageFullTextSearchField fields — the words, the RU/EN"
                    + " stemming (the inflections share the stem), the OR ranking (the more distinct"
                    + " query words matched = the higher); mode=and = every word must match;"
                    + " index?=the FTS index name (the annotation's index attribute) to scope the"
                    + " answers — a hit stays only when the document matches in a field of that"
                    + " index. 80 F2: class OPTIONAL — the omitted class (or class=\"all\") = THE"
                    + " CROSS-CLASS UNION over every FTS-declared base class; every card names its"
                    + " class — narrow with class=<name> from there; {class?, query, limit?, mode?, index?}",
                    new String[] {"class", "query", "limit", "mode", "index"},
                    new String[] {"query"}));
            tools.add(tool("storage_fts_status", "the full-text index state of a class: BUILT/MISSING,"
                    + " the annotated fields, the document count — check before"
                    + " storage_fulltext_search", new String[] {"class"}, new String[] {"class"}));
            // MEMORY-MCP: NO storage_export on the agent surface — the full-class dump
            // floods the context; the memory_* family + storage_query serve the
            // questions with the small answers.
            tools.add(tool("storage_list", "ALL the records of a SMALL reference class"
                    + " (ProjectEntry, SkillEntry — the units of records), the shallow maps,"
                    + " no pagination; the cap 500 = truncated+hint for the big classes"
                    + " (those go through storage_query/storage_fulltext_search)",
                    new String[] {"class"}, new String[] {"class"}));
            tools.add(tool("storage_health", "the open state: the folder, the version, the write mode", null));
            // MEMORY-MCP: the knowledge-read family — ALWAYS present (the reads serve
            // over the mount; the write stays the gated surface). The descriptions
            // carry the routing guidance so the model reaches for them FIRST and never
            // greps the data files.
            tools.add(tool("memory_labels", "THE ORIENTATION MAP — start every knowledge question here:"
                    + " the labels with the record counts (min_count filters the noise), pick a label,"
                    + " then memory_search {labels} . THE OVERVIEW = the folded view: the"
                    + " freshest writes may be missing until the next fold — the deep read"
                    + " sees everything immediately; the empty answers carry the hint",
                    new String[] {"min_count"}));
            tools.add(tool("memory_search", "the documents by tags/labels (ANY-of, the indexed path)"
                    + " and/or free text over the chosen fields (fields=slug,description,labels; the"
                    + " default — the BODY search = storage_fulltext_search, the ranked cards) with"
                    + " the limit; the answer names the id + the slug of every hit —"
                    + " read the whole document with memory_read {id|slug}",
                    new String[] {"labels", "text", "fields", "limit"}));
            tools.add(tool("memory_read", "the document by slug (or by id — the direct read,"
                    + " no scan): the record + the PARAGRAPHS hydrated; bodyChars = the"
                    + " whole-document size (budget the context before reading a long note)."
                    + " TWO WINDOWS: paragraph_from/paragraph_limit = the paragraph window;"
                    + " char_offset/char_limit = the FLAT TEXT window over the concatenated"
                    + " bodies (for the legacy one-paragraph blobs) — both carry the honest"
                    + " truncated marker naming the next offset; the omitted args = the whole"
                    + " document. One window at a time. The miss = the honest hint."
                    + " IMAGES: the paragraphs with illustrations answer hasImage/imageMime/"
                    + " imageHash/imageBytes by default (88 IMAGES — no bytes uninvited);"
                    + " include_images=data inlines the data-URLs; the single fetch ="
                    + " memory_read_image {paragraph_id}",
                    new String[] {"slug", "id", "paragraph_from?", "paragraph_limit?",
                            "char_offset?", "char_limit?", "include_images?"}));
            // THE REGISTRATION GAP (the api-map catalog audit caught it live
            // 2026-12-28): memory_read_image was DISPATCHABLE but never listed in
            // tools/list — the MCP clients could not see or call it. Registered.
            tools.add(tool("memory_read_image", "ONE paragraph's illustration: fetch the"
                    + " image bytes as the data-URL by the paragraph id (the id comes from"
                    + " memory_read's paragraphs carrying hasImage=true). The bytes NEVER"
                    + " load uninvited — this = the explicit single fetch",
                    new String[] {"paragraph_id"}, new String[] {"paragraph_id"}));
            tools.add(tool("memory_recent", "the n newest documents (the id order), n = 1..50,"
                    + " the default 5. THE OVERVIEW = the folded view: the freshest writes"
                    + " may be missing until the next fold — the deep read (memory_read)"
                    + " sees everything immediately",
                    new String[] {"n"}));
            tools.add(tool("memory_search_semantic", "86 VECTOR: the documents by MEANING — the exact"
                    + " cosine kNN over the embedded vectors. THE VECTOR COMES FROM YOUR MODEL: compute"
                    + " the embedding of the query text with your provider (the engine never embeds),"
                    + " pass it as the float array; the dimension must match the class's declared"
                    + " dimensions exactly (the guard refuses otherwise). The answer = the hits ranked"
                    + " by the similarity desc (1.0 = the identical direction) with the record cards —"
                    + " read the whole document with memory_read {id|slug}",
                    new String[] {"vector", "class?", "k?"}));
            tools.add(tool("memory_tasks", "the task graph: by status and/or train; no arguments"
                    + " = the OPEN working set. hydrate=body inlines the capped paragraph"
                    + " bodies + the acceptances into the records (the task-centric workflows"
                    + " stop paying the id dance); without it = the cheap shells",
                    new String[] {"status", "train", "hydrate?"}));
            tools.add(tool("memory_links", "the edges by slug: dir=from (the forward links)"
                    + " or dir=to (THE BACKLINKS — who references this slug)",
                    new String[] {"slug", "dir"}));
            tools.add(tool("memory_by_id_range", "the id window of a class (from_id..to_id, the cap 200)"
                    + " — the overview slice without the full export",
                    new String[] {"class", "from_id", "to_id"}));
            if (writeUnlocked) {
                tools.add(tool("storage_write", "the GATED write (the server spawned with --write):"
                        + " op = save|update|delete; the scalar fields only, through the engine",
                        new String[] {"op", "class", "id", "fields"}));
                tools.add(tool("memory_write_batch", "THE BATCH WRITE (the gated, one engine"
                        + " transaction): the records array = N records of ONE class in a"
                        + " single call — the round-trips killed for the bulk seeding/the"
                        + " journal patterns; class = optional, the KB documents by default,"
                        + " any declared class resolves through the trust gate (an undeclared"
                        + " class = the loud refusal); all-or-nothing, the per-record identity"
                        + " guard rides the same messages",
                        new String[] {"class", "records"}));
                tools.add(tool("interop_log_write", "THE INTEROP LOG (the gated): the append-only"
                        + " coordination log between agents — {author, slug (the unique identity),"
                        + " message}; the message = FTS-searchable via agent_work_memory"
                        + " (storage_fulltext_search); the reads = storage_query class=AgentInterOpLogEntry",
                        new String[] {"author", "slug", "message"},
                        new String[] {"author", "slug", "message"}));
                tools.add(tool("interop_memory_write", "THE INTEROP MEMORY (the gated): the shared"
                        + " working memory between agents — {author, slug (the unique identity),"
                        + " nodes}; the nodes = the FTS-searchable state via agent_work_memory",
                        new String[] {"author", "slug", "nodes"},
                        new String[] {"author", "slug", "nodes"}));
                tools.add(tool("memory_write", "THE DOC WRITE (the gated, the KB model): creates the"
                        + " document in the common project — {slug (the unique identity), description?,"
                        + " body?, type? (the DocumentType — NOTE by default; GUIDE/DESIGN/ANALYSIS/…;"
                        + " an unknown type = the loud refusal naming the valid ones), title? (defaults"
                        + " to the slug), labels?(csv), author?, purpose? (THE BASE DECLARATIVE"
                        + " CONTRACT: what this base exists for — the first write asks; the purpose"
                        + " lands as the project description, the later writes may still declare"
                        + " it; without it the answer carries the loud hint)}; the body ="
                        + " paragraphs[0], the search embeds automatically; the duplicate slug ="
                        + " the loud veto",
                        new String[] {"slug", "description", "body", "type", "title", "labels",
                                "author", "purpose"},
                        new String[] {"slug"}));
                tools.add(tool("memory_update", "THE SEMANTIC UPDATE of a document (gated): append_body"
                        + " lands at the end of the last paragraph (the review-report style),"
                        + " add_labels = the comma names into the labels — the field-level update,"
                        + " no whole-body rewrite",
                        new String[] {"slug", "append_body", "add_labels"},
                        new String[] {"slug"}));
                tools.add(tool("memory_link_add", "THE EDGE (gated): links a slug to a slug —"
                        + " {from, to, to_kind?(TASK|DOC|TEST|COMMIT), kind?(BLOCKS|RELATES_TO|"
                        + "SUPERSEDES|IMPLEMENTS), note?}; the defaults DOC + RELATES_TO; the edges"
                        + " = one small record each, the backlinks = memory_links dir=to",
                        new String[] {"from", "to", "to_kind", "kind", "note"},
                        new String[] {"from", "to"}));
                tools.add(tool("memory_task_add", "THE TASK CREATE (gated): adds a task to the KB —"
                        + " {slug (the unique identity), train?(default 2.3.0), title?, status?"
                        + " (OPEN|WIP|DONE|ARCHIVED), labels?(csv), author?, body?, statusNote?,"
                        + " purpose? (THE BASE DECLARATIVE CONTRACT: what this base exists for,"
                        + " lands as the project description)}; the body = paragraphs[0]; the"
                        + " auto-id lands in the KB era (≥2000)",
                        new String[] {"slug", "train", "title", "status", "labels", "author",
                                "body", "statusNote", "purpose"},
                        new String[] {"slug"}));
                tools.add(tool("memory_acceptance", "THE ACCEPTANCE CHECKLIST (gated): op=add"
                        + " {slug, criteria} appends the task's checklist item; op=toggle"
                        + " {slug, index, done} flips one — the machine-checkable progress",
                        new String[] {"op", "slug", "criteria", "index", "done"},
                        new String[] {"op", "slug"}));
                tools.add(tool("memory_task_update", "THE TASK UPDATE (gated): the semantic"
                        + " update of an EXISTING task — {slug, append_body? (the end of the"
                        + " last paragraph), title?, status? (OPEN|WIP|DONE|ARCHIVED),"
                        + " status_note?, labels? (csv, replaces)}; nothing given = the honest"
                        + " refusal; the acceptances stay anchored",
                        new String[] {"slug", "append_body", "title", "status", "status_note", "labels"},
                        new String[] {"slug"}));
            }
            final Map<String, Object> result = new HashMap<>();
            result.put("tools", tools);
            return result;
        }

        /** THE ONE-CALL ORIENTATION: the structure (the classes, the counts, the
         *  search indexes, the fulltext indexes WITH the names the
         *  storage_fulltext_search index= filter actually matches) + the curated
         *  HOW-TO. The model rows carry the indexes and the fulltext FIELD lists,
         *  but never the FTS index NAME (the annotation's index attribute) — the
         *  agent could not scope a search without the guesswork; the name comes
         *  from the class info here, for the loadable classes only (the
         *  unknown-classpath rows answer honestly «name unavailable»). */
        private Map<String, Object> apiMap() throws Exception {
            final Map<String, Object> model = XdAgentStore.describe(java.nio.file.Paths.get(folder));
            if (model == null) {
                throw new IllegalArgumentException("no MODEL.yaml in " + folder);
            }
            final Map<String, Object> inspection = XdAgentStore.inspect(java.nio.file.Paths.get(folder));
            final Map<String, Long> counts = new LinkedHashMap<>();
            if (inspection.get("classes") instanceof List) {
                for (final Object row : (List<?>) inspection.get("classes")) {
                    if (row instanceof Map) {
                        counts.put(String.valueOf(((Map<?, ?>) row).get("class")),
                                ((Number) ((Map<?, ?>) row).get("estimatedRecords")).longValue());
                    }
                }
            }
            final List<Object> classMaps = new ArrayList<>();
            if (model.get("classes") instanceof List) {
                for (final Object entry : (List<?>) model.get("classes")) {
                    if (!(entry instanceof Map)) {
                        continue;
                    }
                    final Map<?, ?> row = (Map<?, ?>) entry;
                    final String fqcn = row.get("class") == null ? null
                            : String.valueOf(row.get("class"));
                    if (fqcn == null || fqcn.startsWith("XdStorage")) {
                        continue;   // the engine infrastructure pseudo-classes
                    }
                    final Map<String, Object> cm = new LinkedHashMap<>();
                    final int dot = fqcn.lastIndexOf('.');
                    cm.put("class", fqcn.substring(dot + 1));
                    cm.put("fqcn", fqcn);
                    // THE COUNT: the inspect keys the classes by the SIMPLE name
                    // (the data/<Simple>/ folder segment) — look up by the short name
                    final Long count = counts.get(fqcn.substring(fqcn.lastIndexOf('.') + 1));
                    cm.put("count", count == null ? Long.valueOf(0) : count);
                    cm.put("id", row.get("idField"));
                    cm.put("indexes", row.get("indexes") == null ? List.of() : row.get("indexes"));
                    // THE FTS INDEX NAME (the annotation attribute) + the limits —
                    // the loadable classes only; the unknown-classpath rows = honest null
                    final Map<String, Object> fulltext = new LinkedHashMap<>();
                    if (row.get("fulltext") instanceof Map) {
                        fulltext.put("fields", ((Map<?, ?>) row.get("fulltext")).get("fields"));
                        final Map<String, Object> ftsInfo = ftsIndexInfo(fqcn);
                        fulltext.put("index_name", ftsInfo.get("index_name"));
                        fulltext.put("truncated_fields", ftsInfo.get("truncated_fields"));
                    }
                    cm.put("fulltext", fulltext);
                    // the enum values ride the model fields — surface them for the
                    // write/search argument honesty
                    if (row.get("fields") instanceof List) {
                        final Map<String, Object> enums = new LinkedHashMap<>();
                        for (final Object f : (List<?>) row.get("fields")) {
                            if (f instanceof Map && ((Map<?, ?>) f).get("enum") != null) {
                                enums.put(String.valueOf(((Map<?, ?>) f).get("name")),
                                        ((Map<?, ?>) f).get("enum"));
                            }
                        }
                        if (!enums.isEmpty()) {
                            cm.put("enums", enums);
                        }
                    }
                    classMaps.add(cm);
                }
            }
            final Map<String, Object> api = new LinkedHashMap<>();
            api.put("folder", folder);
            api.put("write_mode", writeUnlocked ? "UNLOCKED (--write)" : "read-only");
            api.put("classes", classMaps);
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("api", api);
            answer.put("how_to_search",
                    "1. ORIENT (always first on an unfamiliar question): memory_labels"
                    + " {min_count?} — the labels with the record counts; pick a label. "
                    + "Example: memory_labels {\"min_count\":2} → pick \"полка-1\". "
                    + "2. THE LABEL PATH — the documents by the tag: memory_search"
                    + " {\"labels\":\"a,b\"} = ANY-of over the indexed labels; the small answers"
                    + " with id+slug. To find by ONE label use THIS path — storage_query"
                    + " EQUALS over a list-typed index compares the WHOLE list and misses. "
                    + "Example: memory_search {\"labels\":\"полка-1,kleppmann\"}. "
                    + "3. THE BODY/KEYWORD PATH — the words inside the texts: "
                    + "storage_fulltext_search {\"query\":\"...\"} — the RU/EN stemming, the"
                    + " ranked cards, the cross-class union by default. The full parameter"
                    + " spec, the answer anatomy and the worked examples = the \"fts\" section"
                    + " below. "
                    + "Example: storage_fulltext_search {\"query\":\"неясность\",\"limit\":5}. "
                    + "4. THE EXACT-FIELD PATH — the indexed equality: storage_query"
                    + " {\"class\":..., \"index\":..., \"op\":\"EQUALS\"|\"IN\", \"value\":...}"
                    + " — the index names from api.classes[].indexes above. "
                    + "Example: storage_query {\"class\":\"...DocumentEntry\",\"index\":"
                    + "\"by_slug\",\"op\":\"EQUALS\",\"value\":\"kleppmann-ddia\"}. "
                    + "5. THE DEEP READ — the whole document: memory_read {\"slug\"|\"id\"} —"
                    + " the paragraphs hydrated, bodyChars = the size budget;"
                    + " paragraph_from/paragraph_limit and char_offset/char_limit = the"
                    + " windows for the long notes. "
                    + "6. THE TASKS AND THE EDGES: memory_tasks (no arguments = the OPEN"
                    + " working set); memory_links {\"slug\":..., \"dir\":\"to\"} = the"
                    + " backlinks (who references this slug). "
                    + "7. THE SHARED-STATE PATH between the agents: the interop records ="
                    + " body-searchable via storage_fulltext_search (the index"
                    + " agent_work_memory when the base seeds those classes). "
                    + "A zero answer is honest and carries a hint — follow the hint.");
            answer.put("how_to_write",
                    "The write tools exist only on a --write server (here: " + (writeUnlocked
                            ? "UNLOCKED" : "LOCKED — the writes refuse honestly") + "). "
                    + "memory_write {slug (the unique identity), description?, body?,"
                    + " labels?(csv), author?} — one document; the searchText mirror embeds"
                    + " AUTOMATICALLY (the body stays fulltext-searchable — never compose the"
                    + " mirror by hand). "
                    + "memory_write_batch {records:[...]} — N documents in ONE transaction,"
                    + " all-or-nothing. "
                    + "memory_update {slug, append_body?|add_labels?} — the field-level"
                    + " update (the mirror re-syncs). "
                    + "memory_task_add / memory_task_update / memory_acceptance — the task"
                    + " graph with the checklists. "
                    + "memory_link_add {from, to, kind?(RELATES_TO|BLOCKS|SUPERSEDES|IMPLEMENTS),"
                    + " to_kind?(DOC|TASK|TEST|COMMIT)} — the edges, the backlinks come free. "
                    + "storage_write {op:save|update|delete, class, fields} — the generic"
                    + " escape hatch: the scalars only, the DECLARED classes only (the trust"
                    + " gate refuses the rest honestly). The engine owns the ids — never set"
                    + " an id by hand.");
            answer.put("traps",
                    "- memory_search text = the WORD-LEVEL AND over slug/description/labels"
                    + " ONLY — the BODIES live in storage_fulltext_search. "
                    + "- The overview surfaces (memory_labels, memory_recent, the label path)"
                    + " answer the FOLDED view; a fresh write may be invisible there until the"
                    + " next fold — the deep reads (memory_read, storage_fulltext_search) see"
                    + " everything immediately. "
                    + "- The FTS stems are inflection-aware, NOT typo-tolerant (a typo matches"
                    + " only within its Damerau tier). "
                    + "- indexedPartial=true on a hit = that field indexed only to its maxChars"
                    + " prefix — the mid-body words may miss; memory_read delivers the full"
                    + " text. "
                    + "- An unknown index= name refuses loudly naming the valid ones — never a"
                    + " silent zero. "
                    + "- Ask small: one memory_read per question; the full-class dumps flood"
                    + " the context.");
            // THE PLAYBOOK POINTER — honest: the instructions used to promise the
            // playbook unconditionally; the bases without the record wasted the turn
            final boolean playbook = playbookPresent();
            // THE BASE DECLARATIVE CONTRACT (the owner's order 2026-12-30): the
            // purpose rides the map — the declared purpose answers WHAT this base
            // exists for, the absence warns loudly; the collab pointers name the
            // standard guides when the base carries them. THE FRESHNESS (the
            // MEMORY-MCP doctrine, live-learned 2026-12-30): in the bridge mode
            // the purpose reads THROUGH THE SEAT — the local MULTIREAD mount
            // serves the snapshot as of its open and warned «not declared» for
            // hours after the seat-side declaration.
            final String purpose;
            if (writeProxyUrl != null && !writeProxyUrl.isEmpty()) {
                purpose = seatPurpose(writeProxyUrl);
            } else {
                purpose = XdBaseContract.purposeOf(storage, folder);
            }
            answer.put("base_purpose", purpose != null ? purpose
                    : XdBaseContract.purposeWarning());
            final Map<String, Object> collab = new LinkedHashMap<>();
            collab.put("api_guide", guidePresent(XdBaseContract.API_GUIDE_SLUG));
            collab.put("collab_protocol", guidePresent(XdBaseContract.COLLAB_SLUG));
            // THE FTS SWITCH (the collab fts-disable-switch): the map states the
            // disable — the full-text queries refuse honestly on this open
            collab.put("fts", storage.isFtsEnabled() ? "enabled"
                    : "DISABLED (ftsEnabled=false) — the full-text queries refuse;"
                            + " the writes skip the embeds");
            collab.put("state_model", "the task statuses ARE the state: OPEN = queued,"
                    + " WIP = in progress (the owner named in the status_note), DONE ="
                    + " closed with the verification (the commit + the command + the"
                    + " result), ARCHIVED = frozen; the parallel work = the role labels"
                    + " + the plan documents; the announcements = interop_log_write");
            answer.put("collab", collab);
            // THE CAPABILITY VISIBILITY (the owner's order 2026-12-31: «чтобы было
            // понятно сразу — что есть такие классы и возможности», не бутстрапом):
            // the map names the jar's model classes with the in-base state — the
            // agent sees the full capability set at the first contact, and the
            // first save (any surface) declares the class.
            final Map<String, String> modelCaps = modelCapabilityLines();
            final List<Map<String, Object>> modelRows = new ArrayList<>();
            for (final Map.Entry<String, String> cap : modelCaps.entrySet()) {
                final Map<String, Object> m = new LinkedHashMap<>();
                m.put("class", cap.getKey());
                final Long cnt = counts.get(cap.getKey());
                final boolean inBase = cnt != null && cnt > 0;
                m.put("in_base", inBase);
                m.put("records", cnt == null ? Long.valueOf(0) : cnt);
                m.put("capability", cap.getValue());
                modelRows.add(m);
            }
            answer.put("models", modelRows);
            // THE FTS SECTION (the owner's ask 2026-12-28: the full-text surface
            // documented in the map — the tool's parameters, the answer anatomy,
            // the ranking, the honesty rules, the worked examples). The per-class
            // documents count rides the same status probe the
            // storage_fts_status tool serves.
            final List<Object> ftsIndexes = new ArrayList<>();
            for (final Object row : classMaps) {
                final Map<?, ?> cm = (Map<?, ?>) row;
                final Map<?, ?> ft = (Map<?, ?>) cm.get("fulltext");
                if (ft == null || ft.get("index_name") == null) {
                    continue;
                }
                final Map<String, Object> fi = new LinkedHashMap<>();
                fi.put("class", cm.get("class"));
                fi.put("index_name", ft.get("index_name"));
                fi.put("fields", ft.get("fields"));
                fi.put("truncated_fields", ft.get("truncated_fields"));
                try {
                    final Map<String, Object> status = XdAgentAccess.fullTextStatus(storage,
                            folder, String.valueOf(cm.get("fqcn")));
                    fi.put("documents", status.get("documentCount"));
                    fi.put("state", status.get("state"));
                } catch (final Exception statusFailure) {
                    fi.put("documents", null);
                    fi.put("state", "UNKNOWN — storage_fts_status answers honestly");
                }
                ftsIndexes.add(fi);
            }
            final Map<String, Object> fts = new LinkedHashMap<>();
            fts.put("what_it_is", "THE INCREMENTAL INVERTED INDEX over the"
                    + " @XdStorageFullTextSearchField fields — every write embeds, no rebuild"
                    + " needed. The words index as STEMS: the RU/EN Snowball stemmers fold the"
                    + " inflections (логирование ≈ логирования ≈ логирующий = one stem), so the"
                    + " query words find all their forms.");
            fts.put("tool", "storage_fulltext_search");
            fts.put("parameters", List.of(
                    "query — REQUIRED: the natural-language words; the order free",
                    "class? — omitted or \"all\" = the CROSS-CLASS UNION over every"
                            + " FTS-declared class (each card names its class — narrow from there);"
                            + " a name = the single-class scope",
                    "limit? — the default 30",
                    "mode? — \"or\" (the default) = the ranked OR (the more distinct query"
                            + " stems matched = the higher); \"and\" = every word must match",
                    "index? — THE INDEX NAME from fulltext_indexes below; an unknown name"
                            + " refuses loudly naming the valid ones"));
            fts.put("answer_anatomy", "searched:[the classes], mode, total, hits:[{class, id,"
                    + " title, labels, words:{stem:count in that doc}, sentences:[the MATCHING"
                    + " fragments — the preview, never the body], score (the BM25),"
                    + " matchedStems, field (the best-matching field), fuzzy (the typo tier"
                    + " matched), indexedPartial (the field indexed only to its maxChars"
                    + " prefix), bodyChars (the size signal — budget the context before the"
                    + " read)}], hint? (the honest guidance on a zero)");
            fts.put("fulltext_indexes", ftsIndexes);
            fts.put("ranking", "1) the more distinct query stems the doc matches = the higher;"
                    + " 2) the exact matches outrank the fuzzy; 3) the BM25 score decides the"
                    + " rest. The OR weakness is SIGNALLED: a multi-word query answered"
                    + " entirely by the single-word matches = the honest weakness marker.");
            fts.put("honesty_rules", List.of(
                    "the stems are inflection-aware, NOT typo-tolerant — a typo matches only"
                            + " within its Damerau tier of length",
                    "the cards NEVER carry the body — memory_read {id|slug} = the deep read;"
                            + " bodyChars = the size budget",
                    "indexedPartial=true = that field indexed only to its maxChars prefix —"
                            + " the mid-body words may miss; the deep read delivers the full text",
                    "the KB mirror convention: DocumentEntry.searchText = the paragraph BODIES"
                            + " aggregated into the doc record — the body words answer there, the"
                            + " paragraphs themselves are not indexed separately",
                    "the state probe: storage_fts_status {class} = BUILT/MISSING + the fields"
                            + " + the document count",
                    "a zero answer = honest, with a hint — follow the hint (often = the wrong"
                            + " class: the searchable text may live on the mirror field of"
                            + " another class)"));
            fts.put("examples", List.of(
                    "storage_fulltext_search {\"query\":\"неясность obscurity\"} — the"
                            + " cross-class OR search",
                    "storage_fulltext_search {\"query\":\"journal fsync\",\"mode\":\"and\"}"
                            + " — every word required",
                    "storage_fulltext_search {\"query\":\"транзакции\",\"class\":"
                            + "\"DocumentEntry\",\"index\":\"document-index\",\"limit\":5} —"
                            + " the scoped + limited",
                    "storage_fts_status {\"class\":\"io.github.xdstorage.model.DocumentEntry\"}"
                            + " — the index state before the search"));
            answer.put("fts", fts);
            // THE FULL TOOL CATALOG (the owner's ask: the map = the COMPLETE API
            // description) — auto-generated from THE SAME registration the
            // tools/list serves (no drift possible), grouped by the purpose.
            // Each entry: the name, the required/optional args, the one-line
            // summary. The families carry the when-lines — the agent routes by
            // intent, not by the alphabet.
            final Map<String, String> familyOf = new LinkedHashMap<>();
            for (final String n : new String[] {"storage_api_map", "storage_describe",
                    "storage_inspect", "storage_health"}) {
                familyOf.put(n, "DISCOVERY & STATE");
            }
            for (final String n : new String[] {"memory_labels", "memory_search",
                    "storage_fulltext_search", "storage_fts_status", "storage_query",
                    "memory_search_semantic"}) {
                familyOf.put(n, "SEARCH");
            }
            for (final String n : new String[] {"memory_read", "memory_read_image",
                    "memory_recent", "memory_by_id_range", "storage_list"}) {
                familyOf.put(n, "READ");
            }
            for (final String n : new String[] {"memory_tasks", "memory_links",
                    "memory_task_add", "memory_task_update", "memory_acceptance",
                    "memory_link_add"}) {
                familyOf.put(n, "TASKS & GRAPH");
            }
            for (final String n : new String[] {"memory_write", "memory_write_batch",
                    "memory_update", "storage_write", "interop_log_write",
                    "interop_memory_write"}) {
                familyOf.put(n, "WRITE (gated)");
            }
            final Map<String, List<Object>> familyTools = new LinkedHashMap<>();
            @SuppressWarnings("unchecked")
            final List<Object> registered = (List<Object>) toolsList().get("tools");
            for (final Object t : registered) {
                final Map<?, ?> tm = (Map<?, ?>) t;
                final String toolName = String.valueOf(tm.get("name"));
                final Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", toolName);
                final Map<?, ?> schema = (Map<?, ?>) tm.get("inputSchema");
                final Map<?, ?> props = (Map<?, ?>) schema.get("properties");
                final List<String> required = new ArrayList<>();
                final List<String> optional = new ArrayList<>();
                if (props != null) {
                    for (final Object key : props.keySet()) {
                        final String arg = String.valueOf(key);
                        if (schema.get("required") != null
                                && ((List<?>) schema.get("required")).contains(arg)) {
                            required.add(arg);
                        } else {
                            optional.add(arg.endsWith("?")
                                    ? arg.substring(0, arg.length() - 1) : arg);
                        }
                    }
                }
                entry.put("required", required);
                entry.put("optional", optional);
                final String description = String.valueOf(tm.get("description"));
                entry.put("summary", description.contains(". ")
                        ? description.substring(0, description.indexOf(". ") + 1)
                        : description);
                familyTools.computeIfAbsent(familyOf.getOrDefault(toolName, "OTHER"),
                        k -> new ArrayList<>()).add(entry);
            }
            final Map<String, String> familyWhen = new LinkedHashMap<>();
            familyWhen.put("DISCOVERY & STATE", "the connect-time: this map = storage_api_map;"
                    + " the raw model = storage_describe; the per-class counts ="
                    + " storage_inspect; the server state = storage_health. Call the map ONCE,"
                    + " then forget the discovery.");
            familyWhen.put("SEARCH", "find the records: memory_labels = the orientation map;"
                    + " memory_search = the labels + the text over the scalar fields;"
                    + " storage_fulltext_search = the words in the texts (the fts section"
                    + " below); storage_fts_status = the index state;"
                    + " storage_query = the indexed equality; memory_search_semantic = the"
                    + " meaning (THE VECTOR COMPUTES ON YOUR SIDE — your model embeds the"
                    + " query, the dimension must match the class's declared dimensions).");
            familyWhen.put("READ", "load the content: memory_read = the deep read (the"
                    + " windows for the long notes); memory_read_image = one paragraph's"
                    + " illustration; memory_recent = the newest; memory_by_id_range = the id"
                    + " window; storage_list = ALL the records of a SMALL reference class"
                    + " (the cap 500 — the big classes go through the search).");
            // THE HONEST AVAILABILITY (the Qwen feedback 2026-12-28): the KB verbs
            // serve the KB model classes — a base where the class is NOT declared
            // (the first record never saved) answers the honest refusals, and the
            // map must say so instead of drawing a dead family as if it were alive
            final java.util.Set<String> declared = new java.util.HashSet<>();
            for (final Object row : classMaps) {
                declared.add(String.valueOf(((Map<?, ?>) row).get("class")));
            }
            familyWhen.put("TASKS & GRAPH", "the working set and the edges: memory_tasks (no"
                    + " arguments = the OPEN set) + memory_links {dir:\"to\"} = the reads;"
                    + " memory_task_add / memory_task_update / memory_acceptance {op:add|toggle}"
                    + " / memory_link_add = the gated writes. The statuses = OPEN|WIP|DONE|ARCHIVED."
                    + " AVAILABILITY IN THIS BASE: TaskEntry = "
                    + (declared.contains("TaskEntry")
                        ? "declared — the task layer is live."
                        : "NOT declared (no task saved yet) — the task verbs REFUSE honestly"
                            + " until the first memory_task_add; the task content may live in"
                            + " the documents meanwhile.")
                    + " TaskLinkEntry = "
                    + (declared.contains("TaskLinkEntry")
                        ? "declared — the links/backlinks are live."
                        : "NOT declared — no edges yet."));
            familyWhen.put("WRITE (gated)", "only on a --write server (here: " + (writeUnlocked
                    ? "UNLOCKED" : "LOCKED — the tools refuse honestly") + "). The identities ="
                    + " the slugs; the ids = the engine's. storage_write {op:save|update|delete,"
                    + " class, id?, fields} = the generic escape hatch: the scalars only, the"
                    + " DECLARED classes only; interop_log_write {author, slug, message} = the"
                    + " append-only coordination log; interop_memory_write {author, slug,"
                    + " nodes} = the shared working memory — both body-searchable via"
                    + " storage_fulltext_search.");
            final List<Object> families = new ArrayList<>();
            for (final Map.Entry<String, List<Object>> fam : familyTools.entrySet()) {
                final Map<String, Object> fm = new LinkedHashMap<>();
                fm.put("family", fam.getKey());
                fm.put("when", familyWhen.getOrDefault(fam.getKey(), ""));
                fm.put("tools", fam.getValue());
                families.add(fm);
            }
            answer.put("tool_families", families);
            answer.put("how_to_read",
                    "THE DEEP READ: memory_read {\"slug\"|\"id\"} — the record + the paragraphs"
                    + " hydrated; bodyChars = the whole-document size (budget the context"
                    + " before the read). The WINDOWS for the long notes: paragraph_from/"
                    + " paragraph_limit = the paragraph slice; char_offset/char_limit = the"
                    + " flat-text slice over the concatenated bodies; both answer the honest"
                    + " truncated marker naming the next offset; ONE window at a time. The"
                    + " IMAGES: the paragraphs answer hasImage/imageMime/imageHash by default"
                    + " (the bytes NEVER load uninvited); include_images:\"data\" inlines the"
                    + " data-URLs; the single fetch = memory_read_image {\"paragraph_id\"}. "
                    + "The SURFACES: memory_recent {\"n\"} = the newest (1..50);"
                    + " memory_by_id_range {class, from_id, to_id, limit} = the id window"
                    + " (the cap 200); storage_list {class} = the small reference class"
                    + " whole; storage_inspect = the per-class counts; storage_health = the"
                    + " server state. Ask small: one memory_read per question — the full-class"
                    + " dumps flood the context.");
            answer.put("playbook", playbook
                    ? "this base carries its own playbook — memory_read {slug:\"kb-playbook\"}"
                            + " for the base-specific discipline"
                    : "no playbook record in this base — this map = the whole orientation");
            return answer;
        }

        /** The FTS index name (the annotation's index attribute) + the per-field
         *  maxChars limits — from the class info, the tools' classpath classes
         *  only. The unknown-classpath row = the honest unavailable markers. */
        private static Map<String, Object> ftsIndexInfo(final String fqcn) {
            final Map<String, Object> info = new LinkedHashMap<>();
            info.put("index_name", null);
            info.put("truncated_fields", java.util.Collections.emptyMap());
            try {
                final Class<?> cl = Class.forName(fqcn);
                String name = null;
                final Map<String, Object> truncated = new LinkedHashMap<>();
                for (final io.github.xdstorage.utils.XdStorageObjectField field
                        : io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(cl)
                        .getFtsFields().values()) {
                    final io.github.xdstorage.utils.XdStorageObjectFieldInfo fi =
                            field.getFieldInfo();
                    if (name == null && fi.getFtsIndexName() != null
                            && !fi.getFtsIndexName().isBlank()) {
                        name = fi.getFtsIndexName();
                    }
                    if (fi.getFtsMaxChars() > 0) {
                        truncated.put(field.getName(), Integer.valueOf(fi.getFtsMaxChars()));
                    }
                }
                info.put("index_name", name);
                info.put("truncated_fields", truncated);
            } catch (final Throwable unknownClasspath) {
                // the class not on the tools' classpath — the honest null stays
            }
            return info;
        }

        /** The quiet playbook probe — the initialize instructions and the api map
         *  both promise the base playbook ONLY when the record exists. */
        private boolean playbookPresent() {
            return guidePresent("kb-playbook");
        }

        /** The by-slug presence probe (the playbook + the declarative-contract
         *  guides); the fresh/undeclared base = honestly absent. THE BRIDGE MODE:
         *  the probe relays to the seat (the local mount = the snapshot as of
         *  its open — the guides declared after the mount's open would stay
         *  invisible here). */
        private boolean guidePresent(final String slug) {
            if (writeProxyUrl != null && !writeProxyUrl.isEmpty()) {
                return relayedSlugPresent(slug);
            }
            try {
                final io.github.xdstorage.transaction.IXdStorageTransaction tx =
                        storage.beginTransaction(30_000L);
                try {
                    return !storage.load(io.github.xdstorage.model.DocumentEntry.class, "by_slug",
                            new io.github.xdstorage.search.query.XdStorageSearchQuery(
                                    new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                            io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                            slug), null), tx).isEmpty();
                } finally {
                    tx.rollback();
                }
            } catch (final Exception probeFailure) {
                return false;
            }
        }

        /** THE SEAT-SIDE PURPOSE READ (the bridge-mode freshness): GET
         *  /read?class=ProjectEntry&id=common through the seat — the description
         *  = the declared purpose; any failure = null (the caller warns). */
        private String seatPurpose(final String proxyUrl) {
            try {
                final String base = proxyUrl.endsWith("/write")
                        ? proxyUrl.substring(0, proxyUrl.length() - "/write".length())
                        : proxyUrl;
                final String body = httpGet(base + "/read?class=ProjectEntry&id=common");
                final Map<String, Object> parsed =
                        (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(body);
                if (!Boolean.TRUE.equals(parsed.get("found"))) {
                    return null;
                }
                final Map<String, Object> record =
                        (Map<String, Object>) parsed.get("record");
                final String description = record == null ? null
                        : (String) record.get("description");
                return description == null || description.isBlank() ? null : description;
            } catch (final Exception relayFailure) {
                return null;
            }
        }

        /** The relayed by-slug presence: GET /query through the seat; any
         *  failure = honestly absent. */
        private boolean relayedSlugPresent(final String slug) {
            try {
                final String base = writeProxyUrl.endsWith("/write")
                        ? writeProxyUrl.substring(0, writeProxyUrl.length() - "/write".length())
                        : writeProxyUrl;
                final String body = httpGet(base + "/query?class=DocumentEntry&index=by_slug"
                        + "&op=EQUALS&value=" + java.net.URLEncoder.encode(slug,
                        java.nio.charset.StandardCharsets.UTF_8));
                final Map<String, Object> parsed =
                        (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(body);
                final Object count = parsed.get("count");
                return count instanceof Number && ((Number) count).longValue() > 0L;
            } catch (final Exception relayFailure) {
                return false;
            }
        }


        /** THE MODEL CAPABILITY LINES (the collab «чтобы было понятно сразу»): the
         *  jar's KB entity classes with the one-line agent-facing capability — the
         *  section the api map serves regardless of the in-base usage, so the
         *  undeclared-but-available classes are SEEN at the first contact. */
        private static final java.util.LinkedHashMap<String, String> modelCapabilityLines() {
            final java.util.LinkedHashMap<String, String> caps = new java.util.LinkedHashMap<>();
            caps.put("DocumentEntry", "the documents: slug unique, type enum, labels, the paragraphs carry"
                    + " the body (the auto-split ~3000), the FTS document-index, the contentHash");
            caps.put("DocumentParagraphEntry", "the document paragraphs: the own ids (the image"
                    + " attach), the body, the contentHash");
            caps.put("ProjectEntry", "the projects: the id 'common' carries the base purpose"
                    + " + the directives");
            caps.put("SkillEntry", "the skill records: slug unique, role (the by_role seek answers"
                    + " «skills for role X»), the FTS description — the units-of-records");
            caps.put("TaskEntry", "the tasks: slug unique, the status enum (the state model), the"
                    + " train, the labels, the FTS task-index");
            caps.put("TaskParagraphEntry", "the task paragraphs: the body (the parent link lazy-loads)");
            caps.put("TaskAcceptanceEntry", "the acceptance checklist: criteria + done");
            caps.put("TaskLinkEntry", "the graph edges: fromSlug→toSlug, toKind"
                    + " (TASK/DOC/TEST/COMMIT/SKILL), kind (RELATES_TO/BLOCKS/SUPERSEDES/IMPLEMENTS)");
            caps.put("AgentInterOpLogEntry", "the coordination log: slug, author, message"
                    + " (the FTS agent_work_memory) — collab-<task>-start/done");
            caps.put("AgentInterOpMemoryEntry", "the shared working memory: slug, nodes"
                    + " (the FTS agent_work_memory)");
            return caps;
        }

        private Map<String, Object> tool(final String name, final String description,
                                         final String[] argumentNames) {
            return tool(name, description, argumentNames, null);
        }

        /** The schema carries `required` — the agent knows which arguments are
         * mandatory at the SCHEMA time, not from the runtime veto (the MCP clients
         * surface required to the model). */
        private Map<String, Object> tool(final String name, final String description,
                                         final String[] argumentNames, final String[] required) {
            final Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", name);
            tool.put("description", description);
            // THE NEW PROTOCOL: inputSchema is REQUIRED on every tool — the strict
            // relays (the pydantic MCP validation) reject the schema-less tools
            // with the validation error and the clients inject NOTHING. The
            // parameter-less tools carry the empty object schema.
            final Map<String, Object> properties = new LinkedHashMap<>();
            if (argumentNames != null) {
                for (final String argument : argumentNames) {
                    final Map<String, Object> schema = new HashMap<>();
                    schema.put("type", "string");
                    // THE '?' DECORATION IS DISPLAY-ONLY (live-caught 2026-12-30 from
                    // the fresh-agent seat): the strict MCP clients echo the property
                    // name VERBATIM — a "hydrate?" property reached the handler as
                    // "hydrate?" while the handler reads "hydrate" → the silent
                    // param drop. The schema property = the PLAIN name; the
                    // optionality already lives in the required array's absence.
                    final String plain = argument.endsWith("?")
                            ? argument.substring(0, argument.length() - 1) : argument;
                    properties.put(plain, schema);
                }
            }
            final Map<String, Object> inputSchema = new HashMap<>();
            inputSchema.put("type", "object");
            inputSchema.put("properties", properties);
            if (required != null && required.length > 0) {
                inputSchema.put("required", Arrays.asList(required));
            }
            tool.put("inputSchema", inputSchema);
            return tool;
        }

        /** The seat-friendly write relay: POST the payload to the seat-holder's /write. */
        private static String proxyWrite(final String target, final String jsonPayload)
                throws Exception {
            final java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(target).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(120_000);
            try (final java.io.OutputStream out = conn.getOutputStream()) {
                out.write(jsonPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            final int code = conn.getResponseCode();
            final java.io.InputStream stream = code >= 400
                    ? conn.getErrorStream() : conn.getInputStream();
            final java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            final byte[] buf = new byte[4096];
            int read;
            while ((read = stream.read(buf)) > 0) {
                buffer.write(buf, 0, read);
            }
            stream.close();
            return "HTTP " + code + ": " + buffer.toString("UTF-8");
        }

        /** THE SEMANTIC UPDATE (QWEN's proposal): find the note by the slug, append to the
         *  body (the review-report style), optionally set the status — the field-level
         *  gated write, no whole-body rewrite by the caller. The miss = the honest error. */
        private Map<String, Object> toolsCall(final Object rawParams) throws Exception {
            if (!(rawParams instanceof Map)) {
                throw new IllegalArgumentException("tools/call needs params {name, arguments}");
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> params = (Map<String, Object>) rawParams;
            final String name = String.valueOf(params.get("name"));
            @SuppressWarnings("unchecked")
            final Map<String, Object> arguments = params.get("arguments") instanceof Map
                    ? (Map<String, Object>) params.get("arguments") : new HashMap<String, Object>();
            Map<String, Object> answer;
            // THE RELAY FALLBACK NOTICE (the Qwen feedback): set when the fresh-read
            // relay failed — the local dispatch answers below and the notice rides
            // ahead of it in the content
            String relayFallbackNote = null;
            // MEMORY-MCP FRESHNESS: in the proxy mode the memory_* READ family relays
            // to the seat-holder's HTTP endpoints — the local mount serves the snapshot
            // AS OF ITS OPEN (the stale reads made the agents conclude «the memory is
            // broken» while their writes landed safely behind the relay). The
            // seat-holder = always fresh.
            // THE KB WRITE-VERB RELAY (2026-12-20, the UX-probe finding): the four gated
            // KB verbs in the bridge mode relay to the seat's KB routes — the same
            // freshness contract as the reads (the agent's mount is read-only; the
            // writes belong to the seat). Without this the new verbs hit the local
            // MULTIREAD mount and refuse («the writes belong to the writer process»).
            if (writeProxyUrl != null && !writeProxyUrl.isEmpty()
                    && ("memory_write".equals(name) || "memory_link_add".equals(name)
                    || "memory_acceptance".equals(name) || "memory_update".equals(name)
                    || "memory_task_update".equals(name) || "memory_task_add".equals(name))) {
                final String base = writeProxyUrl.endsWith("/write")
                        ? writeProxyUrl.substring(0, writeProxyUrl.length() - "/write".length())
                        : writeProxyUrl;
                final String route = "memory_write".equals(name) ? "/document"
                        : "memory_link_add".equals(name) ? "/link"
                        : "memory_update".equals(name) ? "/doc-update"
                        : "memory_task_update".equals(name) ? "/task-update"
                        : "memory_task_add".equals(name) ? "/task-add" : "/acceptance";
                try {
                    final String seatAnswer = seatPost(base + route, arguments);
                    final Map<String, Object> contentItem = new HashMap<>();
                    contentItem.put("type", "text");
                    contentItem.put("text", seatAnswer);
                    final Map<String, Object> result = new HashMap<>();
                    result.put("content", java.util.Collections.singletonList(contentItem));
                    return result;
                } catch (final Exception relayFailure) {
                    relayFailureLog("write", relayFailure);
                    // THE WRITE SEAT: the local fallback MUST NOT execute the write
                    // (the single-writer discipline — the local engine on a relayed
                    // base = the second writer). The honest refusal, no false promise.
                    final Map<String, Object> errItem = new HashMap<>();
                    errItem.put("type", "text");
                    errItem.put("text", "the KB write relay failed (" + relayFailure.getMessage()
                            + ") — the write NOT executed (the single-writer seat holds the"
                            + " base); retry when the seat holder is free");
                    final Map<String, Object> result = new HashMap<>();
                    result.put("content", java.util.Collections.singletonList(errItem));
                    result.put("isError", Boolean.TRUE);
                    return result;
                }
            }

            // THE INTEROP WRITE RELAY (the collab task api-interop-write-relay,
            // layer 1): the coordination verbs ride the same seat discipline — the
            // non-seat session relays through the seat's generic gated write (the
            // save envelope; the classes stay writable because the seat sidecar
            // bootstraps them into the model). Without this the interop verbs hit
            // the local MULTIREAD mount and refuse — the coordination between the
            // agents was impossible from every non-seat session. THE CONVENTION
            // 71a8011c KEPT: the write is NEVER executed locally; the relay
            // failure = the honest refusal, no false promise.
            if (writeProxyUrl != null && !writeProxyUrl.isEmpty()
                    && ("interop_log_write".equals(name) || "interop_memory_write".equals(name))) {
                final String base = writeProxyUrl.endsWith("/write")
                        ? writeProxyUrl.substring(0, writeProxyUrl.length() - "/write".length())
                        : writeProxyUrl;
                final boolean logVerb = "interop_log_write".equals(name);
                final Map<String, Object> fields = new LinkedHashMap<>();
                fields.put("slug", arguments.get("slug"));
                fields.put("author", arguments.get("author"));
                fields.put(logVerb ? "message" : "nodes",
                        arguments.get(logVerb ? "message" : "nodes"));
                fields.put("created", java.time.LocalDateTime.now().toString());
                final Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("op", "save");
                payload.put("class", logVerb
                        ? "io.github.xdstorage.model.AgentInterOpLogEntry"
                        : "io.github.xdstorage.model.AgentInterOpMemoryEntry");
                payload.put("fields", fields);
                try {
                    final String seatAnswer = seatPost(base + "/write", payload);
                    final Map<String, Object> contentItem = new HashMap<>();
                    contentItem.put("type", "text");
                    contentItem.put("text", seatAnswer);
                    final Map<String, Object> result = new HashMap<>();
                    result.put("content", java.util.Collections.singletonList(contentItem));
                    return result;
                } catch (final Exception relayFailure) {
                    relayFailureLog("interop-write", relayFailure);
                    final Map<String, Object> errItem = new HashMap<>();
                    errItem.put("type", "text");
                    errItem.put("text", "the interop write relay failed ("
                            + relayFailure.getMessage() + ") — the write NOT executed (the"
                            + " single-writer seat holds the base); retry when the seat"
                            + " holder is free");
                    final Map<String, Object> result = new HashMap<>();
                    result.put("content", java.util.Collections.singletonList(errItem));
                    result.put("isError", Boolean.TRUE);
                    return result;
                }
            }

            if (writeProxyUrl != null && !writeProxyUrl.isEmpty() && name.startsWith("memory_")
                    && !"memory_update".equals(name) && !"memory_write".equals(name)
                    && !"memory_link_add".equals(name) && !"memory_acceptance".equals(name)
                    && !"memory_task_add".equals(name)) {
                final String base = writeProxyUrl.endsWith("/write")
                        ? writeProxyUrl.substring(0, writeProxyUrl.length() - "/write".length())
                        : writeProxyUrl;
                final String query = memoryRelayQuery(name, arguments);
                if (query != null) {
                    try {
                        final String body = httpGet(base + query);
                        final Map<String, Object> contentItem = new HashMap<>();
                        contentItem.put("type", "text");
                        contentItem.put("text", body);
                        final Map<String, Object> result = new HashMap<>();
                        result.put("content", java.util.Collections.singletonList(contentItem));
                        return result;
                    } catch (final Exception relayFailure) {
                        // THE HONEST FALLBACK (the Qwen feedback 2026-12-28): the old
                        // early-return delivered the NOTICE ONLY — «the local mount
                        // answer follows» promised an answer that never came. Now:
                        // remember the failure and FALL THROUGH to the local dispatch;
                        // the notice rides ahead of the real answer.
                        relayFailureLog("fresh-read", relayFailure);
                        relayFallbackNote = "the fresh-read relay failed ("
                                + relayFailure.getMessage() + ") — answering from the LOCAL"
                                + " MOUNT (the snapshot as of the open; possibly stale while"
                                + " another process writes — retry for the freshest view):";
                    }
                }
            }
            switch (name) {
                case "storage_api_map":
                    answer = apiMap();
                    break;
                case "storage_describe":
                    answer = XdAgentStore.describe(java.nio.file.Paths.get(folder));
                    if (answer == null) {
                        throw new IllegalArgumentException("no MODEL.yaml in " + folder);
                    }
                    break;
                case "storage_inspect":
                    answer = XdAgentStore.inspect(java.nio.file.Paths.get(folder));
                    // THE PARAGRAPH INTEGRITY (the collab slice 2): the walk rides
                    // the explicit inspect call — the wounds name their documents
                    try {
                        answer.put("paragraphIntegrity",
                                XdParagraphIntegrity.walk(storage, folder));
                    } catch (final Exception integrityFailure) {
                        final Map<String, Object> skip = new LinkedHashMap<>();
                        skip.put("applicable", Boolean.FALSE);
                        skip.put("reason", "the walk failed: " + integrityFailure.getMessage());
                        answer.put("paragraphIntegrity", skip);
                    }
                    break;
                case "storage_list":
                    answer = XdAgentAccess.listClass(storage, folder, require(arguments, "class"), 500);
                    break;
                case "storage_health":
                    answer = new HashMap<>();
                    answer.put("ok", Boolean.TRUE);
                    answer.put("folder", folder);
                    answer.put("version", storage.getVersion());
                    answer.put("write", writeUnlocked ? "UNLOCKED (--write)" : "read-only");
                    break;
                case "storage_query":
                    answer = XdAgentAccess.query(storage, folder, require(arguments, "class"),
                            require(arguments, "index"), String.valueOf(arguments.getOrDefault("op", "EQUALS")),
                            require(arguments, "value"));
                    break;
                case "storage_fulltext_search": {
                    final Object idx = arguments.get("index");
                    // 80 KBFRICTION F2: the class OPTIONAL — the omitted/"all" = the
                    // cross-class union over the FTS-declared classes (the cards
                    // carry their class; narrow with class=<name> from there)
                    final Object cls = arguments.get("class");
                    answer = XdAgentAccess.fullTextSearch(storage, folder,
                            cls == null ? null : String.valueOf(cls),
                            idx == null ? null : String.valueOf(idx),
                            require(arguments, "query"),
                            intArgument(arguments, "limit", 30),
                            "and".equalsIgnoreCase(String.valueOf(arguments.getOrDefault("mode", "or"))));
                    break;
                }
                case "storage_fts_status":
                    answer = XdAgentAccess.fullTextStatus(storage, folder, require(arguments, "class"));
                    break;
                case "memory_update":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_update is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.docUpdate(storage, folder, require(arguments, "slug"),
                            arguments.get("append_body") == null ? null
                                    : String.valueOf(arguments.get("append_body")),
                            arguments.get("add_labels"));
                    break;
                case "memory_write_batch": {
                    // PERF (task 2.4.0/13): THE BATCH TOOL = the SIDEBATCH 45 form
                    // (one call = N records of one class = one engine tx,
                    // all-or-nothing). THE CLASS IS HONORED (the collab task
                    // api-batch-class-param): absent/blank = the KB documents, any
                    // declared class resolves through the trust gate inside
                    // writeBatch (an undeclared class = the loud refusal naming the
                    // declared set) — the schema and the dispatch agree.
                    if (!writeUnlocked) {
                        final Map<String, Object> batchLocked = new HashMap<>();
                        batchLocked.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_write_batch is locked — the server must"
                                        + " be spawned with --write")));
                        batchLocked.put("isError", Boolean.TRUE);
                        return batchLocked;
                    }
                    final Object recs = arguments.get("records");
                    if (!(recs instanceof java.util.List) || ((java.util.List<?>) recs).isEmpty()) {
                        final Map<String, Object> emptyRef = new java.util.LinkedHashMap<>();
                        emptyRef.put("ok", Boolean.FALSE);
                        emptyRef.put("error", "memory_write_batch needs the non-empty records array");
                        return emptyRef;
                    }
                    final Object classArg = arguments.get("class");
                    final String batchClass = classArg == null
                            || String.valueOf(classArg).isBlank()
                            || "null".equals(String.valueOf(classArg))
                            ? "io.github.xdstorage.model.DocumentEntry"
                            : String.valueOf(classArg).trim();
                    @SuppressWarnings("unchecked")
                    final java.util.List<Map<String, Object>> recList =
                            (java.util.List<Map<String, Object>>) recs;
                    answer = XdAgentAccess.writeBatch(storage, folder, batchClass, recList);
                    break;
                }
                case "interop_log_write": {
                    // AGENTS INTER OP: the append-only coordination log (the
                    // XdKbOps domain path, the own tx, the FTS agent_work_memory).
                    if (!writeUnlocked) {
                        final Map<String, Object> logLocked = new HashMap<>();
                        logLocked.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "interop_log_write is locked — the server must"
                                        + " be spawned with --write")));
                        logLocked.put("isError", Boolean.TRUE);
                        return logLocked;
                    }
                    answer = XdKbOps.interopLogWrite(storage, folder, arguments);
                    break;
                }
                case "interop_memory_write": {
                    // AGENTS INTER OP: the shared working memory (the graph nodes,
                    // the state, the claims — the FTS agent_work_memory).
                    if (!writeUnlocked) {
                        final Map<String, Object> memLocked = new HashMap<>();
                        memLocked.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "interop_memory_write is locked — the server must"
                                        + " be spawned with --write")));
                        memLocked.put("isError", Boolean.TRUE);
                        return memLocked;
                    }
                    answer = XdKbOps.interopMemoryWrite(storage, folder, arguments);
                    break;
                }
                case "memory_write":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_write is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.docWrite(storage, folder, arguments);
                    break;
                case "memory_link_add":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_link_add is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.linkAdd(storage, folder, arguments);
                    break;
                case "memory_task_add":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_task_add is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.taskAdd(storage, folder, arguments);
                    break;
                case "memory_task_update":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_task_update is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.taskUpdate(storage, folder, arguments);
                    break;
                case "memory_acceptance":
                    if (!writeUnlocked) {
                        final Map<String, Object> lockedRefusal = new HashMap<>();
                        lockedRefusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "memory_acceptance is locked — the server must be"
                                        + " spawned with --write")));
                        lockedRefusal.put("isError", Boolean.TRUE);
                        return lockedRefusal;
                    }
                    answer = XdKbOps.acceptance(storage, folder, arguments);
                    break;
                case "memory_labels":
                    answer = XdMemoryOps.tagCounts(storage, folder, XdKbOps.DOCS,
                            intArgument(arguments, "min_count", 1));
                    break;
                case "memory_search":
                    answer = XdMemoryOps.search(storage, folder, XdKbOps.DOCS,
                            arguments.get("labels") == null ? null : String.valueOf(arguments.get("labels")),
                            arguments.get("text") == null ? null : String.valueOf(arguments.get("text")),
                            arguments.get("fields") == null ? null : String.valueOf(arguments.get("fields")),
                            intArgument(arguments, "limit", 30));
                    break;
                case "memory_read":
                    answer = XdKbOps.readDocument(storage, folder,
                            arguments.get("slug") == null ? null : String.valueOf(arguments.get("slug")),
                            arguments.get("id") == null ? null : Long.valueOf(intArgument(arguments, "id", 0)),
                            arguments.get("paragraph_from") == null ? null
                                    : Integer.valueOf(intArgument(arguments, "paragraph_from", 0)),
                            arguments.get("paragraph_limit") == null ? null
                                    : Integer.valueOf(intArgument(arguments, "paragraph_limit", -1)),
                            arguments.get("char_offset") == null ? null
                                    : Integer.valueOf(intArgument(arguments, "char_offset", 0)),
                            arguments.get("char_limit") == null ? null
                                    : Integer.valueOf(intArgument(arguments, "char_limit", -1)),
                            arguments.get("include_images") == null ? "metadata"
                                    : String.valueOf(arguments.get("include_images")));
                    break;
                case "memory_recent":
                    answer = XdMemoryOps.recent(storage, folder, XdKbOps.DOCS,
                            Math.min(Math.max(intArgument(arguments, "n", 5), 1), 50));
                    break;
                case "memory_read_image":
                    answer = XdKbOps.readImage(storage, folder,
                            arguments.get("paragraph_id") == null ? null
                                    : Long.valueOf(intArgument(arguments, "paragraph_id", 0)));
                    break;
                case "memory_search_semantic":
                    answer = semanticSearch(storage, folder, arguments);
                    break;
                case "memory_tasks":
                    answer = XdMemoryOps.tasks(storage, folder,
                            arguments.get("status") == null ? null : String.valueOf(arguments.get("status")),
                            arguments.get("train") == null ? null : String.valueOf(arguments.get("train")),
                            arguments.get("hydrate") == null ? null : String.valueOf(arguments.get("hydrate")));
                    break;
                case "memory_links":
                    answer = XdMemoryOps.links(storage, folder, require(arguments, "slug"),
                            arguments.get("dir") == null ? "from" : String.valueOf(arguments.get("dir")));
                    break;
                case "memory_by_id_range":
                    answer = XdMemoryOps.readRange(storage, folder,
                            arguments.get("class") == null ? XdKbOps.DOCS : require(arguments, "class"),
                            intArgument(arguments, "from_id", 0),
                            intArgument(arguments, "to_id", Integer.MAX_VALUE),
                            Math.min(Math.max(intArgument(arguments, "limit", 50), 1), 200));
                    break;
                case "storage_write":
                    if (!writeUnlocked) {
                        final Map<String, Object> refusal = new HashMap<>();
                        refusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "storage_write is locked — the server must be"
                                        + " spawned with --write")));
                        refusal.put("isError", Boolean.TRUE);
                        return refusal;
                    }
                    if (writeProxyUrl != null && !writeProxyUrl.isEmpty()) {
                        // THE SEAT-FRIENDLY PROXY: the arguments = the gated /write
                        // payload verbatim (op/class/id/fields) — the seat-holder
                        // applies it with its own audit
                        try {
                            final String relayed = proxyWrite(writeProxyUrl,
                                    XdAgentStore.toJson(arguments));
                            final Map<String, Object> relayItem = new HashMap<>();
                            relayItem.put("type", "text");
                            relayItem.put("text", relayed);
                            final Map<String, Object> relayResult = new HashMap<>();
                            relayResult.put("content", java.util.Collections.singletonList(relayItem));
                            return relayResult;
                        } catch (final Exception proxyFailure) {
                            final Map<String, Object> errItem = new HashMap<>();
                            errItem.put("type", "text");
                            errItem.put("text", "the write relay failed: "
                                    + proxyFailure.getMessage());
                            final Map<String, Object> errResult = new HashMap<>();
                            errResult.put("content", java.util.Collections.singletonList(errItem));
                            errResult.put("isError", Boolean.TRUE);
                            return errResult;
                        }
                    }
                    answer = XdAgentAccess.write(storage, folder, require(arguments, "op"),
                            require(arguments, "class"), arguments.get("id"),
                            fieldsMap(arguments.get("fields")));
                    break;
                default:
                    throw new ToolNotFound(name);
            }
            final Map<String, Object> contentItem = new HashMap<>();
            contentItem.put("type", "text");
            contentItem.put("text", XdAgentStore.toJson(answer));
            final Map<String, Object> result = new HashMap<>();
            if (relayFallbackNote != null) {
                // THE REAL ANSWER FOLLOWS THE NOTICE (the Qwen feedback fix): the
                // local-mount answer = delivered, the freshness caveat = first in
                // the content; not an error — the answer is usable
                final Map<String, Object> noticeItem = new HashMap<>();
                noticeItem.put("type", "text");
                noticeItem.put("text", relayFallbackNote);
                result.put("content", java.util.Arrays.asList(noticeItem, contentItem));
            } else {
                result.put("content", java.util.Collections.singletonList(contentItem));
            }
            return result;
        }

        /** TASK 17 B3: the relay-failure counter — the one line per failure into
         *  $OPS_LOG_DIR/relay-failures.log (the epoch-ms first = the rate greppable
         *  by the watchdog). Best-effort: never breaks the answer. */
        private static void relayFailureLog(final String kind, final Exception failure) {
            try {
                final java.nio.file.Path dir = java.nio.file.Paths.get(
                        System.getProperty("OPS_LOG_DIR",
                                System.getProperty("user.home") + "/xdstorage-logs"));
                java.nio.file.Files.createDirectories(dir);
                final String line = System.currentTimeMillis() + " " + kind + " "
                        + String.valueOf(failure.getMessage()).replace('\n', ' ') + "\n";
                java.nio.file.Files.write(dir.resolve("relay-failures.log"),
                        line.getBytes(StandardCharsets.UTF_8),
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (final Exception counterFailure) {
                // the counter = best-effort
            }
        }

        private static String require(final Map<String, Object> arguments, final String name) {
            final Object value = arguments.get(name);
            if (value == null) {
                throw new IllegalArgumentException("the argument '" + name + "' is required");
            }
            return String.valueOf(value);
        }

        /** MEMORY-MCP: the FIELDS COERCION — some clients (llama-ui's model, observed
         *  100/100 times in the architect session 2026-12-15) send the fields as a
         *  STRING-encoded JSON object. Parse it instead of substituting the empty map
         *  (the empty-map substitution made the guard refuse «needs the fields wrapper»
         *  100 times and the agent concluded the tool was broken). A genuinely empty or
         *  unparseable fields = the honest error naming both shapes. */
        private static Map<String, Object> fieldsMap(final Object raw) {
            if (raw instanceof Map) {
                @SuppressWarnings("unchecked")
                final Map<String, Object> map = (Map<String, Object>) raw;
                return map;
            }
            if (raw instanceof String && !((String) raw).isBlank()) {
                try {
                    final Object parsed = io.github.xdstorage.agent.XdAgentJson.parse((String) raw);
                    if (parsed instanceof Map) {
                        @SuppressWarnings("unchecked")
                        final Map<String, Object> map = (Map<String, Object>) parsed;
                        return map;
                    }
                } catch (final Exception ignored) {
                    // fall through to the honest error below
                }
            }
            throw new IllegalArgumentException("the 'fields' must be an object (or a JSON string"
                    + " encoding the object) with at least the identity fields — got: "
                    + (raw == null ? "null" : "a blank/unparseable value"));
        }

        /** MEMORY-MCP FRESHNESS: the memory_* tool → the seat-holder's HTTP query.
         *  null = this tool has no direct endpoint (the caller falls back to the local
         *  ops). The class is pinned to the KB model = DocumentEntry/TaskEntry/
         *  TaskLinkEntry (60-KBMCP retarget). */
        private static String memoryRelayQuery(final String name, final Map<String, Object> a)
                throws Exception {
            switch (name) {
                case "memory_labels": {
                    final String min = a.get("min_count") == null ? "" :
                            "&min_count=" + java.net.URLEncoder.encode(String.valueOf(a.get("min_count")),
                                    java.nio.charset.StandardCharsets.UTF_8);
                    return "/labels?class=DocumentEntry" + min;
                }
                case "memory_search": {
                    final StringBuilder q = new StringBuilder("/search?class=DocumentEntry");
                    appendParam(q, "labels", a.get("labels"));
                    appendParam(q, "text", a.get("text"));
                    appendParam(q, "fields", a.get("fields"));
                    appendParam(q, "limit", a.get("limit"));
                    return q.toString();
                }
                case "memory_read": {
                    if (a.get("id") != null) {
                        return "/document?id=" + java.net.URLEncoder.encode(
                                String.valueOf(a.get("id")), java.nio.charset.StandardCharsets.UTF_8);
                    }
                    return "/document?slug=" + java.net.URLEncoder.encode(
                            String.valueOf(a.get("slug")), java.nio.charset.StandardCharsets.UTF_8);
                }
                case "memory_recent":
                    return "/recent?class=DocumentEntry&n="
                            + (a.get("n") == null ? "5" : java.net.URLEncoder.encode(
                                    String.valueOf(a.get("n")), java.nio.charset.StandardCharsets.UTF_8));
                case "memory_tasks": {
                    // THE PARITY ROUTE (the collab task-read-hydration): the seat's
                    // /tasks carries the SAME semantics as the local dispatch — the
                    // hydration + the board; the raw /query relay silently lost both
                    // (live-caught 2026-12-30 from the fresh-agent seat).
                    final StringBuilder q = new StringBuilder("/tasks?class=TaskEntry");
                    appendParam(q, "status", a.get("status"));
                    appendParam(q, "train", a.get("train"));
                    appendParam(q, "hydrate", a.get("hydrate"));
                    return q.toString();
                }
                case "memory_links": {
                    final String dir = String.valueOf(a.getOrDefault("dir", "from"));
                    return "/query?class=TaskLinkEntry&index=" + ("to".equals(dir) ? "by_to" : "by_from")
                            + "&op=EQUALS&value=" + java.net.URLEncoder.encode(
                                    String.valueOf(a.get("slug")), java.nio.charset.StandardCharsets.UTF_8);
                }
                case "memory_by_id_range": {
                    final StringBuilder q = new StringBuilder("/range?class="
                            + java.net.URLEncoder.encode(
                                    String.valueOf(a.getOrDefault("class", "DocumentEntry")),
                                    java.nio.charset.StandardCharsets.UTF_8));
                    appendParam(q, "from_id", a.get("from_id"));
                    appendParam(q, "to_id", a.get("to_id"));
                    appendParam(q, "limit", a.get("limit"));
                    return q.toString();
                }
                default:
                    return null;
            }
        }

        private static void appendParam(final StringBuilder q, final String name, final Object value) {
            if (value == null) {
                return;
            }
            q.append('&').append(name).append('=').append(java.net.URLEncoder.encode(
                    String.valueOf(value), java.nio.charset.StandardCharsets.UTF_8));
        }

        /** The JSON POST to the seat (the KB write verbs' relay carrier). */
        private String seatPost(final String url, final Map<String, Object> payload) throws Exception {
            final java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setConnectTimeout(5000);
            c.setReadTimeout(120_000);
            try (final java.io.OutputStream os = c.getOutputStream()) {
                os.write(io.github.xdstorage.agent.XdAgentStore.toJson(payload)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            final int code = c.getResponseCode();
            final java.io.InputStream stream = code >= 400 ? c.getErrorStream() : c.getInputStream();
            final java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            final byte[] bufBytes = new byte[8192];
            for (int read; (read = stream.read(bufBytes)) > 0; ) {
                buf.write(bufBytes, 0, read);
            }
            final String body = buf.toString("UTF-8");
            if (code >= 400) {
                throw new IllegalStateException("HTTP " + code + ": " + body);
            }
            return body;
        }

        /** The simple GET: the body text, any non-2xx = the exception with the body. */
        private static String httpGet(final String url) throws Exception {
            final java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(120_000);
            final int code = conn.getResponseCode();
            final java.io.InputStream stream = code >= 400
                    ? conn.getErrorStream() : conn.getInputStream();
            final java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            final byte[] buf = new byte[8192];
            int read;
            while ((read = stream.read(buf)) > 0) {
                buffer.write(buf, 0, read);
            }
            stream.close();
            final String body = buffer.toString("UTF-8");
            if (code >= 400) {
                throw new IllegalStateException("HTTP " + code + ": " + body);
            }
            return body;
        }

        /** The integer argument with the default; a malformed value = the honest refusal. */
        /** 86 VECTOR: the semantic search tool — the vector from the arguments (the
     *  float array, the model's output), the class default DocumentEntry, k 1..100. */
    private static Map<String, Object> semanticSearch(final IXdFileStorage storage, final String folder,
                                                      final Map<String, Object> arguments) {
        final Object rawVector = arguments.get("vector");
        if (!(rawVector instanceof List)) {
            final Map<String, Object> err = new java.util.LinkedHashMap<>();
            err.put("error", "memory_search_semantic needs the 'vector' argument — the float array from"
                    + " your embedding model (the engine never computes the embeddings)");
            return err;
        }
        final List<?> raw = (List<?>) rawVector;
        final float[] vector = new float[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            vector[i] = Float.parseFloat(String.valueOf(raw.get(i)));
        }
        final String className = arguments.get("class") == null ? "DocumentEntry"
                : String.valueOf(arguments.get("class"));
        final int k = intArgument(arguments, "k", 5);
        try {
            return XdAgentAccess.findNearest(storage, folder, className, vector, Math.min(Math.max(k, 1), 100));
        } catch (final Exception failure) {
            final Map<String, Object> err = new java.util.LinkedHashMap<>();
            err.put("error", String.valueOf(failure.getMessage()));
            return err;
        }
    }

    private static int intArgument(final Map<String, Object> arguments, final String name,
                                       final int fallback) {
            final Object value = arguments.get(name);
            if (value == null) {
                return fallback;
            }
            try {
                return Integer.parseInt(String.valueOf(value).trim());
            } catch (final NumberFormatException malformed) {
                throw new IllegalArgumentException("the argument '" + name + "' must be an integer, got: "
                        + value);
            }
        }

        /** The marker: the tools/call named a tool this server does not expose. */
        private static final class ToolNotFound extends RuntimeException {
            private static final long serialVersionUID = 1L;

            ToolNotFound(final String name) {
                super("the tool not found: " + name);
            }
        }

        private static String ok(final Object id, final Object result) {
            final Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", id);
            reply.put("result", result);
            return XdAgentStore.toJson(reply);
        }

        /** The error reply. With no request id (the -32700 answers to a line that is not JSON)
         *  the id is the JSON null of JSON-RPC 2.0 §5 - not a string naming a request nobody sent. */
        private static String error(final Object id, final int code, final String message) {
            final Map<String, Object> error = new HashMap<>();
            error.put("code", Long.valueOf(code));
            error.put("message", message);
            final Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", id);
            reply.put("error", error);
            return XdAgentStore.toJson(reply);
        }
    }
}
