package web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public record Route(HttpMethod method, String path, Handler handler, List<Middleware> middleware) {

    public Route {
        Objects.requireNonNull(method, "method must not be null");
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        path = Router.normalizePath(path);
        middleware = middleware == null ? List.of() : List.copyOf(middleware);
    }

    public Route(HttpMethod method, String path, Handler handler) {
        this(method, path, handler, List.of());
    }

    public Route prefix(String pathPrefix) {
        return new Route(method, joinPaths(pathPrefix, path), handler, middleware);
    }

    public Route with(Middleware... outerMiddleware) {
        Objects.requireNonNull(outerMiddleware, "middleware must not be null");
        if (outerMiddleware.length == 0) {
            return this;
        }
        if (middleware.isEmpty()) {
            return new Route(method, path, handler, List.of(outerMiddleware));
        }
        List<Middleware> combined = new ArrayList<>(outerMiddleware.length + middleware.size());
        Collections.addAll(combined, outerMiddleware);
        combined.addAll(middleware);
        return new Route(method, path, handler, combined);
    }

    private static String joinPaths(String prefix, String path) {
        String normalizedPrefix = (prefix == null || prefix.isEmpty() || "/".equals(prefix))
                ? ""
                : Router.normalizePath(prefix);
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return normalizedPrefix.isEmpty() ? "/" : normalizedPrefix;
        }
        return normalizedPrefix + Router.normalizePath(path);
    }
}
