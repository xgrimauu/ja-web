package web;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static web.Response.ErrorBody.appendJsonString;

final class DefaultJsonCodec implements JsonCodec {
    static final JsonCodec INSTANCE = new DefaultJsonCodec();
    private static final int MAX_DEPTH = 64;

    private static final ClassValue<RecordComponent[]> FIELDS = new ClassValue<>() {
        protected RecordComponent[] computeValue(Class<?> type) {
            var fields = type.getRecordComponents();
            for (var field : fields) field.getAccessor().setAccessible(true);
            return fields;
        }
    };

    private static final class DecodeShape {
        static final ClassValue<DecodeShape> CACHE = new ClassValue<>() {
            protected DecodeShape computeValue(Class<?> type) {
                return new DecodeShape(type);
            }
        };

        final RecordComponent[] fields;
        final JsonType<?>[] types;
        final Constructor<?> constructor;

        DecodeShape(Class<?> type) {
            if (type.getTypeParameters().length != 0) throw new IllegalStateException("Unsupported generic record decoding");
            fields = FIELDS.get(type);
            types = new JsonType<?>[fields.length];
            Class<?>[] signature = new Class<?>[fields.length];
            for (int i = 0; i < fields.length; i++) {
                signature[i] = fields[i].getType();
                types[i] = jsonType(fields[i].getGenericType());
            }
            try {
                constructor = type.getDeclaredConstructor(signature);
                constructor.setAccessible(true);
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(e);
            }
        }

        private static JsonType<?> jsonType(Type type) {
            if (type instanceof Class<?> c) return JsonType.of(c);
            if (type instanceof ParameterizedType p) {
                Type[] args = p.getActualTypeArguments();
                if (p.getRawType() == List.class) return JsonType.listOf(jsonType(args[0]));
                if (p.getRawType() == Map.class) return JsonType.mapOf(jsonType(args[0]), jsonType(args[1]));
            }
            throw new IllegalStateException("Unsupported JSON component type");
        }
    }

    @Override
    public byte[] write(Object value) {
        StringBuilder out = new StringBuilder();
        try {
            append(out, value, 0);
            return out.toString().getBytes(UTF_8);
        } catch (ReflectiveOperationException e) {
            throw new CodecException("Cannot encode record", e);
        }
    }

