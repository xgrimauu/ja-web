package example;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import web.JsonType;
import web.MokaServer;
import web.Response;
import web.Router;
import web.Routes;
import web.ServerConfig;

import static java.nio.charset.StandardCharsets.UTF_8;
import static web.Routes.post;

class DefaultJsonTest {
    private record Item(String name, int count) {
        Item {
            if (count < 0) throw new IllegalArgumentException("private validation detail");
        }
    }

    private record Order(boolean paid, Map<String, List<Item>> items, int[] ids, Item[] extras) {}
    private record Node(Node next) {}

    private static final ServerConfig CONFIG = ServerConfig.defaults()
            .withHost("127.0.0.1").withPort(0).withShutdownGrace(Duration.ZERO);

    void testTypedJsonRoundTrip() throws Exception {
        Router router = Router.of(Routes.of(
                post("/order", req -> {
                    Order order = req.body(Order.class);
                    assert order.items().get("π").getFirst().name().equals("茶🌱\n\"\\");
                    assert order.extras()[0].count() == 2;
                    return Response.created(order);
                }),
                post("/list", req -> Response.ok(req.bodyList(Item.class).getFirst().count())),
                post("/map", req -> Response.ok(req.body(JsonType.mapOf(
                        JsonType.of(String.class), JsonType.listOf(Item.class))).get("x").getFirst().name()))
        ));
        try (MokaServer server = MokaServer.start(CONFIG, router); HttpClient client = HttpClient.newHttpClient()) {
            String item = "{\"name\":null,\"count\":2}";
            String body = "{\"items\":{\"π\":[{\"count\":1,\"name\":\"茶\\ud83c\\udf31\\n\\\"\\\\\"}]},"
                    + "\"ids\":[-1,0],\"extras\":[" + item + "],\"paid\":true}";
            String expected = "{\"paid\":true,\"items\":{\"π\":[{\"name\":\"茶🌱\\n\\\"\\\\\",\"count\":1}]},"
                    + "\"ids\":[-1,0],\"extras\":[" + item + "]}";
            assert send(client, server, "/order", " \n" + body + "\t", 201).equals(expected);
            assert send(client, server, "/list", "[" + item + "]", 200).equals("2");
            assert send(client, server, "/map", "{\"x\":[{\"name\":\"ok\",\"count\":1}]}", 200).equals("\"ok\"");
        }
    }

    void testBadInputIs400() throws Exception {
        Router router = Router.of(Routes.of(
                post("/item", req -> Response.ok(req.body(Item.class))),
                post("/order", req -> Response.ok(req.body(Order.class))),
                post("/node", req -> Response.ok(req.body(Node.class))),
                post("/boolean", req -> Response.ok(req.body(boolean.class))),
                post("/double", req -> Response.ok(req.body(double.class)))
        ));
        try (MokaServer server = MokaServer.start(CONFIG, router); HttpClient client = HttpClient.newHttpClient()) {
            for (String invalid : List.of("", "null", "[]", "{", "{}", "{\"count\":1} {}", "{\"count\":1,}",
                    "{\"count\":1,\"private\":1}", "{\"count\":1,\"count\":2}", "{\"count\":1,\"name\":5}",
                    "{\"count\":1,\"name\":\"\\ud800\"}", "{\"count\":1,\"name\":\"\\u00gg\"}",
                    "{\"count\":1,\"name\":\"a\nb\"}")) {
                send(client, server, "/item", invalid, 400);
            }
            for (String n : List.of("null", "\"1\"", "true", "1.0", "1e1", "01", "+1", "2147483648")) {
                send(client, server, "/item", "{\"count\":" + n + "}", 400);
            }
            send(client, server, "/order", "{\"paid\":\"true\"}", 400);
            send(client, server, "/order", "{\"paid\":true,\"ids\":[\"1\"]}", 400);
            send(client, server, "/order", "{\"paid\":true,\"items\":{\"x\":[{\"count\":\"2\"}]}}", 400);
            byte[] malformed = "{\"count\":1,\"name\":\"x\"}".getBytes(UTF_8);
            malformed[malformed.length - 3] = (byte) 0xff;
            send(client, server, "/item", malformed, 400);
            send(client, server, "/node", "{\"next\":".repeat(1000) + "null" + "}".repeat(1000), 400);
            send(client, server, "/boolean", "\"false\"", 400);
            send(client, server, "/double", "1e999", 400);
            assert send(client, server, "/double", "-1.25e+1", 200).equals("-12.5");
        }
    }

