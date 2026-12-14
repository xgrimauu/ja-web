package web;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

public final class Request {

    static final byte[] EMPTY_BYTES = new byte[0];

    public static final class AttributeKey<T> {

        private final String name;

        private AttributeKey(String name) {
            this.name = Objects.requireNonNull(name, "attribute key name must not be null");
        }

        public static <T> AttributeKey<T> of(String name) {
            return new AttributeKey<>(name);
        }

        public String name() {
            return name;
        }

        @Override
        public String toString() {
            return "AttributeKey[" + name + "]";
        }
    }

    private sealed interface Body permits Body.Empty, Body.Raw, Body.Parsed {
        Body EMPTY = new Empty();

        record Empty() implements Body {
        }

        record Raw(byte[] bytes, JsonCodec codec) implements Body {
        }

        record Parsed(Object value) implements Body {
            public Parsed {
                Objects.requireNonNull(value, "parsed body value must not be null");
            }
        }
    }

    private final HttpMethod method;
    private final String rawPath;
    private final String path;
    private final String routePattern;
    private final Map<String, String> pathParams;
    private final Map<String, List<String>> queryParams;
    private final Headers headers;
    private final Body body;
    private final Map<AttributeKey<?>, Object> attributes;

    private Request(
            HttpMethod method,
            String rawPath,
            String path,
            String routePattern,
            Map<String, String> pathParams,
            Map<String, List<String>> queryParams,
            Headers headers,
            Body body,
            Map<AttributeKey<?>, Object> attributes) {
        this.method = method;
        this.rawPath = rawPath;
        this.path = path;
        this.routePattern = routePattern;
        this.pathParams = pathParams;
        this.queryParams = queryParams;
        this.headers = headers;
        this.body = body;
        this.attributes = attributes;
    }

    static Request fromExchange(
            HttpMethod method,
            String rawPath,
            Map<String, List<String>> queryParams,
            Headers headers,
            byte[] bodyBytes,
            JsonCodec codec) {
        String safeRawPath = (rawPath == null || rawPath.isEmpty()) ? "/" : rawPath;
        Body requestBody = (bodyBytes == null || bodyBytes.length == 0)
                ? Body.EMPTY
                : new Body.Raw(bodyBytes, codec);
        return new Request(
                method,
                safeRawPath,
                Router.normalizePath(safeRawPath),
                null,
                Map.of(),
                queryParams,
                headers,
                requestBody,
                Map.of());
    }

    public static Request of(HttpMethod method, String pathWithOptionalQuery) {
        Objects.requireNonNull(method, "method must not be null");
        Objects.requireNonNull(pathWithOptionalQuery, "path must not be null");
        int queryIndex = pathWithOptionalQuery.indexOf('?');
        String rawPath = queryIndex >= 0 ? pathWithOptionalQuery.substring(0, queryIndex) : pathWithOptionalQuery;
        String rawQuery = queryIndex >= 0 ? pathWithOptionalQuery.substring(queryIndex + 1) : null;
        String safeRawPath = rawPath.isEmpty() ? "/" : rawPath;
        return new Request(
                method,
                safeRawPath,
                Router.normalizePath(safeRawPath),
                null,
                Map.of(),
                parseQuery(rawQuery),
                Headers.EMPTY,
                Body.EMPTY,
                Map.of());
    }

    public static Request get(String pathWithOptionalQuery) {
        return of(HttpMethod.GET, pathWithOptionalQuery);
    }

    public static Request post(String pathWithOptionalQuery) {
        return of(HttpMethod.POST, pathWithOptionalQuery);
    }

    public static Request post(String pathWithOptionalQuery, Object parsedBody) {
        return of(HttpMethod.POST, pathWithOptionalQuery).withBody(parsedBody);
    }

    public static Request put(String pathWithOptionalQuery, Object parsedBody) {
        return of(HttpMethod.PUT, pathWithOptionalQuery).withBody(parsedBody);
    }

    public static Request delete(String pathWithOptionalQuery) {
        return of(HttpMethod.DELETE, pathWithOptionalQuery);
    }

    public HttpMethod method() {
        return method;
    }

    public String rawPath() {
        return rawPath;
    }

    public String path() {
        return path;
    }

    public String routePattern() {
        return routePattern;
    }

    public Map<String, String> pathParams() {
        return pathParams;
    }

    public Map<String, List<String>> queryParams() {
        return queryParams;
    }

    public Headers headers() {
        return headers;
    }

    public Param query(String name) {
        Objects.requireNonNull(name, "query parameter name must not be null");
        return new Param("query parameter", name, queryParams.getOrDefault(name, List.of()));
    }

    public Param header(String name) {
        Objects.requireNonNull(name, "header name must not be null");
        return new Param("header", name, headers.values(name));
    }

    public boolean hasContentType(String expectedMediaType) {
        Objects.requireNonNull(expectedMediaType, "expectedMediaType must not be null");
        Optional<String> contentType = headers.first("Content-Type");
        if (contentType.isEmpty()) {
            return false;
        }
        String raw = contentType.get();
        int semicolonIndex = raw.indexOf(';');
        String mediaType = (semicolonIndex >= 0 ? raw.substring(0, semicolonIndex) : raw).trim();
        return mediaType.equalsIgnoreCase(expectedMediaType.trim());
    }

