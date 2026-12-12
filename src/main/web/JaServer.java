package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class JaServer implements AutoCloseable {

    private static final int READ_BUFFER_SIZE = 8192;
    private static final byte[] EMPTY_BYTES = new byte[0];

    private final HttpApp app;
    private final HttpServer httpServer;
    private final ExecutorService requestExecutor;
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    private JaServer(HttpApp app, HttpServer httpServer, ExecutorService requestExecutor) {
        this.app = app;
        this.httpServer = httpServer;
        this.requestExecutor = requestExecutor;
    }

    public static JaServer start(ServerConfig config, Router router) throws IOException {
        return start(HttpApp.of(config, router));
    }

    public static JaServer start(ServerConfig config, Routes... groups) throws IOException {
        return start(HttpApp.of(config, groups));
    }

    public static JaServer start(HttpApp app) throws IOException {
        Objects.requireNonNull(app, "app must not be null");
        ServerConfig config = app.config();
        InetSocketAddress bindAddress = new InetSocketAddress(config.host(), config.port());
        HttpServer httpServer = HttpServer.create(bindAddress, config.backlog());
        ExecutorService requestExecutor = Executors.newVirtualThreadPerTaskExecutor();
        JaServer server = new JaServer(app, httpServer, requestExecutor);
        httpServer.setExecutor(requestExecutor);
        httpServer.createContext("/", server::handleExchange);
        httpServer.start();
        return server;
    }

    public int port() {
        return httpServer.getAddress().getPort();
    }

    public HttpApp app() {
        return app;
    }

    public void stop() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }
        int graceSeconds = (int) Math.min(Integer.MAX_VALUE, app.config().shutdownGrace().toSeconds());
        try {
            httpServer.stop(graceSeconds);
        } finally {
            requestExecutor.close();
        }
    }

    @Override
    public void close() {
        stop();
    }

    private void handleExchange(HttpExchange exchange) {
        try {
            Optional<HttpMethod> parsedMethod = HttpMethod.parse(exchange.getRequestMethod());
            if (parsedMethod.isEmpty()) {
                writeResponse(
                        exchange,
                        null,
                        Response.rawJson(
                                501,
                                ErrorJson.encode(new ErrorBody(
                                        501,
                                        "Not Implemented",
                                        "Unsupported HTTP method: " + exchange.getRequestMethod()))),
                        false);
                return;
            }

            HttpMethod method = parsedMethod.get();
            String rawPath = exchange.getRequestURI().getRawPath();
            String rawQuery = exchange.getRequestURI().getRawQuery();
            Headers requestHeaders = Headers.of(exchange.getRequestHeaders());

            Request request;
            try {
                Map<String, List<String>> queryParams = UrlCoding.parseQuery(rawQuery);
                byte[] bodyBytes = readBoundedBody(exchange, requestHeaders, app.config().maxBodyBytes());
                Body body = bodyBytes.length == 0
                        ? Body.EMPTY
                        : new Body.Raw(bodyBytes, app.config().jsonCodec());
                request = new Request(method, rawPath, null, Map.of(), queryParams, requestHeaders, body, Map.of());
            } catch (Throwable intakeError) {
                Request partialRequest = new Request(
                        method, rawPath, null, Map.of(), Map.of(), requestHeaders, Body.EMPTY, Map.of());
                Response errorResponse = app.mapError(partialRequest, intakeError);
                writeResponse(exchange, partialRequest, errorResponse, method == HttpMethod.HEAD);
                return;
            }

            Response response = app.handle(request);
            writeResponse(exchange, request, response, method == HttpMethod.HEAD);
        } catch (IOException ignored) {
            // Client disconnected before response finished.
        } finally {
            exchange.close();
        }
    }

    private void writeResponse(HttpExchange exchange, Request request, Response response, boolean headOnly)
            throws IOException {
        Response finalResponse = response != null ? response : Response.noContent();
        byte[] payloadBytes;
        String contentType;

        switch (finalResponse) {
            case Response.Empty empty -> {
                payloadBytes = null;
                contentType = null;
            }
            case Response.Bytes bytesResponse -> {
                payloadBytes = bytesResponse.internalBytes();
                contentType = bytesResponse.contentType();
            }
            case Response.Text textResponse -> {
                payloadBytes = textResponse.body().getBytes(StandardCharsets.UTF_8);
                contentType = textResponse.contentType();
            }
            case Response.Json jsonResponse -> {
                try {
                    payloadBytes = encodeJsonBody(jsonResponse.body());
                    contentType = Response.JSON_CONTENT_TYPE;
                } catch (Throwable encodeError) {
                    Response fallback = request != null
                            ? app.mapError(request, encodeError)
                            : Response.rawJson(
                                    500,
                                    ErrorJson.encode(new ErrorBody(
                                            500,
                                            "Internal Server Error",
                                            "Failed to serialize response")));
                    writeFallbackResponse(exchange, fallback, headOnly);
                    return;
                }
            }
        }

        sendHeadersAndBody(exchange, finalResponse.status(), finalResponse.headers(), contentType, payloadBytes, headOnly);
    }

    private void writeFallbackResponse(HttpExchange exchange, Response fallback, boolean headOnly) throws IOException {
        byte[] payloadBytes;
        String contentType;
        switch (fallback) {
            case Response.Empty empty -> {
                payloadBytes = null;
                contentType = null;
            }
            case Response.Bytes bytesResponse -> {
                payloadBytes = bytesResponse.internalBytes();
                contentType = bytesResponse.contentType();
            }
            case Response.Text textResponse -> {
                payloadBytes = textResponse.body().getBytes(StandardCharsets.UTF_8);
                contentType = textResponse.contentType();
            }
            case Response.Json jsonResponse -> {
                try {
                    payloadBytes = encodeJsonBody(jsonResponse.body());
                } catch (Throwable ignored) {
                    payloadBytes = ErrorJson.encode(
                            new ErrorBody(500, "Internal Server Error", "Failed to serialize response"));
                }
                contentType = Response.JSON_CONTENT_TYPE;
            }
        }
        sendHeadersAndBody(exchange, fallback.status(), fallback.headers(), contentType, payloadBytes, headOnly);
    }

    private byte[] encodeJsonBody(Object body) {
        JsonCodec codec = app.config().jsonCodec();
        if (codec != null) {
            return codec.write(body);
        }
        if (body instanceof ErrorBody errorBody) {
            return ErrorJson.encode(errorBody);
        }
        throw new IllegalStateException("ServerConfig has no JsonCodec configured");
    }

    private static void sendHeadersAndBody(
            HttpExchange exchange,
            int status,
            Headers headers,
            String defaultContentType,
            byte[] payloadBytes,
            boolean headOnly) throws IOException {
        for (Map.Entry<String, List<String>> entry : headers.asMap().entrySet()) {
            for (String value : entry.getValue()) {
                exchange.getResponseHeaders().add(entry.getKey(), value);
            }
        }
        if (defaultContentType != null && !headers.contains("Content-Type")) {
            exchange.getResponseHeaders().set("Content-Type", defaultContentType);
        }
        if (payloadBytes == null || payloadBytes.length == 0) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        if (headOnly) {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(payloadBytes.length));
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, payloadBytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(payloadBytes);
        }
    }

    private static byte[] readBoundedBody(HttpExchange exchange, Headers headers, long maxBodyBytes) throws IOException {
        Optional<String> contentLengthHeader = headers.first("Content-Length");
        Optional<String> transferEncodingHeader = headers.first("Transfer-Encoding");
        if (contentLengthHeader.isEmpty() && transferEncodingHeader.isEmpty()) {
            return EMPTY_BYTES;
        }
        int initialCapacity = 256;
        if (contentLengthHeader.isPresent()) {
            try {
                long declaredLength = Long.parseLong(contentLengthHeader.get().trim());
                if (declaredLength == 0) {
                    return EMPTY_BYTES;
                }
                if (declaredLength > maxBodyBytes) {
                    throw new PayloadTooLargeException(maxBodyBytes);
                }
                if (declaredLength > 0 && declaredLength <= READ_BUFFER_SIZE) {
                    initialCapacity = (int) declaredLength;
                }
            } catch (NumberFormatException ignored) {
                // Fall back to bounded stream reading below.
            }
        }

        try (InputStream input = exchange.getRequestBody()) {
            int chunkSize = Math.min(READ_BUFFER_SIZE, Math.max(initialCapacity, 256));
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(initialCapacity);
            byte[] chunk = new byte[chunkSize];
            long totalRead = 0;
            int bytesRead;
            while ((bytesRead = input.read(chunk)) != -1) {
                totalRead += bytesRead;
                if (totalRead > maxBodyBytes) {
                    throw new PayloadTooLargeException(maxBodyBytes);
                }
                buffer.write(chunk, 0, bytesRead);
            }
            return totalRead == 0 ? EMPTY_BYTES : buffer.toByteArray();
        }
    }
}
