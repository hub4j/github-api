package org.kohsuke.github.internal;

import org.junit.Before;
import org.junit.Test;
import org.kohsuke.github.GHException;
import org.kohsuke.github.GHMeta;
import org.kohsuke.github.GHRateLimit;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.GitHubRateLimitHandler;
import org.kohsuke.github.HttpException;
import org.kohsuke.github.RateLimitChecker;
import org.kohsuke.github.RateLimitTarget;
import org.kohsuke.github.authorization.UserAuthorizationProvider;
import org.kohsuke.github.connector.GitHubConnector;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;

/**
 * Tests how {@link GitHubClient} handles responses that the recorded server data does not contain.
 */
public class GitHubClientTest {

    private static class Response extends GitHubConnectorResponse {
        private final String body;

        Response(GitHubConnectorRequest request, int statusCode, Map<String, List<String>> headers, String body) {
            super(request, statusCode, headers);
            this.body = body;
        }

        @Override
        protected InputStream rawBodyStream() throws IOException {
            if (body == null) {
                throw new IOException("body lost");
            }
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final String API = "https://api.example.com";

    private static GitHubRateLimitHandler failingHandler() {
        return new GitHubRateLimitHandler() {
            @Override
            public void onError(GitHubConnectorResponse connectorResponse) throws IOException {
                throw new IOException("handler gave up");
            }
        };
    }

    private static Response rateLimited(GitHubConnectorRequest request, String body) {
        return new Response(request, 403, Map.of("X-RateLimit-Remaining", List.of("0")), body);
    }

    private List<GitHubConnectorRequest> requests;

    /**
     * A failed connection means the server gave no sign of private mode, so the caller sees the connection error.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void checkApiUrlValidityReportsConnectionError() throws Exception {
        GitHub gitHub = new GitHubBuilder().withEndpoint(API).withConnector(request -> {
            requests.add(request);
            throw new IOException("no route");
        }).build();

        IOException e = assertThrows(IOException.class, gitHub::checkApiUrlValidity);

        assertThat(e, instanceOf(HttpException.class));
        assertThat(e.getCause().getMessage(), equalTo("no route"));
        assertThat(requests, hasSize(2));
    }

    /**
     * Clears the recorded requests.
     */
    @Before
    public void clearRequests() {
        requests = new ArrayList<>();
    }

    /**
     * A slash at the end of the endpoint must not end up in request URLs.
     *
     * @throws Exception
     *             if the request fails
     */
    @Test
    public void endpointDropsTrailingSlash() throws Exception {
        GitHub gitHub = gitHub(API + "/", request -> new Response(request, 200, Map.of(), "{}"));

        gitHub.getMeta();

        assertThat(gitHub.getApiUrl(), equalTo(API));
        assertThat(requests.get(0).url().toString(), equalTo(API + "/meta"));
    }

    /**
     * An error from a handler carries the status and the body the server sent.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void handlerErrorIncludesResponse() throws Exception {
        GitHub gitHub = new GitHubBuilder().withEndpoint(API)
                .withConnector(request -> rateLimited(request, "slow down"))
                .withRateLimitHandler(failingHandler())
                .build();

        HttpException e = assertThrows(HttpException.class, gitHub::getMeta);

        assertThat(e.getResponseCode(), equalTo(403));
        assertThat(e.getMessage(), containsString("slow down"));
        assertThat(e.getUrl(), equalTo(API + "/meta"));
        assertThat(e.getCause().getMessage(), equalTo("handler gave up"));
    }

    /**
     * An unreadable body must not hide the original error.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void handlerErrorSurvivesUnreadableBody() throws Exception {
        GitHub gitHub = new GitHubBuilder().withEndpoint(API)
                .withConnector(request -> rateLimited(request, null))
                .withRateLimitHandler(failingHandler())
                .build();

        HttpException e = assertThrows(HttpException.class, gitHub::getMeta);

        assertThat(e.getResponseCode(), equalTo(403));
        assertThat(e.getCause().getMessage(), equalTo("handler gave up"));
    }

    /**
     * A provider that fails to supply credentials still counts as a credential.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void isAnonymousIsFalseWhenProviderFails() throws Exception {
        GitHub gitHub = new GitHubBuilder().withAuthorizationProvider(new UserAuthorizationProvider() {
            @Override
            public String getEncodedAuthorization() throws IOException {
                throw new IOException("vault locked");
            }

            @Override
            public String getLogin() {
                return "octocat";
            }
        }).withConnector(request -> new Response(request, 200, Map.of(), "{}")).build();

        assertThat(gitHub.isAnonymous(), equalTo(false));
    }

    /**
     * Malformed JSON fails the update of an existing object.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void malformedJsonFailsFetchInto() throws Exception {
        GitHub gitHub = gitHub(API, request -> new Response(request, 200, Map.of(), "{oops"));

        assertThrows(HttpException.class, () -> Requester.of(gitHub).withUrlPath("/meta").fetchInto(new GHMeta()));
    }

    /**
     * A 304 response has no body to parse.
     *
     * @throws Exception
     *             if the request fails
     */
    @Test
    public void notModifiedHasNoBody() throws Exception {
        GitHub gitHub = gitHub(API, request -> new Response(request, 304, Map.of(), ""));

        assertThat(Requester.of(gitHub).withUrlPath("/meta").fetch(GHMeta.class), nullValue());
    }

    /**
     * Each checker sees requests for its own target and no others.
     *
     * @throws Exception
     *             if a request fails
     */
    @Test
    public void rateLimitCheckersSeeOnlyTheirTarget() throws Exception {
        List<RateLimitTarget> checked = new ArrayList<>();
        GitHubBuilder builder = new GitHubBuilder().withEndpoint(API)
                .withConnector(request -> request.url().getPath().equals("/rate_limit")
                        ? new Response(request, 404, Map.of(), "{}")
                        : new Response(request, 200, Map.of(), "{}"));
        List<RateLimitTarget> targets = List.of(RateLimitTarget.CORE,
                RateLimitTarget.SEARCH,
                RateLimitTarget.GRAPHQL,
                RateLimitTarget.INTEGRATION_MANIFEST);
        for (RateLimitTarget target : targets) {
            builder.withRateLimitChecker(new RateLimitChecker() {
                @Override
                protected boolean checkRateLimit(GHRateLimit.Record rateLimitRecord, long count) {
                    checked.add(target);
                    return false;
                }
            }, target);
        }
        GitHub gitHub = builder.build();

        Requester.of(gitHub).withUrlPath("/none").rateLimit(RateLimitTarget.NONE).send();
        assertThat(checked, empty());

        for (RateLimitTarget target : targets) {
            checked.clear();
            Requester.of(gitHub).withUrlPath("/checked").rateLimit(target).send();
            assertThat(checked, contains(target));
        }
    }

    /**
     * An interrupt ends the wait for a rate limit, and the request is not sent.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void rateLimitWaitStopsOnInterrupt() throws Exception {
        GitHub gitHub = new GitHubBuilder().withEndpoint(API).withConnector(request -> {
            requests.add(request);
            return new Response(request, 404, Map.of(), "{}");
        }).withRateLimitChecker(new RateLimitChecker() {
            @Override
            protected boolean checkRateLimit(GHRateLimit.Record rateLimitRecord, long count)
                    throws InterruptedException {
                throw new InterruptedException("stop");
            }
        }).build();

        HttpException e = assertThrows(HttpException.class, gitHub::getMeta);

        assertThat(e.getCause(), instanceOf(InterruptedIOException.class));
        assertThat(requests.stream().noneMatch(r -> r.url().getPath().equals("/meta")), equalTo(true));
    }

    /**
     * Redirects change the method by the same rules as the JDK client.
     *
     * @throws Exception
     *             if a request fails
     */
    @Test
    public void redirectSelectsMethod() throws Exception {
        assertThat(redirectedMethod(301, "POST"), equalTo("GET"));
        assertThat(redirectedMethod(302, "POST"), equalTo("GET"));
        assertThat(redirectedMethod(302, "PUT"), equalTo("PUT"));
        assertThat(redirectedMethod(303, "PUT"), equalTo("GET"));
        assertThat(redirectedMethod(307, "POST"), equalTo("POST"));
        assertThat(redirectedMethod(308, "POST"), equalTo("POST"));
    }

    /**
     * The client must not follow a redirect from HTTPS to HTTP.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void redirectToHttpFails() throws Exception {
        GitHub gitHub = gitHub(API,
                request -> new Response(request, 302, Map.of("Location", List.of("http://api.example.com/new")), ""));

        HttpException e = assertThrows(HttpException.class, gitHub::getMeta);

        assertThat(e.getResponseCode(), equalTo(302));
        assertThat(requests, hasSize(1));
    }

    /**
     * Repeated headers all reach the request.
     *
     * @throws Exception
     *             if the request fails
     */
    @Test
    public void withHeaderKeepsEveryValue() throws Exception {
        GitHub gitHub = gitHub(API, request -> new Response(request, 200, Map.of(), "{}"));

        Requester.of(gitHub).withUrlPath("/meta").withHeader("X-Test", "a").withHeader("X-Test", "b").send();

        assertThat(requests.get(0).allHeaders().get("X-Test"), contains("a", "b"));
    }

    /**
     * A full URL is final, so a path after it is a mistake by the caller.
     */
    @Test
    public void withUrlPathRejectsPathAfterFullUrl() {
        Requester requester = Requester.of(GitHub.offline()).withUrlPath(API + "/meta");

        assertThrows(GHException.class, () -> requester.withUrlPath("/more"));
    }

    private GitHub gitHub(String endpoint, GitHubConnector connector) throws IOException {
        return new GitHubBuilder().withEndpoint(endpoint).withConnector(request -> {
            requests.add(request);
            return connector.send(request);
        }).build();
    }

    private String redirectedMethod(int statusCode, String method) throws IOException {
        requests.clear();
        GitHub gitHub = gitHub(API,
                request -> request.url().getPath().equals("/old")
                        ? new Response(request, statusCode, Map.of("Location", List.of("/new")), "")
                        : new Response(request, 200, Map.of(), "{}"));

        Requester.of(gitHub).method(method).withUrlPath("/old").send();

        assertThat(requests, hasSize(2));
        assertThat(requests.get(1).url().toString(), equalTo(API + "/new"));
        return requests.get(1).method();
    }
}
