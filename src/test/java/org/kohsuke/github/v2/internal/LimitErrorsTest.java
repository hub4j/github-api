package org.kohsuke.github.v2.internal;

import org.junit.Test;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GitHubAbuseLimitHandler;
import org.kohsuke.github.v2.GitHubRateLimitHandler;
import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.authorization.AuthorizationProvider;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.Assert.assertThrows;
import static org.kohsuke.github.v2.internal.Script.answer;

/**
 * Tests how the library finds out that it sent too many requests, and how long it waits then.
 */
public class LimitErrorsTest {

    private static final String DATE = "Fri, 02 Jan 2026 03:04:05 GMT";

    private static GitHubClient client(Script server, GitHubRateLimitHandler rate, GitHubAbuseLimitHandler abuse) {
        return new GitHubClient(Script.API,
                server,
                rate,
                abuse,
                new GitHubRateLimitChecker(),
                AuthorizationProvider.ANONYMOUS);
    }

    private static GitHubConnectorResponse response(int status, String body, String... headers) {
        return new Script(answer(status, body, headers)).send(null);
    }

    /**
     * GitHub says it with a status, with a header or only in the text.
     *
     * @throws IOException
     *             if a body is not readable
     */
    @Test
    public void abuseLimit() throws IOException {
        assertThat(LimitErrors.isAbuseLimit(response(429, "")), is(true));
        assertThat(LimitErrors.isAbuseLimit(response(403, "", "Retry-After", "1")), is(true));
        assertThat(LimitErrors.isAbuseLimit(response(403, "", "gh-limited-by", "search")), is(true));
        assertThat(LimitErrors.isAbuseLimit(response(403, "exceeded a Secondary rate limit")), is(true));
        assertThat(LimitErrors.isAbuseLimit(response(403, "Must have admin rights")), is(false));
        assertThat(LimitErrors.isAbuseLimit(response(400, "secondary rate", "Retry-After", "1")), is(false));
    }

    /** HTTP allows a number of seconds and a date. The clock of GitHub counts, not the one of this computer. */
    @Test
    public void abuseWait() {
        assertThat(LimitErrors.abuseWait(response(403, "")), is(Duration.ofSeconds(61)));
        assertThat(LimitErrors.abuseWait(response(403, "", "Retry-After", "30")), is(Duration.ofSeconds(30)));
        assertThat(LimitErrors.abuseWait(response(403, "", "Retry-After", "0")), is(Duration.ofSeconds(1)));
        assertThat(
                LimitErrors.abuseWait(response(403, "", "Date", DATE, "Retry-After", "Fri, 02 Jan 2026 03:05:05 GMT")),
                is(Duration.ofMinutes(1)));
    }

    /** The caller of a client that does not wait gets the status and the headers. */
    @Test
    public void failHandlers() {
        GitHubClient client = client(new Script(answer(403, "no", "X-RateLimit-Remaining", "0")),
                GitHubRateLimitHandler.FAIL,
                GitHubAbuseLimitHandler.FAIL);
        HttpException rate = assertThrows(HttpException.class, () -> new Requester(client).send());
        assertThat(rate.getStatusCode(), is(403));
        assertThat(rate.getMessage(), is("API rate limit reached"));
        assertThat(rate.getResponseHeaders().get("X-RateLimit-Remaining"), contains("0"));

        GitHubClient abusing = client(new Script(answer(429, "no")),
                GitHubRateLimitHandler.FAIL,
                GitHubAbuseLimitHandler.FAIL);
        HttpException abuse = assertThrows(HttpException.class, () -> new Requester(abusing).send());
        assertThat(abuse.getStatusCode(), is(429));
        assertThat(abuse.getMessage(), is("Abuse limit reached"));
    }

    /** Somebody who stops the program does not want to wait for the limit. */
    @Test
    public void interruptEndsTheWait() {
        Script server = new Script(answer(429, ""));
        GitHubClient client = client(server, GitHubRateLimitHandler.WAIT, GitHubAbuseLimitHandler.WAIT);
        Thread.currentThread().interrupt();
        GHException e = assertThrows(GHException.class, () -> new Requester(client).send());
        assertThat(e.getCause(), instanceOf(InterruptedIOException.class));
        assertThat(server.requests, hasSize(1));
    }

    /** GitHub answers 403 for missing rights too. Only the number of remaining requests tells the difference. */
    @Test
    public void rateLimit() {
        assertThat(LimitErrors.isRateLimit(response(403, "", "X-RateLimit-Remaining", "0")), is(true));
        assertThat(LimitErrors.isRateLimit(response(403, "", "X-RateLimit-Remaining", "1")), is(false));
        assertThat(LimitErrors.isRateLimit(response(403, "")), is(false));
        assertThat(LimitErrors.isRateLimit(response(200, "", "X-RateLimit-Remaining", "0")), is(false));
    }

    /** The clock of GitHub counts here too. Without its time, this computer's clock has to do. */
    @Test
    public void rateLimitWait() {
        assertThat(LimitErrors.rateLimitWait(response(403, "")), is(Duration.ofMinutes(1)));
        assertThat(LimitErrors.rateLimitWait(response(403, "", "Date", DATE, "X-RateLimit-Reset", "1767323075")),
                is(Duration.ofSeconds(30)));
        assertThat(LimitErrors.rateLimitWait(response(403, "", "X-RateLimit-Reset", "1")), is(Duration.ofSeconds(1)));
        String soon = String.valueOf(System.currentTimeMillis() / 1000 + 60);
        assertThat(LimitErrors.rateLimitWait(response(403, "", "X-RateLimit-Reset", soon)),
                allOf(greaterThan(Duration.ofSeconds(50)), lessThanOrEqualTo(Duration.ofSeconds(60))));
    }

    /** The usual handlers wait and then send the request again. */
    @Test
    public void waitHandlers() {
        Script server = new Script(answer(429, "", "Retry-After", "1"),
                answer(403, "", "X-RateLimit-Remaining", "0", "X-RateLimit-Reset", "1"),
                answer(200, "{}"));
        long start = System.nanoTime();
        new Requester(client(server, GitHubRateLimitHandler.WAIT, GitHubAbuseLimitHandler.WAIT)).send();
        assertThat(server.requests, hasSize(3));
        assertThat(Duration.ofNanos(System.nanoTime() - start), greaterThan(Duration.ofMillis(1900)));
    }
}