    private static void append(StringBuilder out, Object value, int depth) throws ReflectiveOperationException {
        if (value == null || value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Byte || value instanceof Short || value instanceof Float f && Float.isFinite(f)
                || value instanceof Double d && Double.isFinite(d)) {
            out.append(value);
        } else if (value instanceof String || value instanceof Character) {
            appendJsonString(out, unicode(value.toString()));
        } else if (depth >= MAX_DEPTH) {
            throw new CodecException("JSON nesting too deep");
        } else if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) throw new CodecException("Expected string key");
                if (!first) out.append(',');
                first = false;
                appendJsonString(out, unicode(key));
                append(out.append(':'), entry.getValue(), depth + 1);
            }
            out.append('}');
        } else if (value.getClass().isRecord()) {
            out.append('{');
            RecordComponent[] fields = FIELDS.get(value.getClass());
            for (int i = 0; i < fields.length; i++) {
                if (i > 0) out.append(',');
                appendJsonString(out, fields[i].getName());
                append(out.append(':'), fields[i].getAccessor().invoke(value), depth + 1);
            }
            out.append('}');
        } else if (value instanceof List<?> list) {
            out.append('[');
            boolean first = true;
            for (Object item : list) {
                if (!first) out.append(',');
                first = false;
                append(out, item, depth + 1);
            }
            out.append(']');
        } else if (value.getClass().isArray()) {
            out.append('[');
            for (int i = 0; i < Array.getLength(value); i++) {
                if (i > 0) out.append(',');
                append(out, Array.get(value, i), depth + 1);
            }
            out.append(']');
        } else {
            throw new CodecException("Unsupported JSON value");
        }
    }

    private static String unicode(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isSurrogate(c) && (++i == text.length() || !Character.isSurrogatePair(c, text.charAt(i)))) {
                throw new CodecException("Invalid Unicode");
            }
        }
        return text;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T read(byte[] body, JsonType<T> type) {
        try {
            Reader reader = new Reader(UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString());
            Object value = reader.value(type, 0);
            reader.space();
            if (reader.pos != reader.text.length()) throw new CodecException("Trailing data");
            return (T) value;
        } catch (CharacterCodingException | NumberFormatException e) {
            throw new CodecException("Invalid value", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IllegalArgumentException) throw new CodecException("Invalid value", cause);
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Reader {
        private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9][0-9]*+)(?:\\.[0-9]++)?(?:[eE][+-]?[0-9]++)?");
        private final String text;
        private int pos;

        Reader(String text) {
            this.text = text;
        }

        private void space() {
            while (pos < text.length() && " \r\n\t".indexOf(text.charAt(pos)) >= 0) pos++;
        }

        private boolean take(char c) {
            space();
            if (pos == text.length() || text.charAt(pos) != c) return false;
            pos++;
            return true;
        }

        private void expect(char c) {
            if (!take(c)) throw new CodecException("Unexpected token");
        }

        private Object value(JsonType<?> type, int depth) throws ReflectiveOperationException {
            space();
            Class<?> c = type instanceof JsonType.OfClass<?> t ? t.type() : null;
            if (text.startsWith("null", pos)) {
                if (c != null && c.isPrimitive()) throw new CodecException("Unexpected null");
                pos += 4;
                return null;
            }
            if (c != null && !c.isRecord() && !c.isArray()) return scalar(c);
            if (depth >= MAX_DEPTH) throw new CodecException("JSON nesting too deep");
            if (type instanceof JsonType.OfMap<?, ?> map) {
                if (!map.keyType().equals(JsonType.of(String.class))) throw new CodecException("Expected string key");
                Map<String, Object> values = new LinkedHashMap<>();
                expect('{');
                if (!take('}')) {
                    do {
                        String key = string();
                        if (values.containsKey(key)) throw new CodecException("Duplicate key");
                        expect(':');
                        values.put(key, value(map.valueType(), depth + 1));
                    } while (take(','));
                    expect('}');
                }
                return values;
            }
            if (c != null && c.isRecord()) return record(DecodeShape.CACHE.get(c), depth + 1);
            JsonType<?> element = type instanceof JsonType.OfList<?> list ? list.elementType() : JsonType.of(c.componentType());
            List<Object> values = new ArrayList<>();
            expect('[');
            if (!take(']')) {
                do {
                    values.add(value(element, depth + 1));
                } while (take(','));
                expect(']');
            }
            if (c == null) return values;
            Object array = Array.newInstance(c.componentType(), values.size());
            for (int i = 0; i < values.size(); i++) Array.set(array, i, values.get(i));
            return array;
        }

        private Object record(DecodeShape shape, int depth) throws ReflectiveOperationException {
            expect('{');
            Object[] args = new Object[shape.fields.length];
            boolean[] seen = new boolean[args.length];
            if (!take('}')) {
                do {
                    String name = string();
                    int i = 0;
                    while (i < args.length && !shape.fields[i].getName().equals(name)) i++;
                    if (i == args.length || seen[i]) throw new CodecException("Unknown or duplicate key");
                    seen[i] = true;
                    expect(':');
                    args[i] = value(shape.types[i], depth);
                } while (take(','));
                expect('}');
            }
            for (int i = 0; i < args.length; i++) {
                if (!seen[i] && shape.fields[i].getType().isPrimitive()) throw new CodecException("Missing value");
            }
            return shape.constructor.newInstance(args);
        }

        private Object scalar(Class<?> c) {
            if (c == String.class) return string();
            if (c == char.class || c == Character.class) {
                String s = string();
                if (s.length() != 1) throw new CodecException("Expected one character");
                return s.charAt(0);
            }
            if (c == boolean.class || c == Boolean.class) {
                boolean result = text.startsWith("true", pos);
                if (!result && !text.startsWith("false", pos)) throw new CodecException("Expected boolean");
                pos += result ? 4 : 5;
                return result;
            }
            var number = NUMBER.matcher(text).region(pos, text.length());
            if (!number.lookingAt()) throw new CodecException("Expected number");
            pos = number.end();
            String s = number.group();
            if (c == int.class || c == Integer.class) return Integer.valueOf(s);
            if (c == long.class || c == Long.class) return Long.valueOf(s);
            if (c == short.class || c == Short.class) return Short.valueOf(s);
            if (c == byte.class || c == Byte.class) return Byte.valueOf(s);
            if (c == float.class || c == Float.class) {
                float f = Float.parseFloat(s);
                if (Float.isFinite(f)) return f;
            }
            if (c == double.class || c == Double.class) {
                double d = Double.parseDouble(s);
                if (Double.isFinite(d)) return d;
            }
            throw new CodecException("Invalid number");
        }

        private String string() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return unicode(result.toString());
                if (c < ' ') throw new CodecException("Invalid control character");
                if (c == '\\') {
                    if (pos == text.length()) break;
                    char escape = text.charAt(pos++);
                    if (escape == 'u' && pos + 4 <= text.length()) {
                        c = (char) HexFormat.fromHexDigits(text, pos, pos + 4);
                        pos += 4;
                    } else {
                        int index = "\"\\/bfnrt".indexOf(escape);
                        if (index < 0) throw new CodecException("Invalid escape");
                        c = "\"\\/\b\f\n\r\t".charAt(index);
                    }
                }
                result.append(c);
            }
            throw new CodecException("Unterminated string");
        }
    }
}
