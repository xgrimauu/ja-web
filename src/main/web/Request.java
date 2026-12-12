package web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

public final class Request {

    private final HttpMethod method;
    private final String rawPath;
    private final String path;
    private final String routePattern;
    private final Map<String, String> pathParams;
    private final Map<String, List<String>> queryParams;
    private final Headers headers;
    private final Body body;
    private final Map<AttributeKey<?>, Object> attributes;

    public Request(
            HttpMethod method,
            String rawPath,
            String routePattern,
            Map<String, String> pathParams,
            Map<String, List<String>> queryParams,
            Headers headers,
            Body body,
            Map<AttributeKey<?>, Object> attributes) {
        this.method = Objects.requireNonNull(method, "method must not be null");
        this.rawPath = rawPath == null || rawPath.isEmpty() ? "/" : rawPath;
        this.path = UrlCoding.normalizePath(this.rawPath);
        this.routePattern = routePattern;
        this.pathParams = pathParams == null || pathParams.isEmpty() ? Map.of() : Map.copyOf(pathParams);
        this.queryParams = copyQueryParams(queryParams);
        this.headers = headers != null ? headers : Headers.EMPTY;
        this.body = body != null ? body : Body.EMPTY;
        this.attributes = attributes == null || attributes.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(attributes));
    }

    public static Request of(HttpMethod method, String pathWithOptionalQuery) {
        Objects.requireNonNull(method, "method must not be null");
        Objects.requireNonNull(pathWithOptionalQuery, "path must not be null");
        int queryIndex = pathWithOptionalQuery.indexOf('?');
        String rawPath = queryIndex >= 0 ? pathWithOptionalQuery.substring(0, queryIndex) : pathWithOptionalQuery;
        String rawQuery = queryIndex >= 0 ? pathWithOptionalQuery.substring(queryIndex + 1) : null;
        return new Request(
                method,
                rawPath,
                null,
                Map.of(),
                UrlCoding.parseQuery(rawQuery),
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

    public static Request postJson(String pathWithOptionalQuery, String rawJson) {
        return of(HttpMethod.POST, pathWithOptionalQuery)
                .withHeader("Content-Type", "application/json")
                .withRawBody(rawJson.getBytes(StandardCharsets.UTF_8));
    }

    public static Request put(String pathWithOptionalQuery, Object parsedBody) {
        return of(HttpMethod.PUT, pathWithOptionalQuery).withBody(parsedBody);
    }

    public static Request putJson(String pathWithOptionalQuery, String rawJson) {
        return of(HttpMethod.PUT, pathWithOptionalQuery)
                .withHeader("Content-Type", "application/json")
                .withRawBody(rawJson.getBytes(StandardCharsets.UTF_8));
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

    public Body body() {
        return body;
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
        Objects.requireNonNull(validator, "validator must not be null");
        T decoded = body(type);
        validator.accept(decoded);
        return decoded;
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
        byte[] bytes = rawBody();
        if (bytes.length == 0) {
            throw new BadRequestException("Request body is required");
        }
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
            case Body.Empty() -> new byte[0];
            case Body.Raw rawBody -> rawBody.bytes();
            case Body.Parsed(Object parsedValue) ->
                    throw new IllegalStateException("Request holds a parsed object, not raw bytes: " + parsedValue.getClass().getName());
        };
    }

    public String bodyText() {
        return new String(rawBody(), StandardCharsets.UTF_8);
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
        return new Request(method, rawPath, routePattern, pathParams, queryParams, headers, body, updated);
    }

    public Request withHeader(String name, String value) {
        return new Request(method, rawPath, routePattern, pathParams, queryParams, headers.with(name, value), body, attributes);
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
        return new Request(method, rawPath, routePattern, pathParams, updated, headers, body, attributes);
    }

    public Request withBody(Object parsedBody) {
        return new Request(method, rawPath, routePattern, pathParams, queryParams, headers, new Body.Parsed(parsedBody), attributes);
    }

    public Request withRawBody(byte[] rawBytes) {
        JsonCodec existingCodec = body instanceof Body.Raw raw ? raw.codec() : null;
        return new Request(method, rawPath, routePattern, pathParams, queryParams, headers, new Body.Raw(rawBytes, existingCodec), attributes);
    }

    public Request withTextBody(String text) {
        Objects.requireNonNull(text, "text must not be null");
        return withHeader("Content-Type", "text/plain; charset=utf-8")
                .withRawBody(text.getBytes(StandardCharsets.UTF_8));
    }

    Request withCodec(JsonCodec codec) {
        if (codec == null) {
            return this;
        }
        if (body instanceof Body.Raw raw && raw.codec() == null) {
            return new Request(
                    method,
                    rawPath,
                    routePattern,
                    pathParams,
                    queryParams,
                    headers,
                    new Body.Raw(raw.internalBytes(), codec),
                    attributes);
        }
        return this;
    }

    Request withRouteMatch(String matchedPattern, Map<String, String> matchedParams) {
        return new Request(method, rawPath, matchedPattern, matchedParams, queryParams, headers, body, attributes);
    }

    private static <T> T decodeRawBody(Body.Raw rawBody, JsonType<T> jsonType) {
        byte[] bytes = rawBody.internalBytes();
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
        } catch (JsonCodecException cause) {
            throw new BadRequestException("Invalid JSON request body: " + cause.getMessage(), cause);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T castParsedBody(Object parsedValue, JsonType<T> jsonType) {
        return switch (jsonType) {
            case JsonType.OfClass<T>(Class<T> expectedClass) -> {
                if (!expectedClass.isInstance(parsedValue)) {
                    throw new IllegalStateException(
                            "Parsed body type mismatch: expected " + expectedClass.getName()
                                    + ", got " + parsedValue.getClass().getName());
                }
                yield expectedClass.cast(parsedValue);
            }
            case JsonType.OfList<?> listType -> {
                if (!(parsedValue instanceof List<?> list)) {
                    throw new IllegalStateException(
                            "Parsed body type mismatch: expected List, got " + parsedValue.getClass().getName());
                }
                yield (T) list;
            }
            case JsonType.OfSet<?> setType -> {
                if (!(parsedValue instanceof Set<?> set)) {
                    throw new IllegalStateException(
                            "Parsed body type mismatch: expected Set, got " + parsedValue.getClass().getName());
                }
                yield (T) set;
            }
            case JsonType.OfMap<?, ?> mapType -> {
                if (!(parsedValue instanceof Map<?, ?> map)) {
                    throw new IllegalStateException(
                            "Parsed body type mismatch: expected Map, got " + parsedValue.getClass().getName());
                }
                yield (T) map;
            }
        };
    }

    private static Map<String, List<String>> copyQueryParams(Map<String, List<String>> queryParams) {
        if (queryParams == null || queryParams.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> copy = new LinkedHashMap<>(queryParams.size());
        for (Map.Entry<String, List<String>> entry : queryParams.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }
}
