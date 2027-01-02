package org.kohsuke.github.v2.internal;

import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

import static java.net.HttpURLConnection.HTTP_FORBIDDEN;

/**
 * Knows how GitHub says that a client sent too many requests, and how long the client has to wait.
 */
public final class LimitErrors {

    /** GitHub wants more than a minute if it does not say how long. */
    private static final Duration ABUSE_WAIT = Duration.ofSeconds(61);

    /** Even if the answer suggests less. */
    private static final Duration MINIMUM_WAIT = Duration.ofSeconds(1);

    /** GitHub leaves out the headers sometimes. The body still says it: hub4j/github-api#2009. */
    private static final Pattern SECONDARY_RATE_LIMIT_BODY = Pattern.compile("\\bsecondary rate\\b",
            Pattern.CASE_INSENSITIVE);

    private static final int TOO_MANY_REQUESTS = 429;

    /**
     * Makes the exception for a client that does not wait.
     *
     * @param message
     *            the message
     * @param response
     *            the answer of GitHub
     * @return the exception
     */
    public static HttpException failure(String message, GitHubConnectorResponse response) {
        return new HttpException(message, response.statusCode(), response.allHeaders(), null);
    }

    /**
     * Waits after an answer for which {@link #isAbuseLimit} is true.
     *
     * @param response
     *            the answer of GitHub
     * @throws InterruptedIOException
     *             if somebody interrupts the thread
     */
    public static void waitForAbuseLimit(GitHubConnectorResponse response) throws InterruptedIOException {
        sleep(abuseWait(response));
    }

    /**
     * Waits after an answer for which {@link #isRateLimit} is true.
     *
     * @param response
     *            the answer of GitHub
     * @throws InterruptedIOException
     *             if somebody interrupts the thread
     */
    public static void waitForRateLimit(GitHubConnectorResponse response) throws InterruptedIOException {
        sleep(rateLimitWait(response));
    }

    private static Duration atLeastMinimum(Duration wait) {
        return wait.compareTo(MINIMUM_WAIT) < 0 ? MINIMUM_WAIT : wait;
    }

    private static Instant parse(String date) {
        return ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
    }

    /** Gets the time by the clock of GitHub, which can differ from the one of this computer. */
    private static Instant serverTime(GitHubConnectorResponse response) {
        String date = response.header("Date");
        return date == null ? Instant.now() : parse(date);
    }

    private static void sleep(Duration wait) throws InterruptedIOException {
        try {
            Thread.sleep(wait.toMillis());
        } catch (InterruptedException e) {
            throw (InterruptedIOException) new InterruptedIOException().initCause(e);
        }
    }

    static Duration abuseWait(GitHubConnectorResponse response) {
        String value = response.header("Retry-After");
        if (value == null) {
            return ABUSE_WAIT;
        }
        // HTTP allows a number of seconds and a date
        return atLeastMinimum(value.matches("\\d+")
                ? Duration.ofSeconds(Long.parseLong(value))
                : Duration.between(serverTime(response), parse(value)));
    }

    static boolean isAbuseLimit(GitHubConnectorResponse response) throws IOException {
        if (response.statusCode() != HTTP_FORBIDDEN) {
            return response.statusCode() == TOO_MANY_REQUESTS;
        }
        return response.header("Retry-After") != null || response.header("gh-limited-by") != null
                || SECONDARY_RATE_LIMIT_BODY.matcher(GitHubResponse.getBodyAsString(response)).find();
    }

    static boolean isRateLimit(GitHubConnectorResponse response) {
        return response.statusCode() == HTTP_FORBIDDEN && "0".equals(response.header("X-RateLimit-Remaining"));
    }

    static Duration rateLimitWait(GitHubConnectorResponse response) {
        String reset = response.header("X-RateLimit-Reset");
        return reset == null
                ? Duration.ofMinutes(1)
                : atLeastMinimum(Duration.between(serverTime(response), Instant.ofEpochSecond(Long.parseLong(reset))));
    }

    private LimitErrors() {
    }
}
