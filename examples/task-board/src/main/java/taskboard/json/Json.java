package taskboard.json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small, strict JSON writer and parser — the application's only JSON code, with no dependency
 * behind it.
 * <p>
 * A JSON document maps to plain Java values: an object is a {@link LinkedHashMap} (keys as
 * written), an array an {@link ArrayList}, a string a {@link String}, a number a {@link Long}
 * when it is written without a fraction or an exponent and a {@link Double} otherwise, and
 * {@link Boolean} or {@code null} as itself. {@link #write(Object)} takes exactly those: any
 * {@link Map}, {@link Iterable}, array, {@link CharSequence}, {@link Number} or enum — anything
 * else is refused, so a value that was not formatted cannot slip into the output as its
 * {@code toString()} ({@link #plain(Object)} copies a foreign structure into these kinds).
 * <p>
 * The parser follows RFC 8259: it refuses trailing content, control characters inside strings,
 * leading zeros, missing commas and quoting, an unpaired surrogate escape, and nests at most
 * {@value #MAX_DEPTH} levels.
 */
public final class Json {

    /** The deepest nesting the parser accepts. */
    static final int MAX_DEPTH = 64;

    private static final String INDENT = "  ";

    private Json() {
    }

    // ---------------------------------------------------------------- writing

    /** Writes a document on one line. */
    public static String write(final Object value) {
        return write(value, false);
    }

    /**
     * Writes a document.
     *
     * @param value  the document as plain Java values
     * @param pretty whether to indent it over several lines
     * @return the JSON text
     */
    public static String write(final Object value, final boolean pretty) {
        final StringBuilder out = new StringBuilder();
        writeValue(out, value, pretty, 0);
        return out.toString();
    }

    private static void writeValue(final StringBuilder out, final Object value, final boolean pretty,
                                   final int depth) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof Enum) {
            writeString(out, ((Enum<?>) value).name());
        } else if (value instanceof CharSequence) {
            writeString(out, value.toString());
        } else if (value instanceof Boolean) {
            out.append(value);
        } else if (value instanceof Number) {
            writeNumber(out, (Number) value);
        } else if (value instanceof Map) {
            writeObject(out, (Map<?, ?>) value, pretty, depth);
        } else if (value instanceof Iterable) {
            writeSequence(out, (Iterable<?>) value, pretty, depth);
        } else if (value.getClass().isArray()) {
            writeSequence(out, Arrays.asList(boxed(value)), pretty, depth);
        } else {
            throw new IllegalArgumentException("cannot write a " + value.getClass().getName()
                    + " as JSON — format it first (see JsonCodec), or pass it through plain()");
        }
    }

    /**
     * Copies a value built by someone else into what {@link #write(Object)} takes: the JSON kinds
     * stay as they are (containers are copied), anything else becomes its {@code toString()}.
     *
     * @param value the value, for example the map an inspection returns
     * @return the same value made of plain JSON values
     */
    public static Object plain(final Object value) {
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Long
                || value instanceof Integer || value instanceof Double || value instanceof Enum) {
            return value;
        }
        if (value instanceof Map) {
            final Map<Object, Object> copy = new LinkedHashMap<>();
            for (final Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                copy.put(String.valueOf(entry.getKey()), plain(entry.getValue()));
            }
            return copy;
        }
        if (value instanceof Iterable) {
            final List<Object> copy = new ArrayList<>();
            for (final Object item : (Iterable<?>) value) {
                copy.add(plain(item));
            }
            return copy;
        }
        if (value instanceof Number) {
            return value instanceof Float ? ((Float) value).doubleValue() : value;
        }
        if (value.getClass().isArray()) {
            return plain(Arrays.asList(boxed(value)));
        }
        return value.toString();
    }

    /** An integer type keeps its notation; a floating-point value is written as it round-trips. */
    private static void writeNumber(final StringBuilder out, final Number number) {
        if (number instanceof Double || number instanceof Float) {
            final double value = number.doubleValue();
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("a JSON number cannot be " + value);
            }
            out.append(value);
        } else {
            out.append(number.toString());
        }
    }

    private static Object[] boxed(final Object array) {
        final int length = java.lang.reflect.Array.getLength(array);
        final Object[] items = new Object[length];
        for (int i = 0; i < length; i++) {
            items[i] = java.lang.reflect.Array.get(array, i);
        }
        return items;
    }

    private static void writeObject(final StringBuilder out, final Map<?, ?> map, final boolean pretty,
                                    final int depth) {
        if (map.isEmpty()) {
            out.append("{}");
            return;
        }
        out.append('{');
        boolean first = true;
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            newline(out, pretty, depth + 1);
            writeString(out, String.valueOf(entry.getKey()));
            out.append(pretty ? ": " : ":");
            writeValue(out, entry.getValue(), pretty, depth + 1);
        }
        newline(out, pretty, depth);
        out.append('}');
    }

    private static void writeSequence(final StringBuilder out, final Iterable<?> items, final boolean pretty,
                                      final int depth) {
        out.append('[');
        boolean first = true;
        for (final Object item : items) {
            if (!first) {
                out.append(',');
            }
            first = false;
            newline(out, pretty, depth + 1);
            writeValue(out, item, pretty, depth + 1);
        }
        if (!first) {
            newline(out, pretty, depth);
        }
        out.append(']');
    }

    private static void newline(final StringBuilder out, final boolean pretty, final int depth) {
        if (pretty) {
            out.append('\n').append(INDENT.repeat(depth));
        }
    }

    private static void writeString(final StringBuilder out, final String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }

    // ---------------------------------------------------------------- parsing

    /**
     * Parses a JSON document.
     *
     * @param text the document
     * @return the document as plain Java values
     * @throws JsonFormatException when the text is not one well-formed JSON document
     */
    public static Object parse(final String text) {
        if (text == null) {
            throw new JsonFormatException("no JSON text", -1);
        }
        final Parser parser = new Parser(text);
        parser.skipWhitespace();
        final Object value = parser.value(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw parser.error("unexpected content after the document");
        }
        return value;
    }

    /** Casts a parsed value to an object, or refuses naming what it is. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> castMap(final Object value) {
        if (!(value instanceof Map)) {
            throw new JsonFormatException("expected a JSON object, got " + describe(value), -1);
        }
        return (Map<String, Object>) value;
    }

    /** Names the JSON kind of a parsed value, for error messages. */
    static String describe(final Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map) {
            return "an object";
        }
        if (value instanceof List) {
            return "an array";
        }
        if (value instanceof String) {
            return "a string";
        }
        if (value instanceof Boolean) {
            return "a boolean";
        }
        return "a number";
    }

    /** The recursive-descent parser behind {@link #parse(String)}. */
    private static final class Parser {
        private final String text;
        private int index;

        Parser(final String text) {
            this.text = text;
        }

        boolean atEnd() {
            return index >= text.length();
        }

        char peek() {
            return text.charAt(index);
        }

        JsonFormatException error(final String message) {
            return new JsonFormatException(message, index, text);
        }

        JsonFormatException errorBefore(final int position, final String message) {
            return new JsonFormatException(message, position, text);
        }

        void skipWhitespace() {
            while (!atEnd() && isWhitespace(peek())) {
                index++;
            }
        }

        void expect(final char expected) {
            if (atEnd() || peek() != expected) {
                throw error("expected '" + expected + "'");
            }
            index++;
        }

        Object value(final int depth) {
            if (depth > MAX_DEPTH) {
                throw error("the document nests deeper than " + MAX_DEPTH + " levels");
            }
            if (atEnd()) {
                throw error("expected a value");
            }
            switch (peek()) {
                case '{':
                    return object(depth);
                case '[':
                    return array(depth);
                case '"':
                    return string();
                case 't':
                    return literal("true", Boolean.TRUE);
                case 'f':
                    return literal("false", Boolean.FALSE);
                case 'n':
                    return literal("null", null);
                default:
                    return number();
            }
        }

        private boolean isWhitespace(final char c) {
            return c == ' ' || c == '\t' || c == '\n' || c == '\r';
        }

        private Object literal(final String word, final Object value) {
            if (!text.startsWith(word, index)) {
                throw error("expected " + word);
            }
            index += word.length();
            return value;
        }

        private Map<String, Object> object(final int depth) {
            final Map<String, Object> members = new LinkedHashMap<>();
            index++;
            skipWhitespace();
            if (!atEnd() && peek() == '}') {
                index++;
                return members;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || peek() != '"') {
                    throw error("expected a quoted name");
                }
                final String name = string();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                members.put(name, value(depth + 1));
                skipWhitespace();
                if (atEnd()) {
                    throw error("expected ',' or '}'");
                }
                final int at = index;
                final char c = peek();
                index++;
                if (c == '}') {
                    return members;
                }
                if (c != ',') {
                    throw errorBefore(at, "expected ',' or '}'");
                }
            }
        }

        private List<Object> array(final int depth) {
            final List<Object> items = new ArrayList<>();
            index++;
            skipWhitespace();
            if (!atEnd() && peek() == ']') {
                index++;
                return items;
            }
            while (true) {
                skipWhitespace();
                items.add(value(depth + 1));
                skipWhitespace();
                if (atEnd()) {
                    throw error("expected ',' or ']'");
                }
                final int at = index;
                final char c = peek();
                index++;
                if (c == ']') {
                    return items;
                }
                if (c != ',') {
                    throw errorBefore(at, "expected ',' or ']'");
                }
            }
        }

        /** Reads a string; {@code index} stands on the opening quote. */
        private String string() {
            index++;
            final StringBuilder result = new StringBuilder();
            int lone = -1;   // where a high surrogate waits for its low one
            while (true) {
                if (atEnd()) {
                    throw error("the string is not closed");
                }
                final int at = index;
                final char c = text.charAt(index++);
                if (c == '"') {
                    if (lone >= 0) {
                        throw errorBefore(lone, "an unpaired high surrogate \\u escape");
                    }
                    return result.toString();
                }
                final char item;
                if (c == '\\') {
                    item = escape();
                } else if (c < 0x20) {
                    throw errorBefore(at, "a control character inside a string");
                } else if (Character.isSurrogate(c)) {
                    // only a broken decoding puts one raw into the text: an escape must carry the pair
                    throw errorBefore(at, "a raw surrogate character inside a string");
                } else {
                    item = c;
                }
                if (lone >= 0) {
                    if (!Character.isLowSurrogate(item)) {
                        throw errorBefore(lone, "an unpaired high surrogate \\u escape");
                    }
                    lone = -1;
                } else if (Character.isHighSurrogate(item)) {
                    lone = at;
                } else if (Character.isLowSurrogate(item)) {
                    throw errorBefore(at, "an unpaired low surrogate \\u escape");
                }
                result.append(item);
            }
        }

        /** Reads the escape after the backslash; {@code index} stands on the escape character. */
        private char escape() {
            if (atEnd()) {
                throw error("the string is not closed");
            }
            final int at = index;
            final char c = text.charAt(index++);
            switch (c) {
                case '"':
                case '\\':
                case '/':
                    return c;
                case 'b':
                    return '\b';
                case 'f':
                    return '\f';
                case 'n':
                    return '\n';
                case 'r':
                    return '\r';
                case 't':
                    return '\t';
                case 'u':
                    return (char) unicodeEscape(at);
                default:
                    throw errorBefore(at, "unknown escape '\\" + c + "'");
            }
        }

        private int unicodeEscape(final int at) {
            if (index + 4 > text.length()) {
                throw errorBefore(at, "a \\u escape takes four hex digits");
            }
            int code = 0;
            for (int i = 0; i < 4; i++) {
                final char c = text.charAt(index + i);
                final int digit = hex(c);
                if (digit < 0) {
                    throw errorBefore(at, "a \\u escape takes four hex digits — '" + c + "' is not one");
                }
                code = (code << 4) | digit;
            }
            index += 4;
            return code;
        }

        /** A hex digit the way JSON spells it — ASCII only, though {@code Character.digit} is wider. */
        private static int hex(final char c) {
            if (c >= '0' && c <= '9') {
                return c - '0';
            }
            if (c >= 'a' && c <= 'f') {
                return c - 'a' + 10;
            }
            if (c >= 'A' && c <= 'F') {
                return c - 'A' + 10;
            }
            return -1;
        }

        private Object number() {
            final int start = index;
            if (peek() == '-') {
                index++;
            }
            if (atEnd()) {
                throw error("expected a number after '-'");
            }
            if (peek() == '0') {
                index++;
            } else if (peek() >= '1' && peek() <= '9') {
                digits();
            } else {
                throw error("expected a value");
            }
            boolean integral = true;
            if (!atEnd() && peek() == '.') {
                integral = false;
                index++;
                if (!digits()) {
                    throw error("a fraction takes digits");
                }
            }
            if (!atEnd() && (peek() == 'e' || peek() == 'E')) {
                integral = false;
                index++;
                if (!atEnd() && (peek() == '+' || peek() == '-')) {
                    index++;
                }
                if (!digits()) {
                    throw error("an exponent takes digits");
                }
            }
            final String token = text.substring(start, index);
            if (integral) {
                try {
                    return Long.valueOf(token);
                } catch (final NumberFormatException e) {
                    return Double.parseDouble(token);
                }
            }
            return Double.parseDouble(token);
        }

        private boolean digits() {
            final int start = index;
            while (!atEnd() && peek() >= '0' && peek() <= '9') {
                index++;
            }
            return index > start;
        }
    }
}
