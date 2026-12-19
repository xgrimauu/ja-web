import java.io.IOException;
import web.HttpApp;
import web.MokaServer;
import web.Response;
import web.Routes;
import web.ServerConfig;

public class Main {
    record Message(String text) {}

    static HttpApp app() {
        var config = ServerConfig.defaults().withHost("127.0.0.1").withPort(8097);
        var echo = Routes.post("/echo", req -> Response.ok(req.body(Message.class)));
        return HttpApp.of(config, Routes.of(echo));
    }

    public static void main(String[] args) throws IOException {
        MokaServer.start(app());
    }
}
