package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.io.PrintStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 15 DBDIFF (docs/tasks/2.3.0/15-data-diff.md): THE DATA-LEVEL DIFF of two
 * storage folders — the records per class by id, THE FIELD GRANULARITY, the
 * console and --md printers. THE CAPABILITY UNIQUE to the human-readable-record
 * engine: the binary engines diff blobs; here the diff is field-granular,
 * human-reviewable and cheap (the streamed walks by the id order).
 *
 * <p>THE EXIT CONTRACT: 0 = identical, 1 = differences found, 2 = usage,
 * 3 = cannot read a side. THE USE CASES: the backup vs live audits, the
 * pre/post-migration verification, the replication checks, the "what did that
 * script change?" forensics.</p>
 *
 * <p>THE CLASSES = the INTERSECTION of the two bases' declared models (the
 * MODEL.yaml describe of each side); the FTS-service mirrors (searchText) are
 * excluded from the comparison — the derived fields, not the data. The values
 * compare by the rendered shallow forms (the wrapper-safe read path).</p>
 */
public final class XdStorageDataDiff {

    public static final int IDENTICAL = 0;
    public static final int DIFFERENCES_FOUND = 1;
    public static final int USAGE = 2;
    public static final int CANNOT_READ = 3;

    private XdStorageDataDiff() {
    }

    /** One field-level difference inside a changed record. */
    public static final class FieldChange {
        public final String field;
        public final String was;
        public final String now;

        FieldChange(final String field, final String was, final String now) {
            this.field = field;
            this.was = was;
            this.now = now;
        }
    }

    /** One record's diff entry. */
    public static final class RecordDiff {
        public final String className;
        public final Object id;
        public final char kind;              // '+' in B only, '−' in A only, '~' changed
        public final Map<String, String> aFields;   // the full shallow record (A side / was)
        public final Map<String, String> bFields;   // the full shallow record (B side / now)
        public final List<FieldChange> fieldChanges;

        RecordDiff(final String className, final Object id, final char kind,
                   final Map<String, String> aFields, final Map<String, String> bFields,
                   final List<FieldChange> fieldChanges) {
            this.className = className;
            this.id = id;
            this.kind = kind;
            this.aFields = aFields;
            this.bFields = bFields;
            this.fieldChanges = fieldChanges;
        }
    }

    /** The whole diff result: per class, per record. */
    public static final class Result {
        public final Map<String, List<RecordDiff>> byClass = new LinkedHashMap<>();
        public int added;
        public int removed;
        public int changed;
        public boolean identical() {
            return added == 0 && removed == 0 && changed == 0;
        }
    }

    /** THE ENTRY: data-diff <folderA> <folderB> [--md] */
    public static int run(final String[] args, final PrintStream out, final PrintStream err) {
        if (args.length < 2) {
            err.println("usage: data-diff <folderA> <folderB> [--md]");
            return USAGE;
        }
        boolean md = false;
        for (final String a : args) {
            if (a.equalsIgnoreCase("--md")) {
                md = true;
            }
        }
        try {
            final Result result = diff(args[0], args[1]);
            if (md) {
                printMarkdown(result, out);
            } else {
                printConsole(result, out);
            }
            return result.identical() ? IDENTICAL : DIFFERENCES_FOUND;
        } catch (final Exception failure) {
            err.println("data-diff failed: " + failure.getMessage());
            return CANNOT_READ;
        }
    }

