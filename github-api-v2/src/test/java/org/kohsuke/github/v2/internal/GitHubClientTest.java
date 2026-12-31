package org.kohsuke.github.v2.internal;

import org.junit.After;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GHNotFoundException;
import org.kohsuke.github.v2.GitHubAbuseLimitHandler;
import org.kohsuke.github.v2.GitHubRateLimitHandler;
import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.RateLimitChecker;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.authorization.AuthorizationProvider;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertThrows;
import static org.kohsuke.github.v2.internal.Script.API;
import static org.kohsuke.github.v2.internal.Script.answer;

/**
 * Tests what the client does with the answers of a server.
 */
public class GitHubClientTest {

    private static final AuthorizationProvider ME = () -> "token me";

    private static final Script.Answer OK = answer(200, "{\"name\":\"x\"}");

    private static final Script.Answer RATE_LIMITED = answer(403, "slow down", "X-RateLimit-Remaining", "0");

    private static final String RETRY_COUNT = "org.kohsuke.github.v2.GitHubClient.retryCount";

    private static GitHubClient client(GitHubConnector connector) {
        return client(connector, ME);
    }

    private static GitHubClient client(GitHubConnector connector, AuthorizationProvider provider) {
        return client(connector, provider, new GitHubRateLimitChecker());
    }

    private static GitHubClient client(GitHubConnector connector,
            AuthorizationProvider provider,
            GitHubRateLimitChecker checker) {
        return new GitHubClient(API,
                connector,
                GitHubRateLimitHandler.FAIL,
                GitHubAbuseLimitHandler.FAIL,
                checker,
                provider);
    }

    private static GitHubClient handling(GitHubConnector connector,
            GitHubRateLimitHandler rateLimitHandler,
            GitHubAbuseLimitHandler abuseLimitHandler) {
        return new GitHubClient(API, connector, rateLimitHandler, abuseLimitHandler, new GitHubRateLimitChecker(), ME);
    }

    private static List<String> logged(ThrowingRunnable action) {
        List<String> messages = new ArrayList<>();
        SimpleFormatter formatter = new SimpleFormatter();
        Handler handler = new Handler() {
            @Override
            public void close() {
                // nothing to close
            }

            @Override
            public void flush() {
                // nothing to flush
            }

            @Override
            public void publish(LogRecord logRecord) {
                messages.add(formatter.formatMessage(logRecord));
            }
        };
        handler.setLevel(Level.ALL);
        Logger logger = Logger.getLogger("org.kohsuke.github.v2.GitHubClient");
        Level originalLevel = logger.getLevel();
        logger.addHandler(handler);
        logger.setLevel(Level.ALL);
        try {
            action.run();
        } catch (Throwable e) {
            throw new AssertionError(e);
        } finally {
            logger.setLevel(originalLevel);
            logger.removeHandler(handler);
        }
        return messages;
    }

    private static Map<?, ?> read(GitHubClient client, String path) {
        return new Requester(client).withUrlPath(path).fetch(Map.class);
    }

    private static String redirectedMethod(int statusCode, String method) {
        Script server = new Script(answer(statusCode, "", "Location", "/new"), OK);
        new Requester(client(server)).method(method).withUrlPath("/old").send();
        assertThat(server.requests, hasSize(2));
        assertThat(server.requests.get(1).url().toString(), is(API + "/new"));
        return server.requests.get(1).method();
    }

    /** A handler that returns asks for another try. */
    @Test
    public void abuseLimitHandlerCanRetry() {
        Script server = new Script(answer(429, "slow down"), OK);
        List<Integer> handled = new ArrayList<>();

        Map<?, ?> read = read(
                handling(server, GitHubRateLimitHandler.FAIL, response -> handled.add(response.statusCode())),
                "/x");

        assertThat(read.get("name"), is("x"));
        assertThat(handled, contains(429));
        assertThat(server.requests, hasSize(2));
    }

    /** Status 202 says that GitHub is still working, so most callers get nothing. A few need what it says. */
    @Test
    public void acceptedHasABodyOnlyForThoseWhoAsk() {
        GitHubClient client = client(new Script(answer(202, "{\"name\":\"soon\"}")));

        assertThat(read(client, "/x"), nullValue());
        assertThat(new Requester(client).withUrlPath("/x").fetchAccepted(Map.class).get("name"), is("soon"));
    }

