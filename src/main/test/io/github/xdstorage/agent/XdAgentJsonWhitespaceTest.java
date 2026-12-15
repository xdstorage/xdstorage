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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 43 SIDEWALL (docs/tasks/2.3.0/43-sidecar-write-throughput.md): the REGRESSION
 * GUARD for the JSON-spec whitespace tolerance. During the SIDEWALL round the
 * driver's spaced payloads were refused and the house parser was the suspect —
 * EXONERATED by this pin (the parser handles the spec whitespace: the spaces
 * after ':' and ',', the pretty-printed multi-line bodies). The pin stays so a
 * future parser rewrite cannot silently break the pretty-printed agent
 * payloads (the json.dumps default = the spaced separators — the common agent
 * shape).
 */
@DisplayName("44 JSONWS: the house JSON parser accepts the spec whitespace")
class XdAgentJsonWhitespaceTest {

    @Test
    @DisplayName("Пробелы после ':' и ',' в объекте — парсится")
    public void spacedObjectParses() {
        final Object parsed = XdAgentJson.parse("{\"a\": 1, \"b\": \"x\"}");
        assertNotNull(parsed);
        final Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals(1L, ((Number) map.get("a")).longValue());
        assertEquals("x", map.get("b"));
    }

    @Test
    @DisplayName("Пробелы после ',' в массиве — парсится")
    public void spacedArrayParses() {
        final Object parsed = XdAgentJson.parse("[\"x\", \"y\"]");
        assertNotNull(parsed);
        final List<?> list = (List<?>) parsed;
        assertEquals("x", list.get(0));
        assertEquals("y", list.get(1));
    }

    @Test
    @DisplayName("Реальная форма /write с пробелами (pretty-print) — парсится целиком")
    public void realWriteShapeWithSpacesParses() {
        final String pretty = "{\n  \"op\": \"save\",\n  \"class\": \"MemoryEntry\",\n"
                + "  \"fields\": {\n    \"slug\": \"pretty-note\",\n    \"body\": \"the body\"\n  }\n}";
        final Object parsed = XdAgentJson.parse(pretty);
        assertNotNull(parsed);
        final Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals("save", map.get("op"));
        final Map<?, ?> fields = (Map<?, ?>) map.get("fields");
        assertEquals("pretty-note", fields.get("slug"));
    }

    @Test
    @DisplayName("Вложенный объект со пробелами на каждом уровне — парсится")
    public void nestedSpacedParses() {
        final Object parsed = XdAgentJson.parse("{ \"outer\": { \"inner\": [ 1, 2 , { \"k\": \"v\" } ] } }");
        assertNotNull(parsed);
        final Map<?, ?> outer = (Map<?, ?>) ((Map<?, ?>) parsed).get("outer");
        final List<?> inner = (List<?>) outer.get("inner");
        assertEquals(3, inner.size());
        assertEquals("v", ((Map<?, ?>) inner.get(2)).get("k"));
    }
}
