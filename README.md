# ja-web

Zero-dependency, reflection-free JSON web library for `ja` projects on Java 25, built on `jdk.httpserver` and virtual threads.

`ja-web` separates server and middleware configuration from endpoint declarations. Domain controllers return immutable `Routes` data with zero knowledge of ports, authentication middleware, error policies, or JSON libraries.

## Usage

Add as a local or pinned Git source dependency in `ja.toml`:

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
    case BadRequestException e -> Response.problem(400, "Bad Request", e.getMessage());
    case InsufficientCreditsException e -> Response.problem(402, "Payment Required", e.getMessage());
    default -> Response.problem(500, "Internal Server Error", "Internal server error");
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

Run tests and lint:

```sh
ja lint --strict
ja test
```
