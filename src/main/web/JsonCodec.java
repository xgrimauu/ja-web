package web;

public interface JsonCodec {

    final class CodecException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public CodecException(String message) {
            super(message);
        }

        public CodecException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    byte[] write(Object value) throws CodecException;

    <T> T read(byte[] body, JsonType<T> type) throws CodecException;
}