    /** THE DIFF: the classes = the intersection of the two models; the records by id. */
    public static Result diff(final String folderA, final String folderB) throws Exception {
        final Result result = new Result();

        final Set<String> classesA = declaredClasses(folderA);
        final Set<String> classesB = declaredClasses(folderB);
        final Set<String> common = new TreeSet<>(classesA);
        common.retainAll(classesB);
        // THE DERIVED STATE IS NOT DATA: the FTS catalogue (+ the runtime-generated
        // wrappers, if a name ever leaks) is rebuildable index state — `fts-rebuild`
        // owns it, the data diff must not report it (and its leaf objects carry no
        // stable toString, the noise rows).
        common.removeIf(cn -> cn.startsWith("io.github.xdstorage.fts.")
                || cn.startsWith("io.github.xdstorage.code."));

        // THE SAME FOLDER = ONE SEAT: the second open of the same folder in one JVM
        // is refused by the engine (the seat lock) — and folderA vs folderA is a
        // legitimate invocation (the sanity check).
        final String pathA = java.nio.file.Path.of(folderA).toAbsolutePath().normalize().toString();
        final String pathB = java.nio.file.Path.of(folderB).toAbsolutePath().normalize().toString();
        final boolean sameFolder = pathA.equals(pathB);
        final IXdFileStorage sa = XdStorageProvider.newOrGetFileStorage(
                "data-diff-a-" + System.nanoTime(), pathA, 256, FilesFormat.YAML);
        final IXdFileStorage sb = sameFolder ? sa : XdStorageProvider.newOrGetFileStorage(
                "data-diff-b-" + System.nanoTime(), pathB, 256, FilesFormat.YAML);
        try {
            for (final String className : common) {
                final Class<?> cl;
                try {
                    cl = Class.forName(className);
                } catch (final ClassNotFoundException skip) {
                    continue;   // declared but not on this classpath — the schema-diff's domain
                }
                final Map<Object, Map<String, String>> recordsA = loadById(sa, cl);
                final Map<Object, Map<String, String>> recordsB = loadById(sb, cl);

                final List<RecordDiff> diffs = new ArrayList<>();
                for (final Object id : new TreeSet<>(recordsA.keySet())) {
                    if (!recordsB.containsKey(id)) {
                        diffs.add(new RecordDiff(className, id, '−', recordsA.get(id), Map.of(), List.of()));
                    }
                }
                for (final Object id : new TreeSet<>(recordsB.keySet())) {
                    if (!recordsA.containsKey(id)) {
                        diffs.add(new RecordDiff(className, id, '+', Map.of(), recordsB.get(id), List.of()));
                    }
                }
                for (final Object id : new TreeSet<>(recordsA.keySet())) {
                    if (recordsB.containsKey(id)) {
                        final List<FieldChange> changes = fieldChanges(recordsA.get(id), recordsB.get(id));
                        if (!changes.isEmpty()) {
                            diffs.add(new RecordDiff(className, id, '~', recordsA.get(id), recordsB.get(id), changes));
                        }
                    }
                }
                if (!diffs.isEmpty()) {
                    for (final RecordDiff d : diffs) {
                        if (d.kind == '+') result.added++;
                        else if (d.kind == '−') result.removed++;
                        else result.changed++;
                    }
                    result.byClass.put(className, diffs);
                }
            }
        } finally {
            sa.shutdown();
            if (!sameFolder) {
                sb.shutdown();
            }
        }
        return result;
    }

    private static Map<Object, Map<String, String>> loadById(final IXdFileStorage storage,
                                                             final Class<?> cl) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(120_000L);
        try {
            final Collection<?> records = storage.load(cl, tx);
            final Map<Object, Map<String, String>> byId = new LinkedHashMap<>();
            for (final Object r : records) {
                // THE UNWRAP FIRST (the cold-read rule): load() answers the generated
                // wrapper — its declared fields live on the DELEGATE, and the entity
                // resolution off the wrapper class yields nothing (the same trap the
                // FTS enrichCard hit).
                final Object unwrapped = io.github.xdstorage.utils.XdStorageObjectUtils
                        .getWrappedObjectOrSameObject(r);
                final Object id = idOf(unwrapped);
                if (id != null) {
                    byId.put(id, shallowStrings(unwrapped));
                }
            }
            return byId;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> shallowStrings(final Object record) {
        final Map<String, String> out = new TreeMap<>();
        final Class<?> entity = record.getClass();
        for (final Field f : entity.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (f.getName().equals("searchText")) continue;   // the derived mirror — not data
            final Object v;
            try {
                f.setAccessible(true);
                v = f.get(record);
            } catch (final Exception inaccessible) {
                continue;
            }
            out.put(f.getName(), renderValue(v));
        }
        return out;
    }

    private static String renderValue(final Object v) {
        if (v == null) return "";
        if (v instanceof java.time.temporal.Temporal) return String.valueOf(v);
        if (v instanceof Collection<?>) {
            final StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (final Object item : (Collection<?>) v) {
                if (!first) sb.append(", ");
                sb.append(renderValue(item));
                first = false;
            }
            return sb.append("]").toString();
        }
        if (v.getClass().isEnum()) return ((Enum<?>) v).name();
        if (v instanceof Number || v instanceof Boolean || v instanceof String) return String.valueOf(v);
        // the nested entity (the project back-link, the paragraph stub) — the id form,
        // the ENTITY name (the wrapper spelling with the hash is noise that fakes a
        // diff on identical records — the loaded wrappers differ per load)
        final String nested = renderNestedEntity(v);
        if (nested != null) {
            return nested;
        }
        return String.valueOf(v);
    }

    private static String renderNestedEntity(final Object reference) {
        // THE UNWRAP FIRST (the cold-read rule, the same as the record side): the
        // reference arrives as the generated wrapper — the id and the entity class
        // live on the DELEGATE; the wrapper spelling (ProjectEntry_afd4a740...) is
        // noise that faked a diff on identical records (the wrappers differ per
        // load). The stable form = EntitySimpleName#id.
        try {
            final Object entity = io.github.xdstorage.utils.XdStorageObjectUtils
                    .getWrappedObjectOrSameObject(reference);
            if (entity == null || entity.getClass().getName().startsWith("java.")) {
                return null;
            }
            for (final Field f : entity.getClass().getDeclaredFields()) {
                if (f.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageObjectId.class)) {
                    f.setAccessible(true);
                    return entity.getClass().getSimpleName() + "#" + f.get(entity);
                }
            }
        } catch (final Exception ignored) {
        }
        return null;
    }

