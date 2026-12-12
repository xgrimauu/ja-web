package web;

import java.util.Objects;

public final class AttributeKey<T> {

    private final String name;

    private AttributeKey(String name) {
        this.name = Objects.requireNonNull(name, "attribute key name must not be null");
    }

    public static <T> AttributeKey<T> of(String name) {
        return new AttributeKey<>(name);
    }

    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return "AttributeKey[" + name + "]";
    }
}
