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

import java.io.IOException;
import java.io.Writer;

/**
 * The write-side counterpart of {@link XdStorageYamlTokenizer}: a tiny state machine
 * over a character stream that emits the engine's canonical YAML (CANYAML,
 * docs/tasks/2.2.0/53). It tracks the current nesting level and prints the SPACE
 * indent — two spaces per level, the canonical width — after every line break, so
 * callers can interleave {@code writeKey}/{@code writeScalar}/{@code openBlock}/
 * {@code closeBlock} without ever formatting indentation themselves. The line endings
 * are LF (the canonical form; the ≤2.1.x folders carry CRLF and read as-is — the
 * reader is line-ending-agnostic). Every resource file and journal append in the YAML
 * path is produced through this emitter, always terminated by the S-1 EOF sentinel
 * ({@link #writeEofSentinel()}).
 *
 * <p>Thread-safety: an instance is confined to the writer that created it and is not
 * safe for concurrent use. Engine-internal — not part of the public API.</p>
 */

/** CANYAML: the canonical space-indent width (two spaces per nesting level). */
public class XdStorageYamlEmitter {
    private final Writer writer;
    private int currentLevel = 0;
    private boolean isNewLine = true;
    /** WRITEATTR (docs/tasks/2.2.0/64): the cached indent strings per level — the
     * indent() loop appended "  " per level per line (the profile: 11.2% of the fk_on
     * cascadeSave CPU = the writer.append calls in the loop). The cache = one append
     * of the pre-built string per line. The array grows lazily with the level. */
    private final java.util.List<String> indentCache = new java.util.ArrayList<>();
    {
        indentCache.add("");   // level 0 = no indent
    }

    /**
     * Creates an emitter over the given character stream.
     *
     * @param writer the target stream of the resource file being written
     */
    public XdStorageYamlEmitter(Writer writer) {
        this.writer = writer;
    }

    /**
     * Пишет канонический перенос строки LF и выставляет флаг ожидания отступов.
     *
     * @throws IOException when the underlying writer fails
     */
    public void newLine() throws IOException {
        writer.append('\n');
        isNewLine = true;
    }

    /**
     * Внутренний fail-safe метод. Если взведен флаг новой строки,
     * печатает currentLevel канонических отступов (два пробела на ярус) и сбрасывает флаг.
     */
    private void indent() throws IOException {
        if (isNewLine) {
            while (indentCache.size() <= currentLevel) {
                indentCache.add(indentCache.get(indentCache.size() - 1) + "  ");
            }
            writer.append(indentCache.get(currentLevel));
            isNewLine = false;
        }
    }

    /**
     * Печатает имя свойства (ключ) с учетом текущего отступа яруса.
     *
     * @param key the property name to print, followed by {@code ": "}
     * @throws IOException when the underlying writer fails
     */
    public void writeKey(String key) throws IOException {
        indent();
        writer.append(key).append(": ");
    }

    /**
     * Печатает атомарное значение (число, строку в кавычках) и сразу завершает строку.
     *
     * @param value the already encoded scalar to print verbatim
     * @throws IOException when the underlying writer fails
     */
    public void writeScalar(String value) throws IOException {
        indent();
        writer.append(value);
        newLine();
    }

    /** PERF (task 2.4.0/13): the quoted scalar = the writers' hottest string
     *  assembly (the implicit StringBuilder ladder per call). The three direct
     *  appends = no builder at all.
     *
     * @param value the scalar value to write wrapped in the single quotes
     * @throws IOException when the underlying writer fails
     */
    public void writeQuotedScalar(String value) throws IOException {
        indent();
        writer.append('\'');
        writer.append(value);
        writer.append('\'');
        newLine();
    }

    /**
     * Открывает новый структурный блок (object:, collection: и т.д.),
     * печатает его имя и увеличивает внутренний уровень отступа на 1.
     *
     * @param blockName the block key to print (without the trailing colon)
     * @throws IOException when the underlying writer fails
     */
    public void openBlock(String blockName) throws IOException {
        indent();
        writer.append(blockName).append(":");
        newLine();
        currentLevel++;
    }

    /**
     * Закрывает структурный блок, fail-safe уменьшая уровень отступа на 1.
     */
    public void closeBlock() {
        if (currentLevel > 0) {
            currentLevel--;
        }
    }

    /**
     * S-1: ставит сентинел конца файла (после закрытия корневого блока).
     * Строка-комментарий: старые ридеры пропускают ее, новый ридер требует.
     *
     * @throws IOException when the underlying writer fails
     */
    public void writeEofSentinel() throws IOException {
        writeEofSentinel(null);
    }

    /**
     * S-1 sentinel preceded by the BATCH TRAILER (WAL, docs/tasks/2.2.0/06): a comment line
     * naming the commit serial and the transaction of the batch just written. The sentinel
     * line itself stays the plain one, so a reader that predates the trailer skips the extra
     * line and still sees the sentinel.
     *
     * @param trailer the trailer text after {@link XdStorageYamlTokenizer#TRAILER_PREFIX}
     *                ({@code serial=17 tx=<id>}), or {@code null} for a bare sentinel
     * @throws IOException when the underlying writer fails
     */
    public void writeEofSentinel(final String trailer) throws IOException {
        writer.append('\n');
        if (trailer != null && !trailer.isEmpty()) {
            writer.append(XdStorageYamlTokenizer.TRAILER_PREFIX).append(trailer).append('\n');
        }
        writer.append(XdStorageYamlTokenizer.EOF_SENTINEL_LINE).append('\n');
    }
}
