import web.Request;
import web.Response;

class EchoTest {
    void testEcho() {
        var req = Request.post("/echo").withJsonBody("{\"text\":\"hello\"}");
        var res = Main.app().handle(req);
        assert res.status() == 200;
        assert res instanceof Response.Json json && json.body().equals(new Main.Message("hello"));
    }

    void testMalformedJsonReturns400() {
        var req = Request.post("/echo").withJsonBody("{\"text\":");
        assert Main.app().handle(req).status() == 400;
    }
}
