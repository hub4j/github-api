package org.kohsuke.github.v2.internal;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.InjectableValues;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.introspect.VisibilityChecker;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GHNotFoundException;
import org.kohsuke.github.v2.GitHubAbuseLimitHandler;
import org.kohsuke.github.v2.GitHubRateLimitHandler;
import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.authorization.AuthorizationProvider;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;
import org.kohsuke.github.v2.internal.records.RateLimitRecord;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

import static java.net.HttpURLConnection.HTTP_ACCEPTED;
import static java.net.HttpURLConnection.HTTP_BAD_REQUEST;
import static java.net.HttpURLConnection.HTTP_GONE;
import static java.net.HttpURLConnection.HTTP_MOVED_PERM;
import static java.net.HttpURLConnection.HTTP_MOVED_TEMP;
import static java.net.HttpURLConnection.HTTP_MULT_CHOICE;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_NOT_MODIFIED;
import static java.net.HttpURLConnection.HTTP_UNAUTHORIZED;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.FINER;
import static java.util.logging.Level.FINEST;

/**
 * Sends requests to one server. It adds the credentials, checks the rate limit, follows redirects, tries again where
 * that helps, and turns errors into a {@link GHException}. Threads can share it.
 *
 * @author Liam Newman
 */
public final class GitHubClient {

    /**
     * Reads the answer to a request.
     *
     * @param <T>
     *            the type of the result
     */
    @FunctionalInterface
    public interface BodyHandler<T> {

        /**
         * Reads the answer.
         *
         * @param response
         *            the answer, which closes when this method returns
         * @return the result
         * @throws IOException
         *             if the answer is not readable
         */
        T apply(GitHubConnectorResponse response) throws IOException;

        /**
         * Tells whether the handler reads the body of an answer with status 202. The client drops that body otherwise,
         * because most of them say nothing.
         *
         * @return true to get the body
         */
        default boolean readsAccepted() {
            return false;
        }
    }

    /** What the address of the API answers. */
    private record GHApiInfo(
        String rateLimitUrl) {
    }

    /** Asks the client to send a request again. */
    private static final class RetryRequestException extends IOException {

        private static final long serialVersionUID = 1L;

        /** Null for the same request as before. */
        private final transient GitHubRequest request;

        RetryRequestException(@CheckForNull GitHubRequest request) {
            this.request = request;
        }
    }

    /**
     * Users configure logging and the retry count with this name. It must not follow the class if the class moves.
     */
    static final String CONFIGURATION_NAME = "org.kohsuke.github.v2.GitHubClient";

    private static final int DEFAULT_CONNECTION_ERROR_RETRIES = 2;

    private static final Logger LOGGER = Logger.getLogger(CONFIGURATION_NAME);

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .visibility(new VisibilityChecker.Std(Visibility.NONE,
                    Visibility.NONE,
                    Visibility.NONE,
                    Visibility.NONE,
                    Visibility.ANY))
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    /** How long to believe that a server without /rate_limit counts nothing. */
    private static final Duration UNKNOWN_LIMIT_LIFETIME = Duration.ofSeconds(30);

    private static final ThreadLocal<String> sendRequestTraceId = new ThreadLocal<>();

    /** The address of the API of github.com. */
    public static final String GITHUB_URL = "https://api.github.com";

    /**
     * Gets an {@link ObjectReader}.
     *
     * @param injected
     *            the values that objects can ask for in their constructor, by the name of their class. A value that an
     *            object asks for must be present even if {@code null}, or reading fails.
     * @return an {@link ObjectReader} instance that can be further configured.
     */
    @Nonnull
    public static ObjectReader getMappingObjectReader(@Nonnull Map<String, Object> injected) {
        return MAPPER.reader(new InjectableValues.Std(new HashMap<>(injected)));
    }

    /**
     * Gets an {@link ObjectWriter}.
     *
     * @return an {@link ObjectWriter} instance that can be further configured.
     */
    @Nonnull
    public static ObjectWriter getMappingObjectWriter() {
        return MAPPER.writer();
    }

