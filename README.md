# moka-web

Zero-dependency, reflection-free JSON web library for Java 25, built on `jdk.httpserver` and virtual threads in 17 source files.

`moka-web` separates server and middleware configuration from endpoint declarations. Domain controllers return immutable `Routes` data with zero knowledge of ports, authentication middleware, error policies, or JSON libraries.

## Part of the moka ecosystem

`moka-web` is built for [moka](https://github.com/xgrimauu/moka), a fast Java toolchain designed around flat project layouts, a static `moka.toml` manifest, SHA-256 lockfiles, a warm 128 MB compiler worker, and zero-reflection test discovery.

The `moka` ecosystem grows as small, focused, reflection-free Java 25 source libraries distributed as pinned Git repositories instead of heavyweight frameworks:

- [moka](https://github.com/xgrimauu/moka) is the main build, test, lint, and packaging toolchain.
- [moka-web](https://github.com/xgrimauu/moka-web) is this library, keeping HTTP routing, middleware, error mapping, and in-memory handler tests explicit and fast.
- [moka-arch](https://github.com/xgrimauu/moka-arch) enforces package boundaries and controller method-return rules in one Java 25 file using `java.lang.classfile`.

Read [MANIFESTO.md](https://github.com/xgrimauu/moka/blob/main/MANIFESTO.md) for the full design philosophy and [docs/agents.md](https://github.com/xgrimauu/moka/blob/main/docs/agents.md) for idiomatic `moka-web` patterns when working with coding agents.

## The Moka manifesto

Java is a fast, capable language hidden under twenty years of build-tool and framework cargo cult. Modern OpenJDK starts in under 100 milliseconds and ships records, sealed interfaces, pattern matching, virtual threads, `HttpServer`, `HttpClient`, and `java.lang.classfile` in the standard library.

`moka` and its libraries follow six principles:

1. Flat projects and static manifests replace nested folder trees and imperative build scripts.
2. Explicit code beats hidden runtime magic, classpath scanning, and bytecode proxies.
3. Reflection stays visible rather than silent. Standard Java APIs and compile-time checks are the default.
4. Sub-second feedback changes how humans and coding agents work.
5. Small, focused libraries replace 40-megabyte monolith frameworks.
6. Boring, top-to-bottom Java code is easier for teammates to debug and easier for agents to edit safely.

`moka-web` applies these rules directly to HTTP services. OpenJDK 25 already includes `jdk.httpserver` and virtual threads, so serving JSON endpoints needs 17 plain Java files and zero external JARs.

## Usage

Install [moka](https://github.com/xgrimauu/moka) on macOS or Linux with JDK 25 if it is not installed yet:

```sh
curl -fsSL https://raw.githubusercontent.com/xgrimauu/moka/main/install.sh | sh
```

Add `moka-web` as a local or pinned Git source dependency in `moka.toml`:

```sh
moka add github.com/xgrimauu/moka-web@v0.1.0
```

For local development against a sibling checkout:

```sh
moka add ../moka-web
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

MokaServer server = MokaServer.start(config, router);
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

## Drawbacks and what larger frameworks have that moka-web does not

`moka-web` trades built-in protocol breadth for explicit wiring, fast boot, and zero external dependencies. Consider Jetty, Netty, Undertow, or Spring Web if you need any of the capabilities below:

- HTTP/1.1 only. `moka-web` runs on `jdk.httpserver`, which does not support HTTP/2 multiplexing, HTTP/3, or WebSockets.
- No built-in TLS termination. Terminate HTTPS at a reverse proxy or load balancer in front of `MokaServer`.
- No bundled JSON serializer. `moka-web` defines a tiny `JsonCodec` interface so you plug in Jackson, Gson, or a hand-written serializer without forcing a runtime dependency.
- No streaming multipart upload or server-sent events helper out of the box. `moka-web` buffers request bodies up to `maxBodyBytes` and focuses on JSON request and response APIs.
- No annotation scanning or automatic OpenAPI generation. Routes are registered explicitly as Java values in `Routes.of` and `Router.of`.
- Java 25 requirement. `moka-web` targets modern Java 25 records, sealed interfaces, and virtual threads.

## Verification

Run strict lint and tests in this repository:

```sh
moka lint --strict
moka test
```
