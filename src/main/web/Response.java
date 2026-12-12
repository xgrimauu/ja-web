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

    record Bytes(int status, String contentType, byte[] body, Headers headers) implements Response {
        public Bytes {
            Objects.requireNonNull(contentType, "contentType must not be null");
            body = body == null ? new byte[0] : Arrays.copyOf(body, body.length);
            headers = headers != null ? headers : Headers.EMPTY;
        }

        @Override
        public byte[] body() {
            return Arrays.copyOf(body, body.length);
        }

        byte[] internalBytes() {
            return body;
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
        return new Bytes(status, JSON_CONTENT_TYPE, utf8Json.getBytes(StandardCharsets.UTF_8), Headers.EMPTY);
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
        return switch (this) {
            case Json(int code, Object payload, Headers current) ->
                    new Json(code, payload, current.with(name, value));
            case Empty(int code, Headers current) ->
                    new Empty(code, current.with(name, value));
            case Bytes bytesResponse ->
                    new Bytes(bytesResponse.status(), bytesResponse.contentType(), bytesResponse.internalBytes(), bytesResponse.headers().with(name, value));
            case Text(int code, String type, String payload, Headers current) ->
                    new Text(code, type, payload, current.with(name, value));
        };
    }

    default Response addHeader(String name, String value) {
        return switch (this) {
            case Json(int code, Object payload, Headers current) ->
                    new Json(code, payload, current.add(name, value));
            case Empty(int code, Headers current) ->
                    new Empty(code, current.add(name, value));
            case Bytes bytesResponse ->
                    new Bytes(bytesResponse.status(), bytesResponse.contentType(), bytesResponse.internalBytes(), bytesResponse.headers().add(name, value));
            case Text(int code, String type, String payload, Headers current) ->
                    new Text(code, type, payload, current.add(name, value));
        };
    }
}
