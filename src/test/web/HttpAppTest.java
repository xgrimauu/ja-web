package web;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static web.Routes.get;
import static web.Routes.post;

class HttpAppTest {

    private static final Request.AttributeKey<String> DEALER_KEY = Request.AttributeKey.of("dealerId");

    static final class InsufficientCreditsException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        InsufficientCreditsException(String message) {
            super(message);
        }
    }

    record CreateJobBody(String vehicleId) {
    }

    record JobCreated(String jobId, String dealerId, String vehicleId) {
    }

    static final class InventoryController {
        Routes routes() {
            return Routes.of(
                    get("/api/v1/stock/dealer-vehicles", this::dealerVehicles)
            );
        }

        private Response dealerVehicles(Request request) {
            String dealerId = request.attribute(DEALER_KEY).orElseThrow();
            return Response.ok(List.of("vehicle-for-" + dealerId));
        }
    }

    static final class AiJobsController {
        Routes routes() {
            return Routes.of(
                    post("/stock/ai-background-removal-jobs", this::createJob),
                    get("/stock/ai-background-removal-jobs/active", this::activeJob)
            );
        }

        private Response createJob(Request request) {
            String dealerId = request.header("X-Dealer-Id").notBlank();
            CreateJobBody body = request.body(CreateJobBody.class, item -> {
                if (item.vehicleId() == null || item.vehicleId().isBlank()) {
                    throw new BadRequestException("vehicleId must not be blank");
                }
            });
            if ("no-credits".equals(dealerId)) {
                throw new InsufficientCreditsException("Not enough credits");
            }
            return Response.accepted(new JobCreated("job-1", dealerId, body.vehicleId()));
        }

        private Response activeJob(Request request) {
            String vehicleId = request.query("vehicleId").required();
            Optional<String> active = "v-active".equals(vehicleId) ? Optional.of("job-99") : Optional.empty();
            return Response.okOrNoContent(active);
        }
    }

    void testDomainControllersMiddlewareOrderAndErrorPolicy() {
        List<String> trace = new ArrayList<>();
        List<Integer> loggedStatuses = new ArrayList<>();

        Middleware accessLog = (request, next) -> {
            trace.add("global-log:before");
            Response response = next.handle(request);
            loggedStatuses.add(response.status());
            trace.add("global-log:after");
            return response.withHeader("X-Request-Id", "req-123");
        };

        Middleware internalGuard = Middleware.onPrefix("/internal", (request, next) -> {
            if (!"secret".equals(request.header("X-Internal-Token").orNull())) {
                return Response.problem(401, "Unauthorized", "Missing internal token");
            }
            return next.handle(request);
        });

        Middleware dealerContext = (request, next) -> {
            trace.add("dealer-auth");
            String dealerId = request.query("dealerId").notBlank();
            return next.handle(request.withAttribute(DEALER_KEY, dealerId));
        };

        ErrorPolicy errors = (request, error) -> switch (error) {
            case BadRequestException bad -> Response.problem(400, "Bad Request", bad.getMessage());
            case InsufficientCreditsException credits -> Response.problem(402, "Payment Required", credits.getMessage());
            default -> Response.problem(500, "Internal Server Error", "Unexpected error");
        };

        InventoryController inventoryController = new InventoryController();
        AiJobsController aiJobsController = new AiJobsController();

        Router router = Router.of(
                Routes.of(get("/health", request -> Response.rawJson(200, "{\"status\":\"UP\"}"))),
                inventoryController.routes().with(dealerContext),
                aiJobsController.routes()
        );

        ServerConfig config = ServerConfig.defaults()
                .withMiddleware(accessLog, internalGuard)
                .withErrorPolicy(errors);

        HttpApp app = HttpApp.of(config, router);

        // 1. Domain controller with scoped middleware and attribute passing.
        Response vehiclesResponse = app.handle(Request.get("/api/v1/stock/dealer-vehicles?dealerId=d1"));
        assert vehiclesResponse.status() == 200;
        assert vehiclesResponse.headers().first("X-Request-Id").equals(Optional.of("req-123"));
        assert vehiclesResponse instanceof Response.Json;
        assert ((Response.Json) vehiclesResponse).body().equals(List.of("vehicle-for-d1"));
        assert trace.equals(List.of("global-log:before", "dealer-auth", "global-log:after"));

        // 2. Pre-routing prefix guard returns 401 before 404 on unknown /internal path.
        Response unauthInternal = app.handle(Request.get("/internal/does-not-exist"));
        assert unauthInternal.status() == 401;

        // 3. Domain exception mapped to 402 and observed by global access log middleware.
        Response noCredits = app.handle(
                Request.post("/stock/ai-background-removal-jobs", new CreateJobBody("v1"))
                        .withHeader("X-Dealer-Id", "no-credits"));
        assert noCredits.status() == 402;
        assert loggedStatuses.equals(List.of(200, 401, 402));

        // 4. Validation failure mapped to 400.
        Response badBody = app.handle(
                Request.post("/stock/ai-background-removal-jobs", new CreateJobBody("  "))
                        .withHeader("X-Dealer-Id", "d1"));
        assert badBody.status() == 400;

        // 5. Optional -> 200 vs 204.
        assert app.handle(Request.get("/stock/ai-background-removal-jobs/active?vehicleId=v-active")).status() == 200;
        assert app.handle(Request.get("/stock/ai-background-removal-jobs/active?vehicleId=v-none")).status() == 204;

        // 6. 405 Method Not Allowed with Allow header.
        Response wrongMethod = app.handle(Request.delete("/health"));
        assert wrongMethod.status() == 405;
        assert wrongMethod.headers().first("Allow").equals(Optional.of("GET"));
    }

    void testCustomErrorPolicyReturningNullPreservesDefaults() {
        ErrorPolicy custom = (request, error) -> switch (error) {
            case InsufficientCreditsException credits ->
                    Response.problem(402, "Payment Required", credits.getMessage());
            default -> null;
        };

        Router router = Router.of(Routes.of(
                get("/credits", request -> {
                    throw new InsufficientCreditsException("No credits");
                }),
                get("/too-large", request -> {
                    throw new MokaServer.PayloadTooLargeException(64);
                }),
                get("/bad", request -> {
                    throw new BadRequestException("Missing field");
                }),
                get("/boom", request -> {
                    throw new IllegalStateException("Unexpected");
                })
        ));

        HttpApp app = HttpApp.of(ServerConfig.defaults().withErrorPolicy(custom), router);

        assert app.handle(Request.get("/credits")).status() == 402;
        assert app.handle(Request.get("/too-large")).status() == 413;
        assert app.handle(Request.get("/bad")).status() == 400;
        assert app.handle(Request.get("/boom")).status() == 500;
    }
}
