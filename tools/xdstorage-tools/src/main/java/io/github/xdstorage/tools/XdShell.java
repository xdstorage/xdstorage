package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * DBSHELL (docs/tasks/2.3.0/14): the interactive shell over ONE open storage — the sqlite3
 * CLI analog. A NEW VERB of the existing tools CLI (XdToolsCli), zero new artifacts; the
 * engine library is untouched — every command goes through the public API.
 *
 * <p>The commands: open/close/status, classes/schema (off MODEL.yaml — no classpath),
 * find/get/count (the entity classes on the classpath — the same contract as
 * rebuild-index; find seeks the DECLARED index whose first field matches, and refuses
 * loudly naming the declared ones otherwise), verify/backup in-session, edit (the ONE
 * sanctioned write path — through the engine, so the indexes/FK trees/journal stay
 * maintained) gated behind {@code --write}. The reference shells print as Class#id and
 * edit supports the scalar fields only — the relations go through the application.</p>
 *
 * <p>The exit contract: 0 = the clean session end, 2 = the usage error, 1 = the failure.</p>
 */
public final class XdShell {

    private XdShell() {
    }

    /** The process entry: {@code xdstorage shell [<folder>] [--write]}. */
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
                System.err.println("usage: xdstorage shell [<folder>] [--write]");
                return 2;
            }
        }
        final Session session = new Session(write);
        if (folder != null && session.open(folder) != 0) {
            return 1;
        }
        try (final BufferedReader stdin = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (true) {
                System.out.print("xdshell> ");
                System.out.flush();
                final String line = stdin.readLine();
                if (line == null) {
                    System.out.println();
                    break;
                }
                final List<String> reply = session.process(line);
                for (final String out : reply) {
                    System.out.println(out);
                }
                if (session.quitRequested) {
                    break;
                }
            }
        } catch (final IOException ioFailure) {
            System.err.println("the session failed: " + ioFailure.getMessage());
            return 1;
        } finally {
            session.close();
        }
        return 0;
    }

    /** The testable session core: one line in, the reply lines out. */
    static final class Session {

        private final boolean writeUnlocked;
        private IXdFileStorage storage;
        private String folder;
        private Map<String, Object> model;
        private Class<?> useContext;
        private Map<String, Object> useEntry;
        private int openCounter;
        private final List<String> history = new ArrayList<>();

        /** Set by {@code quit} — the loop reads it after printing the reply. */
        boolean quitRequested;

        Session(final boolean writeUnlocked) {
            this.writeUnlocked = writeUnlocked;
        }

        /** Opens at start; 0 = ok, 1 = refused (the message is in the reply). */
        int open(final String path) {
            final List<String> reply = process("open " + path);
            for (final String line : reply) {
                System.out.println(line);
            }
            return storage == null ? 1 : 0;
        }

        void close() {
            if (storage != null) {
                storage.shutdown();
                storage = null;
            }
        }

        /** One line in, the reply lines out. The empty line = no reply. */
        List<String> process(final String rawLine) {
            final List<String> out = new ArrayList<>();
            final List<String> words = tokenize(rawLine);
            if (words.isEmpty()) {
                return out;
            }
            history.add(rawLine.trim());
            final String command = words.get(0).toLowerCase(Locale.ROOT);
            try {
                dispatch(command, words, out);
            } catch (final Exception failure) {
                out.add("error: " + failure.getMessage());
            }
            return out;
        }

        private void dispatch(final String command, final List<String> words, final List<String> out)
                throws Exception {
            switch (command) {
                case "quit":
                case "exit":
                    quitRequested = true;
                    out.add("bye");
                    return;
                case "help":
                    help(out);
                    return;
                case "docs":
                    docs(words.size() > 1 ? words.get(1) : "5", out);
                    return;
                case "doc":
                    doc(words.size() > 1 ? words.get(1) : null, out);
                    return;
                case "labels":
                    labels(words.size() > 1 ? words.get(1) : "1", out);
                    return;
                case "note":
                    note(words, out);
                    return;
                case "append":
                    append(words, out);
                    return;
                case "link":
                    link(words, out);
                    return;
                case "accept":
                    accept(words, out);
                    return;
                case "history":
                    for (int i = 0; i < history.size(); i++) {
                        out.add(String.format(Locale.ROOT, "%4d  %s", i + 1, history.get(i)));
                    }
                    return;
                case "open":
                    open(words.size() == 2 ? words.get(1) : null, out);
                    return;
                case "close":
                    close();
                    out.add("closed");
                    return;
                case "status":
                    status(out);
                    return;
                case "classes":
                    classes(out);
                    return;
                case "schema":
                    if (words.size() != 2) {
                        out.add("usage: schema <Class>");
                    } else {
                        schema(words.get(1), out);
                    }
                    return;
                case "use":
                    if (words.size() == 1) {
                        printUse(out);
                    } else if ("off".equalsIgnoreCase(words.get(1))) {
                        useContext = null;
                        useEntry = null;
                        out.add("the context cleared");
                    } else {
                        use(words.get(1), out);
                    }
                    return;
                case "find":
                case "f":
                    whereCommand(words.subList(1, words.size()), false, out);
                    return;
                case "count":
                case "c":
                    whereCommand(words.subList(1, words.size()), true, out);
                    return;
                case "get":
                case "g":
                    if (words.size() == 3) {
                        get(words.get(1), words.get(2), out);
                    } else if (words.size() == 2 && useContext != null) {
                        get(useContext.getName(), words.get(1), out);
                    } else {
                        out.add("usage: g[et] [<Class>] <id>" + (useContext == null
                                ? "" : "   (the context: " + useContext.getSimpleName() + ")"));
                    }
                    return;
                case "ft":
                    if (!requireOpen(out)) {
                        return;
                    }
                    if (words.size() < 2) {
                        out.add("usage: ft <terms...> [--and] [--index=<fts-index>]"
                                + (useContext == null ? "" : "   (the context: "
                                + useContext.getSimpleName() + ")"));
                    } else {
                        final List<String> terms = new java.util.ArrayList<>();
                        boolean andMode = false;
                        String indexName = null;
                        for (final String w : words.subList(1, words.size())) {
                            if ("--and".equalsIgnoreCase(w)) {
                                andMode = true;
                            } else if (w.toLowerCase(java.util.Locale.ENGLISH)
                                    .startsWith("--index=")) {
                                indexName = w.substring("--index=".length());
                            } else {
                                terms.add(w);
                            }
                        }
                        if (useContext != null) {
                            fts(useContext, String.join(" ", terms), andMode, indexName, out);
                        } else {
                            out.add("no context — use: use <Class> (the full-text search runs"
                                    + " over the context's class)");
                        }
                    }
                    return;
                case "fts-status":
                    if (!requireOpen(out)) {
                        return;
                    }
                    if (useContext != null) {
                        ftsStatus(useContext, out);
                    } else {
                        out.add("no context — use: use <Class>");
                    }
                    return;
                case "verify":
                    verify(out);
                    return;
                case "backup":
                    if (words.size() != 2) {
                        out.add("usage: backup <destination-folder>");
                    } else {
                        backup(words.get(1), out);
                    }
                    return;
                case "export":
                    if (words.size() != 2) {
                        out.add("usage: export <Class>");
                    } else {
                        export(words.get(1), out);
                    }
                    return;
                case "edit":
                    if (!writeUnlocked) {
                        out.add("edit is locked — the shell is read-only by default; restart with --write");
                        return;
                    }
                    if (words.size() == 4 && words.get(3).contains("=")) {
                        final int eq = words.get(3).indexOf('=');
                        edit(words.get(1), words.get(2), words.get(3).substring(0, eq),
                                words.get(3).substring(eq + 1), out);
                    } else if (words.size() == 3 && words.get(2).contains("=") && useContext != null) {
                        final int eq = words.get(2).indexOf('=');
                        edit(useContext.getName(), words.get(1), words.get(2).substring(0, eq),
                                words.get(2).substring(eq + 1), out);
                    } else {
                        out.add("usage: edit [<Class>] <id> <field>=<value>   (the scalar fields only)");
                    }
                    return;
                default:
                    out.add("unknown command '" + command + "' — try help");
            }
        }

        /** 47 FTS: the ranked full-text search over the context class (the tx-free
         *  read pattern: begin, search, rollback); indexName = the FTS-index scope
         *  (null = all the indexes). */
        private void fts(final Class<?> cl, final String query, final boolean andMode,
                final String indexName, final List<String> out) {
            try {
                final IXdStorageTransaction tx = storage.beginTransaction();
                try {
                    final java.util.Collection<io.github.xdstorage.fts.XdStorageStringTermsHit> hits =
                            storage.find(cl, indexName, query, 30, andMode, tx);
                    out.add("ft '" + query + "'" + (andMode ? " [and]" : "")
                            + (indexName == null ? "" : " [index=" + indexName + "]")
                            + " → " + hits.size() + " hit(s):");
                    for (final io.github.xdstorage.fts.XdStorageStringTermsHit hit : hits) {
                        final StringBuilder card = new StringBuilder("  id=" + hit.getObjectId());
                        if (hit.getTitle() != null) {
                            card.append("  [" + hit.getTitle() + "]");
                        }
                        final StringBuilder words = new StringBuilder();
                        for (final Map.Entry<String, Integer> wc : hit.getWordCounts().entrySet()) {
                            words.append(words.length() == 0 ? "" : " ")
                                    .append(wc.getKey()).append("(").append(wc.getValue()).append(")");
                        }
                        if (words.length() > 0) {
                            card.append("  " + words);
                        }
                        if (!hit.getTags().isEmpty()) {
                            card.append("  labels=" + hit.getTags());
                        }
                        card.append("  score=").append(String.format(java.util.Locale.ROOT, "%.2f",
                                hit.getScore()));
                        if (hit.isFuzzy()) {
                            card.append("  [fuzzy]");
                        }
                        if (hit.getField() != null) {
                            card.append("  field=").append(hit.getField());
                        }
                        out.add(card.toString());
                        for (final String sentence : hit.getSentences()) {
                            out.add("      › " + sentence);
                        }
                    }
                } finally {
                    storage.rollbackTransaction(tx);
                }
            } catch (final Exception failure) {
                out.add("ft failed: " + failure.getMessage());
            }
        }

        /** 47 FTS: the one-line index state of the context class. */
        private void ftsStatus(final Class<?> cl, final List<String> out) {
            try {
                final io.github.xdstorage.fts.XdStorageFullTextStatus status = storage.fullTextStatus(cl);
                out.add("fts " + cl.getSimpleName() + ": " + status.getState()
                        + " fields=" + status.getFields()
                        + " documents=" + status.getDocumentCount());
            } catch (final Exception failure) {
                out.add("fts-status failed: " + failure.getMessage());
            }
        }

        private void help(final List<String> out) {
            out.add("open <folder> | close | status | quit | help | history");
            out.add("classes | schema <Class>                    — off MODEL.yaml, no classpath");
            out.add("use <Class> | use | use off                 — the session context for the bare f/g/c");
            out.add("f[ind] [<Class>] <predicates>               — the where-language: field=value, !=, <, >,");
            out.add("c[ount] [<Class>] [<predicates>]            —   <=, >=, ~ (contains); the AND of all;");
            out.add("g[et] [<Class>] <id> | export <Class>       —   the first indexed '=' = the seek, the rest");
            out.add("                                              = the client-side filter (the plan is printed)");
            out.add("docs [n] | doc <slug|id> | labels [min]      — THE KB VIEW (60): the recent documents,");
            out.add("                                              the deep read with the paragraphs, the");
            out.add("                                              label counts map");
            out.add("ft <terms...> [--and] [--index=<fts-index>]  — the full-text knowledge cards (47/58)");
            out.add("fts-status                                   — the context class's index state");
            out.add("note <slug> \"<descr>\" \"<body>\" [labels]       — the KB writes, --write only:");
            out.add("append <slug> <text...>                      —   the document create / the semantic");
            out.add("link <from> <to> [toKind] [kind]             —   append / the edge / the acceptance");
            out.add("accept <slug> <criteria> | <slug> <i> done   —   checklist (add | toggle)");
            out.add("verify | backup <folder>                    — in-session operations");
            out.add("edit [<Class>] <id> <field>=<value>         — the write path, --write only, the scalar fields");
            out.add("the entity classes of f/g/c/edit/export must be on the classpath; see docs/SHELL-GUIDE.md");
        }

        // ── THE KB COMMANDS (60-KBSHELLDOCS): the thin wrappers over XdKbOps — the same
        // ── verbs the MCP and the sidecar serve, the operator's third surface.

        /** docs [n] — the recent documents (the id order = the recency proxy). */
        private void docs(final String n, final List<String> out) throws Exception {
            int limit = 5;
            try {
                limit = Math.min(Math.max(Integer.parseInt(n), 1), 50);
            } catch (final NumberFormatException ignored) {
                // the default stands
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> answer = XdMemoryOps.recent(storage, folder, XdKbOps.DOCS, limit);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> records = (List<Map<String, Object>>) answer.get("records");
            out.add("documents (the newest first, " + records.size() + "):");
            for (final Map<String, Object> r : records) {
                out.add("  " + r.get("id") + "  " + r.get("slug") + " — "
                        + head(String.valueOf(r.get("description")), 70));
            }
        }

        /** doc <slug|id> — THE DEEP READ: the record + the paragraphs, readable. */
        private void doc(final String key, final List<String> out) throws Exception {
            if (key == null || key.isBlank()) {
                out.add("usage: doc <slug|id>");
                return;
            }
            Long id = null;
            String slug = null;
            try {
                id = Long.parseLong(key);
            } catch (final NumberFormatException notAnId) {
                slug = key;
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> answer = XdKbOps.readDocument(storage, folder, slug, id);
            if (!Boolean.TRUE.equals(answer.get("found"))) {
                out.add(String.valueOf(answer.get("hint")));
                return;
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> record = (Map<String, Object>) answer.get("record");
            out.add("id=" + record.get("id") + "  slug=" + record.get("slug")
                    + "  type=" + record.get("type") + "  author=" + record.get("author"));
            out.add("  description: " + record.get("description"));
            out.add("  labels: " + record.get("labels"));
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> paragraphs =
                    (List<Map<String, Object>>) record.get("paragraphs");
            for (final Map<String, Object> p : paragraphs) {
                out.add("  ¶ " + p.get("title") + ":");
                for (final String line : String.valueOf(p.get("body")).split("\n", -1)) {
                    out.add("    " + line);
                }
            }
        }

        /** labels [min] — the orientation map (the label counts). */
        private void labels(final String min, final List<String> out) throws Exception {
            int minCount = 1;
            try {
                minCount = Math.max(Integer.parseInt(min), 1);
            } catch (final NumberFormatException ignored) {
                // the default stands
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> answer = XdMemoryOps.tagCounts(storage, folder,
                    XdKbOps.DOCS, minCount);
            out.add("labels (count >= " + minCount + "): " + answer.get("labels"));
        }

        /** note <slug> "<description>" "<body>" [labels,csv] — the document create (--write). */
        private void note(final List<String> words, final List<String> out) throws Exception {
            if (!writeUnlocked) {
                out.add("note is a write — the shell is read-only by default; restart with --write");
                return;
            }
            if (words.size() < 4) {
                out.add("usage: note <slug> \"<description>\" \"<body>\" [labels,csv]");
                return;
            }
            final Map<String, Object> args = new HashMap<>();
            args.put("slug", words.get(1));
            args.put("description", words.get(2));
            args.put("body", words.get(3));
            if (words.size() > 4) {
                args.put("labels", words.get(4));
            }
            args.put("author", "operator");
            final Map<String, Object> answer = XdKbOps.docWrite(storage, folder, args);
            out.add("created: id=" + answer.get("id") + " slug=" + answer.get("slug")
                    + " paragraphs=" + answer.get("paragraphs"));
        }

        /** append <slug> <text...> — the semantic append (--write). */
        private void append(final List<String> words, final List<String> out) throws Exception {
            if (!writeUnlocked) {
                out.add("append is a write — the shell is read-only by default; restart with --write");
                return;
            }
            if (words.size() < 3) {
                out.add("usage: append <slug> <text...>");
                return;
            }
            final String text = String.join(" ", words.subList(2, words.size()));
            final Map<String, Object> answer = XdKbOps.docUpdate(storage, folder, words.get(1),
                    text, null);
            out.add("appended: " + answer.get("slug") + " paragraphs=" + answer.get("paragraphs"));
        }

        /** link <from> <to> [toKind] [kind] — the edge (--write). */
        private void link(final List<String> words, final List<String> out) throws Exception {
            if (!writeUnlocked) {
                out.add("link is a write — the shell is read-only by default; restart with --write");
                return;
            }
            if (words.size() < 3) {
                out.add("usage: link <from> <to> [toKind] [kind]   (the defaults DOC + RELATES_TO)");
                return;
            }
            final Map<String, Object> args = new HashMap<>();
            args.put("from", words.get(1));
            args.put("to", words.get(2));
            if (words.size() > 3) {
                args.put("to_kind", words.get(3));
            }
            if (words.size() > 4) {
                args.put("kind", words.get(4));
            }
            final Map<String, Object> answer = XdKbOps.linkAdd(storage, folder, args);
            out.add("linked: id=" + answer.get("id") + " " + answer.get("from") + " → "
                    + answer.get("to") + " (" + answer.get("kind") + ")");
        }

        /** accept <slug> <criteria> | accept <slug> <index> done|undone — the checklist (--write). */
        private void accept(final List<String> words, final List<String> out) throws Exception {
            if (!writeUnlocked) {
                out.add("accept is a write — the shell is read-only by default; restart with --write");
                return;
            }
            if (words.size() < 3) {
                out.add("usage: accept <slug> <criteria...>  |  accept <slug> <index> done|undone");
                return;
            }
            final Map<String, Object> args = new HashMap<>();
            args.put("slug", words.get(1));
            if (words.size() >= 4 && isNumeric(words.get(2))) {
                args.put("op", "toggle");
                args.put("index", words.get(2));
                args.put("done", "done".equalsIgnoreCase(words.get(3)));
            } else {
                args.put("op", "add");
                args.put("criteria", String.join(" ", words.subList(2, words.size())));
            }
            final Map<String, Object> answer = XdKbOps.acceptance(storage, folder, args);
            out.add("acceptance " + answer.get("op") + ":");
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> items = (List<Map<String, Object>>) answer.get("acceptances");
            for (final Map<String, Object> item : items) {
                out.add("  [" + (Boolean.TRUE.equals(item.get("done")) ? "x" : " ") + "] "
                        + item.get("index") + "  " + item.get("criteria"));
            }
        }

        private static boolean isNumeric(final String value) {
            try {
                Integer.parseInt(value);
                return true;
            } catch (final NumberFormatException notANumber) {
                return false;
            }
        }

        private static String head(final String text, final int max) {
            if (text == null || "null".equals(text)) {
                return "";
            }
            return text.length() <= max ? text : text.substring(0, max) + "…";
        }

        // ── the session commands ───────────────────────────────────────────────────────────────

        private void open(final String path, final List<String> out) {
            if (path == null) {
                out.add("usage: open <folder>");
                return;
            }
            if (!Files.isDirectory(Paths.get(path))) {
                out.add("error: no such folder: " + path);
                return;
            }
            close();
            try {
                storage = XdStorageProvider.newOrGetFileStorage(storageName(path), path,
                        XdStorageConfig.builder().daemonWorkerThreads(true).build());
                folder = path;
                model = XdAgentStore.describe(Paths.get(path));
                openCounter++;
                out.add("opened " + path + (model == null
                        ? " (no MODEL.yaml — read-only introspection only; open it once with the"
                        + " entity classes on the classpath to gain the model)"
                        : ""));
            } catch (final Exception openFailure) {
                storage = null;
                folder = null;
                model = null;
                out.add("error: the open refused: " + openFailure.getMessage());
            }
        }

        private void status(final List<String> out) {
            if (storage == null) {
                out.add("no storage open — `open <folder>` first");
                return;
            }
            out.add("folder: " + folder);
            out.add("version: " + storage.getVersion() + " — write: "
                    + (writeUnlocked ? "UNLOCKED (--write)" : "read-only (default)"));
            out.add("sessions opened in this process: " + openCounter);
        }

        private void classes(final List<String> out) {
            if (!requireModel(out)) {
                return;
            }
            for (final Map<String, Object> cl : modelClasses()) {
                out.add(String.valueOf(cl.get("class")));
            }
        }

        private void schema(final String name, final List<String> out) {
            if (!requireModel(out)) {
                return;
            }
            final Map<String, Object> cl = resolveClassEntry(name, out);
            if (cl == null) {
                return;
            }
            out.add("class: " + cl.get("class"));
            out.add("policy: " + cl.get("policy") + " — id: " + cl.get("idField"));
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> indexes = (List<Map<String, Object>>) cl.getOrDefault(
                    "indexes", Collections.emptyList());
            for (final Map<String, Object> index : indexes) {
                out.add("  index " + index.get("name") + " (" + index.get("fields") + ")");
            }
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> fields = (List<Map<String, Object>>) cl.get("fields");
            for (final Map<String, Object> field : fields) {
                out.add("  " + field.get("name") + " : " + field.get("type")
                        + (field.get("role") == null ? "" : " — " + field.get("role")));
            }
        }

        // ── the where-language (SHELLQL) ───────────────────────────────────────────────────────

        /** `use <Class>` — the session context; `use` prints it; `use off` clears it. */
        private void use(final String name, final List<String> out) {
            if (!requireOpen(out) || !requireModel(out)) {
                return;
            }
            final Map<String, Object> entry = resolveClassEntry(name, out);
            if (entry == null) {
                return;
            }
            final Class<?> cl = resolveEntityClass(name, out);
            if (cl == null) {
                return;
            }
            useContext = cl;
            useEntry = entry;
            out.add("context: " + cl.getName() + " — f/c/g now work bare");
        }

        private void printUse(final List<String> out) {
            if (useContext == null) {
                out.add("no context — `use <Class>` sets one (the bare f/c/g need it)");
            } else {
                out.add("context: " + useContext.getName());
            }
        }

        /** One where-predicate: the field, the operator, the raw value. */
        private static final class Predicate {
            final String field;
            final String op;
            final String rawValue;
            Predicate(final String field, final String op, final String rawValue) {
                this.field = field;
                this.op = op;
                this.rawValue = rawValue;
            }
        }

        /** Splits each token at its first operator occurrence (the longest ops first). */
        private static List<Predicate> parseWhere(final List<String> tokens) {
            final List<Predicate> predicates = new ArrayList<>();
            final String[] ops = {"<=", ">=", "!=", "=", "<", ">", "~"};
            for (final String token : tokens) {
                for (final String op : ops) {
                    final int at = token.indexOf(op);
                    if (at > 0) {
                        predicates.add(new Predicate(token.substring(0, at), op, token.substring(at + op.length())));
                        break;
                    }
                }
            }
            return predicates;
        }

        /** The target class: the explicit name on the command, else the use-context. */
        private Class<?> targetClass(final String className, final List<String> out) {
            if (className != null) {
                return resolveEntityClass(className, out);
            }
            if (useContext == null) {
                out.add("no class given and no context — `use <Class>` or name the class");
                return null;
            }
            return useContext;
        }

        /**
         * f[ind]/c[ount]: [Class] predicates… — the AND of the predicates. The first `=`
         * predicate whose field is the FIRST field of a declared index = the B-tree seek;
         * every other predicate = the client-side filter; no seekable predicate = the full
         * scan, said out loud.
         */
        private void whereCommand(final List<String> tokens, final boolean countOnly,
                                  final List<String> out) throws Exception {
            if (!requireOpen(out) || !requireModel(out)) {
                return;
            }
            String className = null;
            List<String> predicateTokens = tokens;
            if (!tokens.isEmpty() && !hasOperator(tokens.get(0))) {
                className = tokens.get(0);
                predicateTokens = tokens.subList(1, tokens.size());
            }
            if (predicateTokens.isEmpty() && !countOnly) {
                out.add("usage: f[ind] [<Class>] <predicates>   (the ops: = != < > <= >= ~; the AND of all)");
                return;
            }
            if (!tokens.isEmpty() && className == null) {
                // the first token had no operator and no context can take it — it IS the class
            }
            final Class<?> cl = targetClass(className, out);
            if (cl == null) {
                return;
            }
            if (predicateTokens.isEmpty()) {
                // `count <Class>` — the load-all count (the match-all)
                final IXdStorageTransaction txAll = storage.beginTransaction();
                try {
                    out.add(storage.load(cl, txAll).size() + " record(s) (match-all)");
                } finally {
                    storage.rollbackTransaction(txAll);
                }
                return;
            }
            final Map<String, Object> clEntry = resolveClassEntry(cl.getName(), new ArrayList<>());
            final List<Predicate> predicates = parseWhere(predicateTokens);
            if (predicates.size() != predicateTokens.size()) {
                out.add("a predicate without a known operator — the ops: = != < > <= >= ~");
                return;
            }
            // the typed values once
            final List<Object> values = new ArrayList<>();
            for (final Predicate predicate : predicates) {
                final Object value = parseValue(cl, predicate.field, predicate.rawValue, out);
                if (value == null) {
                    return;
                }
                values.add(value);
            }
            // the seek: the first '=' predicate on a declared index's first field
            String seekIndexName = null;
            Predicate seekPredicate = null;
            for (int i = 0; i < predicates.size(); i++) {
                if ("=".equals(predicates.get(i).op)) {
                    final String[] index = seekIndexQuiet(clEntry, predicates.get(i).field);
                    if (index != null) {
                        seekIndexName = index[0];
                        seekPredicate = predicates.get(i);
                        break;
                    }
                }
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            try {
                Collection<?> records;
                if (seekIndexName != null) {
                    final Object seekValue = values.get(predicates.indexOf(seekPredicate));
                    records = storage.load(cl, seekIndexName,
                            new io.github.xdstorage.search.query.XdStorageSearchQuery(
                                    new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                            io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                            seekValue), null), tx);
                    out.add("plan: seek " + seekIndexName + " (" + seekPredicate.field + "="
                            + seekPredicate.rawValue + ") + " + (predicates.size() - 1) + " client-side filter(s)");
                } else {
                    records = storage.load(cl, tx);
                    out.add("plan: FULL SCAN of the class — no predicate sits on a declared index's first field"
                            + " (" + predicates.size() + " client-side filter(s))");
                }
                final List<Object> kept = new ArrayList<>();
                for (final Object record : records) {
                    if (passesAll(cl, record, predicates, values)) {
                        kept.add(record);
                    }
                }
                if (countOnly) {
                    out.add(kept.size() + " record(s)");
                    return;
                }
                out.add(kept.size() + " record(s)");
                for (final Object record : kept) {
                    printRecord(cl, record, out);
                }
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        private static boolean hasOperator(final String token) {
            return token.contains("=") || token.contains("<") || token.contains(">")
                    || token.contains("~");
        }

        /** The declared index whose first field = the field, without the refusal text. */
        private String[] seekIndexQuiet(final Map<String, Object> clEntry, final String field) {
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> indexes = (List<Map<String, Object>>) clEntry.getOrDefault(
                    "indexes", Collections.emptyList());
            for (final Map<String, Object> index : indexes) {
                final String first = String.valueOf(index.get("fields")).split(",")[0].trim();
                if (first.equalsIgnoreCase(field)) {
                    return new String[] {String.valueOf(index.get("name")), first};
                }
            }
            return null;
        }

        /** The AND of the predicates against one record. */
        private boolean passesAll(final Class<?> cl, final Object record,
                                  final List<Predicate> predicates, final List<Object> values) {
            for (int i = 0; i < predicates.size(); i++) {
                final Predicate predicate = predicates.get(i);
                final Field f = fieldOf(cl, predicate.field);
                if (f == null) {
                    return false;
                }
                final Object actual = readThrough(record, f);
                final Object expected = values.get(i);
                if (!compare(actual, predicate.op, expected, f.getType())) {
                    return false;
                }
            }
            return true;
        }

        /** One comparison; the non-comparable ordering refuses (false) on a non-scalar. */
        private static boolean compare(final Object actual, final String op,
                                       final Object expected, final Class<?> type) {
            if ("~".equals(op)) {
                return actual != null && String.valueOf(actual).toLowerCase(Locale.ROOT)
                        .contains(String.valueOf(expected).toLowerCase(Locale.ROOT));
            }
            if ("=".equals(op)) {
                return actual == null ? expected == null : actual.equals(expected);
            }
            if ("!=".equals(op)) {
                return actual == null ? expected != null : !actual.equals(expected);
            }
            if (actual == null) {
                return false;
            }
            Integer order = null;
            if (actual instanceof Comparable && actual.getClass() == type
                    && expected instanceof Comparable) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                final int result = ((Comparable) actual).compareTo(expected);
                order = Integer.valueOf(result);
            }
            if (order == null) {
                return false;
            }
            if ("<".equals(op)) {
                return order.intValue() < 0;
            }
            if (">".equals(op)) {
                return order.intValue() > 0;
            }
            if ("<=".equals(op)) {
                return order.intValue() <= 0;
            }
            return order.intValue() >= 0; // ">="
        }

        private void get(final String className, final String rawId, final List<String> out) throws Exception {
            if (!requireOpen(out)) {
                return;
            }
            final Class<?> cl = resolveEntityClass(className, out);
            if (cl == null) {
                return;
            }
            final Object id = idValue(cl, rawId, out);
            if (id == null) {
                return;
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            try {
                final Object record = storage.load(cl, id, tx);
                if (record == null) {
                    out.add("no " + cl.getSimpleName() + " with id " + rawId);
                } else {
                    printRecord(cl, record, out);
                }
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        private void export(final String className, final List<String> out) throws Exception {
            if (!requireOpen(out)) {
                return;
            }
            final Class<?> cl = resolveEntityClass(className, out);
            if (cl == null) {
                return;
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            try {
                final Collection<?> all = storage.load(cl, tx);
                out.add(all.size() + " record(s)");
                for (final Object record : all) {
                    printRecord(cl, record, out);
                }
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        private void verify(final List<String> out) {
            if (folder == null) {
                out.add("no storage open — `open <folder>` first");
                return;
            }
            final XdStorageVerifyReport report = XdStorageProvider.verify(Paths.get(folder));
            out.add("verdict: " + report.verdict + " (" + report.files.size() + " file(s), "
                    + report.findings.size() + " finding(s))");
            for (final String finding : report.findings) {
                out.add("  - " + finding);
            }
        }

        private void backup(final String destination, final List<String> out) throws Exception {
            if (!requireOpen(out)) {
                return;
            }
            storage.backupTo(Paths.get(destination));
            out.add("backup written to " + destination);
        }

        private void edit(final String className, final String rawId, final String field,
                          final String rawValue, final List<String> out) throws Exception {
            if (!requireOpen(out)) {
                return;
            }
            final Class<?> cl = resolveEntityClass(className, out);
            if (cl == null) {
                return;
            }
            final Object id = idValue(cl, rawId, out);
            if (id == null) {
                return;
            }
            final Field target = scalarField(cl, field, out);
            if (target == null) {
                return;
            }
            final Object value = typedValue(target.getType(), rawValue, out);
            if (value == null) {
                return;
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            try {
                final Object record = storage.load(cl, id, tx);
                if (record == null) {
                    out.add("no " + cl.getSimpleName() + " with id " + rawId);
                    storage.rollbackTransaction(tx);
                    return;
                }
                final java.lang.reflect.Method setter = setterOf(record, target);
                if (setter == null) {
                    out.add("no setter for '" + field + "' — edit cannot reach this field");
                    storage.rollbackTransaction(tx);
                    return;
                }
                setter.invoke(record, value);
                storage.update(record, tx);
                storage.commitTransaction(tx);
                out.add("edited " + cl.getSimpleName() + " id " + rawId + ": " + field + " = " + rawValue
                        + " (the indexes/FK trees/journal maintained by the engine)");
            } catch (final Exception writeFailure) {
                storage.rollbackTransaction(tx);
                throw writeFailure;
            }
        }

        // ── the resolution helpers ─────────────────────────────────────────────────────────────

        private boolean requireOpen(final List<String> out) {
            if (storage == null) {
                out.add("no storage open — `open <folder>` first");
                return false;
            }
            return true;
        }

        private boolean requireModel(final List<String> out) {
            if (model == null) {
                out.add("no MODEL.yaml in the open folder — the introspection is limited to status/verify/backup;"
                        + " open the folder once with the entity classes on the classpath to gain the model");
                return false;
            }
            return true;
        }

        @SuppressWarnings("unchecked")
        private List<Map<String, Object>> modelClasses() {
            return (List<Map<String, Object>>) model.get("classes");
        }

        /** The class entry off the model: the exact FQCN or the unique simple name. */
        private Map<String, Object> resolveClassEntry(final String name, final List<String> out) {
            final List<Map<String, Object>> matches = new ArrayList<>();
            for (final Map<String, Object> cl : modelClasses()) {
                final String fqcn = String.valueOf(cl.get("class"));
                if (fqcn.equals(name)) {
                    return cl;
                }
                if (fqcn.substring(fqcn.lastIndexOf('.') + 1).equalsIgnoreCase(name)) {
                    matches.add(cl);
                }
            }
            if (matches.size() == 1) {
                return matches.get(0);
            }
            if (matches.isEmpty()) {
                out.add("unknown class '" + name + "' — `classes` lists what the base has");
            } else {
                out.add("ambiguous '" + name + "' — say the full name:");
                for (final Map<String, Object> cl : matches) {
                    out.add("  " + cl.get("class"));
                }
            }
            return null;
        }

        /** The entity Class off the classpath — the loud refusal names the contract. */
        private Class<?> resolveEntityClass(final String className, final List<String> out) {
            final Map<String, Object> entry = resolveClassEntry(className, out);
            if (entry == null) {
                return null;
            }
            try {
                return Class.forName(String.valueOf(entry.get("class")));
            } catch (final ClassNotFoundException missing) {
                out.add("the entity class " + entry.get("class") + " is not on the classpath —"
                        + " start the shell with the application's classes on it"
                        + " (the same contract as rebuild-index)");
                return null;
            }
        }

        /** The declared index whose FIRST field matches; the loud refusal names the declared ones. */
        private String[] seekIndex(final Map<String, Object> clEntry, final String field,
                                   final List<String> out) {
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> indexes = (List<Map<String, Object>>) clEntry.getOrDefault(
                    "indexes", Collections.emptyList());
            for (final Map<String, Object> index : indexes) {
                final String first = String.valueOf(index.get("fields")).split(",")[0].trim();
                if (first.equalsIgnoreCase(field)) {
                    return new String[] {String.valueOf(index.get("name")), first};
                }
            }
            out.add("no declared index seeks '" + field + "' — the searches run through the declared"
                    + " indexes only (the first field = the seek):");
            for (final Map<String, Object> index : indexes) {
                out.add("  " + index.get("name") + " (" + index.get("fields") + ")");
            }
            return null;
        }

        /** The id off the model's idField type: Long/Integer/String. */
        private Object idValue(final Class<?> cl, final String rawId, final List<String> out) {
            final Field idField = modelIdField(cl);
            if (idField == null) {
                return null;
            }
            final Object value = typedValue(idField.getType(), rawId, out);
            if (value == null) {
                out.add("the id does not parse as " + idField.getType().getSimpleName() + ": " + rawId);
            }
            return value;
        }

        private Field modelIdField(final Class<?> cl) {
            for (final Field f : cl.getDeclaredFields()) {
                for (final java.lang.annotation.Annotation a : f.getAnnotations()) {
                    if (a.annotationType().getSimpleName().equals("XdStorageObjectId")) {
                        f.setAccessible(true);
                        return f;
                    }
                }
            }
            return null;
        }

        /** The scalar field for edit — the references/collections refuse loudly. */
        private Field scalarField(final Class<?> cl, final String field, final List<String> out) {
            for (final Field f : cl.getDeclaredFields()) {
                if (f.getName().equals(field)) {
                    final Class<?> t = f.getType();
                    if (Collection.class.isAssignableFrom(t) || t.isArray()
                            || !isScalar(t)) {
                        out.add("edit supports the scalar fields only — '" + field + "' is a "
                                + t.getSimpleName() + " (the references/collections go through the application)");
                        return null;
                    }
                    f.setAccessible(true);
                    return f;
                }
            }
            out.add("no field '" + field + "' — `schema " + cl.getSimpleName() + "` lists them");
            return null;
        }

        private static boolean isScalar(final Class<?> t) {
            return t.isPrimitive() || String.class == t || Number.class.isAssignableFrom(t)
                    || t == Boolean.class || t == LocalDate.class || t == LocalDateTime.class
                    || t.isEnum();
        }

        /** The value parsed to the field's type; null = refused (the message is out). */
        private Object parseValue(final Class<?> cl, final String field, final String rawValue,
                                  final List<String> out) {
            Field target = null;
            for (final Field f : cl.getDeclaredFields()) {
                if (f.getName().equals(field)) {
                    target = f;
                    break;
                }
            }
            if (target == null) {
                out.add("no field '" + field + "' on " + cl.getSimpleName());
                return null;
            }
            final Object value = typedValue(target.getType(), rawValue, out);
            if (value == null) {
                out.add("the value does not parse as " + target.getType().getSimpleName() + ": " + rawValue);
            }
            return value;
        }

        private static Object typedValue(final Class<?> type, final String raw, final List<String> out) {
            try {
                if (type == String.class) {
                    return raw;
                }
                if (type == Long.class || type == long.class) {
                    return Long.parseLong(raw);
                }
                if (type == Integer.class || type == int.class) {
                    return Integer.parseInt(raw);
                }
                if (type == Boolean.class || type == boolean.class) {
                    return Boolean.parseBoolean(raw);
                }
                if (type.isEnum()) {
                    for (final Object constant : type.getEnumConstants()) {
                        if (String.valueOf(constant).equalsIgnoreCase(raw)) {
                            return constant;
                        }
                    }
                    return null;
                }
                if (type == LocalDate.class) {
                    return LocalDate.parse(raw);
                }
                if (type == LocalDateTime.class) {
                    return LocalDateTime.parse(raw);
                }
                out.add("the type is not a shell-supported scalar: " + type.getName());
                return null;
            } catch (final Exception parseFailure) {
                return null;
            }
        }

        /** The readable record: the scalars as-is, the references as Class#id, the collections counted. */
        private void printRecord(final Class<?> cl, final Object record, final List<String> out) {
            // the values read through the GETTERS: the runtime wrapper subclasses shadow the
            // model's fields, so the model Field objects read the never-set parent slots (nulls)
            final Field idField = modelIdField(cl);
            out.add(cl.getSimpleName() + " id=" + render(readThrough(record, idField)));
            for (final Map<String, Object> field : fieldsOf(cl)) {
                final String name = String.valueOf(field.get("name"));
                if (idField != null && name.equals(idField.getName())) {
                    continue;
                }
                try {
                    out.add("  " + name + " = " + render(readThrough(record, fieldOf(cl, name))));
                } catch (final Exception unreadable) {
                    // the lazy references fire on the application's terms — a direct read may
                    // legitimately fail; name the field, keep the record
                    out.add("  " + name + " = <unreadable: " + unreadable.getMessage() + ">");
                }
            }
        }

        /** The value of a model field through its getter — the wrapper's override wins. */
        private static Object readThrough(final Object record, final Field f) {
            if (f == null) {
                return null;
            }
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            try {
                return record.getClass().getMethod("get" + cap).invoke(record);
            } catch (final Exception noGetter) {
                try {
                    return record.getClass().getMethod("is" + cap).invoke(record);
                } catch (final Exception noIs) {
                    return readField(record, f);
                }
            }
        }

        /** The setter invoke (the wrapper's override wins), or null when there is none. */
        private static java.lang.reflect.Method setterOf(final Object record, final Field f) {
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            try {
                return record.getClass().getMethod("set" + cap, f.getType());
            } catch (final Exception noSetter) {
                return null;
            }
        }

        @SuppressWarnings("unchecked")
        private List<Map<String, Object>> fieldsOf(final Class<?> cl) {
            final Map<String, Object> entry = resolveClassEntry(cl.getName(), new ArrayList<>());
            if (entry == null) {
                return Collections.emptyList();
            }
            return (List<Map<String, Object>>) entry.getOrDefault("fields", Collections.emptyList());
        }

        private static Field fieldOf(final Class<?> cl, final String name) {
            try {
                final Field f = cl.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (final NoSuchFieldException absent) {
                return null;
            }
        }

        private static Object readField(final Object record, final Field f) {
            if (f == null) {
                return null;
            }
            try {
                return f.get(record);
            } catch (final IllegalAccessException inaccessible) {
                return null;
            }
        }

        private static String render(final Object value) {
            if (value == null) {
                return "null";
            }
            if (value instanceof Collection) {
                return "<" + ((Collection<?>) value).size() + " item(s)>";
            }
            if (value.getClass().isEnum()) {
                return ((Enum<?>) value).name();
            }
            final Object nestedId = nestedId(value);
            if (nestedId != null) {
                return value.getClass().getSimpleName() + "#" + nestedId;
            }
            final String text = String.valueOf(value);
            return text.length() > 160 ? text.substring(0, 157) + "…" : text;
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

        /** A unique registry name per open: the same folder may be closed and opened again. */
        private static String storageName(final String path) {
            try {
                final byte[] digest = MessageDigest.getInstance("SHA-256")
                        .digest(path.getBytes(StandardCharsets.UTF_8));
                final StringBuilder hex = new StringBuilder();
                for (int i = 0; i < 8; i++) {
                    hex.append(String.format(Locale.ROOT, "%02x", digest[i]));
                }
                return "xdshell-" + hex + "-" + UUID.randomUUID().toString().substring(0, 8);
            } catch (final Exception digestFailure) {
                return "xdshell-" + UUID.randomUUID();
            }
        }

        /** The whitespace tokenizer: the double quotes group the spaces into one word. */
        private static List<String> tokenize(final String line) {
            final List<String> words = new ArrayList<>();
            final StringBuilder current = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < line.length(); i++) {
                final char c = line.charAt(i);
                if (c == '"') {
                    quoted = !quoted;
                } else if (Character.isWhitespace(c) && !quoted) {
                    if (current.length() > 0) {
                        words.add(current.toString());
                        current.setLength(0);
                    }
                } else {
                    current.append(c);
                }
            }
            if (current.length() > 0) {
                words.add(current.toString());
            }
            return words;
        }
    }

}
