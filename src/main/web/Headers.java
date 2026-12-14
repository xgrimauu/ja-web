package web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

public final class Headers {

    public static final Headers EMPTY = new Headers(Map.of());

    private record Entry(String canonicalName, List<String> values) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Entry otherEntry && values.equals(otherEntry.values);
        }

        @Override
        public int hashCode() {
            return values.hashCode();
        }
    }

    private final Map<String, Entry> entriesByLowerName;

    private Headers(Map<String, Entry> entriesByLowerName) {
        this.entriesByLowerName = entriesByLowerName;
    }

    public static Headers of(String name, String value) {
        return EMPTY.with(name, value);
    }

    public static Headers of(Map<String, List<String>> rawHeaders) {
        if (rawHeaders == null || rawHeaders.isEmpty()) {
            return EMPTY;
        }
        Map<String, Entry> normalized = LinkedHashMap.newLinkedHashMap(rawHeaders.size());
        for (Map.Entry<String, List<String>> entry : rawHeaders.entrySet()) {
            String headerName = entry.getKey();
            List<String> headerValues = entry.getValue();
            if (headerName == null || headerValues == null || headerValues.isEmpty()) {
                continue;
            }
            String lowerName = headerName.toLowerCase(Locale.ROOT);
            Entry existing = normalized.get(lowerName);
            if (existing == null && headerValues.size() == 1) {
                String single = headerValues.getFirst();
                if (single != null) {
                    normalized.put(lowerName, new Entry(headerName, List.of(single)));
                }
                continue;
            }
            List<String> copiedValues = new ArrayList<>(
                    (existing != null ? existing.values().size() : 0) + headerValues.size());
            if (existing != null) {
                copiedValues.addAll(existing.values());
            }
            for (String value : headerValues) {
                if (value != null) {
                    copiedValues.add(value);
                }
            }
            if (!copiedValues.isEmpty()) {
                String preservedName = existing != null ? existing.canonicalName() : headerName;
                normalized.put(lowerName, new Entry(preservedName, List.copyOf(copiedValues)));
            }
        }
        return normalized.isEmpty() ? EMPTY : new Headers(Collections.unmodifiableMap(normalized));
    }

    public Optional<String> first(String name) {
        List<String> headerValues = values(name);
        return headerValues.isEmpty() ? Optional.empty() : Optional.of(headerValues.getFirst());
    }

    public List<String> values(String name) {
        Objects.requireNonNull(name, "header name must not be null");
        Entry entry = entriesByLowerName.get(name.toLowerCase(Locale.ROOT));
        return entry != null ? entry.values() : List.of();
    }

    public boolean contains(String name) {
        Objects.requireNonNull(name, "header name must not be null");
        return entriesByLowerName.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public Headers with(String name, String value) {
        Objects.requireNonNull(name, "header name must not be null");
        Objects.requireNonNull(value, "header value must not be null");
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (entriesByLowerName.isEmpty()) {
            return new Headers(Map.of(lowerName, new Entry(name, List.of(value))));
        }
        Map<String, Entry> updated = new LinkedHashMap<>(entriesByLowerName);
        updated.put(lowerName, new Entry(name, List.of(value)));
        return new Headers(Collections.unmodifiableMap(updated));
    }

    public Headers add(String name, String value) {
        Objects.requireNonNull(name, "header name must not be null");
        Objects.requireNonNull(value, "header value must not be null");
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (entriesByLowerName.isEmpty()) {
            return new Headers(Map.of(lowerName, new Entry(name, List.of(value))));
        }
        Map<String, Entry> updated = new LinkedHashMap<>(entriesByLowerName);
        Entry existing = updated.get(lowerName);
        if (existing == null) {
            updated.put(lowerName, new Entry(name, List.of(value)));
        } else {
            List<String> combined = new ArrayList<>(existing.values().size() + 1);
            combined.addAll(existing.values());
            combined.add(value);
            updated.put(lowerName, new Entry(existing.canonicalName(), List.copyOf(combined)));
        }
        return new Headers(Collections.unmodifiableMap(updated));
    }

    public Map<String, List<String>> asMap() {
        if (entriesByLowerName.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> result = LinkedHashMap.newLinkedHashMap(entriesByLowerName.size());
        for (Entry entry : entriesByLowerName.values()) {
            result.put(entry.canonicalName(), entry.values());
        }
        return Collections.unmodifiableMap(result);
    }

    void forEach(BiConsumer<String, List<String>> action) {
        for (Entry entry : entriesByLowerName.values()) {
            action.accept(entry.canonicalName(), entry.values());
        }
    }

    public boolean isEmpty() {
        return entriesByLowerName.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Headers otherHeaders
                && entriesByLowerName.equals(otherHeaders.entriesByLowerName);
    }

    @Override
    public int hashCode() {
        return entriesByLowerName.hashCode();
    }

    @Override
    public String toString() {
        return asMap().toString();
    }
}
