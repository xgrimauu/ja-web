package web;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record Route(HttpMethod method, String path, Handler handler, List<Middleware> middleware) {

    public Route {
        Objects.requireNonNull(method, "method must not be null");
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        path = UrlCoding.normalizePath(path);
        middleware = middleware == null ? List.of() : List.copyOf(middleware);
    }

    public Route(HttpMethod method, String path, Handler handler) {
        this(method, path, handler, List.of());
    }

    public Route prefix(String pathPrefix) {
        return new Route(method, UrlCoding.joinPaths(pathPrefix, path), handler, middleware);
    }

    public Route with(Middleware... outerMiddleware) {
        Objects.requireNonNull(outerMiddleware, "middleware must not be null");
        if (outerMiddleware.length == 0) {
            return this;
        }
        List<Middleware> combined = new ArrayList<>(outerMiddleware.length + middleware.size());
        for (Middleware item : outerMiddleware) {
            combined.add(Objects.requireNonNull(item, "middleware entry must not be null"));
        }
        combined.addAll(middleware);
        return new Route(method, path, handler, combined);
    }
}
