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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UTF8COLD (docs/tasks/2.2.0/63): the pins of the ASCII fast-path decode. THE CONTRACT:
 * {@code XdStorageTextDecode.decodeFileText(b)} equals {@code new String(b, UTF_8)} for
 * EVERY byte array — the fast path is an optimization of the decode work, never a
 * semantics change. The read paths (the data resources, the index resources, the
 * journals, the verifier) swap their reader chains for this decode; these pins hold
 * the border.
 */
@DisplayName("UTF8COLD: fast-path декод = UTF-8 декод для всех входов — граница семантики чтения")
public class XdStorageTextDecodePinTest {

    private static void assertUtf8Equal(final byte[] bytes, final String what) {
        final String expected = new String(bytes, StandardCharsets.UTF_8);
        assertEquals(expected, XdStorageTextDecode.decodeFileText(bytes), what);
    }

    @Test
    @DisplayName("детерминированный фазз: чистые ASCII, мультибайтные UTF-8, смеси, границы 0x7F/0x80, пустой")
    public void decodeEquivalence_TheDeterministicFuzz() {
        // the boundaries: empty, lone 0x7F (the last ASCII), lone 0x80 (the first lead)
        assertUtf8Equal(new byte[0], "the empty payload");
        assertUtf8Equal(new byte[]{0x7F}, "the last ASCII byte");
        assertUtf8Equal(new byte[]{(byte) 0x80}, "the first UTF-8 continuation/lead byte");
        assertUtf8Equal(new byte[]{'a', 0x7F, 'b'}, "the pure-ASCII run with the 0x7F boundary");
        assertUtf8Equal(new byte[]{'a', (byte) 0xC3, (byte) 0xA9, 'b'}, "the 2-byte é form");
        assertUtf8Equal(new byte[]{'x', (byte) 0xE2, (byte) 0x82, (byte) 0xAC, 'y'}, "the 3-byte € form");
        assertUtf8Equal(new byte[]{'x', (byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80, 'y'}, "the 4-byte form");
        assertUtf8Equal(new byte[]{'a', 'b', (byte) 0xD0, (byte) 0x90, 'c'}, "the ASCII prefix + Cyrillic А");
        assertUtf8Equal(new byte[]{(byte) 0xD0, (byte) 0x90, 'a', 'b'}, "the Cyrillic prefix + ASCII");
        assertUtf8Equal(new byte[]{'\n', '\t', ' ', ':'}, "the YAML structure bytes");

        // the deterministic fuzz: every seed's arrays — ASCII, multi-byte, mixed
        final Random random = new Random(20261205L);
        for (int seedCase = 0; seedCase < 500; seedCase++) {
            final int length = random.nextInt(64);
            final byte[] bytes = new byte[length];
            for (int i = 0; i < length; i++) {
                final int pick = random.nextInt(10);
                if (pick < 6) {
                    bytes[i] = (byte) (' ' + random.nextInt(95)); // the printable ASCII
                } else if (pick < 8) {
                    bytes[i] = (byte) (0xC0 + random.nextInt(0x20)); // a UTF-8 lead
                } else {
                    bytes[i] = (byte) (0x80 + random.nextInt(0x40)); // a continuation
                }
            }
            // the leads need continuations to stay valid UTF-8 — the invalid sequences
            // still must decode the SAME way on both paths (the replacement chars);
            // append a continuation after every lead to cover the valid forms too
            for (int i = 0; i < length; i++) {
                if ((bytes[i] & 0xFF) >= 0xC0 && i + 1 < length && random.nextBoolean()) {
                    bytes[i + 1] = (byte) (0x80 + random.nextInt(0x40));
                }
            }
            assertUtf8Equal(bytes, "the fuzz case #" + seedCase + " len=" + length
                    + " bytes=" + Arrays.toString(bytes));
        }
    }

    @Test
    @DisplayName("ASCII-файл: скан не находит ≥0x80 → весь файл идёт fast-путём (та же строка)")
    public void pureAsciiFile_TakesTheFastPath_TheSameString() throws IOException {
        final File file = File.createTempFile("utf8cold-ascii", ".yaml");
        try {
            final String content = "class: 'Note'\nfields:\n  - field:\n    name: 'title'\n    value: 'hello_42'\n";
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
            final String decoded = XdStorageTextDecode.decodeFileText(Files.readAllBytes(file.toPath()));
            assertEquals(content, decoded, "the ASCII file decodes to the identical string");
        } finally {
            file.delete();
        }
    }

    @Test
    @DisplayName("файл с кириллицей: один ≥0x80 байт уводит ВЕСЬ файл в UTF-8 — строки идентичны")
    public void nonAsciiFile_FallsBackToUtf8_TheIdenticalString() throws IOException {
        final File file = File.createTempFile("utf8cold-cyr", ".yaml");
        try {
            final String content = "title: 'Привет'\ncount: 42\n";
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
            final byte[] raw = Files.readAllBytes(file.toPath());
            assertTrue(raw.length > content.length(), "the Cyrillic makes the file multi-byte");
            assertEquals(new String(raw, StandardCharsets.UTF_8),
                    XdStorageTextDecode.decodeFileText(raw), "the mixed file = the UTF-8 decode");
        } finally {
            file.delete();
        }
    }
}
