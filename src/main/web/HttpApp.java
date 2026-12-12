package web;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public final class HttpApp {

    private final ServerConfig config;
    private final Router router;
    private final Map<Route, Handler> compiledRouteHandlers;
    private final Handler pipeline;

    private HttpApp(ServerConfig config, Router router) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.router = Objects.requireNonNull(router, "router must not be null");
        this.compiledRouteHandlers = new IdentityHashMap<>(router.routes().size());
        for (Route route : router.routes()) {
            this.compiledRouteHandlers.put(route, applyMiddleware(route.handler(), route.middleware()));
        }
        Handler errorGuardedDispatch = request -> {
            try {
                return dispatch(request);
            } catch (Throwable error) {
                return mapError(request, error);
            }
        };
        this.pipeline = applyMiddleware(errorGuardedDispatch, config.middleware());
    }

    public static HttpApp of(ServerConfig config, Router router) {
        return new HttpApp(config, router);
    }

    public static HttpApp of(ServerConfig config, Routes... groups) {
        return new HttpApp(config, Router.of(groups));
    }

    public ServerConfig config() {
        return config;
    }

    public Router router() {
        return router;
    }

    public Response handle(Request request) {
        Objects.requireNonNull(request, "request must not be null");
        Request prepared = request.withCodec(config.jsonCodec());
        try {
            Response response = pipeline.handle(prepared);
            return response != null ? response : Response.noContent();
        } catch (Throwable error) {
            return mapError(prepared, error);
        }
    }

    Response mapError(Request request, Throwable error) {
        try {
            Response mapped = config.errorPolicy().map(request, error);
            if (mapped != null) {
                return mapped;
            }
        } catch (Throwable policyFailure) {
            error.addSuppressed(policyFailure);
        }
        return Response.rawJson(
                500,
                ErrorJson.encode(new ErrorBody(500, "Internal Server Error", "Internal server error")));
    }

    private Response dispatch(Request request) throws Exception {
        Router.Match match = router.match(request.method(), request.rawPath());
        return switch (match) {
            case Router.Match.NotFound() ->
                    Response.problem(404, "Not Found", "No route for " + request.method() + " " + request.path());
            case Router.Match.MethodNotAllowed(Set<HttpMethod> allowedMethods) -> {
                String allowHeader = allowedMethods.stream()
                        .map(Enum::name)
                        .collect(Collectors.joining(", "));
                yield Response.problem(
                        405,
                        "Method Not Allowed",
                        "Method " + request.method() + " not allowed on " + request.path())
                        .withHeader("Allow", allowHeader);
            }
            case Router.Match.Matched(Route route, String routePattern, Map<String, String> pathParams) -> {
                Request matchedRequest = request.withRouteMatch(routePattern, pathParams);
                Handler routeChain = compiledRouteHandlers.getOrDefault(route, route.handler());
                Response response = routeChain.handle(matchedRequest);
                yield response != null ? response : Response.noContent();
            }
        };
    }

    private static Handler applyMiddleware(Handler target, List<Middleware> middlewareList) {
        Handler chain = target;
        for (int index = middlewareList.size() - 1; index >= 0; index--) {
            Middleware current = middlewareList.get(index);
            Handler next = chain;
            chain = request -> current.handle(request, next);
        }
        return chain;
    }
}
