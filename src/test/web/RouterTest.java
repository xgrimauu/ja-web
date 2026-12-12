package web;

import java.util.Set;

import static web.Routes.get;
import static web.Routes.post;

class RouterTest {

    void testStaticBeatsParamRegardlessOfOrder() {
        Router router = Router.of(Routes.of(
                get("/internal/jobs/{jobId}", request -> Response.text(200, "param:" + request.pathParam("jobId"))),
                get("/internal/jobs/health", request -> Response.text(200, "static-health"))
        ));

        Router.Match healthMatch = router.match(HttpMethod.GET, "/internal/jobs/health");
        assert healthMatch instanceof Router.Match.Matched;
        assert ((Router.Match.Matched) healthMatch).routePattern().equals("/internal/jobs/health");

        Router.Match paramMatch = router.match(HttpMethod.GET, "/internal/jobs/job-42");
        assert paramMatch instanceof Router.Match.Matched;
        Router.Match.Matched matched = (Router.Match.Matched) paramMatch;
        assert matched.routePattern().equals("/internal/jobs/{jobId}");
        assert matched.pathParams().get("jobId").equals("job-42");

        // Wrong method on static route must return 405, never fall through to /{jobId}.
        Router.Match wrongMethod = router.match(HttpMethod.POST, "/internal/jobs/health");
        assert wrongMethod instanceof Router.Match.MethodNotAllowed;
        assert ((Router.Match.MethodNotAllowed) wrongMethod).allowedMethods().equals(Set.of(HttpMethod.GET));
    }

    void testMultiSegmentParamsTrailingSlashAndRawDecoding() {
        Router router = Router.of(Routes.of(
                post("/internal/jobs/{jobId}/images/{imageId}/replace", request -> Response.ok()),
                get("/", request -> Response.ok())
        ));

        Router.Match rootMatch = router.match(HttpMethod.GET, "/");
        assert rootMatch instanceof Router.Match.Matched;

        Router.Match match = router.match(
                HttpMethod.POST,
                "/internal/jobs/a+b%2Fc/images/img%201/replace/");
        assert match instanceof Router.Match.Matched;
        Router.Match.Matched matched = (Router.Match.Matched) match;
        assert matched.pathParams().get("jobId").equals("a+b/c");
        assert matched.pathParams().get("imageId").equals("img 1");

        // Malformed percent encoding throws BadRequestException.
        boolean threwBadRequest = false;
        try {
            router.match(HttpMethod.POST, "/internal/jobs/%ZZ/images/1/replace");
        } catch (BadRequestException expected) {
            threwBadRequest = true;
        }
        assert threwBadRequest;
    }

    void testPrefixCombineAndMethodNotAllowed() {
        Routes jobs = Routes.of(
                get("", request -> Response.ok()),
                get("/{jobId}", request -> Response.ok()),
                post("/{jobId}/retry", request -> Response.ok())
        ).prefix("/internal/jobs");

        Routes health = Routes.of(get("/health", request -> Response.ok()));
        Router router = Router.of(Routes.combine(health, jobs));

        assert router.routes().size() == 4;
        assert router.match(HttpMethod.GET, "/internal/jobs") instanceof Router.Match.Matched;
        assert router.match(HttpMethod.GET, "/internal/jobs/") instanceof Router.Match.Matched;
        assert router.match(HttpMethod.POST, "/internal/jobs/99/retry") instanceof Router.Match.Matched;
        assert router.match(HttpMethod.GET, "/unknown") instanceof Router.Match.NotFound;

        Router.Match wrongMethod = router.match(HttpMethod.DELETE, "/internal/jobs/99/retry");
        assert wrongMethod instanceof Router.Match.MethodNotAllowed;
        assert ((Router.Match.MethodNotAllowed) wrongMethod).allowedMethods().equals(Set.of(HttpMethod.POST));
    }

    void testStartupValidationRejectsBrokenRoutes() {
        assertIllegalRoute(() -> Router.of(Routes.of(
                get("/items", request -> Response.ok()),
                get("/items/", request -> Response.ok())
        )));

        assertIllegalRoute(() -> Router.of(Routes.of(
                get("/items/{}", request -> Response.ok())
        )));

        assertIllegalRoute(() -> Router.of(Routes.of(
                get("/items/prefix-{id}", request -> Response.ok())
        )));

        assertIllegalRoute(() -> Router.of(Routes.of(
                get("/items/{id}/sub/{id}", request -> Response.ok())
        )));

        assertIllegalRoute(() -> Router.of(Routes.of(
                get("/items/{jobId}/retry", request -> Response.ok()),
                post("/items/{id}/cancel", request -> Response.ok())
        )));
    }

    private static void assertIllegalRoute(Runnable action) {
        boolean threw = false;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assert threw;
    }
}
