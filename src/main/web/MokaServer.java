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

public final class MokaServer implements AutoCloseable {

    public static final class PayloadTooLargeException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final long maxBodyBytes;

        public PayloadTooLargeException(long maxBodyBytes) {
            super("Request body exceeds maximum size of " + maxBodyBytes + " bytes");
            this.maxBodyBytes = maxBodyBytes;
        }

        public long maxBodyBytes() {
            return maxBodyBytes;
        }
    }

    private static final int READ_BUFFER_SIZE = 8192;
    private static final byte[] SERIALIZATION_ERROR_JSON =
            new Response.ErrorBody(500, "Internal Server Error", "Failed to serialize response").toJsonBytes();

    private final HttpApp app;
    private final HttpServer httpServer;
    private final ExecutorService requestExecutor;
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    private MokaServer(HttpApp app, HttpServer httpServer, ExecutorService requestExecutor) {
        this.app = app;
        this.httpServer = httpServer;
        this.requestExecutor = requestExecutor;
    }

    public static MokaServer start(ServerConfig config, Router router) throws IOException {
        return start(HttpApp.of(config, router));
    }

    public static MokaServer start(HttpApp app) throws IOException {
        Objects.requireNonNull(app, "app must not be null");
        ServerConfig config = app.config();
        InetSocketAddress bindAddress = new InetSocketAddress(config.host(), config.port());
        HttpServer httpServer = HttpServer.create(bindAddress, config.backlog());
        ExecutorService requestExecutor = Executors.newVirtualThreadPerTaskExecutor();
        MokaServer server = new MokaServer(app, httpServer, requestExecutor);
        httpServer.setExecutor(requestExecutor);
        httpServer.createContext("/", server::handleExchange);
        httpServer.start();
        return server;
    }

    public int port() {
        return httpServer.getAddress().getPort();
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
            HttpMethod method = HttpMethod.parseOrNull(exchange.getRequestMethod());
            if (method == null) {
                writeResponse(
                        exchange,
                        null,
                        Response.problem(501, "Not Implemented", "Unsupported HTTP method: " + exchange.getRequestMethod()),
                        false,
                        false);
                return;
            }

            String rawPath = exchange.getRequestURI().getRawPath();
            String rawQuery = exchange.getRequestURI().getRawQuery();
            Headers requestHeaders = Headers.of(exchange.getRequestHeaders());

            Request request;
            try {
                Map<String, List<String>> queryParams = Request.parseQuery(rawQuery);
                byte[] bodyBytes = readBoundedBody(exchange, requestHeaders, app.config().maxBodyBytes());
                request = Request.fromExchange(
                        method, rawPath, queryParams, requestHeaders, bodyBytes, app.config().jsonCodec());
            } catch (Throwable intakeError) {
                Request partialRequest = Request.fromExchange(
                        method, rawPath, Map.of(), requestHeaders, Request.EMPTY_BYTES, null);
                Response errorResponse = app.mapError(partialRequest, intakeError);
                writeResponse(exchange, partialRequest, errorResponse, method == HttpMethod.HEAD, false);
                return;
            }

            Response response = app.handle(request);
            writeResponse(exchange, request, response, method == HttpMethod.HEAD, true);
        } catch (IOException ignored) {
            // Client disconnected before response finished.
        } finally {
            exchange.close();
        }
    }

    private void writeResponse(
            HttpExchange exchange,
            Request request,
            Response response,
            boolean headOnly,
            boolean allowErrorMapping) throws IOException {
        Response finalResponse = response != null ? response : Response.noContent();
        int status = finalResponse.status();
        Headers headers = finalResponse.headers();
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
                    if (allowErrorMapping && request != null) {
                        writeResponse(exchange, request, app.mapError(request, encodeError), headOnly, false);
                        return;
                    }
                    status = 500;
                    headers = Headers.EMPTY;
                    payloadBytes = SERIALIZATION_ERROR_JSON;
                    contentType = Response.JSON_CONTENT_TYPE;
                }
            }
        }

        sendHeadersAndBody(exchange, status, headers, contentType, payloadBytes, headOnly);
    }

    private byte[] encodeJsonBody(Object body) {
        if (body instanceof Response.ErrorBody errorBody) {
            return errorBody.toJsonBytes();
        }
        JsonCodec codec = app.config().jsonCodec();
        if (codec == null) {
            throw new IllegalStateException("ServerConfig has no JsonCodec configured");
        }
        return codec.write(body);
    }

    private static void sendHeadersAndBody(
            HttpExchange exchange,
            int status,
            Headers headers,
            String defaultContentType,
            byte[] payloadBytes,
            boolean headOnly) throws IOException {
        var responseHeaders = exchange.getResponseHeaders();
        headers.forEach((name, values) -> {
            for (String value : values) {
                responseHeaders.add(name, value);
            }
        });
        if (defaultContentType != null && !headers.contains("Content-Type")) {
            responseHeaders.set("Content-Type", defaultContentType);
        }
        if (payloadBytes == null || payloadBytes.length == 0) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        if (headOnly) {
            responseHeaders.set("Content-Length", String.valueOf(payloadBytes.length));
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
            return Request.EMPTY_BYTES;
        }
        int initialCapacity = 256;
        if (contentLengthHeader.isPresent()) {
            try {
                long declaredLength = Long.parseLong(contentLengthHeader.get().trim());
                if (declaredLength == 0) {
                    return Request.EMPTY_BYTES;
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
            return totalRead == 0 ? Request.EMPTY_BYTES : buffer.toByteArray();
        }
    }
}