    /**
     * Writes a time in the form that GitHub reads.
     *
     * @param instant
     *            the time
     * @return the text, without parts of a second
     */
    public static String printInstant(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant.truncatedTo(ChronoUnit.SECONDS));
    }

    /** The caller has the answer already, or a better exception. */
    private static void closeQuietly(@CheckForNull GitHubConnectorResponse connectorResponse) {
        try {
            if (connectorResponse != null) {
                connectorResponse.close();
            }
        } catch (IOException e) {
            LOGGER.log(FINE, e, () -> String.format("(%s) Failed to close a response", sendRequestTraceId.get()));
        }
    }

    @Nonnull
    private static <T> GitHubResponse<T> createResponse(GitHubConnectorResponse connectorResponse,
            GitHubRequest request,
            @CheckForNull BodyHandler<T> handler) throws IOException {
        T body = null;
        if (handler != null) {
            boolean accepted = connectorResponse.statusCode() == HTTP_ACCEPTED && handler.readsAccepted();
            if (accepted || !shouldIgnoreBody(connectorResponse, request)) {
                body = handler.apply(connectorResponse);
            }
        }
        return new GitHubResponse<>(connectorResponse, body);
    }

    // This implements the exact same rules as the ones applied in jdk.internal.net.http.RedirectFilter
    private static String getRedirectedMethod(int statusCode, String originalMethod) {
        return switch (statusCode) {
            case HTTP_MOVED_PERM, HTTP_MOVED_TEMP -> originalMethod.equals("POST") ? "GET" : originalMethod;
            case HttpURLConnection.HTTP_SEE_OTHER -> "GET";
            default -> originalMethod;
        };
    }

    private static URI getRedirectedUri(URI requestUri, GitHubConnectorResponse connectorResponse) throws IOException {
        URI redirectedURI = Optional.ofNullable(connectorResponse.header("Location"))
                .map(URI::create)
                .orElseThrow(() -> new IOException("Invalid redirection"));

        // redirect could be relative to original URL, but if not
        // then redirect is used.
        redirectedURI = requestUri.resolve(redirectedURI);
        return redirectedURI;
    }

    // This implements the exact same rules as the ones applied in jdk.internal.net.http.RedirectFilter
    private static boolean isRedirecting(int statusCode) {
        return statusCode == HTTP_MOVED_PERM || statusCode == HTTP_MOVED_TEMP || statusCode == 303 || statusCode == 307
                || statusCode == 308;
    }

    private static boolean shouldIgnoreBody(GitHubConnectorResponse connectorResponse, GitHubRequest request) {
        if (connectorResponse.statusCode() == HTTP_ACCEPTED) {

            // Response code 202 means data is being generated or an action that can require some time is triggered.
            // This happens in specific cases:
            // statistics - See https://developer.github.com/v3/repos/statistics/#a-word-about-caching
            // fork creation - See https://developer.github.com/v3/repos/forks/#create-a-fork
            // workflow run cancellation - See https://docs.github.com/en/rest/reference/actions#cancel-a-workflow-run

            LOGGER.log(FINE,
                    () -> String.format("(%s) Received HTTP_ACCEPTED(202) from %s. Please try again in 5 seconds.",
                            sendRequestTraceId.get(),
                            request.url()));
            return true;
        }
        // special case handling for 304 unmodified, as the content will be ""
        return connectorResponse.statusCode() == HTTP_NOT_MODIFIED;
    }

    /** Makes the exception for an answer with an error status. */
    private static HttpException statusError(GitHubConnectorResponse connectorResponse, GitHubRequest request) {
        int statusCode = connectorResponse.statusCode();
        String body = GitHubResponse.getBodyAsStringOrNull(connectorResponse);
        if (statusCode == HTTP_NOT_FOUND) {
            // GitHub does not say what is missing
            return new GHNotFoundException(request.url() + (body == null ? "" : " " + body),
                    statusCode,
                    connectorResponse.allHeaders());
        }
        String message = body == null
                ? "GitHub answered " + request.url() + " with status " + statusCode + " and an unreadable body"
                : body;
        return statusCode == HTTP_GONE
                ? new GHNotFoundException(message, statusCode, connectorResponse.allHeaders())
                : new HttpException(message, statusCode, connectorResponse.allHeaders(), null);
    }

    /** Explains why the library failed to read the answer to a request that worked. */
    private static String unreadable(URL url, IOException problem) {
        // an empty path means the whole answer, not one field of it
        if (problem instanceof MismatchedInputException mismatch && mismatch.getPath().isEmpty()) {
            return url + " holds "
                    + (mismatch.getTargetType().isArray() ? "one object, not a list" : "a list, not one object");
        }
        return problem.getMessage();
    }

    private final GitHubAbuseLimitHandler abuseLimitHandler;

    private final String apiUrl;

    private final AuthorizationProvider authorizationProvider;

    private final GitHubConnector connector;

    private final AtomicReference<RateLimits> rateLimit = new AtomicReference<>(RateLimits.NONE);

    private final GitHubRateLimitChecker rateLimitChecker;

    private final GitHubRateLimitHandler rateLimitHandler;

    private final GitHubSanityCachedValue<RateLimits> sanityCachedRateLimit = new GitHubSanityCachedValue<>();

    /**
     * Creates a client.
     *
     * @param apiUrl
     *            the address of the API
     * @param connector
     *            sends each request
     * @param rateLimitHandler
     *            handles answers that say that no requests are left
     * @param abuseLimitHandler
     *            handles answers that say that requests came too fast
     * @param rateLimitChecker
     *            decides before each request whether to wait
     * @param authorizationProvider
     *            has the credentials
     */
    public GitHubClient(String apiUrl,
            GitHubConnector connector,
            GitHubRateLimitHandler rateLimitHandler,
            GitHubAbuseLimitHandler abuseLimitHandler,
            GitHubRateLimitChecker rateLimitChecker,
            AuthorizationProvider authorizationProvider) {
        this.apiUrl = apiUrl.replaceFirst("/$", "");
        this.connector = connector;
        this.authorizationProvider = authorizationProvider;
        this.rateLimitHandler = rateLimitHandler;
        this.abuseLimitHandler = abuseLimitHandler;
        this.rateLimitChecker = rateLimitChecker;
    }

    /**
     * Tests the connection. Returns normally if the endpoint is reachable and verified to be GitHub API URL.
     *
     * @throws GHException
     *             if it is not
     */
    public void checkApiUrlValidity() {
        try {
            if (new Requester(this).fetchResponse(GHApiInfo.class).requireBody().rateLimitUrl() == null) {
                throw new GHException(apiUrl + " doesn't look like GitHub API URL");
            }
        } catch (GHException e) {
            GitHubResponse<?> refusal = privateModeRefusal();
            if (refusal != null) {
                throw new HttpException("GitHub Enterprise server (" + apiUrl + ") with private mode enabled",
                        refusal.statusCode(),
                        refusal.headers(),
                        e);
            }
            throw e;
        }
    }

    /**
     * Gets the address of the API.
     *
     * @return the address, without a slash at the end
     */
    public String getApiUrl() {
        return apiUrl;
    }

    /**
     * Is this an always offline "connection".
     *
     * @return {@code true} if this is an always offline "connection".
     */
    public boolean isOffline() {
        return connector == GitHubConnector.OFFLINE;
    }

    private void detectExpiredToken(GitHubConnectorResponse connectorResponse,
            GitHubRequest sent,
            GitHubRequest request) throws IOException {
        String originalAuthorization = sent.header("Authorization");
        if (connectorResponse.statusCode() != HTTP_UNAUTHORIZED || originalAuthorization == null) {
            return;
        }
        GitHubRequest updatedRequest = prepareConnectorRequest(request, authorizationProvider);
        if (!originalAuthorization.equals(updatedRequest.header("Authorization"))) {
            throw new RetryRequestException(updatedRequest);
        }
    }

    private void detectInvalidCached404Response(GitHubConnectorResponse connectorResponse,
            GitHubRequest sent,
            GitHubRequest request) throws IOException {
        // WORKAROUND FOR ISSUE #669:
        // When the Requester detects a 404 response with an ETag (only happens when the server's 304
        // is bogus and would cause cache corruption), try the query again with new request header
        // that forces the server to not return 304 and return new data instead.
        //
        // This solution is transparent to users of this library and automatically handles a
        // situation that was cause insidious and hard to debug bad responses in caching
        // scenarios. If GitHub ever fixes their issue and/or begins providing accurate ETags to
        // their 404 responses, this will result in at worst two requests being made for each 404
        // responses. However, only the second request will count against rate limit.
        if (connectorResponse.statusCode() == HTTP_NOT_FOUND && sent.method().equals("GET")
                && connectorResponse.header("ETag") != null && !"no-cache".equals(sent.header("Cache-Control"))) {
            LOGGER.log(FINE,
                    () -> String.format(
                            "(%s) Encountered GitHub invalid cached 404 from %s. Retrying with \"Cache-Control\"=\"no-cache\"...",
                            sendRequestTraceId.get(),
                            sent.url()));
            // Setting "Cache-Control" to "no-cache" stops the cache from supplying
            // "If-Modified-Since" or "If-None-Match" values.
            // This makes GitHub give us current data (not incorrectly cached data)
            throw new RetryRequestException(
                    prepareConnectorRequest(new Requester(this, request).setHeader("Cache-Control", "no-cache").build(),
                            authorizationProvider));
        }
    }

    /**
     * @param sent
     *            what the client sent last, with credentials
     * @param request
     *            what the caller asked for
     * @throws RetryRequestException
     *             if another request can give a better answer
     */
    private void detectKnownErrors(GitHubConnectorResponse connectorResponse,
            GitHubRequest sent,
            GitHubRequest request,
            boolean detectStatusCodeError) throws IOException {
        detectInvalidCached404Response(connectorResponse, sent, request);
        detectExpiredToken(connectorResponse, sent, request);
        detectRedirect(connectorResponse, sent, request);
        if (LimitErrors.isRateLimit(connectorResponse)) {
            rateLimitHandler.onError(connectorResponse);
            throw new RetryRequestException(null);
        } else if (LimitErrors.isAbuseLimit(connectorResponse)) {
            abuseLimitHandler.onError(connectorResponse);
            throw new RetryRequestException(null);
        } else if (detectStatusCodeError && connectorResponse.statusCode() >= HTTP_BAD_REQUEST) {
            throw statusError(connectorResponse, sent);
        }
    }

    private void detectRedirect(GitHubConnectorResponse connectorResponse, GitHubRequest sent, GitHubRequest request)
            throws IOException {
        if (isRedirecting(connectorResponse.statusCode())) {
            // For redirects, GitHub expects the Authorization header to be removed.
            // GitHubConnector implementations can follow any redirects automatically as long as they remove the header
            // as well.
            // Okhttp does this.
            // https://github.com/square/okhttp/blob/f9dfd4e8cc070ca2875a67d8f7ad939d95e7e296/okhttp/src/main/kotlin/okhttp3/internal/http/RetryAndFollowUpInterceptor.kt#L313-L318
            // This problem was discovered when upload-artifact@v4 was released as the new
            // service we are redirected to for downloading the artifacts doesn't support
            // having the Authorization header set.
            // See also https://github.com/arduino/report-size-deltas/pull/83 for more context
            throw new RetryRequestException(prepareRedirectRequest(connectorResponse, sent, request));
        }
    }

    /**
     * Turns what the connector, a handler of the caller or the reading of an answer threw into an exception for the
     * caller.
     */
    private GHException interpretApiError(IOException e,
            GitHubRequest request,
            @CheckForNull GitHubConnectorResponse connectorResponse) {
        if (connectorResponse == null) {
            return new GHException("Failed to request " + request.url() + ": " + e.getMessage(), e);
        }
        int statusCode = connectorResponse.statusCode();
        if (statusCode < HTTP_MULT_CHOICE) {
            return new GHException(unreadable(request.url(), e), e);
        }
        String body = statusCode < HTTP_BAD_REQUEST ? null : GitHubResponse.getBodyAsStringOrNull(connectorResponse);
        return new HttpException(body == null ? e.getMessage() : body, statusCode, connectorResponse.allHeaders(), e);
    }

    private void logRequest(GitHubRequest request) {
        LOGGER.log(FINE,
                () -> String.format("(%s) GitHub API request: %s %s",
                        sendRequestTraceId.get(),
                        request.method(),
                        request.url()));
    }

    private void logResponse(GitHubConnectorResponse response, GitHubRequest request) {
        LOGGER.log(FINER,
                () -> String.format("(%s) GitHub API response: %s %d",
                        sendRequestTraceId.get(),
                        request.url(),
                        response.statusCode()));
    }

    private void logResponseBody(GitHubConnectorResponse response) {
        LOGGER.log(FINEST, () -> {
            response.setBodyStreamRereadable();
            String body = GitHubResponse.getBodyAsStringOrNull(response);
            return String.format("(%s) GitHub API response body: %s",
                    sendRequestTraceId.get(),
                    body == null ? "Error reading response body" : body);
        });
    }

    private void noteRateLimit(GitHubConnectorResponse connectorResponse, @CheckForNull RateLimitTarget target) {
        try {
            RateLimits.Limit limit = RateLimits.Limit.of(connectorResponse.parseInt("X-RateLimit-Limit"),
                    connectorResponse.parseInt("X-RateLimit-Remaining"),
                    Instant.ofEpochSecond(connectorResponse.parseInt("X-RateLimit-Reset")),
                    connectorResponse.header("Date"));
            updateRateLimit(RateLimits.of(target == null ? RateLimitTarget.CORE : target, limit));
        } catch (NumberFormatException e) {
            LOGGER.log(FINER,
                    () -> String.format("(%s) Missing or malformed X-RateLimit header: %s",
                            sendRequestTraceId.get(),
                            e.getMessage()));
        }
    }

    /** Adds what every request has: the credentials, the default headers and the JSON. */
    private GitHubRequest prepareConnectorRequest(GitHubRequest request, AuthorizationProvider provider)
            throws IOException {
        Requester builder = new Requester(this, request);
        String authorization = provider.getEncodedAuthorization();
        if (authorization != null) {
            builder.setHeader("Authorization", authorization);
        }
        if (request.header("Accept") == null) {
            builder.setHeader("Accept", "application/vnd.github+json");
        }
        builder.setHeader("Accept-Encoding", "gzip");
        builder.setHeader("X-GitHub-Api-Version", "2022-11-28");
        if (request.hasBody() && request.body == null) {
            Map<String, Object> json = new HashMap<>();
            request.args.forEach(arg -> json.put(arg.getKey(), arg.getValue()));
            builder.body(getMappingObjectWriter().writeValueAsBytes(json), "application/json");
        }
        return builder.build();
    }

    /** Follows from what the client sent last, which can be the result of a redirect too. */
    private GitHubRequest prepareRedirectRequest(GitHubConnectorResponse connectorResponse,
            GitHubRequest sent,
            GitHubRequest request) throws IOException {
        URI sentUri = URI.create(sent.url().toString());
        URI redirectedUri = getRedirectedUri(sentUri, connectorResponse);

        // mimicking the behavior of Redirect#NORMAL which was the behavior we used before
        // Always redirect, except from HTTPS URLs to HTTP URLs.
        if (!sentUri.getScheme().equalsIgnoreCase(redirectedUri.getScheme())
                && !"https".equalsIgnoreCase(redirectedUri.getScheme())) {
            throw new IOException("GitHub redirects " + sentUri + " to " + redirectedUri
                    + ", and the library does not follow from HTTPS to anything else");
        }

        // let's build the new redirected request
        GitHubRequest redirected = new Requester(this, request).setRawUrlPath(redirectedUri.toString())
                .method(getRedirectedMethod(connectorResponse.statusCode(), sent.method()))
                .build();
        // Another host gets no credentials, even with https. If we switch ports on the same host, we consider that as a
        // different host. This is slightly different from Redirect#NORMAL, but needed for local testing
        boolean sameHost = redirectedUri.getHost().equalsIgnoreCase(request.url().getHost())
                && redirectedUri.getPort() == request.url().getPort();
        return prepareConnectorRequest(redirected, sameHost ? authorizationProvider : AuthorizationProvider.ANONYMOUS);
    }

    /**
     * Checks if a GitHub Enterprise server is configured in private mode.
     *
     * In private mode response looks like:
     *
     * <pre>
     *  $ curl -i https://github.mycompany.com/api/v3/
     *     HTTP/1.1 401 Unauthorized
     *     Server: GitHub.com
     *     Date: Sat, 05 Mar 2016 19:45:01 GMT
     *     Content-Type: application/json; charset=utf-8
     *     Content-Length: 130
     *     Status: 401 Unauthorized
     *     X-GitHub-Media-Type: github.v3
     *     X-XSS-Protection: 1; mode=block
     *     X-Frame-Options: deny
     *     Content-Security-Policy: default-src 'none'
     *     Access-Control-Allow-Credentials: true
     *     Access-Control-Expose-Headers: ETag, Link, X-GitHub-OTP, X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset, X-OAuth-Scopes, X-Accepted-OAuth-Scopes, X-Poll-Interval
     *     Access-Control-Allow-Origin: *
     *     X-GitHub-Request-Id: dbc70361-b11d-4131-9a7f-674b8edd0411
     *     Strict-Transport-Security: max-age=31536000; includeSubdomains; preload
     *     X-Content-Type-Options: nosniff
     * </pre>
     *
     * @return the refusal, or null if the server is not in private mode
     */
    @CheckForNull
    private GitHubResponse<?> privateModeRefusal() {
        try {
            GitHubResponse<?> response = sendRequest(new Requester(this).build(), null);
            return response.statusCode() == HTTP_UNAUTHORIZED && response.header("X-GitHub-Media-Type") != null
                    ? response
                    : null;
        } catch (GHException e) {
            return null;
        }
    }

    /**
     * Update the Rate Limit with the latest info from an answer. Due to multi-threading, requests might complete out of
     * order, so this keeps the most current.
     */
    private RateLimits updateRateLimit(RateLimits observed) {
        RateLimits result = rateLimit.accumulateAndGet(observed, RateLimits::merge);
        LOGGER.log(FINEST, "Rate limit now: {0}", result);
        return result;
    }

    /**
     * Asks GitHub how many requests are left, once per second at most.
     *
     * For some versions of GitHub Enterprise, the {@code /rate_limit} endpoint returns a {@code 404 Not Found}. In that
     * case, the headers of the answer count if it has them.
     */
    RateLimits.Limit getRateLimit(RateLimitTarget target) {
        RateLimits observed = sanityCachedRateLimit.get(() -> {
            GitHubRequest request = new Requester(this).rateLimit(null).withUrlPath("/rate_limit").build();
            BodyHandler<RateLimitRecord> parser = request.parser(RateLimitRecord.class);
            try {
                return sendRequest(request, response -> RateLimits.of(parser.apply(response), response.header("Date")))
                        .body();
            } catch (GHNotFoundException e) {
                LOGGER.log(FINE, "({0}) /rate_limit returned 404 Not Found.", sendRequestTraceId.get());
                return RateLimits.of(target, RateLimits.Limit.unknown(Instant.now().plus(UNKNOWN_LIMIT_LIFETIME)));
            }
        });
        return updateRateLimit(observed).get(target);
    }

    /**
     * Gets how many requests are left while trying not to actually make any remote requests unless absolutely
     * necessary.
     *
     * @return the number, which can have expired already
     */
    RateLimits.Limit rateLimit(RateLimitTarget target) {
        // Most of the time rate limit is not expired, so try to avoid locking.
        if (rateLimit.get().get(target).isExpired()) {
            // if the rate limit is expired, synchronize to ensure
            // only one call to getRateLimit() is made to refresh it.
            synchronized (this) {
                if (rateLimit.get().get(target).isExpired()) {
                    getRateLimit(target);
                }
            }
        }
        return rateLimit.get().get(target);
    }

    /**
     * Sends a request, and again if an error says that this helps.
     *
     * @param <T>
     *            the type of the parse body data.
     * @param request
     *            the request that will be sent to the server.
     * @param handler
     *            parse the response info and body data into a instance of {@code T}. If null, no parsing occurs, an
     *            error status throws nothing, and {@link GitHubResponse#body()} will return null.
     * @return a {@link GitHubResponse} containing the parsed body data as a {@code T}. Parsed instance may be null.
     * @throws GHException
     *             if there is no answer, or none that is good
     */
    @Nonnull
    <T> GitHubResponse<T> sendRequest(GitHubRequest request, @CheckForNull BodyHandler<T> handler) {
        // WARNING: This is an unsupported environment variable.
        // The GitHubClient class is internal and may change at any time.
        int retries = Math.max(DEFAULT_CONNECTION_ERROR_RETRIES,
                Integer.getInteger(CONFIGURATION_NAME + ".retryCount", DEFAULT_CONNECTION_ERROR_RETRIES));

        sendRequestTraceId.set(Integer.toHexString(request.hashCode()));
        GitHubRequest sent = null;
        do {
            GitHubConnectorResponse connectorResponse = null;
            try {
                if (sent == null) {
                    sent = prepareConnectorRequest(request, authorizationProvider);
                }
                logRequest(sent);
                if (request.rateLimitTarget != null) {
                    rateLimitChecker.checkRateLimit(this, request.rateLimitTarget);
                }
                connectorResponse = connector.send(sent);
                logResponse(connectorResponse, sent);
                noteRateLimit(connectorResponse, request.rateLimitTarget);
                detectKnownErrors(connectorResponse, sent, request, handler != null);
                logResponseBody(connectorResponse);
                return createResponse(connectorResponse, sent, handler);
            } catch (RetryRequestException e) {
                if (e.request != null) {
                    sent = e.request;
                }
            } catch (IOException e) {
                throw interpretApiError(e, sent == null ? request : sent, connectorResponse);
            } finally {
                closeQuietly(connectorResponse);
            }
        } while (--retries >= 0);

        throw new GHException("Ran out of retries for URL: " + request.url());
    }
}
