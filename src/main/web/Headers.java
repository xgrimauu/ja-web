package web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class Headers {

    public static final Headers EMPTY = new Headers(Map.of());

    private record Entry(String canonicalName, List<String> values) {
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
        Map<String, Entry> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : rawHeaders.entrySet()) {
            String headerName = entry.getKey();
            List<String> headerValues = entry.getValue();
            if (headerName == null || headerValues == null || headerValues.isEmpty()) {
                continue;
            }
            String lowerName = headerName.toLowerCase(Locale.ROOT);
            List<String> copiedValues = new ArrayList<>();
            Entry existing = normalized.get(lowerName);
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
        Map<String, Entry> updated = new LinkedHashMap<>(entriesByLowerName);
        updated.put(name.toLowerCase(Locale.ROOT), new Entry(name, List.of(value)));
        return new Headers(Collections.unmodifiableMap(updated));
    }

    public Headers add(String name, String value) {
        Objects.requireNonNull(name, "header name must not be null");
        Objects.requireNonNull(value, "header value must not be null");
        String lowerName = name.toLowerCase(Locale.ROOT);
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
        Map<String, List<String>> result = new LinkedHashMap<>(entriesByLowerName.size());
        for (Entry entry : entriesByLowerName.values()) {
            result.put(entry.canonicalName(), entry.values());
        }
        return Collections.unmodifiableMap(result);
    }

    public boolean isEmpty() {
        return entriesByLowerName.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Headers otherHeaders)) {
            return false;
        }
        if (entriesByLowerName.size() != otherHeaders.entriesByLowerName.size()) {
            return false;
        }
        for (Map.Entry<String, Entry> entry : entriesByLowerName.entrySet()) {
            Entry otherEntry = otherHeaders.entriesByLowerName.get(entry.getKey());
            if (otherEntry == null || !entry.getValue().values().equals(otherEntry.values())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int hash = 0;
        for (Map.Entry<String, Entry> entry : entriesByLowerName.entrySet()) {
            hash += entry.getKey().hashCode() ^ entry.getValue().values().hashCode();
        }
        return hash;
    }

    @Override
    public String toString() {
        return asMap().toString();
    }
}