    /** The caller can check the address without knowing any object behind it. */
    @Test
    public void checkApiUrlValidity() {
        Script server = new Script(answer(200, "{\"rate_limit_url\":\"" + API + "/rate_limit\"}"));
        client(server).checkApiUrlValidity();
        assertThat(server.sent(), contains("GET " + API + "/"));

        GHException other = assertThrows(GHException.class,
                () -> client(new Script(answer(200, "{}"))).checkApiUrlValidity());
        assertThat(other.getMessage(), is(API + " doesn't look like GitHub API URL"));

        GHException web = assertThrows(GHException.class,
                () -> client(new Script(answer(200, "<html>"))).checkApiUrlValidity());
        assertThat(web.getMessage(), containsString("Unexpected character"));
    }

    /** A server in private mode answers nobody without credentials, and says what it is only in a header. */
    @Test
    public void checkApiUrlValidityKnowsPrivateMode() {
        Script server = new Script(answer(401, "{}", "X-GitHub-Media-Type", "github.v3"));

        HttpException e = assertThrows(HttpException.class, client(server)::checkApiUrlValidity);

        assertThat(e.getMessage(), is("GitHub Enterprise server (" + API + ") with private mode enabled"));
        assertThat(e.getStatusCode(), is(401));
        assertThat(e.getResponseHeaders().get("x-github-media-type"), contains("github.v3"));

        HttpException other = assertThrows(HttpException.class,
                client(new Script(answer(401, "who are you")))::checkApiUrlValidity);
        assertThat(other.getMessage(), is("who are you"));
    }

    /** A failed connection means the server gave no sign of private mode, so the caller sees the connection error. */
    @Test
    public void checkApiUrlValidityReportsConnectionError() {
        AtomicInteger requests = new AtomicInteger();
        GitHubClient client = client(request -> {
            requests.incrementAndGet();
            throw new IOException("no route");
        });

        GHException e = assertThrows(GHException.class, client::checkApiUrlValidity);

        assertThat(e, not(instanceOf(HttpException.class)));
        assertThat(e.getMessage(), is("Failed to request " + API + "/: no route"));
        assertThat(e.getCause().getMessage(), is("no route"));
        assertThat(requests.get(), is(2));
    }

    /**
     * Clears the property.
     */
    @After
    public void clearRetryCount() {
        System.clearProperty(RETRY_COUNT);
    }

    /** Whatever goes wrong after the answer is there, the caller gets the answer. */
    @Test
    public void closingFails() {
        GitHubConnector connector = request -> new GitHubConnectorResponse(request, 200, Map.of()) {
            @Override
            public void close() throws IOException {
                throw new IOException("connection reset");
            }

            @Override
            protected InputStream rawBodyStream() {
                return new ByteArrayInputStream("{\"name\":\"x\"}".getBytes(StandardCharsets.UTF_8));
            }
        };
        List<String> messages = logged(() -> assertThat(read(client(connector), "/x").get("name"), is("x")));
        assertThat(messages, hasItem(containsString("Failed to close a response")));
    }

    /** Every request carries the credentials and says which version of the API it knows. */
    @Test
    public void defaultHeaders() {
        Script server = new Script(OK);
        read(client(server), "/x");
        new Requester(client(server)).withUrlPath("/x").setHeader("accept", "text/plain").send();
        read(client(server, AuthorizationProvider.ANONYMOUS), "/x");

        assertThat(server.sent("Authorization"), contains("token me", "token me", null));
        assertThat(server.sent("Accept"),
                contains("application/vnd.github+json", "text/plain", "application/vnd.github+json"));
        assertThat(server.sent("X-GitHub-Api-Version"), contains("2022-11-28", "2022-11-28", "2022-11-28"));
        assertThat(server.sent("Accept-Encoding"), contains("gzip", "gzip", "gzip"));
    }

    /** A slash at the end of the endpoint must not end up in request URLs. */
    @Test
    public void endpointDropsTrailingSlash() {
        GitHubClient client = new GitHubClient(API + "/",
                GitHubConnector.OFFLINE,
                GitHubRateLimitHandler.WAIT,
                GitHubAbuseLimitHandler.WAIT,
                new GitHubRateLimitChecker(),
                ME);
        assertThat(client.getApiUrl(), is(API));
        assertThat(client.isOffline(), is(true));
        assertThat(client(new Script(OK)).isOffline(), is(false));
        assertThat(assertThrows(GHException.class, () -> read(client, "/x")).getMessage(),
                is("Failed to request " + API + "/x: Offline"));
    }

