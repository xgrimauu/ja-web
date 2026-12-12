package web;

import java.util.List;

public interface JsonCodec {

    byte[] write(Object value) throws JsonCodecException;

    <T> T read(byte[] body, JsonType<T> type) throws JsonCodecException;

    default <T> T read(byte[] body, Class<T> type) throws JsonCodecException {
        return read(body, JsonType.of(type));
    }

    default <E> List<E> readList(byte[] body, Class<E> elementType) throws JsonCodecException {
        return read(body, JsonType.listOf(elementType));
    }
}
