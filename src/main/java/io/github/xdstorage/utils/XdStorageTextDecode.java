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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * UTF8COLD (docs/tasks/2.2.0/63): the text-file decode with the ASCII fast path.
 *
 * <p>The end-of-train matrix (task 27) attributed <strong>45–58% of the cold-load
 * wall</strong> to the UTF-8 charset decode ({@code UTF_8$Decoder.decodeArrayLoop}) —
 * the intrinsic floor of the human-readable format once the neighbors (the syscalls,
 * the regex scalars) were eliminated by tasks 24/25. The task-63 bulk-decode A/B
 * proved the CHUNKING is irrelevant (the whole-file decode = the streamed decode,
 * 85 vs 84 rounds); the decode WORK itself is the cost. This helper attacks the work:
 * a byte range containing no byte ≥ 0x80 decodes identically in ISO-8859-1 and UTF-8
 * (ASCII is the common prefix of both charsets), and the single-byte decode — on the
 * compact-string JVMs a bulk byte-array copy — is a multiple cheaper than the UTF-8
 * per-byte continuation state machine. Every UTF-8 lead/continuation byte is ≥ 0x80,
 * so the pre-scan cannot mis-route a multi-byte sequence: any non-ASCII byte sends the
 * WHOLE payload down the standard UTF-8 decode (the mixed files pay the scan and keep
 * the exact current semantics).</p>
 *
 * <p><strong>The read-semantics border: nothing changes observable.</strong> For every
 * byte array {@code decodeFileText(b)} equals {@code new String(b, UTF_8)} — pinned by
 * the fuzz pin {@code XdStorageTextDecodePinTest}; the engine read paths only swap the
 * reader chain for this decode.</p>
 */
public final class XdStorageTextDecode {

    private XdStorageTextDecode() {
    }

    /**
     * Decodes the file's raw bytes exactly as UTF-8 would, taking the single-byte fast
     * path for the pure-ASCII payloads.
     *
     * @param bytes the file's full content (never {@code null})
     * @return the string the UTF-8 decode of {@code bytes} yields
     */
    public static String decodeFileText(final byte[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] < 0) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    /**
     * Opens the file's text as a buffered reader over the fast-decoded whole content.
     * The call reads the file fully into memory first (the transient footprint = the
     * byte array plus the decoded string; the engine's resource files are
     * fragment-size bounded) — in exchange the charset pass runs once, on the cheap
     * path for the ASCII files. The drop-in replacement for the
     * {@code new BufferedReader(new InputStreamReader(new FileInputStream(f), UTF_8))}
     * chain: every downstream consumer (the tokenizers, {@code readLine()}) keeps its
     * contract.
     *
     * @param file the text file to open
     * @return a buffered reader over the file's decoded text (the UTF-8 semantics)
     * @throws IOException when the file cannot be read
     */
    public static BufferedReader openTextReader(final File file) throws IOException {
        return new BufferedReader(new StringReader(decodeFileText(Files.readAllBytes(file.toPath()))));
    }
}
