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

import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageClassMetadataRegistry;
import io.github.xdstorage.utils.XdStorageObjectField;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * READSNAP-line / AGENT (docs/tasks/2.2.0/18): the dependency-free JSON writer/reader
 * over the engine's simple-type model — the agent-parseable form of the query/load
 * results and the folder inspections. The field walk uses the SAME registry metadata
 * the YAML codec uses (the simple types + the nested POJOs + the collections); no new
 * dependencies. The JSON SHAPE is pinned by the golden fixtures
 * ({@code XdStorageAgentJsonPinTest}) — a shape change is a visible release event.
 *
 * <p>Not part of the core interfaces (IXdStorage / IXdFileStorage are untouched) — the
 * agent surface composes the engine's public entries from its own namespace.</p>
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public final class XdAgentJson {

    private XdAgentJson() {
    }

    /**
     * Serializes a value (an entity, a collection of entities, a map, a scalar) to JSON.
     * The entity fields walk through the registry metadata; the parent back-references
     * already visited are written as {@code null} (the cycle guard).
     *
     * @param value the value to serialize
     * @return the JSON text
     */
    public static String toJson(final Object value) {
        final StringBuilder out = new StringBuilder();
        writeValue(out, value, new java.util.IdentityHashMap<Object, Object>());
        return out.toString();
    }

    /**
     * Parses JSON text into a value tree (the LinkedHashMap / ArrayList / String /
     * Double / Long / Boolean / null shapes).
     *
     * @param json the JSON text
     * @return the parsed value tree
     */
    public static Object parse(final String json) {
        final int[] pos = {0};
        skipWs(json, pos);
        return parseValue(json, pos);
    }

    /**
     * Parses JSON text and fills an instance of the given entity class (the registry
     * field walk in reverse: the JSON keys map to the entity fields, the numbers
     * convert to the declared field types).
     *
     * @param json  the JSON text of one entity
     * @param clazz the entity class
     * @param <T>   the entity type
     * @return the filled instance
     */
    public static <T> T fromJson(final String json, final Class<T> clazz) {
        final Object tree = parse(json);
        @SuppressWarnings("unchecked")
        final T instance;
        try {
            instance = clazz.getDeclaredConstructor().newInstance();
        } catch (final ReflectiveOperationException ctorFailure) {
            throw new IllegalArgumentException("the entity class has no public no-arg constructor: "
                    + clazz.getName(), ctorFailure);
        }
        fillFromTree(instance, tree);
        return instance;
    }

    // ---- the writer ----

    private static void writeValue(final StringBuilder out, final Object value,
                                   final Map<Object, Object> seen) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            writeString(out, (String) value);
        } else if (value instanceof Boolean || value instanceof Number) {
            out.append(value);
        } else if (value instanceof Collection) {
            writeCollection(out, (Collection<?>) value, seen);
        } else if (value.getClass().isArray()) {
            out.append('[');
            final int length = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < length; i++) {
                if (i > 0) {
                    out.append(',');
                }
                writeValue(out, java.lang.reflect.Array.get(value, i), seen);
            }
            out.append(']');
        } else if (value instanceof Map) {
            writeMap(out, (Map<?, ?>) value, seen);
        } else {
            writeEntity(out, value, seen);
        }
    }

    private static void writeCollection(final StringBuilder out, final Collection<?> collection,
                                        final Map<Object, Object> seen) {
        out.append('[');
        boolean first = true;
        for (final Object element : collection) {
            if (!first) {
                out.append(',');
            }
            first = false;
            writeValue(out, element, seen);
        }
        out.append(']');
    }

    private static void writeMap(final StringBuilder out, final Map<?, ?> map, final Map<Object, Object> seen) {
        out.append('{');
        boolean first = true;
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            writeString(out, String.valueOf(entry.getKey()));
            out.append(':');
            writeValue(out, entry.getValue(), seen);
        }
        out.append('}');
    }

    private static void writeEntity(final StringBuilder out, final Object entity, final Map<Object, Object> seen) {
        if (seen.containsKey(entity)) {
            out.append("null");   // the cycle guard: the back-reference already visited
            return;
        }
        seen.put(entity, entity);
        out.append('{');
        boolean first = true;
        final XdStorageClassInfo clInfo = XdStorageClassMetadataRegistry.getClassInfo(entity.getClass());
        // THE CANONICAL ORDER: the fields SORTED by name. The reflection field order is
        // JVM-dependent (the Windows leg failed the golden pin on the reordered fields);
        // the JSON objects are unordered by spec — the sorted form is this writer's
        // canonical choice, byte-stable across the platforms (the stable git diffs are
        // part of the agent-store story).
        final java.util.List<Map.Entry<String, XdStorageObjectField>> sorted =
                new java.util.ArrayList<>(clInfo.getFields().entrySet());
        sorted.sort((a, b) -> a.getKey().compareTo(b.getKey()));
        for (final Map.Entry<String, XdStorageObjectField> field : sorted) {
            final Object fieldValue;
            try {
                fieldValue = field.getValue().get(entity);
            } catch (final Exception accessorFailure) {
                continue;   // the failing accessor skips the field (the lenient export)
            }
            if (!first) {
                out.append(',');
            }
            first = false;
            writeString(out, field.getKey());
            out.append(':');
            writeValue(out, fieldValue, seen);
        }
        out.append('}');
    }

    private static void writeString(final StringBuilder out, final String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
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

    // ---- the parser ----

    private static void skipWs(final String text, final int[] pos) {
        while (pos[0] < text.length() && Character.isWhitespace(text.charAt(pos[0]))) {
            pos[0]++;
        }
    }

    private static Object parseValue(final String text, final int[] pos) {
        skipWs(text, pos);
        final char c = text.charAt(pos[0]);
        switch (c) {
            case '{':
                return parseObject(text, pos);
            case '[':
                return parseArray(text, pos);
            case '"':
                return parseString(text, pos);
            default:
                return parseScalar(text, pos);
        }
    }

    private static Map<String, Object> parseObject(final String text, final int[] pos) {
        final Map<String, Object> out = new java.util.LinkedHashMap<>();
        pos[0]++;   // {
        skipWs(text, pos);
        if (pos[0] < text.length() && text.charAt(pos[0]) == '}') {
            pos[0]++;
            return out;
        }
        while (true) {
            skipWs(text, pos);
            final String key = parseString(text, pos);
            skipWs(text, pos);
            pos[0]++;   // :
            final Object value = parseValue(text, pos);
            out.put(key, value);
            skipWs(text, pos);
            if (pos[0] >= text.length()) {
                throw new IllegalArgumentException("the JSON object ends unexpectedly");
            }
            final char c = text.charAt(pos[0]);
            pos[0]++;
            if (c == '}') {
                return out;
            }
            if (c != ',') {
                throw new IllegalArgumentException("the JSON object expected ',' or '}' at " + pos[0]);
            }
        }
    }

    private static java.util.List<Object> parseArray(final String text, final int[] pos) {
        final java.util.List<Object> out = new java.util.ArrayList<>();
        pos[0]++;   // [
        skipWs(text, pos);
        if (pos[0] < text.length() && text.charAt(pos[0]) == ']') {
            pos[0]++;
            return out;
        }
        while (true) {
            out.add(parseValue(text, pos));
            skipWs(text, pos);
            if (pos[0] >= text.length()) {
                throw new IllegalArgumentException("the JSON array ends unexpectedly");
            }
            final char c = text.charAt(pos[0]);
            pos[0]++;
            if (c == ']') {
                return out;
            }
            if (c != ',') {
                throw new IllegalArgumentException("the JSON array expected ',' or ']' at " + pos[0]);
            }
        }
    }

    private static String parseString(final String text, final int[] pos) {
        final StringBuilder out = new StringBuilder();
        pos[0]++;   // the opening quote
        while (pos[0] < text.length()) {
            final char c = text.charAt(pos[0]);
            pos[0]++;
            if (c == '"') {
                return out.toString();
            }
            if (c == '\\') {
                final char esc = text.charAt(pos[0]);
                pos[0]++;
                switch (esc) {
                    case '"':
                        out.append('"');
                        break;
                    case '\\':
                        out.append('\\');
                        break;
                    case '/':
                        out.append('/');
                        break;
                    // the RFC 8259 §7 short escapes the house writer never emits (it writes the
                    // control characters as four-hex-digit escapes) but every client's encoder
                    // does: a form feed in a note body arrives as \f
                    case 'b':
                        out.append('\b');
                        break;
                    case 'f':
                        out.append('\f');
                        break;
                    case 'n':
                        out.append('\n');
                        break;
                    case 'r':
                        out.append('\r');
                        break;
                    case 't':
                        out.append('\t');
                        break;
                    case 'u':
                        out.append((char) Integer.parseInt(text.substring(pos[0], pos[0] + 4), 16));
                        pos[0] += 4;
                        break;
                    default:
                        throw new IllegalArgumentException("the unknown JSON escape \\" + esc);
                }
            } else {
                out.append(c);
            }
        }
        throw new IllegalArgumentException("the JSON string ends unexpectedly");
    }

    private static Object parseScalar(final String text, final int[] pos) {
        final int start = pos[0];
        while (pos[0] < text.length() && "-+.eE0123456789truefalsn".indexOf(text.charAt(pos[0])) >= 0) {
            pos[0]++;
        }
        final String token = text.substring(start, pos[0]);
        if (token.equals("true")) {
            return Boolean.TRUE;
        }
        if (token.equals("false")) {
            return Boolean.FALSE;
        }
        if (token.equals("null")) {
            return null;
        }
        try {
            if (token.indexOf('.') < 0 && token.indexOf('e') < 0 && token.indexOf('E') < 0) {
                return Long.valueOf(token);
            }
            return Double.valueOf(token);
        } catch (final NumberFormatException badScalar) {
            throw new IllegalArgumentException("the JSON scalar is unparsable at " + start + ": " + token);
        }
    }

    // ---- the tree -> the entity fill ----

    private static void fillFromTree(final Object instance, final Object tree) {
        if (!(tree instanceof Map)) {
            throw new IllegalArgumentException("the entity JSON must be an object");
        }
        final XdStorageClassInfo clInfo = XdStorageClassMetadataRegistry.getClassInfo(instance.getClass());
        for (final Map.Entry<String, Object> entry : ((Map<String, Object>) tree).entrySet()) {
            final XdStorageObjectField field = clInfo.getFields().get(entry.getKey());
            if (field == null) {
                continue;   // the unknown JSON keys are skipped (the forward-compat read)
            }
            try {
                field.set(instance, convert(entry.getValue(), field));
            } catch (final Exception fillFailure) {
                throw new IllegalArgumentException("the field '" + entry.getKey() + "' cannot be filled: "
                        + fillFailure.getMessage(), fillFailure);
            }
        }
    }

    private static Object convert(final Object treeValue, final XdStorageObjectField field) {
        if (treeValue == null) {
            return null;
        }
        final Class<?> targetType = field.field.getType();
        if (treeValue instanceof Map) {
            try {
                final Object nested = targetType.getDeclaredConstructor().newInstance();
                fillFromTree(nested, treeValue);
                return nested;
            } catch (final ReflectiveOperationException ctorFailure) {
                throw new IllegalArgumentException("the nested class has no public no-arg constructor: "
                        + targetType.getName(), ctorFailure);
            }
        }
        if (treeValue instanceof List && (Collection.class.isAssignableFrom(targetType)
                || targetType.isArray())) {
            return convertCollection((List<?>) treeValue, field);
        }
        if (treeValue instanceof Number && Number.class.isAssignableFrom(targetType)) {
            final Number n = (Number) treeValue;
            if (targetType == Integer.class || targetType == int.class) {
                return n.intValue();
            }
            if (targetType == Long.class || targetType == long.class) {
                return n.longValue();
            }
            if (targetType == Double.class || targetType == double.class) {
                return n.doubleValue();
            }
            if (targetType == Float.class || targetType == float.class) {
                return n.floatValue();
            }
            return n;
        }
        if (treeValue instanceof String) {
            final String s = (String) treeValue;
            if (targetType == UUID.class) {
                return UUID.fromString(s);
            }
            if (targetType.isEnum()) {
                for (final Object constant : targetType.getEnumConstants()) {
                    if (String.valueOf(constant).equals(s)) {
                        return constant;
                    }
                }
            }
            return s;
        }
        if (treeValue instanceof Boolean) {
            return treeValue;
        }
        return treeValue;
    }

    private static Object convertCollection(final List<?> treeList, final XdStorageObjectField field) {
        // the element type from the field's generic form is not tracked in the simple
        // model — the elements that are entities fill by their JSON keys against the
        // declared element classes passed through as-is; the simple-element lists
        // (String/Long) map directly
        final java.util.List<Object> out = new java.util.ArrayList<>();
        for (final Object element : treeList) {
            if (element instanceof Number) {
                out.add(((Number) element).longValue());
            } else if (element instanceof Map || element instanceof List) {
                out.add(element);   // the nested entities: the caller fills them from the tree
            } else {
                out.add(element);
            }
        }
        return out;
    }
}