    /** Errors carry what GitHub said. A missing object has an exception of its own, because callers often expect it. */
    @Test
    public void errorStatus() {
        for (int status : new int[]{ 400, 409, 422, 500 }) {
            HttpException e = assertThrows(HttpException.class,
                    () -> read(client(new Script(answer(status, "no", "X-GitHub-Request-Id", "7"))), "/x"));
            assertThat(e.getClass(), is((Object) HttpException.class));
            assertThat(e.getStatusCode(), is(status));
            assertThat(e.getMessage(), is("no"));
            assertThat(e.getCause(), nullValue());
            assertThat(e.getResponseHeaders().get("x-github-request-id"), contains("7"));
        }
        for (int status : new int[]{ 404, 410 }) {
            GHNotFoundException e = assertThrows(GHNotFoundException.class,
                    () -> read(client(new Script(answer(status, "no"))), "/x"));
            assertThat(e.getStatusCode(), is(status));
            assertThat(e.getMessage(), is(status == 404 ? API + "/x no" : "no"));
        }
    }

    /** If the body is lost, the status remains. */
    @Test
    public void errorStatusWithoutBody() {
        assertThat(
                assertThrows(HttpException.class, () -> read(client(new Script(answer(500, null))), "/x")).getMessage(),
                is("GitHub answered " + API + "/x with status 500 and an unreadable body"));
        assertThat(
                assertThrows(GHNotFoundException.class, () -> read(client(new Script(answer(404, null))), "/x"))
                        .getMessage(),
                is(API + "/x"));
    }

    /** An installation token can expire between two requests. The provider has a new one, so the client tries again. */
    @Test
    public void expiredTokenIsReplaced() {
        Script server = new Script(answer(401, "Bad credentials"), OK);
        AtomicInteger tokens = new AtomicInteger();

        read(client(server, () -> "token " + tokens.incrementAndGet()), "/x");

        assertThat(server.sent("Authorization"), contains("token 1", "token 2"));
    }

    /** The caller sees the error of a handler, together with the status and the body the server sent. */
    @Test
    public void handlerErrorIncludesResponse() {
        GitHubRateLimitHandler failing = response -> {
            throw new IOException("handler gave up");
        };

        HttpException e = assertThrows(HttpException.class,
                () -> read(handling(new Script(RATE_LIMITED), failing, GitHubAbuseLimitHandler.FAIL), "/x"));
        assertThat(e.getStatusCode(), is(403));
        assertThat(e.getMessage(), is("slow down"));
        assertThat(e.getResponseHeaders().get("X-RateLimit-Remaining"), contains("0"));
        assertThat(e.getCause().getMessage(), is("handler gave up"));

        Script unreadable = new Script(answer(403, null, "X-RateLimit-Remaining", "0"));
        HttpException lost = assertThrows(HttpException.class,
                () -> read(handling(unreadable, failing, GitHubAbuseLimitHandler.FAIL), "/x"));
        assertThat(lost.getMessage(), is("handler gave up"));
    }

    /** A cache can answer with an old 404. GitHub sends no ETag with a correct one: hub4j/github-api#669. */
    @Test
    public void invalidCachedNotFoundIsRequestedAgain() {
        Script server = new Script(answer(404, "", "ETag", "\"1\""), OK);

        assertThat(read(client(server), "/x").get("name"), is("x"));
        assertThat(server.sent("Cache-Control"), contains(null, "no-cache"));

        Script missing = new Script(answer(404, "", "ETag", "\"1\""));
        assertThrows(GHNotFoundException.class, () -> read(client(missing), "/x"));
        assertThat(missing.requests, hasSize(2));

        Script post = new Script(answer(404, "", "ETag", "\"1\""));
        assertThrows(GHNotFoundException.class,
                () -> new Requester(client(post)).method("POST").withUrlPath("/x").send());
        assertThat(post.requests, hasSize(1));
    }

