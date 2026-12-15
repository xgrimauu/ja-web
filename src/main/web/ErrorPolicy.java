package web;

@FunctionalInterface
public interface ErrorPolicy {

    Response map(Request request, Throwable error);

    static ErrorPolicy defaults() {
        return (request, error) -> switch (error) {
            case BadRequestException badRequest ->
                    Response.problem(400, "Bad Request", badRequest.getMessage());
            case MokaServer.PayloadTooLargeException tooLarge ->
                    Response.problem(413, "Payload Too Large", tooLarge.getMessage());
            default ->
                    Response.problem(500, "Internal Server Error", "Internal server error");
        };
    }
}
