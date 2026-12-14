package web;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

public sealed interface Response permits Response.Json, Response.Empty, Response.Bytes, Response.Text {

    String JSON_CONTENT_TYPE = "application/json; charset=utf-8";
    String TEXT_CONTENT_TYPE = "text/plain; charset=utf-8";

    int status();

    Headers headers();

    record ErrorBody(int status, String title, String detail) {

        byte[] toJsonBytes() {
            return toJsonString().getBytes(StandardCharsets.UTF_8);
        }

        String toJsonString() {
            StringBuilder builder = new StringBuilder(96);
            builder.append("{\"status\":").append(status);
            builder.append(",\"title\":");
            appendJsonString(builder, title);
            builder.append(",\"detail\":");
            appendJsonString(builder, detail);
            builder.append('}');
            return builder.toString();
        }

        private static void appendJsonString(StringBuilder builder, String value) {
            if (value == null) {
                builder.append("null");
                return;
            }
            builder.append('"');
            for (int index = 0; index < value.length(); index++) {
                char ch = value.charAt(index);
                switch (ch) {
                    case '"' -> builder.append("\\\"");
                    case '\\' -> builder.append("\\\\");
                    case '\b' -> builder.append("\\b");
                    case '\f' -> builder.append("\\f");
                    case '\n' -> builder.append("\\n");
                    case '\r' -> builder.append("\\r");
                    case '\t' -> builder.append("\\t");
                    default -> {
                        if (ch < 0x20) {
                            final String hexDigits = "0123456789abcdef";
                            builder.append("\\u00")
                                    .append(hexDigits.charAt((ch >> 4) & 0xf))
                                    .append(hexDigits.charAt(ch & 0xf));
                        } else {
                            builder.append(ch);
                        }
                    }
                }
            }
            builder.append('"');
        }
    }

    record Json(int status, Object body, Headers headers) implements Response {
        public Json {
            Objects.requireNonNull(body, "body must not be null");
            if (body instanceof Optional<?>) {
                throw new IllegalArgumentException(
                        "Pass Optional values to Response.okOrNotFound or Response.okOrNoContent instead of Response.json");
            }
            headers = headers != null ? headers : Headers.EMPTY;
        }
    }

    record Empty(int status, Headers headers) implements Response {
        public Empty {
            headers = headers != null ? headers : Headers.EMPTY;
        }
    }

    final class Bytes implements Response {

        private final int status;
        private final String contentType;
        private final byte[] body;
        private final Headers headers;

        public Bytes(int status, String contentType, byte[] body, Headers headers) {
            this(
                    status,
                    headers != null ? headers : Headers.EMPTY,
                    Objects.requireNonNull(contentType, "contentType must not be null"),
                    (body == null || body.length == 0) ? Request.EMPTY_BYTES : Arrays.copyOf(body, body.length));
        }

        private Bytes(int status, Headers headers, String contentType, byte[] trustedBody) {
            this.status = status;
            this.headers = headers;
            this.contentType = contentType;
            this.body = trustedBody;
        }

        @Override
        public int status() {
            return status;
        }

        public String contentType() {
            return contentType;
        }

        public byte[] body() {
            return body.length == 0 ? Request.EMPTY_BYTES : Arrays.copyOf(body, body.length);
        }

        @Override
        public Headers headers() {
            return headers;
        }

        byte[] internalBytes() {
            return body;
        }

        Bytes withHeaders(Headers updatedHeaders) {
            return new Bytes(status, updatedHeaders, contentType, body);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof Bytes otherBytes
                    && status == otherBytes.status
                    && contentType.equals(otherBytes.contentType)
                    && Arrays.equals(body, otherBytes.body)
                    && headers.equals(otherBytes.headers);
        }

        @Override
        public int hashCode() {
            int result = Objects.hash(status, contentType, headers);
            return 31 * result + Arrays.hashCode(body);
        }

        @Override
        public String toString() {
            return "Bytes[status=" + status + ", contentType=" + contentType
                    + ", length=" + body.length + ", headers=" + headers + "]";
        }
    }

    record Text(int status, String contentType, String body, Headers headers) implements Response {
        public Text {
            Objects.requireNonNull(contentType, "contentType must not be null");
            Objects.requireNonNull(body, "body must not be null");
            headers = headers != null ? headers : Headers.EMPTY;
        }
    }

    static Response ok(Object body) {
        return json(200, body);
    }

    static Response ok() {
        return new Empty(200, Headers.EMPTY);
    }

    static Response created(Object body) {
        return json(201, body);
    }

    static Response accepted(Object body) {
        return json(202, body);
    }

    static Response accepted() {
        return new Empty(202, Headers.EMPTY);
    }

    static Response noContent() {
        return new Empty(204, Headers.EMPTY);
    }

    static Response notFound() {
        return new Empty(404, Headers.EMPTY);
    }

    static Response status(int status) {
        return new Empty(status, Headers.EMPTY);
    }

    static Response json(int status, Object body) {
        if (body == null) {
            return new Empty(status, Headers.EMPTY);
        }
        return new Json(status, body, Headers.EMPTY);
    }

    static Response rawJson(int status, byte[] utf8Json) {
        Objects.requireNonNull(utf8Json, "utf8Json must not be null");
        return new Bytes(status, JSON_CONTENT_TYPE, utf8Json, Headers.EMPTY);
    }

    static Response rawJson(int status, String utf8Json) {
        Objects.requireNonNull(utf8Json, "utf8Json must not be null");
        return new Text(status, JSON_CONTENT_TYPE, utf8Json, Headers.EMPTY);
    }

    static Response text(int status, String body) {
        return new Text(status, TEXT_CONTENT_TYPE, body, Headers.EMPTY);
    }

    static Response bytes(int status, String contentType, byte[] body) {
        return new Bytes(status, contentType, body, Headers.EMPTY);
    }

    static Response okOrNotFound(Optional<?> body) {
        Objects.requireNonNull(body, "body must not be null");
        return body.map(Response::ok).orElseGet(Response::notFound);
    }

    static Response okOrNoContent(Optional<?> body) {
        Objects.requireNonNull(body, "body must not be null");
        return body.map(Response::ok).orElseGet(Response::noContent);
    }

    static Response problem(int status, String title, String detail) {
        return new Json(status, new ErrorBody(status, title, detail), Headers.EMPTY);
    }

    default Response withHeader(String name, String value) {
        return withHeaders(headers().with(name, value));
    }

    default Response addHeader(String name, String value) {
        return withHeaders(headers().add(name, value));
    }

    private Response withHeaders(Headers updatedHeaders) {
        return switch (this) {
            case Json(int code, Object payload, Headers ignored) ->
                    new Json(code, payload, updatedHeaders);
            case Empty(int code, Headers ignored) ->
                    new Empty(code, updatedHeaders);
            case Bytes bytesResponse ->
                    bytesResponse.withHeaders(updatedHeaders);
            case Text(int code, String type, String payload, Headers ignored) ->
                    new Text(code, type, payload, updatedHeaders);
        };
    }
}