    /** The name of the logger must not change when the class moves. The credentials stay out of the log. */
    @Test
    public void logging() {
        Script server = new Script(answer(200,
                "{oops",
                "Date",
                "not a date",
                "X-RateLimit-Limit",
                "60",
                "X-RateLimit-Remaining",
                "59",
                "X-RateLimit-Reset",
                "1"));

        List<String> messages = logged(() -> assertThrows(GHException.class, () -> read(client(server), "/x")));

        assertThat(messages, hasItem(containsString("GitHub API request: GET " + API + "/x")));
        assertThat(messages, hasItem(containsString("GitHub API response: " + API + "/x 200")));
        assertThat(messages, hasItem(containsString("GitHub API response body: {oops")));
        assertThat(messages, hasItem(containsString("Malformed Date header value not a date")));
        assertThat(messages, hasItem("Failed to deserialize: {oops"));
        assertThat(messages, not(hasItem(containsString("token me"))));

        assertThat(logged(() -> read(client(new Script(answer(304, null))), "/x")),
                hasItem(containsString("GitHub API response body: Error reading response body")));
        assertThat(logged(() -> read(client(new Script(answer(202, ""))), "/x")),
                hasItem(containsString("Received HTTP_ACCEPTED(202) from " + API + "/x")));
        Script cached = new Script(answer(404, "", "ETag", "1"), OK);
        assertThat(logged(() -> read(client(cached), "/x")),
                hasItem(containsString("invalid cached 404 from " + API + "/x")));
        assertThat(logged(() -> read(client(new Script(OK)), "/x")),
                hasItem(containsString("Missing or malformed X-RateLimit header: X-RateLimit-Limit")));
    }

    /** Status 204 and 304 have no body to read. No content in place of a list means no items. */
    @Test
    public void noBody() {
        assertThat(read(client(new Script(answer(304, ""))), "/x"), nullValue());
        assertThat(read(client(new Script(answer(204, ""))), "/x"), nullValue());
        assertThat(new Requester(client(new Script(answer(204, "")))).fetch(String[].class).length, is(0));
    }

    /** Where the library cannot go on without data, the caller learns that there is none. */
    @Test
    public void noBodyWhereOneIsNeeded() {
        GitHubClient client = client(new Script(answer(202, "")));
        assertThat(assertThrows(GHException.class, client::checkApiUrlValidity).getMessage(),
                is("GitHub answered with status 202 and no data"));
        assertThat(assertThrows(GHException.class, () -> new Requester(client).sendGraphQL()).getMessage(),
                is("GitHub answered with status 202 and no data"));
    }

    /** GitHub reads times to the second. */
    @Test
    public void printInstant() {
        assertThat(GitHubClient.printInstant(Instant.parse("2026-01-02T03:04:05.678Z")), is("2026-01-02T03:04:05Z"));
    }

    /** A provider can fail like a connector, for example if it reads the token from a vault. */
    @Test
    public void providerFails() {
        Script server = new Script(OK);

        GHException e = assertThrows(GHException.class, () -> read(client(server, () -> {
            throw new IOException("vault locked");
        }), "/x"));

        assertThat(e.getMessage(), containsString("vault locked"));
        assertThat(server.requests, empty());
    }

    /** Each checker sees requests for its own target and no others. */
    @Test
    public void rateLimitCheckersSeeOnlyTheirTarget() {
        List<RateLimitTarget> checked = new ArrayList<>();
        GitHubRateLimitChecker checker = new GitHubRateLimitChecker();
        for (RateLimitTarget target : RateLimitTarget.values()) {
            checker = checker.with((limit, count) -> checked.add(target) && false, target);
        }
        GitHubClient client = client(
                request -> new Script(request.url().getPath().equals("/rate_limit") ? answer(404, "{}") : OK).send(
                        request),
                ME,
                checker);

        new Requester(client).withUrlPath("/x").rateLimit(null).send();
        assertThat(checked, empty());
        for (RateLimitTarget target : RateLimitTarget.values()) {
            checked.clear();
            new Requester(client).withUrlPath("/x").rateLimit(target).send();
            assertThat(checked, contains(target));
        }
    }