    public String pathParam(String name) {
        Objects.requireNonNull(name, "path parameter name must not be null");
        String value = pathParams.get(name);
        if (value == null) {
            throw new IllegalStateException("Path parameter '" + name + "' is not defined on route " + path);
        }
        return value;
    }

    public <T> T body(Class<T> type) {
        return body(JsonType.of(type));
    }

    public <T> T body(Class<T> type, Consumer<? super T> validator) {
        return body(JsonType.of(type), validator);
    }

    public <T> T body(JsonType<T> jsonType) {
        Objects.requireNonNull(jsonType, "jsonType must not be null");
        return switch (body) {
            case Body.Empty() -> throw new BadRequestException("Request body is required");
            case Body.Parsed(Object parsedValue) -> castParsedBody(parsedValue, jsonType);
            case Body.Raw rawBody -> decodeRawBody(rawBody, jsonType);
        };
    }

    public <T> T body(JsonType<T> jsonType, Consumer<? super T> validator) {
        Objects.requireNonNull(validator, "validator must not be null");
        T decoded = body(jsonType);
        validator.accept(decoded);
        return decoded;
    }

    public <E> List<E> bodyList(Class<E> elementType) {
        return body(JsonType.listOf(elementType));
    }

    public <E> List<E> bodyList(Class<E> elementType, Consumer<? super List<E>> validator) {
        return body(JsonType.listOf(elementType), validator);
    }

    public <T> T body(Function<byte[], T> customDecoder) {
        Objects.requireNonNull(customDecoder, "customDecoder must not be null");
        byte[] bytes = switch (body) {
            case Body.Empty() -> throw new BadRequestException("Request body is required");
            case Body.Raw(byte[] rawBytes, JsonCodec ignored) -> {
                if (rawBytes.length == 0) {
                    throw new BadRequestException("Request body is required");
                }
                yield rawBytes;
            }
            case Body.Parsed(Object parsedValue) -> throw parsedBodyNotRaw(parsedValue);
        };
        try {
            return customDecoder.apply(bytes);
        } catch (BadRequestException badRequest) {
            throw badRequest;
        } catch (RuntimeException cause) {
            throw new BadRequestException("Invalid request body: " + cause.getMessage(), cause);
        }
    }

    public byte[] rawBody() {
        return switch (body) {
            case Body.Empty() -> EMPTY_BYTES;
            case Body.Raw(byte[] bytes, JsonCodec ignored) ->
                    bytes.length == 0 ? EMPTY_BYTES : Arrays.copyOf(bytes, bytes.length);
            case Body.Parsed(Object parsedValue) -> throw parsedBodyNotRaw(parsedValue);
        };
    }

    public String bodyText() {
        return switch (body) {
            case Body.Empty() -> "";
            case Body.Raw(byte[] bytes, JsonCodec ignored) -> new String(bytes, StandardCharsets.UTF_8);
            case Body.Parsed(Object parsedValue) -> throw parsedBodyNotRaw(parsedValue);
        };
    }

    public <T> Optional<T> attribute(AttributeKey<T> key) {
        Objects.requireNonNull(key, "attribute key must not be null");
        Object value = attributes.get(key);
        if (value == null) {
            return Optional.empty();
        }
        @SuppressWarnings("unchecked")
        T typedValue = (T) value;
        return Optional.of(typedValue);
    }

    public <T> Request withAttribute(AttributeKey<T> key, T value) {
        Objects.requireNonNull(key, "attribute key must not be null");
        Objects.requireNonNull(value, "attribute value must not be null");
        Map<AttributeKey<?>, Object> updated = new HashMap<>(attributes);
        updated.put(key, value);
        return new Request(
                method, rawPath, path, routePattern, pathParams, queryParams, headers, body,
                Collections.unmodifiableMap(updated));
    }

    public Request withHeader(String name, String value) {
        return new Request(
                method, rawPath, path, routePattern, pathParams, queryParams,
                headers.with(name, value), body, attributes);
    }

    public Request withQuery(String name, String value) {
        Objects.requireNonNull(name, "query parameter name must not be null");
        Objects.requireNonNull(value, "query parameter value must not be null");
        Map<String, List<String>> updated = new LinkedHashMap<>(queryParams);
        List<String> existing = updated.get(name);
        if (existing == null) {
            updated.put(name, List.of(value));
        } else {
            List<String> combined = new ArrayList<>(existing.size() + 1);
            combined.addAll(existing);
            combined.add(value);
            updated.put(name, List.copyOf(combined));
        }
        return new Request(
                method, rawPath, path, routePattern, pathParams,
                Collections.unmodifiableMap(updated), headers, body, attributes);
    }

    public Request withBody(Object parsedBody) {
        return new Request(
                method, rawPath, path, routePattern, pathParams, queryParams, headers,
                new Body.Parsed(parsedBody), attributes);
    }

