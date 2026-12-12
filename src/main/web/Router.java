package web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class Router {

    public sealed interface Match permits Match.Matched, Match.MethodNotAllowed, Match.NotFound {

        record Matched(Route route, String routePattern, Map<String, String> pathParams) implements Match {
        }

        record MethodNotAllowed(Set<HttpMethod> allowedMethods) implements Match {
        }

        record NotFound() implements Match {
        }
    }

    private static final class TrieNode {
        private final Map<String, TrieNode> staticChildren = new HashMap<>();
        private String paramName;
        private TrieNode paramChild;
        private final EnumMap<HttpMethod, Route> methods = new EnumMap<>(HttpMethod.class);
        private String routePattern;
    }

    private static final Match NOT_FOUND = new Match.NotFound();

    private final Map<String, EnumMap<HttpMethod, Route>> staticRoutes;
    private final TrieNode dynamicRoot;
    private final List<Route> allRoutes;

    private Router(
            Map<String, EnumMap<HttpMethod, Route>> staticRoutes,
            TrieNode dynamicRoot,
            List<Route> allRoutes) {
        this.staticRoutes = staticRoutes;
        this.dynamicRoot = dynamicRoot;
        this.allRoutes = List.copyOf(allRoutes);
    }

    public static Router of(Routes... groups) {
        Objects.requireNonNull(groups, "groups must not be null");
        return of(List.of(groups));
    }

    public static Router of(List<Routes> groups) {
        Objects.requireNonNull(groups, "groups must not be null");
        Map<String, EnumMap<HttpMethod, Route>> staticRoutes = new HashMap<>();
        TrieNode dynamicRoot = new TrieNode();
        List<Route> allRoutes = new ArrayList<>();

        for (Routes group : groups) {
            Objects.requireNonNull(group, "route group must not be null");
            for (Route route : group.all()) {
                registerRoute(route, staticRoutes, dynamicRoot);
                allRoutes.add(route);
            }
        }
        return new Router(staticRoutes, dynamicRoot, allRoutes);
    }

    public List<Route> routes() {
        return allRoutes;
    }

    public Match match(HttpMethod method, String rawPath) {
        Objects.requireNonNull(method, "method must not be null");
        String normalizedPath = UrlCoding.normalizePath(rawPath);

        EnumMap<HttpMethod, Route> staticMethods = staticRoutes.get(normalizedPath);
        if (staticMethods != null) {
            Route exactRoute = staticMethods.get(method);
            if (exactRoute != null) {
                return new Match.Matched(exactRoute, normalizedPath, Map.of());
            }
            return new Match.MethodNotAllowed(Collections.unmodifiableSet(EnumSet.copyOf(staticMethods.keySet())));
        }

        List<String> rawSegments = splitSegments(normalizedPath);
        Map<String, String> capturedParams = new LinkedHashMap<>();
        TrieNode matchedNode = matchNode(dynamicRoot, rawSegments, 0, capturedParams);
        if (matchedNode == null || matchedNode.methods.isEmpty()) {
            return NOT_FOUND;
        }
        Route dynamicRoute = matchedNode.methods.get(method);
        if (dynamicRoute == null) {
            return new Match.MethodNotAllowed(Collections.unmodifiableSet(EnumSet.copyOf(matchedNode.methods.keySet())));
        }
        return new Match.Matched(dynamicRoute, matchedNode.routePattern, Collections.unmodifiableMap(capturedParams));
    }

    private static TrieNode matchNode(
            TrieNode current,
            List<String> rawSegments,
            int depth,
            Map<String, String> capturedParams) {
        if (depth == rawSegments.size()) {
            return current.methods.isEmpty() ? null : current;
        }
        String rawSegment = rawSegments.get(depth);

        TrieNode literalChild = current.staticChildren.get(rawSegment);
        if (literalChild != null) {
            TrieNode match = matchNode(literalChild, rawSegments, depth + 1, capturedParams);
            if (match != null) {
                return match;
            }
        }

        if (current.paramChild != null && !rawSegment.isEmpty()) {
            String decodedSegment = UrlCoding.decodePathSegment(rawSegment);
            capturedParams.put(current.paramName, decodedSegment);
            TrieNode match = matchNode(current.paramChild, rawSegments, depth + 1, capturedParams);
            if (match != null) {
                return match;
            }
            capturedParams.remove(current.paramName);
        }

        return null;
    }

    private static void registerRoute(
            Route route,
            Map<String, EnumMap<HttpMethod, Route>> staticRoutes,
            TrieNode dynamicRoot) {
        String normalizedPath = route.path();
        List<String> segments = splitSegments(normalizedPath);
        boolean hasParameter = false;
        Set<String> seenParamNames = new HashSet<>();

        for (String segment : segments) {
            if (segment.isEmpty()) {
                throw new IllegalArgumentException("Empty path segment in route: " + normalizedPath);
            }
            int openBrace = segment.indexOf('{');
            int closeBrace = segment.indexOf('}');
            if (openBrace >= 0 || closeBrace >= 0) {
                if (openBrace != 0 || closeBrace != segment.length() - 1 || segment.indexOf('{', 1) >= 0) {
                    throw new IllegalArgumentException(
                            "Invalid path parameter segment '" + segment + "' in route: " + normalizedPath);
                }
                String paramName = segment.substring(1, segment.length() - 1);
                if (paramName.isBlank()) {
                    throw new IllegalArgumentException("Blank path parameter name in route: " + normalizedPath);
                }
                if (!seenParamNames.add(paramName)) {
                    throw new IllegalArgumentException(
                            "Duplicate path parameter '" + paramName + "' in route: " + normalizedPath);
                }
                hasParameter = true;
            }
        }

        if (!hasParameter) {
            EnumMap<HttpMethod, Route> methods = staticRoutes.computeIfAbsent(
                    normalizedPath, ignored -> new EnumMap<>(HttpMethod.class));
            if (methods.putIfAbsent(route.method(), route) != null) {
                throw new IllegalArgumentException("Duplicate route: " + route.method() + " " + normalizedPath);
            }
            return;
        }

        TrieNode current = dynamicRoot;
        for (String segment : segments) {
            if (segment.startsWith("{") && segment.endsWith("}")) {
                String paramName = segment.substring(1, segment.length() - 1);
                if (current.paramChild == null) {
                    current.paramName = paramName;
                    current.paramChild = new TrieNode();
                } else if (!current.paramName.equals(paramName)) {
                    throw new IllegalArgumentException(
                            "Conflicting path parameter names '{" + current.paramName + "}' and '{" + paramName
                                    + "}' in route: " + normalizedPath);
                }
                current = current.paramChild;
            } else {
                current = current.staticChildren.computeIfAbsent(segment, ignored -> new TrieNode());
            }
        }

        if (current.methods.putIfAbsent(route.method(), route) != null) {
            throw new IllegalArgumentException("Duplicate route: " + route.method() + " " + normalizedPath);
        }
        current.routePattern = normalizedPath;
    }

    private static List<String> splitSegments(String normalizedPath) {
        if ("/".equals(normalizedPath)) {
            return List.of();
        }
        List<String> segments = new ArrayList<>(4);
        int start = 1;
        int length = normalizedPath.length();
        while (start <= length) {
            int slash = normalizedPath.indexOf('/', start);
            if (slash < 0) {
                segments.add(normalizedPath.substring(start));
                break;
            }
            segments.add(normalizedPath.substring(start, slash));
            start = slash + 1;
        }
        return segments;
    }
}