    void testConstructorValidationAndBugs() throws Exception {
        record Broken(String name) {
            Broken {
                if (name == null) throw new IllegalStateException("private bug");
                if (name.isEmpty()) throw new AssertionError("private assertion");
            }
        }
        var failure = new AtomicReference<Throwable>();
        var config = CONFIG.withErrorPolicy((req, error) -> {
            failure.set(error);
            return CONFIG.errorPolicy().map(req, error);
        });
        Router router = Router.of(Routes.of(
                post("/item", req -> Response.ok(req.body(Item.class))),
                post("/broken", req -> Response.ok(req.body(Broken.class)))
        ));
        try (MokaServer server = MokaServer.start(config, router); HttpClient client = HttpClient.newHttpClient()) {
            String body = send(client, server, "/item", "{\"count\":-1}", 400);
            assert body.contains("Invalid JSON request body: Invalid value") : body;
            send(client, server, "/broken", "{}", 500);
            assert failure.get() instanceof IllegalStateException : failure.get();
            send(client, server, "/broken", "{\"name\":\"\"}", 500);
            assert failure.get() instanceof AssertionError : failure.get();
        }
    }

    void testGenericRecordOutput() {
        record Page<T>(List<T> items) {}
        var codec = CONFIG.jsonCodec();
        var page = new Page<>(List.of("one", "two"));
        assert new String(codec.write(page), UTF_8).equals("{\"items\":[\"one\",\"two\"]}");
        try {
            codec.read("{}".getBytes(UTF_8), JsonType.of(Page.class));
            throw new AssertionError("Generic record decoding should fail even when items is omitted");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("Unsupported");
        }
    }

    void testSequentialListOutput() {
        var values = new LinkedList<>(List.of(1, 2, 3)) {
            @Override public Integer get(int index) {
                throw new AssertionError("Indexed access on a linked list");
            }
        };
        assert new String(CONFIG.jsonCodec().write(values), UTF_8).equals("[1,2,3]");
    }

    void testBadOutputIs500() throws Exception {
        List<Object> cycle = new ArrayList<>();
        cycle.add(cycle);
        var invalid = List.of(cycle, Double.NaN, Map.of(1, "private"), new Object(), "\ud800");
        Router router = Router.of(Routes.of(post("/bad", req -> Response.ok(invalid.get(req.body(int.class))))));
        try (MokaServer server = MokaServer.start(CONFIG, router); HttpClient client = HttpClient.newHttpClient()) {
            for (int i = 0; i < invalid.size(); i++) send(client, server, "/bad", Integer.toString(i), 500);
        }
    }

    private static String send(HttpClient client, MokaServer server, String path, String json, int status) throws Exception {
        return send(client, server, path, json.getBytes(UTF_8), status);
    }

    private static String send(HttpClient client, MokaServer server, String path, byte[] bytes, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
        String body = response.body();
        assert response.statusCode() == status : new String(bytes, UTF_8) + " -> " + body;
        assert response.headers().firstValue("Content-Type").orElseThrow().equals(Response.JSON_CONTENT_TYPE);
        if (status >= 400) {
            assert body.contains("\"status\":" + status) : body;
            assert !body.contains("private") && !body.contains("Item") && !body.contains("Exception") : body;
        }
        return body;
    }
}
