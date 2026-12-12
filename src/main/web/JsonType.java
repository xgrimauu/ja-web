package web;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public sealed interface JsonType<T>
        permits JsonType.OfClass, JsonType.OfList, JsonType.OfSet, JsonType.OfMap {

    record OfClass<T>(Class<T> type) implements JsonType<T> {
        public OfClass {
            Objects.requireNonNull(type, "type must not be null");
        }
    }

    record OfList<E>(JsonType<E> elementType) implements JsonType<List<E>> {
        public OfList {
            Objects.requireNonNull(elementType, "elementType must not be null");
        }
    }

    record OfSet<E>(JsonType<E> elementType) implements JsonType<Set<E>> {
        public OfSet {
            Objects.requireNonNull(elementType, "elementType must not be null");
        }
    }

    record OfMap<K, V>(JsonType<K> keyType, JsonType<V> valueType) implements JsonType<Map<K, V>> {
        public OfMap {
            Objects.requireNonNull(keyType, "keyType must not be null");
            Objects.requireNonNull(valueType, "valueType must not be null");
        }
    }

    static <T> JsonType<T> of(Class<T> type) {
        return new OfClass<>(type);
    }

    static <E> JsonType<List<E>> listOf(Class<E> elementType) {
        return new OfList<>(of(elementType));
    }

    static <E> JsonType<List<E>> listOf(JsonType<E> elementType) {
        return new OfList<>(elementType);
    }

    static <E> JsonType<Set<E>> setOf(Class<E> elementType) {
        return new OfSet<>(of(elementType));
    }

    static <E> JsonType<Set<E>> setOf(JsonType<E> elementType) {
        return new OfSet<>(elementType);
    }

    static <K, V> JsonType<Map<K, V>> mapOf(Class<K> keyType, Class<V> valueType) {
        return new OfMap<>(of(keyType), of(valueType));
    }

    static <K, V> JsonType<Map<K, V>> mapOf(JsonType<K> keyType, JsonType<V> valueType) {
        return new OfMap<>(keyType, valueType);
    }
}
