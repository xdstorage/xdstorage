package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.MemoryEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * THE AGENT-MEMORY EXPERIMENT (feature/agent-memory, docs/tasks/2.3.0/30) — the one-shot
 * importer: the AI assistant's own memory directory (the markdown notes with the
 * frontmatter) into an XdStorage base. EXPERIMENT-INTERNAL: lives in the test tree, run
 * via the test classpath:
 *
 * <pre>
 *   mvn -f tools/xdstorage-tools test-compile
 *   java -cp "tools/xdstorage-tools/target/test-classes:tools/xdstorage-tools/target/classes:…" \
 *        io.github.xdstorage.tools.MemoryImportMain &lt;memory-dir&gt; &lt;target-folder&gt;
 * </pre>
 *
 * <p>The parse: the frontmatter between the two "---" lines (name, the folded
 * description, the metadata.type), the markdown body after; the [[links]] extracted
 * from the body. The import = ONE transaction (the bulk save), the engine generates
 * the ids.</p>
 */
public final class MemoryImportMain {

    private static final Pattern LINK = Pattern.compile("\\[\\[([a-z0-9-]+)]]");

    public static void main(final String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: MemoryImportMain <memory-dir> <target-folder>");
            System.exit(2);
        }
        final Path memoryDir = Paths.get(args[0]);
        final Path target = Paths.get(args[1]);
        if (!Files.isDirectory(memoryDir)) {
            System.err.println("no such memory dir: " + memoryDir);
            System.exit(2);
        }

        final List<MemoryEntry> entries = new ArrayList<>();
        try (final Stream<Path> files = Files.list(memoryDir)) {
            files.filter(f -> f.getFileName().toString().endsWith(".md"))
                    .filter(f -> !f.getFileName().toString().equals("MEMORY.md"))
                    .sorted()
                    .forEach(f -> {
                        try {
                            final MemoryEntry entry = parse(f);
                            if (entry != null) {
                                entries.add(entry);
                            }
                        } catch (final Exception parseFailure) {
                            System.err.println("skip " + f.getFileName() + ": " + parseFailure);
                        }
                    });
        }

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "agent-memory-import", target.toString(),
                XdStorageConfig.builder().daemonWorkerThreads(true).build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(120_000L);
            for (final MemoryEntry entry : entries) {
                storage.save(entry, tx);
            }
            storage.commitTransaction(tx);
            System.out.println("imported " + entries.size() + " memory entries into " + target);
        } finally {
            storage.shutdown();
        }
    }

    /** Parses one note file; MEMORY.md (the index) answers null. */
    static MemoryEntry parse(final Path file) throws IOException {
        final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        final String name = file.getFileName().toString();
        final String slug = name.substring(0, name.length() - 3); // without ".md"
        if (slug.equals("MEMORY")) {
            return null; // the index = derived, not a note
        }
        final Matcher front = Pattern.compile("^---\\n(.*?)\\n---\\n?(.*)$", java.util.regex.Pattern.DOTALL)
                .matcher(text);
        if (!front.matches()) {
            return entry(file, slug, "the note without the frontmatter", "project", text, List.of());
        }
        final Map<String, String> meta = flatFields(front.group(1));
        final String body = front.group(2).strip();
        final String type = meta.getOrDefault("type", "project");
        final List<String> links = new ArrayList<>();
        final Matcher linkMatcher = LINK.matcher(body);
        while (linkMatcher.find()) {
            final String targetSlug = linkMatcher.group(1);
            if (!links.contains(targetSlug)) {
                links.add(targetSlug);
            }
        }
        return entry(file, slug, meta.getOrDefault("description", ""), type, body, links);
    }

    private static MemoryEntry entry(final Path file, final String slug, final String description,
                                     final String type, final String body, final List<String> links) {
        final MemoryEntry e = new MemoryEntry();
        e.setSlug(slug);
        e.setDescription(description);
        e.setType(type);
        e.setBody(body);
        e.setLinks(links);
        // THE TAGS + THE PROVENANCE (AGENT-MEMORY v2): the type + the meaningful slug
        // segments as the facets ("memory" marks the note's origin), the author = the
        // assistant's own memory, the stamps = the note file's modification time
        final List<String> tags = new ArrayList<>();
        tags.add(type);
        tags.add("memory");
        for (final String segment : slug.split("-")) {
            // the noise filter: the common prefix (xdstore), the train/task numbers
            if (segment.length() >= 4 && !segment.matches("\\d+")
                    && !segment.equalsIgnoreCase("xdstore")
                    && !segment.equalsIgnoreCase("xdstorage")
                    && !tags.contains(segment.toLowerCase(java.util.Locale.ROOT))) {
                tags.add(segment.toLowerCase(java.util.Locale.ROOT));
            }
        }
        e.setTags(tags);
        try {
            final java.nio.file.attribute.FileTime mtime = Files.getLastModifiedTime(file);
            e.setCreated(java.time.LocalDateTime.ofInstant(mtime.toInstant(),
                    java.time.ZoneId.systemDefault()));
            e.setUpdated(e.getCreated());
        } catch (final Exception stampFailure) {
            // the stamps are best-effort
        }
        e.setAuthor("zcode-main");
        return e;
    }

    /** The flat frontmatter fields: the key: value lines; the folded values keep the
     *  indented continuation lines (joined with a space); the nested keys become
     *  "parent.child". */
    static Map<String, String> flatFields(final String frontmatter) {
        final Map<String, String> fields = new HashMap<>();
        String currentKey = null;
        for (final String line : frontmatter.split("\n", -1)) {
            if (line.isBlank()) {
                continue;
            }
            final boolean indented = line.startsWith(" ") || line.startsWith("\t");
            final int colon = line.indexOf(':');
            if (colon <= 0) {
                if (indented && currentKey != null) {
                    fields.put(currentKey, fields.get(currentKey) + " " + line.trim());
                }
                continue;
            }
            final String key = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (value.isEmpty()) {
                // the nested block or the folded value: the following indented lines fold in
                currentKey = key.contains(".") ? key : key;
                if (!key.contains(".")) {
                    fields.put(key, "");
                }
                continue;
            }
            value = value.startsWith("'") && value.endsWith("'") && value.length() >= 2
                    ? value.substring(1, value.length() - 1) : value;
            fields.put(key, value);
            currentKey = key;
        }
        // the metadata.type → type
        final String nestedType = fields.get("metadata.type");
        if (nestedType != null) {
            fields.put("type", nestedType);
        }
        return fields;
    }
}
