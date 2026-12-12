package web;

public class PayloadTooLargeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final long maxBodyBytes;

    public PayloadTooLargeException(long maxBodyBytes) {
        super("Request body exceeds maximum size of " + maxBodyBytes + " bytes");
        this.maxBodyBytes = maxBodyBytes;
    }

    public long maxBodyBytes() {
        return maxBodyBytes;
    }
}
