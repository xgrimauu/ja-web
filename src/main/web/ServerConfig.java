package web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record ServerConfig(
        String host,
        int port,
        int backlog,
        long maxBodyBytes,
        Duration shutdownGrace,
        JsonCodec jsonCodec,
        List<Middleware> middleware,
        ErrorPolicy errorPolicy) {

    public static final String DEFAULT_HOST = "0.0.0.0";
    public static final int DEFAULT_PORT = 8080;
    public static final long DEFAULT_MAX_BODY_BYTES = 10L * 1024 * 1024;
    public static final Duration DEFAULT_SHUTDOWN_GRACE = Duration.ofSeconds(5);

    public ServerConfig {
        host = (host == null || host.isBlank()) ? DEFAULT_HOST : host.trim();
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 0 and 65535, got: " + port);
        }
        if (backlog < 0) {
            throw new IllegalArgumentException("backlog must not be negative, got: " + backlog);
        }
        if (maxBodyBytes < 0) {
            throw new IllegalArgumentException("maxBodyBytes must not be negative, got: " + maxBodyBytes);
        }
        shutdownGrace = shutdownGrace != null ? shutdownGrace : DEFAULT_SHUTDOWN_GRACE;
        if (shutdownGrace.isNegative()) {
            throw new IllegalArgumentException("shutdownGrace must not be negative");
        }
        middleware = middleware == null ? List.of() : List.copyOf(middleware);
        errorPolicy = errorPolicy != null ? errorPolicy : ErrorPolicy.defaults();
    }

    public static ServerConfig defaults() {
        return new ServerConfig(
                DEFAULT_HOST,
                DEFAULT_PORT,
                0,
                DEFAULT_MAX_BODY_BYTES,
                DEFAULT_SHUTDOWN_GRACE,
                null,
                List.of(),
                ErrorPolicy.defaults());
    }

    public static ServerConfig defaults(JsonCodec jsonCodec) {
        Objects.requireNonNull(jsonCodec, "jsonCodec must not be null");
        return defaults().withJsonCodec(jsonCodec);
    }

    public ServerConfig withHost(String newHost) {
        return new ServerConfig(newHost, port, backlog, maxBodyBytes, shutdownGrace, jsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withPort(int newPort) {
        return new ServerConfig(host, newPort, backlog, maxBodyBytes, shutdownGrace, jsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withBacklog(int newBacklog) {
        return new ServerConfig(host, port, newBacklog, maxBodyBytes, shutdownGrace, jsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withMaxBodyBytes(long newMaxBodyBytes) {
        return new ServerConfig(host, port, backlog, newMaxBodyBytes, shutdownGrace, jsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withShutdownGrace(Duration newShutdownGrace) {
        return new ServerConfig(host, port, backlog, maxBodyBytes, newShutdownGrace, jsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withJsonCodec(JsonCodec newJsonCodec) {
        return new ServerConfig(host, port, backlog, maxBodyBytes, shutdownGrace, newJsonCodec, middleware, errorPolicy);
    }

    public ServerConfig withMiddleware(Middleware... globalMiddleware) {
        Objects.requireNonNull(globalMiddleware, "middleware must not be null");
        List<Middleware> validated = new ArrayList<>(globalMiddleware.length);
        for (Middleware item : globalMiddleware) {
            validated.add(Objects.requireNonNull(item, "middleware entry must not be null"));
        }
        return new ServerConfig(host, port, backlog, maxBodyBytes, shutdownGrace, jsonCodec, validated, errorPolicy);
    }

    public ServerConfig withMiddleware(List<Middleware> globalMiddleware) {
        Objects.requireNonNull(globalMiddleware, "middleware must not be null");
        List<Middleware> validated = new ArrayList<>(globalMiddleware.size());
        for (Middleware item : globalMiddleware) {
            validated.add(Objects.requireNonNull(item, "middleware entry must not be null"));
        }
        return new ServerConfig(host, port, backlog, maxBodyBytes, shutdownGrace, jsonCodec, validated, errorPolicy);
    }

    public ServerConfig withErrorPolicy(ErrorPolicy newErrorPolicy) {
        Objects.requireNonNull(newErrorPolicy, "errorPolicy must not be null");
        return new ServerConfig(host, port, backlog, maxBodyBytes, shutdownGrace, jsonCodec, middleware, newErrorPolicy);
    }
}
