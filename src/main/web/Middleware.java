package web;

import java.util.Objects;

@FunctionalInterface
public interface Middleware {

    Response handle(Request request, Handler next) throws Exception;

    static Middleware onPrefix(String prefix, Middleware delegate) {
        Objects.requireNonNull(prefix, "prefix must not be null");
        Objects.requireNonNull(delegate, "delegate must not be null");
        String normalizedPrefix = UrlCoding.normalizePath(prefix);
        return (request, next) -> {
            String requestPath = request.path();
            boolean matches = "/".equals(normalizedPrefix)
                    || requestPath.equals(normalizedPrefix)
                    || requestPath.startsWith(normalizedPrefix + "/");
            return matches ? delegate.handle(request, next) : next.handle(request);
        };
    }
}
