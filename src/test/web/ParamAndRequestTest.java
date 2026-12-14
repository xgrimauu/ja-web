package web;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

class ParamAndRequestTest {

    enum JobStatus {
        PENDING,
        DONE
    }

    record SamplePayload(String vehicleId) {
    }

    void testQueryAndHeaderParsing() {
        Request request = Request.get(
                "/internal/jobs?status=DONE&dealerId=dealer-1&from=2026-05-01T10:15:30&page=3&dryRun=TRUE&categories=A,B&categories=C")
                .withHeader("X-Dealer-Id", "dealer-1")
                .withHeader("Content-Type", "text/plain; charset=UTF-8");

        assert request.query("status").asEnum(JobStatus.class).equals(Optional.of(JobStatus.DONE));
        assert request.query("dealerId").notBlank().equals("dealer-1");
        assert request.query("missing").orNull() == null;
        assert request.query("missing").orDefault("fallback").equals("fallback");
        assert request.query("from").orNull(LocalDateTime::parse).equals(LocalDateTime.of(2026, 5, 1, 10, 15, 30));
        assert request.query("to").orNull(LocalDateTime::parse) == null;
        assert request.query("page").asInt(0) == 3;
        assert request.query("size").asInt(25) == 25;
        assert request.query("dryRun").asBoolean(false);
        assert request.query("categories").requiredList().equals(List.of("A", "B", "C"));

        assert request.header("x-dealer-id").required().equals("dealer-1");
        assert request.hasContentType("text/plain");
        assert !request.hasContentType("application/json");
    }

    void testStrictParsingRejectsBadValues() {
        Request request = Request.get("/test?blank=%20%20&dryRun=yes&page=abc&status=NOPE&from=not-a-date");

        assertBadRequest(() -> request.query("missing").required());
        assertBadRequest(() -> request.query("blank").notBlank());
        assertBadRequest(() -> request.query("dryRun").asBoolean(false));
        assertBadRequest(() -> request.query("page").asInt(0));
        assertBadRequest(() -> request.query("status").asEnum(JobStatus.class));
        assertBadRequest(() -> request.query("from").orNull(LocalDateTime::parse));
        assertBadRequest(() -> request.query("missing").requiredList());
        assertBadRequest(() -> request.header("X-Missing").required());
        assertBadRequest(() -> Request.get("/test?q=%ZZ"));
    }

    void testParsedAndRawBodyHandling() {
        SamplePayload payload = new SamplePayload("veh-9");
        Request parsedRequest = Request.post("/jobs", payload);
        SamplePayload decoded = parsedRequest.body(SamplePayload.class, item -> {
            if (item.vehicleId().isBlank()) {
                throw new BadRequestException("vehicleId blank");
            }
        });
        assert decoded.vehicleId().equals("veh-9");

        Request textRequest = Request.post("/webhook").withTextBody("hello-webhook");
        assert textRequest.hasContentType("text/plain");
        assert textRequest.bodyText().equals("hello-webhook");

        Request jsonRequest = Request.post("/jobs").withJsonBody("{\"vehicleId\":\"veh-9\"}");
        assert jsonRequest.hasContentType("application/json");
        assert jsonRequest.bodyText().equals("{\"vehicleId\":\"veh-9\"}");

        Request customDecoded = Request.post("/custom")
                .withRawBody("raw-bytes".getBytes(StandardCharsets.UTF_8));
        String upper = customDecoded.body(bytes -> new String(bytes, StandardCharsets.UTF_8).toUpperCase());
        assert upper.equals("RAW-BYTES");

        assertBadRequest(() -> Request.post("/empty").body(SamplePayload.class));
    }

    void testResponseFactoriesAndGuards() {
        Response nullOk = Response.ok(null);
        assert nullOk instanceof Response.Empty;
        assert nullOk.status() == 200;

        Response present = Response.okOrNotFound(Optional.of("found"));
        assert present instanceof Response.Json;
        assert present.status() == 200;

        Response missing404 = Response.okOrNotFound(Optional.empty());
        assert missing404 instanceof Response.Empty;
        assert missing404.status() == 404;

        Response missing204 = Response.okOrNoContent(Optional.empty());
        assert missing204 instanceof Response.Empty;
        assert missing204.status() == 204;

        Response rawJson = Response.rawJson(200, "{\"ok\":true}");
        assert rawJson instanceof Response.Text text
                && text.contentType().equals(Response.JSON_CONTENT_TYPE)
                && text.body().equals("{\"ok\":true}");

        byte[] source = new byte[]{1, 2, 3};
        Response withHeader = Response.bytes(200, "application/octet-stream", source).withHeader("X-Test", "1");
        source[0] = 9;
        assert withHeader instanceof Response.Bytes bytes
                && Arrays.equals(bytes.body(), new byte[]{1, 2, 3})
                && bytes.headers().first("X-Test").equals(Optional.of("1"));

        boolean rejectedOptional = false;
        try {
            Response.ok(Optional.of("wrong"));
        } catch (IllegalArgumentException expected) {
            rejectedOptional = true;
        }
        assert rejectedOptional;
    }

    private static void assertBadRequest(Runnable action) {
        boolean threw = false;
        try {
            action.run();
        } catch (BadRequestException expected) {
            threw = true;
        }
        assert threw;
    }
}
