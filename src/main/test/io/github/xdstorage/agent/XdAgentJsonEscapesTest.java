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

package io.github.xdstorage.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCPPROTO (docs/tasks/2.3.0/75), the parser edge met in the field: the house parser refused the
 * two-character escapes {@code \b} and {@code \f} of RFC 8259 §7. A note body carrying a form
 * feed (U+000C, pasted from a PDF) arrives from a client's encoder as {@code \f}, and the whole
 * message died with "the unknown JSON escape \f" - on the stdio server that is a request the
 * client never sees answered. The house writer never emits the two (it writes the control
 * characters as four-hex-digit escapes), so the round trip inside the engine was green and only
 * an outside encoder met it. Pinned at the parser: the short escapes decode, the long forms give
 * the same characters, the house writer's own text reads back, the writer gives every control
 * character of U+0000..U+001F its escape, and the incident shape keeps its id and its body.
 */
@DisplayName("75 MCPPROTO: экранирования \\b и \\f в JSON - парсятся")
class XdAgentJsonEscapesTest {

    @Test
    @DisplayName("Успешный парсинг: \\b - это U+0008, \\f - это U+000C")
    public void shortEscapesDecode() {
        assertEquals("\u0008", XdAgentJson.parse("\"\\b\""));
        assertEquals("\u000c", XdAgentJson.parse("\"\\f\""));
    }

    @Test
    @DisplayName("Инвариант: все семь коротких экранирований RFC 8259 в одной строке раскрываются")
    public void allSevenShortEscapesDecode() {
        assertEquals("\"\\/\b\f\n\r\t", XdAgentJson.parse("\"\\\"\\\\\\/\\b\\f\\n\\r\\t\""));
    }

    @Test
    @DisplayName("Инвариант: длинная форма \\u0008 и \\u000c даёт те же символы, что короткая")
    public void longFormsDecodeToTheSameCharacters() {
        assertEquals(XdAgentJson.parse("\"\\b\\f\""), XdAgentJson.parse("\"\\u0008\\u000c\""));
    }

    @Test
    @DisplayName("Инвариант: текст, записанный собственным toJson, читается обратно без потерь")
    public void theHouseWriterRoundTrips() {
        final String text = "page one\u000c page two\u0008 done\t quoted \" and slashed \\";
        assertEquals(text, XdAgentJson.parse(XdAgentJson.toJson(text)));
    }

    @Test
    @DisplayName("Инвариант: toJson экранирует все управляющие U+0000..U+001F - в исходящем JSON нет сырого символа")
    public void theWriterEscapesTheWholeControlRange() {
        final StringBuilder text = new StringBuilder("x");
        for (char control = 0; control < 0x20; control++) {
            text.append(control);
        }
        text.append("y");
        final String json = XdAgentJson.toJson(text.toString());
        for (int i = 0; i < json.length(); i++) {
            assertTrue(json.charAt(i) >= 0x20, "a raw control character in the written JSON at " + i);
        }
        assertEquals(text.toString(), XdAgentJson.parse(json));
    }

    @Test
    @DisplayName("Сценарий: тело заметки с переводом формы приходит как \\f - id и тело целы")
    public void theIncidentShapeKeepsTheIdAndTheBody() {
        final String line = "{\"jsonrpc\":\"2.0\",\"id\":91,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"memory_write\",\"arguments\":{"
                + "\"slug\":\"flipbook-order\",\"body\":\"before\\fafter\"}}}";
        final Map<?, ?> reply = (Map<?, ?>) XdAgentJson.parse(line);
        assertEquals(91L, ((Number) reply.get("id")).longValue());
        final Map<?, ?> params = (Map<?, ?>) reply.get("params");
        final Map<?, ?> arguments = (Map<?, ?>) params.get("arguments");
        assertEquals("before\fafter", arguments.get("body"));
    }

    @Test
    @DisplayName("Ошибка: неизвестное экранирование по-прежнему отказывает громко")
    public void anUnknownEscapeStillRefuses() {
        final IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> XdAgentJson.parse("\"\\x20\""));
        assertTrue(String.valueOf(refused.getMessage()).contains("the unknown JSON escape"),
                String.valueOf(refused.getMessage()));
    }
}