    /** The first answer says how many requests are left, so the next checks need no request of their own. */
    @Test
    public void rateLimitComesFromTheHeaders() {
        List<Integer> remaining = new ArrayList<>();
        String reset = String.valueOf(Instant.now().getEpochSecond() + 1000);
        String limit = "{\"limit\":60,\"used\":1,\"remaining\":59,\"reset\":" + reset + "}";
        Script server = new Script(answer(200, "{\"resources\":{\"core\":" + limit + ",\"search\":" + limit + "}}"),
                answer(200, "{}", "X-RateLimit-Limit", "60", "X-RateLimit-Remaining", "41", "X-RateLimit-Reset", reset),
                OK);
        GitHubClient client = client(server,
                ME,
                new GitHubRateLimitChecker().with((record, count) -> remaining.add(record.getRemaining()) && false,
                        RateLimitTarget.CORE));

        read(client, "/x");
        read(client, "/x");

        assertThat(remaining, contains(59, 41));
        assertThat(server.paths().toList(), contains("/rate_limit", "/x", "/x"));
    }

    /** A checker that wants to wait gets a new number after a second. */
    @Test
    public void rateLimitIsReadAgainAfterAWait() {
        List<Long> counts = new ArrayList<>();
        Script server = new Script(answer(404, "{}"), answer(404, "{}"), OK);

        read(client(server,
                ME,
                new GitHubRateLimitChecker().with((record, count) -> counts.add(count) && count < 1,
                        RateLimitTarget.CORE)),
                "/x");

        assertThat(counts, contains(0L, 1L));
        assertThat(server.paths().toList(), contains("/rate_limit", "/rate_limit", "/x"));
    }

    /** An interrupt ends the wait for a rate limit, and the client does not send the request. */
    @Test
    public void rateLimitWaitStopsOnInterrupt() {
        Script server = new Script(answer(404, "{}"));
        RateLimitChecker interrupted = (record, count) -> {
            throw new InterruptedException("stop");
        };

        GHException e = assertThrows(GHException.class,
                () -> read(client(server, ME, new GitHubRateLimitChecker().with(interrupted, RateLimitTarget.CORE)),
                        "/x"));

        assertThat(e.getCause(), instanceOf(InterruptedIOException.class));
        assertThat(server.paths().toList(), contains("/rate_limit"));
    }

    /** After a redirect to a GET, the body belongs to nobody. */
    @Test
    public void redirectDropsTheBody() {
        Script server = new Script(answer(303, "", "Location", "/new"), OK);
        new Requester(client(server)).method("POST").body(new byte[1], "image/png").withUrlPath("/old").send();
        assertThat(server.requests.stream().map(request -> request.hasBody()).toList(), contains(true, false));
        assertThat(server.requests.stream().map(request -> request.body() != null).toList(), contains(true, false));
    }

    /** A server without HTTPS can redirect to itself, or to a safer address. */
    @Test
    public void redirectFromHttp() {
        for (String target : List.of("http://ghe.example.com/b", "https://ghe.example.com/b")) {
            Script server = new Script(answer(302, "", "Location", target), OK);
            new Requester(client(server)).withUrlPath("http://ghe.example.com/a").send();
            assertThat(server.sent(), contains("GET http://ghe.example.com/a", "GET " + target));
            assertThat(server.sent("Authorization"), contains("token me", "token me"));
        }
    }

    /** The server of a redirect gets the credentials only if it is the same one. */
    @Test
    public void redirectKeepsCredentialsOnTheSameHost() {
        for (String other : List.of("https://files.example.com/a", "https://api.example.com:8443/a")) {
            Script server = new Script(answer(302, "", "Location", other), OK);
            read(client(server), "/x");
            assertThat(server.sent(), contains("GET " + API + "/x", "GET " + other));
            assertThat(server.sent("Authorization"), contains("token me", null));
        }
        Script same = new Script(answer(301, "", "Location", "https://API.example.com/a"), OK);
        read(client(same), "/x");
        assertThat(same.sent("Authorization"), contains("token me", "token me"));
    }

    /** Each redirect starts from the one before: its address, and its method. */
    @Test
    public void redirectOfARedirect() {
        Script server = new Script(answer(303, "", "Location", "https://files.example.com/a"),
                answer(307, "", "Location", "/b"),
                OK);

        new Requester(client(server)).method("PUT").withUrlPath("/x").send();

        assertThat(server.sent(),
                contains("PUT " + API + "/x", "GET https://files.example.com/a", "GET https://files.example.com/b"));
        assertThat(server.sent("Authorization"), contains("token me", null, null));
    }

