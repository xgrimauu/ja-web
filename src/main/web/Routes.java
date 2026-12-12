package web;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class Routes {

    private final List<Route> routes;

    private Routes(List<Route> routes) {
        this.routes = List.copyOf(routes);
    }

    public static Route route(HttpMethod method, String path, Handler handler) {
        return new Route(method, path, handler);
    }

    public static Route get(String path, Handler handler) {
        return new Route(HttpMethod.GET, path, handler);
    }

    public static Route post(String path, Handler handler) {
        return new Route(HttpMethod.POST, path, handler);
    }

    public static Route put(String path, Handler handler) {
        return new Route(HttpMethod.PUT, path, handler);
    }

    public static Route patch(String path, Handler handler) {
        return new Route(HttpMethod.PATCH, path, handler);
    }

    public static Route delete(String path, Handler handler) {
        return new Route(HttpMethod.DELETE, path, handler);
    }

    public static Route head(String path, Handler handler) {
        return new Route(HttpMethod.HEAD, path, handler);
    }

    public static Route options(String path, Handler handler) {
        return new Route(HttpMethod.OPTIONS, path, handler);
    }

    public static Routes of(Route... routes) {
        Objects.requireNonNull(routes, "routes must not be null");
        List<Route> validated = new ArrayList<>(routes.length);
        for (Route route : routes) {
            validated.add(Objects.requireNonNull(route, "route must not be null"));
        }
        return new Routes(validated);
    }

    public static Routes of(List<Route> routes) {
        Objects.requireNonNull(routes, "routes must not be null");
        List<Route> validated = new ArrayList<>(routes.size());
        for (Route route : routes) {
            validated.add(Objects.requireNonNull(route, "route must not be null"));
        }
        return new Routes(validated);
    }

    public static Routes combine(Routes... groups) {
        Objects.requireNonNull(groups, "groups must not be null");
        List<Route> combined = new ArrayList<>();
        for (Routes group : groups) {
            Objects.requireNonNull(group, "route group must not be null");
            combined.addAll(group.routes);
        }
        return new Routes(combined);
    }

    public static Routes combine(List<Routes> groups) {
        Objects.requireNonNull(groups, "groups must not be null");
        List<Route> combined = new ArrayList<>();
        for (Routes group : groups) {
            Objects.requireNonNull(group, "route group must not be null");
            combined.addAll(group.routes);
        }
        return new Routes(combined);
    }

    public Routes prefix(String pathPrefix) {
        List<Route> prefixed = new ArrayList<>(routes.size());
        for (Route route : routes) {
            prefixed.add(route.prefix(pathPrefix));
        }
        return new Routes(prefixed);
    }

    public Routes with(Middleware... outerMiddleware) {
        Objects.requireNonNull(outerMiddleware, "middleware must not be null");
        if (outerMiddleware.length == 0) {
            return this;
        }
        List<Route> wrapped = new ArrayList<>(routes.size());
        for (Route route : routes) {
            wrapped.add(route.with(outerMiddleware));
        }
        return new Routes(wrapped);
    }

    public List<Route> all() {
        return routes;
    }
}
