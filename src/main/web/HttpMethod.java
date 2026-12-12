package web;

import java.util.Locale;
import java.util.Optional;

public enum HttpMethod {
    GET,
    POST,
    PUT,
    PATCH,
    DELETE,
    HEAD,
    OPTIONS;

    public static Optional<HttpMethod> parse(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            return Optional.empty();
        }
        return switch (rawMethod.trim().toUpperCase(Locale.ROOT)) {
            case "GET" -> Optional.of(GET);
            case "POST" -> Optional.of(POST);
            case "PUT" -> Optional.of(PUT);
            case "PATCH" -> Optional.of(PATCH);
            case "DELETE" -> Optional.of(DELETE);
            case "HEAD" -> Optional.of(HEAD);
            case "OPTIONS" -> Optional.of(OPTIONS);
            default -> Optional.empty();
        };
    }
}
