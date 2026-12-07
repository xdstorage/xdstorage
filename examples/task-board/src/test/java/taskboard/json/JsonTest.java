package taskboard.json;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class JsonTest {

    /** An enum of this test: the writer spells an enum by its constant name. */
    private enum Status {
        OPEN
    }

    @Test
    void roundTripsEveryKindOfValue() {
        final Map<String, Object> document = new LinkedHashMap<>();
        document.put("text", "Задача \"№1\"\nsecond line");
        document.put("whole", 42L);
        document.put("negative", -7L);
        document.put("fraction", 1.5);
        document.put("exponent", 1000.0);
        document.put("yes", Boolean.TRUE);
        document.put("nothing", null);
        document.put("list", List.of(1L, "two", false));
        document.put("nested", Map.of("deep", "value", "deeper", List.of()));

        final Object read = Json.parse(Json.write(document));

        assertEquals(document, read);
        assertEquals(document, Json.parse(Json.write(document, true)));
    }

    @Test
    void keepsTheFieldOrder() {
        final Map<String, Object> document = new LinkedHashMap<>();
        document.put("z", 1);
        document.put("a", 2);
        document.put("m", 3);

        assertEquals("{\"z\":1,\"a\":2,\"m\":3}", Json.write(document));
        assertEquals(List.of("z", "a", "m"), new ArrayList<>(Json.castMap(Json.parse(Json.write(document))).keySet()));
    }

    @Test
    void writesTheCompactAndTheIndentedForm() {
        final Map<String, Object> document = new LinkedHashMap<>();
        document.put("id", 7L);
        document.put("tags", List.of("a", "b"));
        document.put("empty", Map.of());

        assertEquals("{\"id\":7,\"tags\":[\"a\",\"b\"],\"empty\":{}}", Json.write(document));
        assertEquals("{\n"
                + "  \"id\": 7,\n"
                + "  \"tags\": [\n"
                + "    \"a\",\n"
                + "    \"b\"\n"
                + "  ],\n"
                + "  \"empty\": {}\n"
                + "}", Json.write(document, true));
    }

    @Test
    void escapesWhatJsonRequires() {
        final String text = "\"\\\n\r\t\b\f\u0001é";

        assertEquals("\"\\\"\\\\\\n\\r\\t\\b\\f\\u0001é\"", Json.write(text));
        assertEquals(text, Json.parse(Json.write(text)));
    }

    @Test
    void readsTheEscapes() {
        assertEquals("AéЖ \" /", Json.parse("\"\\u0041\\u00e9\\u0416 \\\" \\/\""));
        assertEquals("\b\f\n\r\t", Json.parse("\"\\b\\f\\n\\r\\t\""));
        assertEquals("😀", Json.parse("\"\\ud83d\\ude00\""));
        assertEquals("", Json.parse("\"\""));
    }

    @Test
    void readsWholeNumbersAsLongAndTheRestAsDouble() {
        assertEquals(42L, Json.parse("42"));
        assertEquals(-7L, Json.parse("-7"));
        assertEquals(0L, Json.parse("-0"));
        assertEquals(Long.MAX_VALUE, Json.parse("9223372036854775807"));
        assertEquals(1.5, Json.parse("1.5"));
        assertEquals(0.5, Json.parse("0.5"));
        assertEquals(1000.0, Json.parse("1e3"));
        assertEquals(1000.0, Json.parse("1E+3"));
        assertEquals(-0.25, Json.parse("-2.5E-1"));
        // one past the long range is still a number, only not a long any more
        assertEquals(9.223372036854776E18, Json.parse("9223372036854775808"));
    }

    @Test
    void writesNumbersInTheirNotation() {
        assertEquals("[1,2,-3,3.5,1.0E-5,0.10,7]", Json.write(
                List.of(1, 2L, -3L, 3.5, 0.00001, new BigDecimal("0.10"), (byte) 7)));
        assertThrows(IllegalArgumentException.class, () -> Json.write(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Json.write(Float.POSITIVE_INFINITY));
    }

    @Test
    void writesEnumsArraysAndEmptyContainers() {
        assertEquals("{\"status\":\"OPEN\"}", Json.write(Map.of("status", Status.OPEN)));
        assertEquals("[\"a\",\"b\"]", Json.write(new String[] {"a", "b"}));
        assertEquals("[1,2]", Json.write(new int[] {1, 2}));
        assertEquals("{}", Json.write(new LinkedHashMap<String, Object>()));
        assertEquals("[]", Json.write(List.of()));
        assertEquals("null", Json.write(null));
    }

    @Test
    void refusesWhatIsNotJson() {
        final IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Json.write(Map.of("due", LocalDate.of(2026, 12, 6))));

        assertTrue(error.getMessage().contains("java.time.LocalDate"), error.getMessage());
    }

    @Test
    void plainCopiesAForeignStructureIntoJsonValues() {
        final Map<String, Object> foreign = new LinkedHashMap<>();
        foreign.put("path", LocalDate.of(2026, 12, 6));
        foreign.put("count", 3);
        foreign.put("rows", List.of(Map.of("name", "a", "amount", 1.5f)));
        foreign.put("text", "kept");
        foreign.put("nothing", null);

        final Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("path", "2026-12-06");
        expected.put("count", 3);
        expected.put("rows", List.of(Map.of("name", "a", "amount", 1.5)));
        expected.put("text", "kept");
        expected.put("nothing", null);
        assertEquals(expected, Json.plain(foreign));
        assertSame(foreign.get("text"), Json.plain(foreign.get("text")));
    }

    @Test
    void acceptsEveryJsonWhitespace() {
        assertEquals(List.of(1L, 2L, 3L), Json.parse(" [ 1 ,\n\t2\r\n, 3 ] "));
        assertEquals(Map.of("a", 1L), Json.parse("{\r\n\"a\" :\t1\r\n}"));
    }

    @Test
    void letsTheLastOfDuplicateNamesWin() {
        assertEquals(Map.of("a", 2L), Json.parse("{\"a\":1,\"a\":2}"));
    }

    @Test
    void nestsAtMostTheLimit() {
        assertDoesNotThrow(() -> Json.parse("[".repeat(Json.MAX_DEPTH + 1) + "]".repeat(Json.MAX_DEPTH + 1)));
        assertDoesNotThrow(() -> Json.parse(" [ ".repeat(Json.MAX_DEPTH / 2) + "1" + " ] ".repeat(Json.MAX_DEPTH / 2)));

        final JsonFormatException error = assertThrows(JsonFormatException.class,
                () -> Json.parse("[".repeat(Json.MAX_DEPTH + 2) + "]".repeat(Json.MAX_DEPTH + 2)));

        assertTrue(error.getMessage().contains("deeper than " + Json.MAX_DEPTH), error.getMessage());
    }

    @Test
    void reportsWhereItStoppedAndWhatStandsThere() {
        final JsonFormatException error = assertThrows(JsonFormatException.class,
                () -> Json.parse("{\"a\":1,}"));

        assertEquals(7, error.position());
        assertEquals("expected a quoted name at position 7 in \"{\\\"a\\\":1,}\"", error.getMessage());
    }

    @Test
    void shortensALongDocumentInTheMessage() {
        final JsonFormatException unclosed = assertThrows(JsonFormatException.class,
                () -> Json.parse("{\"a\":\"" + "x".repeat(40)));

        assertEquals("the string is not closed at position 46 in \"...xxxxxxxxxxxxxxxxxxxx\"",
                unclosed.getMessage());

        final JsonFormatException padded = assertThrows(JsonFormatException.class,
                () -> Json.parse("{\"a\":}" + " ".repeat(20) + "x".repeat(20)));

        assertEquals("expected a value at position 5 in \"{\\\"a\\\":}" + " ".repeat(20) + "\"...",
                padded.getMessage());
    }

    @Test
    void refusesAMissingDocument() {
        final JsonFormatException error = assertThrows(JsonFormatException.class, () -> Json.parse(null));

        assertEquals(-1, error.position());
        assertEquals("no JSON text", error.getMessage());
    }

    static Stream<Arguments> malformed() {
        return Stream.of(
                arguments("", "expected a value", 0),
                arguments("   ", "expected a value", 3),
                arguments("{", "expected a quoted name", 1),
                arguments("{a:1}", "expected a quoted name", 1),
                arguments("{'a':1}", "expected a quoted name", 1),
                arguments("{\"a\":1,}", "expected a quoted name", 7),
                arguments("{\"a\":1 \"b\":2}", "expected ',' or '}'", 7),
                arguments("{\"a\" 1}", "expected ':'", 5),
                arguments("{\"a\":}", "expected a value", 5),
                arguments("{\"a\":1", "expected ',' or '}'", 6),
                arguments("[1,2", "expected ',' or ']'", 4),
                arguments("[1 2]", "expected ',' or ']'", 3),
                arguments("[,1]", "expected a value", 1),
                arguments("[1,]", "expected a value", 3),
                arguments("\"abc", "the string is not closed", 4),
                arguments("\"a\nb\"", "a control character inside a string", 2),
                arguments("\"a\tb\"", "a control character inside a string", 2),
                arguments("\"\\q\"", "unknown escape '\\q'", 2),
                arguments("\"\\u12\"", "a \\u escape takes four hex digits", 2),
                arguments("\"\\u+041\"", "a \\u escape takes four hex digits", 2),
                arguments("\"\\ud83d\"", "an unpaired high surrogate", 1),
                arguments("\"\\ud83dx\"", "an unpaired high surrogate", 1),
                arguments("\"\\ude00\"", "an unpaired low surrogate", 1),
                arguments("\"" + '\uD800' + "\"", "a raw surrogate character inside a string", 1),
                arguments("{\"a\":01}", "expected ',' or '}'", 6),
                arguments("+1", "expected a value", 0),
                arguments("-", "expected a number after '-'", 1),
                arguments("1.", "a fraction takes digits", 2),
                arguments("1e", "an exponent takes digits", 2),
                arguments("1e+", "an exponent takes digits", 3),
                arguments(".5", "expected a value", 0),
                arguments("tru", "expected true", 0),
                arguments("nul", "expected null", 0),
                arguments("{\"a\":1} x", "unexpected content after the document", 8),
                arguments("1 2", "unexpected content after the document", 2));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("malformed")
    void refusesWhatIsNotWellFormed(final String text, final String message, final int position) {
        final JsonFormatException error = assertThrows(JsonFormatException.class, () -> Json.parse(text));

        assertEquals(position, error.position(), "position for " + text);
        assertTrue(error.getMessage().startsWith(message), error.getMessage());
    }
}
