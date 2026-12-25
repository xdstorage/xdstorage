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

package io.github.xdstorage.serialization.yaml;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;

/**
 * High-performance line-oriented, lock-free tokenizer for the engine's tab-indented
 * YAML dialect. Each physical line becomes one {@link YamlLineToken} carrying its tab
 * nesting level, key, raw value and list-item flag; blank lines and {@code #} comment
 * lines are skipped — except the S-1 EOF sentinel, which is returned as a level-0 token
 * so the high-level reader can distinguish a clean end of file from a truncation. A
 * one-token look-ahead buffer ({@code peekToken}) backs the recursive-descent readers.
 *
 * <p>Thread-safety: an instance is confined to the reader that created it and is not
 * safe for concurrent use. Engine-internal — not part of the public API.</p>
 */
public class XdStorageYamlTokenizer {

    /**
     * S-1: последний маркер файла, который райтер ставит после корневого блока.
     * Его отсутствие = файл обрезан (сбой/внешнее вмешательство) — ридер обязан
     * отказать в загрузке, а не молча отдать частичную базу.
     * Формат — строка комментария: старые версии движка (и любые YAML-читатели)
     * пропускают ее безвредно.
     */
    public static final String EOF_SENTINEL_LINE = "# xdstorage-eof";

    /** The sentinel's token key: the level-0 pseudo-token returned by this tokenizer
     * when {@link #EOF_SENTINEL_LINE} is read, letting the high-level reader detect a
     * clean EOF explicitly. */
    public static final String EOF_SENTINEL_KEY = "xdstorage-eof";

    /**
     * WAL (docs/tasks/2.2.0/06): the prefix of the BATCH TRAILER — a comment line a commit
     * journal writes immediately before its sentinel, naming the commit serial and the
     * transaction the batch belongs to ({@code # xdstorage-meta serial=17 tx=<id>}). It is a
     * comment on purpose: a reader that predates it skips the line and still finds the plain
     * sentinel, so a journal written by this version replays under an older one unchanged.
     * The tokenizer attaches it to the sentinel token's {@code value}.
     */
    public static final String TRAILER_PREFIX = "# xdstorage-meta ";

    private final BufferedReader reader;

    // Внутренний буфер для реализации заглядывания вперёд (Look-Ahead Barrier)
    private YamlLineToken peekedToken = null;

    /** The trailer line read last, when nothing but blank and comment lines followed it. */
    private String pendingTrailer = null;

    // ============ CANYAML (docs/tasks/2.2.0/53): the indent style, per FILE ============
    // A file is ONE style: TAB (the ≤2.1.x legacy) or SPACE (the canonical 2.2.0+, the
    // width detected from the file's first indented line — the engine writes two, a
    // standard agent toolchain writes its own uniform width). A later line of the other
    // style, or a non-multiple width, refuses LOUDLY naming the line number — guessing
    // the ambiguity is unsound (the misnesting would corrupt the structure silently).
    private static final int STYLE_UNDETECTED = 0;
    private static final int STYLE_TAB = 1;
    private static final int STYLE_SPACE = 2;

    private int indentStyle = STYLE_UNDETECTED;
    private int spaceIndentWidth = 2;
    private int lineNumber = 0;

    /**
     * Creates the tokenizer over the given stream, wrapping a non-buffered reader into a
     * {@code BufferedReader} for line reads.
     *
     * @param reader the character stream of the resource file to tokenize
     */
    public XdStorageYamlTokenizer(final Reader reader) {
        this.reader = (reader instanceof BufferedReader) ?
                (BufferedReader) reader : new BufferedReader(reader);
    }

    /**
     * Позволяет высокоуровневому демаршаллеру заглянуть на один токен вперёд,
     * не извлекая его физически из конвейера чтения. Ключевой элемент рекурсивного спуска!
     *
     * @return the next token without consuming it ({@code null} at end of file); repeated
     *         calls return the same buffered token until {@link #nextToken()} is used
     * @throws IOException when the underlying stream cannot be read
     */
    public YamlLineToken peekToken() throws IOException {
        if (peekedToken == null) {
            peekedToken = readNextTokenFromServerStream();
        }
        return peekedToken;
    }

