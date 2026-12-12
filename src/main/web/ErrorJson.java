package web;

import java.nio.charset.StandardCharsets;

final class ErrorJson {

    private ErrorJson() {
    }

    static byte[] encode(ErrorBody body) {
        StringBuilder builder = new StringBuilder(96);
        builder.append("{\"status\":").append(body.status());
        builder.append(",\"title\":");
        appendJsonString(builder, body.title());
        builder.append(",\"detail\":");
        appendJsonString(builder, body.detail());
        builder.append('}');
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendJsonString(StringBuilder builder, String value) {
        if (value == null) {
            builder.append("null");
            return;
        }
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char ch = value.charAt(index);
            switch (ch) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        builder.append(String.format("\\u%04x", (int) ch));
                    } else {
                        builder.append(ch);
                    }
                }
            }
        }
        builder.append('"');
    }
}
