package web;

import java.util.Arrays;
import java.util.Objects;

public sealed interface Body permits Body.Empty, Body.Raw, Body.Parsed {

    Body EMPTY = new Empty();

    record Empty() implements Body {
    }

    record Raw(byte[] bytes, JsonCodec codec) implements Body {
        public Raw {
            bytes = bytes == null ? new byte[0] : Arrays.copyOf(bytes, bytes.length);
        }

        @Override
        public byte[] bytes() {
            return Arrays.copyOf(bytes, bytes.length);
        }

        byte[] internalBytes() {
            return bytes;
        }
    }

    record Parsed(Object value) implements Body {
        public Parsed {
            Objects.requireNonNull(value, "parsed body value must not be null");
        }
    }
}
