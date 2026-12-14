# ja-web

Zero-dependency, reflection-free JSON web library for Java 25, built on `jdk.httpserver` and virtual threads in 17 source files.

`ja-web` separates server and middleware configuration from endpoint declarations. Domain controllers return immutable `Routes` data with zero knowledge of ports, authentication middleware, error policies, or JSON libraries.

## Part of the ja ecosystem

`ja-web` is built for [ja](https://github.com/xgrimauu/ja), a fast Java toolchain designed around flat project layouts, a static `ja.toml` manifest, SHA-256 lockfiles, a warm 128 MB compiler worker, and zero-reflection test discovery.

The `ja` ecosystem grows as small, focused, reflection-free Java 25 source libraries distributed as pinned Git repositories instead of heavyweight frameworks:

- [ja](https://github.com/xgrimauu/ja) is the main build, test, lint, and packaging toolchain.
- [ja-web](https://github.com/xgrimauu/ja-web) is this library, keeping HTTP routing, middleware, error mapping, and in-memory handler tests explicit and fast.
- [ja-arch](https://github.com/xgrimauu/ja-arch) enforces package boundaries and controller method-return rules in one Java 25 file using `java.lang.classfile`.

Read [MANIFESTO.md](https://github.com/xgrimauu/ja/blob/main/MANIFESTO.md) for the full design philosophy and [docs/agents.md](https://github.com/xgrimauu/ja/blob/main/docs/agents.md) for idiomatic `ja-web` patterns when working with coding agents.

## The ja manifesto

Java is a fast, capable language hidden under twenty years of build-tool and framework cargo cult. Modern OpenJDK starts in under 100 milliseconds and ships records, sealed interfaces, pattern matching, virtual threads, `HttpServer`, `HttpClient`, and `java.lang.classfile` in the standard library.

`ja` and its libraries follow six principles:

1. Flat projects and static manifests replace nested folder trees and imperative build scripts.
2. Explicit code beats hidden runtime magic, classpath scanning, and bytecode proxies.
3. Reflection stays visible rather than silent. Standard Java APIs and compile-time checks are the default.
4. Sub-second feedback changes how humans and coding agents work.
5. Small, focused libraries replace 40-megabyte monolith frameworks.
6. Boring, top-to-bottom Java code is easier for teammates to debug and easier for agents to edit safely.

`ja-web` applies these rules directly to HTTP services. OpenJDK 25 already includes `jdk.httpserver` and virtual threads, so serving JSON endpoints needs 17 plain Java files and zero external JARs.

## Usage

Install [ja](https://github.com/xgrimauu/ja) on macOS or Linux with JDK 25 if it is not installed yet:

```sh
curl -fsSL https://raw.githubusercontent.com/xgrimauu/ja/main/install.sh | sh
```

Add `ja-web` as a local or pinned Git source dependency in `ja.toml`:

```sh
ja add github.com/xgrimauu/ja-web@v0.1.0
```

For local development against a sibling checkout:

```sh
ja add ../ja-web
```

### Declare endpoints per domain

```java
package inventory;

import web.Request;
import web.Response;
import web.Routes;

import static web.Routes.get;
import static web.Routes.post;

public final class InventoryController {

    private final StockService stockService;

    public InventoryController(StockService stockService) {
        this.stockService = stockService;
    }

    public Routes routes() {
        return Routes.of(
            get("/api/v1/stock/dealer-vehicles", this::dealerVehicles),
            post("/api/v1/stock/duplicate", this::duplicate)
        );
    }

    private Response dealerVehicles(Request req) {
        String dealerId = req.query("dealerId").required();
        return Response.ok(stockService.getDealerVehicles(dealerId));
    }

    private Response duplicate(Request req) {
        String dealerId = req.query("dealerId").notBlank();
        DuplicateRequest body = req.body(DuplicateRequest.class, RequestValidator::validate);
        return Response.ok(stockService.duplicate(dealerId, body));
    }
}
```

### Configure server, middleware, and error policy separately

```java
ErrorPolicy errors = (req, err) -> switch (err) {
    case InsufficientCreditsException e -> Response.problem(402, "Payment Required", e.getMessage());
    default -> null; // falls back to ErrorPolicy.defaults() for 400, 413, and 500
};

ServerConfig config = ServerConfig.defaults(jsonCodec)
    .withPort(8080)
    .withMaxBodyBytes(10L * 1024 * 1024)
    .withShutdownGrace(Duration.ofSeconds(5))
    .withMiddleware(accessLogMiddleware)
    .withErrorPolicy(errors);

Router router = Router.of(
    healthController.routes(),
    inventoryController.routes().with(dealerAuth),
    internalJobsController.routes().with(internalAuth)
);

JaServer server = JaServer.start(config, router);
```

### Test with zero sockets

```java
HttpApp app = HttpApp.of(config, router);
Response res = app.handle(Request.get("/api/v1/stock/dealer-vehicles?dealerId=d1"));
assert res.status() == 200;
```

## Benchmarks

All numbers below were measured locally on Apple Silicon with Temurin JDK 25.0.2.

| Metric | Measured result |
| --- | --- |
| In-memory static GET through `HttpApp.handle` | 75 ns per operation |
| In-memory multi-param JSON POST through `HttpApp.handle` | 545 ns per operation |
| Cold JVM boot to first HTTP 200 | 102.7 ms |
| Loopback throughput at 64 concurrent keep-alive clients | 157,407 req/s, within 6% of raw `jdk.httpserver` |
| Library footprint | 17 Java files, 72.6 KiB, 0 external JARs |

## Drawbacks and what larger frameworks have that ja-web does not

`ja-web` trades built-in protocol breadth for explicit wiring, fast boot, and zero external dependencies. Consider Jetty, Netty, Undertow, or Spring Web if you need any of the capabilities below:

- HTTP/1.1 only. `ja-web` runs on `jdk.httpserver`, which does not support HTTP/2 multiplexing, HTTP/3, or WebSockets.
- No built-in TLS termination. Terminate HTTPS at a reverse proxy or load balancer in front of `JaServer`.
- No bundled JSON serializer. `ja-web` defines a tiny `JsonCodec` interface so you plug in Jackson, Gson, or a hand-written serializer without forcing a runtime dependency.
- No streaming multipart upload or server-sent events helper out of the box. `ja-web` buffers request bodies up to `maxBodyBytes` and focuses on JSON request and response APIs.
- No annotation scanning or automatic OpenAPI generation. Routes are registered explicitly as Java values in `Routes.of` and `Router.of`.
- Java 25 requirement. `ja-web` targets modern Java 25 records, sealed interfaces, and virtual threads.

## Verification

Run strict lint and tests in this repository:

```sh
ja lint --strict
ja test
```
