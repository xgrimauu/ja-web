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
        return Optional.ofNullable(parseOrNull(rawMethod));
    }

    static HttpMethod parseOrNull(String rawMethod) {
        if (rawMethod == null || rawMethod.isEmpty()) {
            return null;
        }
        HttpMethod exact = matchExact(rawMethod);
        if (exact != null) {
            return exact;
        }
        String normalized = rawMethod.trim().toUpperCase(Locale.ROOT);
        return normalized.equals(rawMethod) ? null : matchExact(normalized);
    }

    private static HttpMethod matchExact(String method) {
        return switch (method) {
            case "GET" -> GET;
            case "POST" -> POST;
            case "PUT" -> PUT;
            case "PATCH" -> PATCH;
            case "DELETE" -> DELETE;
            case "HEAD" -> HEAD;
            case "OPTIONS" -> OPTIONS;
            default -> null;
        };
    }
}