    public Request withRawBody(byte[] rawBytes) {
        Body nextBody = (rawBytes == null || rawBytes.length == 0)
                ? Body.EMPTY
                : new Body.Raw(Arrays.copyOf(rawBytes, rawBytes.length), existingCodec());
        return new Request(
                method, rawPath, path, routePattern, pathParams, queryParams, headers, nextBody, attributes);
    }

    public Request withTextBody(String text) {
        Objects.requireNonNull(text, "text must not be null");
        return withTrustedRawBody(text.getBytes(StandardCharsets.UTF_8), Response.TEXT_CONTENT_TYPE);
    }

    public Request withJsonBody(String rawJson) {
        Objects.requireNonNull(rawJson, "rawJson must not be null");
        return withTrustedRawBody(rawJson.getBytes(StandardCharsets.UTF_8), Response.JSON_CONTENT_TYPE);
    }

    Request withCodec(JsonCodec codec) {
        if (codec != null && body instanceof Body.Raw(byte[] bytes, JsonCodec existing) && existing == null) {
            return new Request(
                    method, rawPath, path, routePattern, pathParams, queryParams, headers,
                    new Body.Raw(bytes, codec), attributes);
        }
        return this;
    }

    Request withRouteMatch(String matchedPattern, Map<String, String> matchedParams) {
        return new Request(
                method, rawPath, path, matchedPattern, matchedParams, queryParams, headers, body, attributes);
    }

    static Map<String, List<String>> parseQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> parsed = new LinkedHashMap<>();
        int start = 0;
        while (start <= rawQuery.length()) {
            int separatorIndex = rawQuery.indexOf('&', start);
            int end = separatorIndex >= 0 ? separatorIndex : rawQuery.length();
            if (end > start) {
                int equalsIndex = rawQuery.indexOf('=', start);
                String rawKey;
                String rawValue;
                if (equalsIndex >= 0 && equalsIndex < end) {
                    rawKey = rawQuery.substring(start, equalsIndex);
                    rawValue = rawQuery.substring(equalsIndex + 1, end);
                } else {
                    rawKey = rawQuery.substring(start, end);
                    rawValue = "";
                }
                String decodedKey = decodeQueryComponent(rawKey);
                String decodedValue = decodeQueryComponent(rawValue);
                parsed.computeIfAbsent(decodedKey, ignored -> new ArrayList<>(1)).add(decodedValue);
            }
            if (separatorIndex < 0) {
                break;
            }
            start = separatorIndex + 1;
        }
        if (parsed.isEmpty()) {
            return Map.of();
        }
        parsed.replaceAll((ignored, values) -> List.copyOf(values));
        return Collections.unmodifiableMap(parsed);
    }

    private Request withTrustedRawBody(byte[] bytes, String contentType) {
        Body nextBody = bytes.length == 0 ? Body.EMPTY : new Body.Raw(bytes, existingCodec());
        return new Request(
                method, rawPath, path, routePattern, pathParams, queryParams,
                headers.with("Content-Type", contentType), nextBody, attributes);
    }

    private JsonCodec existingCodec() {
        return body instanceof Body.Raw(byte[] ignored, JsonCodec codec) ? codec : null;
    }

    private static IllegalStateException parsedBodyNotRaw(Object parsedValue) {
        return new IllegalStateException(
                "Request holds a parsed object, not raw bytes: " + parsedValue.getClass().getName());
    }

    private static String decodeQueryComponent(String rawValue) {
        if (rawValue.indexOf('%') < 0 && rawValue.indexOf('+') < 0) {
            return rawValue;
        }
        try {
            return URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException cause) {
            throw new BadRequestException("Invalid URL encoding in query string", cause);
        }
    }

    private static <T> T decodeRawBody(Body.Raw rawBody, JsonType<T> jsonType) {
        byte[] bytes = rawBody.bytes();
        if (bytes.length == 0) {
            throw new BadRequestException("Request body is required");
        }
        JsonCodec codec = rawBody.codec();
        if (codec == null) {
            throw new IllegalStateException("ServerConfig has no JsonCodec configured");
        }
        try {
            T decoded = codec.read(bytes, jsonType);
            if (decoded == null) {
                throw new BadRequestException("Request body must not be null");
            }
            return decoded;
        } catch (JsonCodec.CodecException cause) {
            throw new BadRequestException("Invalid JSON request body: " + cause.getMessage(), cause);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T castParsedBody(Object parsedValue, JsonType<T> jsonType) {
        Class<?> expected = switch (jsonType) {
            case JsonType.OfClass<T>(Class<T> expectedClass) -> expectedClass;
            case JsonType.OfList<?> listType -> List.class;
            case JsonType.OfMap<?, ?> mapType -> Map.class;
        };
        if (!expected.isInstance(parsedValue)) {
            throw new IllegalStateException(
                    "Parsed body type mismatch: expected " + expected.getName()
                            + ", got " + parsedValue.getClass().getName());
        }
        return (T) parsedValue;
    }
}