    /**
     * Потребляет и возвращает следующий валидный токен из YAML-файла.
     * Если перед этим вызывался peekToken(), бесшовно отдаёт объект из буфера.
     *
     * @return the consumed next token ({@code null} at end of file)
     * @throws IOException when the underlying stream cannot be read
     */
    public YamlLineToken nextToken() throws IOException {
        if (peekedToken != null) {
            YamlLineToken res = peekedToken;
            peekedToken = null; // Очищаем буфер заглядывания
            return res;
        }
        return readNextTokenFromServerStream();
    }

    /**
     * Внутренний прямолинейный алгоритм посимвольного подсчёта табуляций и сплита строк.
     */
    private YamlLineToken readNextTokenFromServerStream() throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            // 1. Мгновенно отсекаем пустые строки и комментарии СУБД
            // (task 25 PARSEALLOC: trimOnce — the String.trim result with no copy when the
            // line is already clean; this branch is the rare comment/sentinel path)
            final String trimmed = trimOnce(line);
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("#")) {
                // S-1: сентинел конца файла НЕ пропускается — возвращается как токен уровня 0,
                // чтобы высокий ридер мог отличить честный конец файла от обрыва
                if (EOF_SENTINEL_LINE.equals(trimmed)) {
                    return sentinelToken(pendingTrailer);
                }
                // WAL (task 06): the enriched spelling on the sentinel line itself — read, never
                // written by this version (the trailer line is the forward-safe form)
                if (trimmed.startsWith(EOF_SENTINEL_LINE + " ")) {
                    return sentinelToken(trimmed.substring(EOF_SENTINEL_LINE.length()).trim());
                }
                if (trimmed.startsWith(TRAILER_PREFIX)) {
                    pendingTrailer = trimmed.substring(TRAILER_PREFIX.length()).trim();
                }
                continue;
            }
            pendingTrailer = null;   // a content line ends the trailer's reach

            // 2-3. CANYAML (docs/tasks/2.2.0/53): THE INDENT — the style detected from the
            // file's first indented line; the level computed per the style. A tab prefix
            // after a space-detected file (or vice versa), a tab+space mix on one line, or
            // a non-multiple space width refuses LOUDLY with the line number (the
            // ambiguity is unsound to guess — the misnesting would corrupt the structure
            // silently). The key/value bounds logic below is the task-25 form unchanged.
            lineNumber++;
            int tabs = 0;
            while (tabs < line.length() && line.charAt(tabs) == '\t') {
                tabs++;
            }
            int spaces = 0;
            while (tabs + spaces < line.length() && line.charAt(tabs + spaces) == ' ') {
                spaces++;
            }
            if (tabs > 0 && spaces > 0) {
                throw new io.github.xdstorage.exceptions.XdStorageIOException("MIXED INDENT: the line "
                        + lineNumber + " indents with BOTH a tab and spaces — the file must be one style"
                        + " throughout (the canonical form is spaces; the legacy form is tabs)");
            }
            final int level;
            int start;
            if (tabs > 0) {
                if (indentStyle == STYLE_SPACE) {
                    throw new io.github.xdstorage.exceptions.XdStorageIOException("MIXED INDENT: the line "
                            + lineNumber + " indents with a TAB while the file's first indented line used"
                            + " SPACES — the file must be one style throughout");
                }
                if (indentStyle == STYLE_UNDETECTED) {
                    indentStyle = STYLE_TAB;
                }
                level = tabs;
                start = tabs + spaces;
            } else if (spaces > 0) {
                if (indentStyle == STYLE_TAB) {
                    throw new io.github.xdstorage.exceptions.XdStorageIOException("MIXED INDENT: the line "
                            + lineNumber + " indents with SPACES while the file's first indented line used"
                            + " TABS — the file must be one style throughout");
                }
                if (indentStyle == STYLE_UNDETECTED) {
                    indentStyle = STYLE_SPACE;
                    spaceIndentWidth = spaces;
                }
                if (spaces % spaceIndentWidth != 0) {
                    throw new io.github.xdstorage.exceptions.XdStorageIOException("MIXED INDENT: the line "
                            + lineNumber + " indents with " + spaces + " spaces — not a multiple of the"
                            + " file's indent width " + spaceIndentWidth);
                }
                level = spaces / spaceIndentWidth;
                start = spaces;
            } else {
                level = 0;
                start = 0;
            }
            int end = line.length();
            while (end > start && line.charAt(end - 1) <= ' ') {
                end--;
            }

            // 4. Детектируем и вырезаем маркер элемента коллекции "- "
            boolean isListItem = start + 1 < end && line.charAt(start) == '-' && line.charAt(start + 1) == ' ';
            if (isListItem) {
                start += 2;
                while (start < end && line.charAt(start) <= ' ') {
                    start++;
                }
            }

            // 5. Разрезаем чистую строку по первому символу двоеточия ':'
            int colonIdx = -1;
            for (int i = start; i < end; i++) {
                if (line.charAt(i) == ':') {
                    colonIdx = i;
                    break;
                }
            }
            String key;
            String value = null;

            if (colonIdx != -1) {
                key = trimmedRange(line, start, colonIdx);
                String rawValue = trimmedRange(line, colonIdx + 1, end);
                if (!rawValue.isEmpty()) {
                    value = parseRawValue(rawValue);
                }
            } else {
                // Если двоеточия нет, это может быть плоский скалярный элемент коллекции (например, "- null")
                if (isListItem) {
                    final String scalar = line.substring(start, end);
                    value = parseRawValue(scalar);
                    key = value == null ? scalar : null;
                } else {
                    key = line.substring(start, end);
                }
            }

            return new YamlLineToken(level, key, value, isListItem);
        }
        return null; // Конец файла (EOF)
    }

    /** The same result {@code s.trim()} returns, without the copy when already clean. */
    private static String trimOnce(final String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && s.charAt(end - 1) <= ' ') {
            end--;
        }
        return start == 0 && end == s.length() ? s : s.substring(start, end);
    }

    /** {@code s.substring(from, to).trim()} with the bounds computed first — at most one
     * allocation, none reused when the range is already clean (the hot per-line path). */
    private static String trimmedRange(final String line, int from, int to) {
        while (from < to && line.charAt(from) <= ' ') {
            from++;
        }
        while (to > from && line.charAt(to - 1) <= ' ') {
            to--;
        }
        return line.substring(from, to);
    }

    /** The sentinel pseudo-token; {@code trailer} is the batch trailer before it, when there is one. */
    private static YamlLineToken sentinelToken(final String trailer) {
        return new YamlLineToken(0, EOF_SENTINEL_KEY, trailer == null || trailer.isEmpty() ? null : trailer, false);
    }

    /**
     * After a parse failure: what the rest of the stream still holds, counted on the RAW lines
     * (nothing is tokenized, so a second bad value cannot mask the first). The buffered
     * look-ahead token counts first. Used to tell a torn tail from a corruption in the middle
     * of a journal: a sentinel further on means later batches exist.
     *
     * @return the record starts ({@code - record} lines), the EOF sentinels — the first of
     *         them closes the batch the failure sits in — and the first batch trailer further on
     * @throws IOException when the underlying stream cannot be read
     */
    public Remainder scanRemainder() throws IOException {
        int records = 0;
        int sentinels = 0;
        String trailer = null;
        final YamlLineToken buffered = peekedToken;
        peekedToken = null;
        if (buffered != null) {
            if (EOF_SENTINEL_KEY.equals(buffered.key)) {
                sentinels++;
            } else if (buffered.level == 0 && buffered.isListItem) {
                records++;
            }
        }
        String line;
        while ((line = reader.readLine()) != null) {
            final String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            final boolean sentinel = trimmed.equals(EOF_SENTINEL_LINE)
                    || trimmed.startsWith(EOF_SENTINEL_LINE + " ");
            if (sentinel) {
                sentinels++;
            } else if (trimmed.startsWith(TRAILER_PREFIX)) {
                if (trailer == null) {
                    trailer = trimmed.substring(TRAILER_PREFIX.length()).trim();
                }
            } else if (trimmed.startsWith("#")) {
                continue;
            } else if (line.startsWith("- ")) {
                records++;   // a record start sits at level 0
            }
        }
        return new Remainder(records, sentinels, trailer);
    }

    /**
     * 36 MCPWRITE: THE RECOVERY RESYNC — the raw-line skip to the next EOF sentinel
     * after a record-body parse failure. Returns the number of skipped source lines
     * (the diagnostic estimate of the lost fragment), 0 when the stream ends before
     * any sentinel (the true torn tail). The next {@link #nextToken()} call serves
     * the token AFTER the sentinel: the later complete batches replay normally.
      * @throws java.io.IOException if the underlying stream read fails
      * @return the resync to sentinel
     */
    public int resyncToSentinel() throws IOException {
        int skipped = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            skipped++;
            final String trimmed = line.trim();
            if (trimmed.equals(EOF_SENTINEL_LINE) || trimmed.startsWith(EOF_SENTINEL_LINE + " ")) {
                return skipped;
            }
        }
        // THE TRUE TORN TAIL: the stream ended before any sentinel — the caller's
        // contract keys on 0 (the skipped-line count would mask the torn tail as a
        // skipped closed batch and route it to the refuse+heal instead of the honest
        // discard; 36 MCPWRITE, the morning root cause).
        return 0;
    }

    /** What a {@link #scanRemainder()} found after a parse failure. */
    public static final class Remainder {
        /** Record starts ({@code - record} lines) left in the stream. */
        public final int records;
        /** EOF sentinels left in the stream; at least one means the damaged batch is closed. */
        public final int sentinels;
        /** The first batch trailer further on, or {@code null} when none precedes a sentinel. */
        public final String trailer;

        Remainder(final int records, final int sentinels, final String trailer) {
            this.records = records;
            this.sentinels = sentinels;
            this.trailer = trailer;
        }
    }

    /**
     * По канону нашего соглашения: распаковывает одинарные кавычки '' -> '
     * и распознает явные маркеры пустых значений.
     */
    private String parseRawValue(final String rawValue) {
        if ("null".equals(rawValue) || "~".equals(rawValue)) {
            return null;
        }
        if (rawValue.charAt(0) == '"') {
            // YAMLSTR (docs/tasks/2.2.0/40): the line-safe scalar form — only a string WITH a
            // line break is written double-quoted; no earlier version wrote a value that
            // starts with a double quote, so the form is recognized by its first character.
            if (rawValue.length() < 2 || rawValue.charAt(rawValue.length() - 1) != '"') {
                throw new io.github.xdstorage.exceptions.XdStorageIOException("an unterminated double-quoted scalar "
                        + "(corrupt or hand-edited value): " + rawValue);
            }
            return XdStorageYamlScalar.unescapeDoubleQuoted(rawValue.substring(1, rawValue.length() - 1));
        }
        // Распаковка одинарных кавычек по твоему алгоритму без прикрас
        // (task 25 PARSEALLOC: the literal replace — replaceAll compiled a Pattern PER
        // SCALAR here; the results are identical for this metachar-free pattern)
        if (rawValue.startsWith("'") && rawValue.endsWith("'") && rawValue.length() >= 2) {
            String content = rawValue.substring(1, rawValue.length() - 1);
            return content.replace("''", "'");
        }
        return rawValue;
    }
}
