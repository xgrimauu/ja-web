# moka-web

`moka-web` is a Java 25 HTTP library built on `jdk.httpserver` and virtual threads. Use the same `HttpApp` for in-memory tests and a running server.

## Try the JSON echo service

With [Moka and JDK 25](https://github.com/xgrimauu/moka#quick-start), clone the release and run the example:

```sh
git clone --branch v0.3.0 --depth 1 https://github.com/xgrimauu/moka-web.git
cd moka-web
moka test examples/echo
moka run examples/echo
```

In another terminal, expect `200 OK` and `{"text":"hello"}`:

```sh
curl -i -H 'Content-Type: application/json' -d '{"text":"hello"}' http://127.0.0.1:8097/echo
```

The example's [moka.toml](examples/echo/moka.toml) points to this checkout. `ServerConfig.defaults()` uses a built-in JSON codec. It caches record metadata on first use without scanning the classpath. Use `ServerConfig.defaults(codec)` for a custom mapper.

The default supports concrete records, strings, primitive values and wrappers, arrays, `List<T>` and `Map<String,T>`. Generic records can be written but not decoded. Unknown fields, duplicate keys, missing primitive values and malformed JSON return 400. Missing reference fields arrive as `null`; validate them in the record constructor.

## Make your own

Create a new project and add moka-web. If you're already in an empty project directory, run `moka init` instead of the first two commands.

```sh
moka new echo-api
cd echo-api
moka add github.com/xgrimauu/moka-web@v0.3.0
```

Replace the generated `src/main/Main.java` with [Main.java](examples/echo/src/main/Main.java). Its POST handler decodes the request into a `Message` record and returns it as JSON:

```java
var echo = Routes.post("/echo", req -> Response.ok(req.body(Message.class)));
```

[EchoTest.java](examples/echo/src/test/EchoTest.java) checks that malformed JSON returns `400` and inspects the record before the server encodes it:

```java
var req = Request.post("/echo").withJsonBody("{\"text\":\"hello\"}");
var res = Main.app().handle(req);
assert res.status() == 200;
assert res instanceof Response.Json json && json.body().equals(new Main.Message("hello"));
```

The built-in codec was introduced in v0.3.0. Existing applications can keep using `ServerConfig.defaults(codec)` or `config.withJsonCodec(codec)`.
