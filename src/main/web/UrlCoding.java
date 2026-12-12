package web;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class UrlCoding {

    private UrlCoding() {
    }

    static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        String path = rawPath.startsWith("/") ? rawPath : "/" + rawPath;
        if (path.length() > 1 && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    static String joinPaths(String prefix, String path) {
        String normalizedPrefix = (prefix == null || prefix.isEmpty() || "/".equals(prefix))
                ? ""
                : normalizePath(prefix);
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return normalizedPrefix.isEmpty() ? "/" : normalizedPrefix;
        }
        String normalizedPath = normalizePath(path);
        return normalizedPrefix + normalizedPath;
    }

    static String decodePathSegment(String rawSegment) {
        try {
            String escapedPlus = rawSegment.replace("+", "%2B");
            return URLDecoder.decode(escapedPlus, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException cause) {
            throw new BadRequestException("Invalid URL encoding in path segment: " + rawSegment, cause);
        }
    }

    static Map<String, List<String>> parseQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> parsed = new LinkedHashMap<>();
        int start = 0;
        while (start <= rawQuery.length()) {
            int separatorIndex = rawQuery.indexOf('&', start);
            int end = separatorIndex >= 0 ? separatorIndex : rawQuery.length();
            if (end > start) {
                String pair = rawQuery.substring(start, end);
                int equalsIndex = pair.indexOf('=');
                String rawKey = equalsIndex >= 0 ? pair.substring(0, equalsIndex) : pair;
                String rawValue = equalsIndex >= 0 ? pair.substring(equalsIndex + 1) : "";
                String decodedKey = decodeQueryComponent(rawKey);
                String decodedValue = decodeQueryComponent(rawValue);
                parsed.computeIfAbsent(decodedKey, ignored -> new ArrayList<>()).add(decodedValue);
            }
            if (separatorIndex < 0) {
                break;
            }
            start = separatorIndex + 1;
        }
        if (parsed.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> immutable = new LinkedHashMap<>(parsed.size());
        for (Map.Entry<String, List<String>> entry : parsed.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(immutable);
    }

    private static String decodeQueryComponent(String rawValue) {
        try {
            return URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException cause) {
            throw new BadRequestException("Invalid URL encoding in query string", cause);
        }
    }
}
