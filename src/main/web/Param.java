package web;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

public record Param(String kind, String name, List<String> values) {

    public Param {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(name, "name must not be null");
        values = values == null ? List.of() : List.copyOf(values);
    }

    public boolean isPresent() {
        return !values.isEmpty();
    }

    public String required() {
        if (values.isEmpty()) {
            throw new BadRequestException("Missing required " + kind + ": " + name);
        }
        return values.getFirst();
    }

    public String notBlank() {
        String value = required();
        if (value.isBlank()) {
            throw new BadRequestException(capitalize(kind) + " must not be blank: " + name);
        }
        return value;
    }

    public String orNull() {
        return values.isEmpty() ? null : values.getFirst();
    }

    public String orDefault(String defaultValue) {
        return values.isEmpty() ? defaultValue : values.getFirst();
    }

    public Optional<String> optional() {
        return values.isEmpty() ? Optional.empty() : Optional.of(values.getFirst());
    }

    public <T> T required(Function<String, T> parser) {
        Objects.requireNonNull(parser, "parser must not be null");
        return parseValue(notBlank(), parser);
    }

    public <T> Optional<T> optional(Function<String, T> parser) {
        Objects.requireNonNull(parser, "parser must not be null");
        if (values.isEmpty() || values.getFirst().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(parseValue(values.getFirst(), parser));
    }

    public <T> T orNull(Function<String, T> parser) {
        return optional(parser).orElse(null);
    }

    public int requiredInt() {
        return required(Integer::parseInt);
    }

    public int asInt(int defaultValue) {
        return optional(Integer::parseInt).orElse(defaultValue);
    }

    public long requiredLong() {
        return required(Long::parseLong);
    }

    public long asLong(long defaultValue) {
        return optional(Long::parseLong).orElse(defaultValue);
    }

    public boolean requiredBoolean() {
        return required(Param::parseStrictBoolean);
    }

    public boolean asBoolean(boolean defaultValue) {
        return optional(Param::parseStrictBoolean).orElse(defaultValue);
    }

    public <E extends Enum<E>> E requiredEnum(Class<E> enumType) {
        Objects.requireNonNull(enumType, "enumType must not be null");
        return required(raw -> Enum.valueOf(enumType, raw));
    }

    public <E extends Enum<E>> Optional<E> asEnum(Class<E> enumType) {
        Objects.requireNonNull(enumType, "enumType must not be null");
        return optional(raw -> Enum.valueOf(enumType, raw));
    }

    public <E extends Enum<E>> E asEnumOrNull(Class<E> enumType) {
        return asEnum(enumType).orElse(null);
    }

    public LocalDateTime requiredDateTime() {
        return required(raw -> LocalDateTime.parse(raw, DateTimeFormatter.ISO_DATE_TIME));
    }

    public Optional<LocalDateTime> asDateTime() {
        return optional(raw -> LocalDateTime.parse(raw, DateTimeFormatter.ISO_DATE_TIME));
    }

    public LocalDateTime asDateTimeOrNull() {
        return asDateTime().orElse(null);
    }

    public List<String> asList() {
        if (values.isEmpty()) {
            return List.of();
        }
        List<String> items = new ArrayList<>();
        for (String rawValue : values) {
            if (rawValue == null || rawValue.isEmpty()) {
                continue;
            }
            for (String part : rawValue.split(",")) {
                if (!part.isEmpty()) {
                    items.add(part);
                }
            }
        }
        return List.copyOf(items);
    }

    public List<String> requiredList() {
        if (values.isEmpty()) {
            throw new BadRequestException("Missing required " + kind + ": " + name);
        }
        List<String> items = asList();
        if (items.isEmpty()) {
            throw new BadRequestException(capitalize(kind) + " must not be empty: " + name);
        }
        return items;
    }

    private <T> T parseValue(String rawValue, Function<String, T> parser) {
        try {
            return parser.apply(rawValue.trim());
        } catch (BadRequestException badRequest) {
            throw badRequest;
        } catch (RuntimeException cause) {
            throw new BadRequestException("Invalid " + kind + " '" + name + "': " + rawValue, cause);
        }
    }

    private static boolean parseStrictBoolean(String rawValue) {
        if ("true".equalsIgnoreCase(rawValue)) {
            return true;
        }
        if ("false".equalsIgnoreCase(rawValue)) {
            return false;
        }
        throw new IllegalArgumentException("Expected 'true' or 'false', got: " + rawValue);
    }

    private static String capitalize(String text) {
        if (text.isEmpty()) {
            return text;
        }
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
