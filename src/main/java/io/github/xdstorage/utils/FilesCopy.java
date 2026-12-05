/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The copy behind {@code IXdFileStorage.backupTo} (FP-5, docs/tasks/2.2.0/15).
 *
 * <p>Since PORTREL (docs/tasks/2.2.0/52) the recorded resource ids are STORAGE-RELATIVE —
 * they resolve against the folder actually opened — so a folder copied by plain file
 * operations (while closed) stands on its own by construction, and {@link #copyStorage}
 * is a plain tree copy for such folders (the prefix rewrite finds nothing to match).</p>
 *
 * <p>For a folder written by an earlier version the recorded values still carry the
 * open-time folder spelling verbatim — absolute, CWD-relative or a previously rewritten
 * prefix. 2.2.0 reads those through the tail cut (they resolve into whichever folder is
 * opened), but the on-disk strings would keep NAMING the original — that is what
 * {@link #copyStorage}'s rewrite is for now: a backup copy of a legacy folder gets its
 * recorded prefixes rewritten to the copy's own path, so the legacy strings never point
 * elsewhere and {@code verify()} stays clean of the {@code RECORDED PREFIX} warnings.</p>
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public final class FilesCopy {

    /** The folder lock's file — the one file of a storage that must not travel with a copy. */
    public static final String LOCK_FILE_NAME = XdStorageFolderLock.LOCK_FILE_NAME;

    private FilesCopy() {
    }

    /**
     * Copies a closed storage folder and makes the copy self-contained.
     *
     * @param source         the storage folder, closed
     * @param target         where the copy goes; created when absent, expected empty
     * @param recordedPrefix the folder path as the storage was given it — what its files name
     * @param ownPrefix      what the copy's files name instead: the target's absolute path
     * @return the number of files copied
     * @throws IOException when a file cannot be read or written
     */
    public static int copyStorage(final Path source, final Path target, final String recordedPrefix,
                                  final String ownPrefix) throws IOException {
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(source)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        int copied = 0;
        for (final Path file : files) {
            if (file.getFileName().toString().equals(LOCK_FILE_NAME)) {
                continue;
            }
            final Path into = target.resolve(source.relativize(file).toString());
            Files.createDirectories(into.getParent());
            final String name = file.getFileName().toString();
            if (name.endsWith(".yaml") || name.endsWith(".xml") || name.startsWith(".")) {
                Files.write(into, relocate(Files.readAllBytes(file), recordedPrefix, ownPrefix));
            } else {
                Files.copy(file, into);
            }
            copied++;
        }
        return copied;
    }

    /**
     * Rewrites the recorded folder prefix in the content of a resource file — UTF-8 text,
     * YAML or XML. The prefix is rewritten only where a path is written: directly after a
     * quote or the end of an XML tag, and directly before a path separator; in each of the
     * three spellings a path can take in those files (plain, single-quoted YAML with the
     * apostrophe doubled, XML with its five entities).
     *
     * @param content the file's bytes
     * @param from    the recorded prefix — the folder path as the storage was given it
     * @param to      the copy's own path
     * @return the rewritten bytes, or {@code content} itself when nothing was rewritten
     */
    static byte[] relocate(final byte[] content, final String from, final String to) {
        if (from.isEmpty()) {
            return content;
        }
        final String text = new String(content, StandardCharsets.UTF_8);
        final Set<String> forms = new LinkedHashSet<>();
        forms.add(from + "\n" + to);
        forms.add(yaml(from) + "\n" + yaml(to));
        forms.add(xml(from) + "\n" + xml(to));
        String result = text;
        for (final String form : forms) {
            final int cut = form.indexOf('\n');
            result = replacePaths(result, form.substring(0, cut), form.substring(cut + 1));
        }
        return result.equals(text) ? content : result.getBytes(StandardCharsets.UTF_8);
    }

    private static String replacePaths(final String text, final String from, final String to) {
        final StringBuilder out = new StringBuilder(text.length());
        int at = 0;
        while (true) {
            final int found = text.indexOf(from, at);
            if (found < 0) {
                return out.append(text, at, text.length()).toString();
            }
            final int after = found + from.length();
            final boolean pathStart = found == 0 || isDelimiter(text.charAt(found - 1));
            final boolean pathContinues = after < text.length()
                    && (text.charAt(after) == '/' || text.charAt(after) == '\\');
            if (pathStart && pathContinues) {
                out.append(text, at, found).append(to);
                at = after;
            } else {
                out.append(text, at, after);
                at = after;
            }
        }
    }

    private static boolean isDelimiter(final char before) {
        return before == '\'' || before == '"' || before == '>';
    }

    private static String yaml(final String path) {
        return path.replace("'", "''");
    }

    private static String xml(final String path) {
        return path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /**
     * Deletes a directory tree. Best effort: what cannot be deleted is left and not reported
     * — the callers use it to take back a half-written copy.
     *
     * @param root the directory to delete
     */
    public static void deleteRecursively(final Path root) {
        if (!Files.exists(root)) {
            return;
        }
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.forEach(files::add);
        } catch (final IOException ignored) {
            return;    // nothing to take back
        }
        files.sort(java.util.Comparator.reverseOrder());
        for (final Path file : files) {
            file.toFile().delete();
        }
    }
}