    private static List<FieldChange> fieldChanges(final Map<String, String> a, final Map<String, String> b) {
        final List<FieldChange> changes = new ArrayList<>();
        final Set<String> fields = new TreeSet<>();
        fields.addAll(a.keySet());
        fields.addAll(b.keySet());
        for (final String f : fields) {
            final String was = a.getOrDefault(f, "");
            final String now = b.getOrDefault(f, "");
            if (!was.equals(now)) {
                changes.add(new FieldChange(f, was, now));
            }
        }
        return changes;
    }

    private static Set<String> declaredClasses(final String folder) throws Exception {
        final Set<String> out = new TreeSet<>();
        final Map<String, Object> model = io.github.xdstorage.agent.XdAgentStore
                .describe(java.nio.file.Paths.get(folder));
        if (model != null && model.get("classes") instanceof Iterable) {
            for (final Object entry : (Iterable<?>) model.get("classes")) {
                if (entry instanceof Map) {
                    final Object fqcn = ((Map<?, ?>) entry).get("class");
                    if (fqcn instanceof String) {
                        out.add(fqcn.toString());
                    }
                }
            }
        }
        return out;
    }

    private static Object idOf(final Object entityRecord) {
        try {
            for (final Field f : entityRecord.getClass().getDeclaredFields()) {
                if (f.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageObjectId.class)) {
                    f.setAccessible(true);
                    final Object v = f.get(entityRecord);
                    return v instanceof Number ? ((Number) v).longValue() : v;
                }
            }
        } catch (final Exception ignored) {
        }
        return null;
    }

    private static String cap(final String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    // ── PRINTERS ────────────────────────────────────────────────────────────────

    private static void printConsole(final Result r, final PrintStream out) {
        if (r.identical()) {
            out.println("data-diff: IDENTICAL (no record differences in the common classes)");
            return;
        }
        out.println("data-diff: +"+r.added+" −"+r.removed+" ~"+r.changed);
        for (final Map.Entry<String, List<RecordDiff>> e : r.byClass.entrySet()) {
            int a = 0, rm = 0, ch = 0;
            for (final RecordDiff d : e.getValue()) {
                if (d.kind == '+') a++; else if (d.kind == '−') rm++; else ch++;
            }
            final String shortName = e.getKey().substring(e.getKey().lastIndexOf('.') + 1);
            out.println(shortName + ": +" + a + " −" + rm + " ~" + ch);
            for (final RecordDiff d : e.getValue()) {
                if (d.kind != '~') continue;
                out.println("  ~ id=" + d.id);
                for (final FieldChange fc : d.fieldChanges) {
                    out.println("      " + fc.field + ": '" + head(fc.was, 40) + "' → '" + head(fc.now, 40) + "'");
                }
            }
        }
    }

    private static void printMarkdown(final Result r, final PrintStream out) {
        if (r.identical()) {
            out.println("data-diff: IDENTICAL");
            return;
        }
        out.println("# data-diff: +" + r.added + " −" + r.removed + " ~" + r.changed + "\n");
        for (final Map.Entry<String, List<RecordDiff>> e : r.byClass.entrySet()) {
            final String shortName = e.getKey().substring(e.getKey().lastIndexOf('.') + 1);
            out.println("## " + shortName + "\n");
            out.println("| id | kind | field | was | now |");
            out.println("|---|---|---|---|---|");
            for (final RecordDiff d : e.getValue()) {
                if (d.kind == '+') {
                    // the added record = every field in the now column (the slug/title
                    // must be visible — an id alone does not identify a record)
                    for (final Map.Entry<String, String> f : d.bFields.entrySet()) {
                        out.println("| " + d.id + " | + | " + f.getKey() + " | — | " + md(f.getValue()) + " |");
                    }
                    continue;
                }
                if (d.kind == '−') {
                    for (final Map.Entry<String, String> f : d.aFields.entrySet()) {
                        out.println("| " + d.id + " | − | " + f.getKey() + " | " + md(f.getValue()) + " | — |");
                    }
                    continue;
                }
                for (final FieldChange fc : d.fieldChanges) {
                    out.println("| " + d.id + " | ~ | " + fc.field + " | " + md(fc.was) + " | " + md(fc.now) + " |");
                }
            }
            out.println();
        }
    }

    private static String md(final String v) {
        final String head = head(v, 60);
        return head.replace("|", "\\|").replace("\n", "␤");
    }

    private static String head(final String v, final int max) {
        final String s = v == null ? "" : v.replace("\n", "␤");
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