    /** Redirects change the method by the same rules as the JDK client. */
    @Test
    public void redirectSelectsMethod() {
        assertThat(redirectedMethod(301, "POST"), is("GET"));
        assertThat(redirectedMethod(302, "POST"), is("GET"));
        assertThat(redirectedMethod(302, "PUT"), is("PUT"));
        assertThat(redirectedMethod(303, "PUT"), is("GET"));
        assertThat(redirectedMethod(307, "POST"), is("POST"));
        assertThat(redirectedMethod(308, "POST"), is("POST"));
    }

    /** The client must not follow a redirect from HTTPS to HTTP. */
    @Test
    public void redirectToHttpFails() {
        Script server = new Script(answer(302, "", "Location", "http://api.example.com/new"));

        HttpException e = assertThrows(HttpException.class, () -> read(client(server), "/x"));

        assertThat(e.getStatusCode(), is(302));
        assertThat(e.getMessage(), containsString("does not follow from HTTPS"));
        assertThat(server.requests, hasSize(1));
    }

    /** A redirect has to say where. */
    @Test
    public void redirectWithoutLocationFails() {
        HttpException e = assertThrows(HttpException.class, () -> read(client(new Script(answer(302, ""))), "/x"));
        assertThat(e.getMessage(), is("Invalid redirection"));
    }

    /**
     * The client writes the arguments as JSON, and takes other content as it is.
     *
     * @throws IOException
     *             if a body is not readable
     */
    @Test
    public void requestBodies() throws IOException {
        Script server = new Script(OK);
        GitHubClient client = client(server);
        new Requester(client).method("POST").with("name", "x").with("none", null).send();
        new Requester(client).method("DELETE").with("name", "x").inBody().send();
        byte[] content = { 1, 2 };
        new Requester(client).method("POST").body(content, "image/png").send();
        new Requester(client).method("DELETE").with("name", "x").send();

        assertThat(server.requests.stream().map(request -> request.contentType()).toList(),
                contains("application/json", "application/json", "image/png", null));
        assertThat(new String(server.requests.get(0).body().readAllBytes(), StandardCharsets.UTF_8),
                is("{\"name\":\"x\",\"none\":null}"));
        assertThat(new String(server.requests.get(1).body().readAllBytes(), StandardCharsets.UTF_8),
                is("{\"name\":\"x\"}"));
        assertThat(Arrays.equals(server.requests.get(2).body().readAllBytes(), content), is(true));
        assertThat(server.requests.get(3).body(), nullValue());
        assertThat(server.sent().get(3), is("DELETE " + API + "/?name=x"));
    }

    /** The caller chooses how often the client tries again. The name must not change when the class moves. */
    @Test
    public void retryCountPropertyControlsRetries() {
        Script server = new Script(RATE_LIMITED);
        GitHubClient client = handling(server, response -> {
            // returning asks the client to try again
        }, GitHubAbuseLimitHandler.FAIL);

        GHException e = assertThrows(GHException.class, () -> read(client, "/x"));
        assertThat(e.getMessage(), is("Ran out of retries for URL: " + API + "/x"));
        assertThat(server.requests, hasSize(3));

        server.requests.clear();
        System.setProperty(RETRY_COUNT, "4");
        assertThrows(GHException.class, () -> read(client, "/x"));
        assertThat(server.requests, hasSize(5));
    }

    /** An exception of the caller's own function reaches the caller as it is. */
    @Test
    public void uncheckedExceptionsPass() {
        RuntimeException mine = new IllegalStateException("mine");
        assertThat(assertThrows(IllegalStateException.class,
                () -> new Requester(client(new Script(OK))).fetchResponse(response -> {
                    throw mine;
                })), sameInstance(mine));
    }

    /** The message says which kind of answer does not fit, because a caller of a generated method cannot see it. */
    @Test
    public void unreadableAnswers() {
        assertThat(
                assertThrows(GHException.class, () -> read(client(new Script(answer(200, "[]"))), "/x")).getMessage(),
                is(API + "/x holds a list, not one object"));
        assertThat(
                assertThrows(GHException.class,
                        () -> new Requester(client(new Script(OK))).withUrlPath("/x").fetch(String[].class))
                        .getMessage(),
                is(API + "/x holds one object, not a list"));
        assertThat(
                assertThrows(GHException.class, () -> read(client(new Script(answer(200, null))), "/x")).getMessage(),
                is("body lost"));
    }
}
