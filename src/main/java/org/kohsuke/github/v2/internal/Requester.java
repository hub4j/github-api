package org.kohsuke.github.v2.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * Builds a request and sends it with a {@link GitHubClient}. If GitHub does not do what the request asks for, every
 * method that sends it throws a {@link GHException}.
 *
 * @author Kohsuke Kawaguchi
 */
public final class Requester {

    /** Reads an answer also if its status is 202, for requests whose answer says what GitHub will make. */
    private record AcceptedBody<T>(
        GitHubClient.BodyHandler<T> parser) implements GitHubClient.BodyHandler<T> {
        @Override
        public T apply(GitHubConnectorResponse response) throws IOException {
            return parser.apply(response);
        }

        @Override
        public boolean readsAccepted() {
            return true;
        }
    }

    /**
     * Encode square brackets in the path of a full url.
     * <p>
     * GitHub encodes other special characters in the urls it returns, but not square brackets. {@link URI} rejects them
     * in a path. It accepts them in the query and around an IPv6 host, so those stay as they are.
     *
     * @param url
     *            the full url
     * @return the url with encoded square brackets in the path
     */
    private static String encodeBracketsInPath(String url) {
        int pathStart = url.indexOf('/', url.indexOf("://") + 3);
        int queryStart = url.indexOf('?');
        int pathEnd = queryStart < 0 ? url.length() : queryStart;
        if (pathStart < 0 || pathStart > pathEnd) {
            return url;
        }
        String path = url.substring(pathStart, pathEnd).replace("[", "%5B").replace("]", "%5D");
        return url.substring(0, pathStart) + path + url.substring(pathEnd);
    }

    /**
     * Encode the path to url safe string.
     *
     * @param value
     *            string to be path encoded.
     * @return The encoded string.
     */
    private static String urlPathEncode(String value) {
        try {
            return new URI(null, null, value, null, null).toASCIIString();
        } catch (URISyntaxException ex) {
            throw new AssertionError(ex);
        }
    }

    private final GitHubClient client;

    final List<Map.Entry<String, Object>> args = new ArrayList<>();
    byte[] body;
    boolean forceBody;
    final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    final Map<String, Object> injectedMappingValues = new LinkedHashMap<>();
    String method = "GET";
    RateLimitTarget rateLimitTarget = RateLimitTarget.CORE;
    String urlPath = "/";

    /**
     * Starts a {@code GET} request.
     *
     * @param client
     *            the client that sends it
     */
    public Requester(@Nonnull GitHubClient client) {
        this.client = client;
    }

    /** Starts a request with the same values as another. */
    Requester(GitHubClient client, GitHubRequest request) {
        this(client);
        args.addAll(request.args);
        body = request.body;
        forceBody = request.forceBody;
        request.allHeaders().forEach((name, values) -> headers.put(name, values.get(0)));
        injectedMappingValues.putAll(request.injectedMappingValues);
        method = request.method();
        rateLimitTarget = request.rateLimitTarget;
        urlPath = request.urlPath;
    }

    /**
     * Sends a body that is not JSON.
     *
     * @param content
     *            the body
     * @param contentType
     *            its media type
     * @return this request
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Internal class, bodies can be large")
    public Requester body(byte[] content, String contentType) {
        this.body = content;
        return setHeader("Content-type", contentType);
    }

    /**
     * Sends a request and parses the response into the given type via databinding.
     *
     * @param <T>
     *            the type parameter
     * @param type
     *            the type
     * @return an instance of {@code T}, or null if GitHub sends nothing
     */
    @CheckForNull
    public <T> T fetch(@Nonnull Class<T> type) {
        return fetchResponse(type).body();
    }

    /**
     * Does the same as {@link #fetch(Class)}, and also reads the answer if GitHub only accepted the request.
     *
     * @param <T>
     *            the type parameter
     * @param type
     *            the type
     * @return an instance of {@code T}
     */
    public <T> T fetchAccepted(@Nonnull Class<T> type) {
        GitHubRequest request = build();
        return client.sendRequest(request, new AcceptedBody<>(request.parser(type))).body();
    }

    /**
     * Prepares the pages of a list. Sends no request until somebody asks for the first page.
     *
     * @param <P>
     *            the type of each page
     * @param pageType
     *            the type of each page, which is an array if GitHub sends one
     * @return the pages
     */
    @Nonnull
    public <P> Iterator<P> fetchPages(@Nonnull Class<P> pageType) {
        return new PaginatedEndpointPages<>(client, build(), pageType);
    }

    /**
     * Sends the request and keeps the headers of the answer.
     *
     * @param <T>
     *            the type of the body
     * @param type
     *            the type of the body
     * @return the answer
     */
    @Nonnull
    public <T> GitHubResponse<T> fetchResponse(@Nonnull Class<T> type) {
        GitHubRequest request = build();
        return client.sendRequest(request, request.parser(type));
    }

    /**
     * Sends the request and keeps the headers of the answer.
     *
     * @param <T>
     *            the type of the body
     * @param handler
     *            reads the body
     * @return the answer
     */
    @Nonnull
    public <T> GitHubResponse<T> fetchResponse(@Nonnull GitHubClient.BodyHandler<T> handler) {
        return client.sendRequest(build(), handler);
    }

    /**
     * Small number of GitHub APIs use HTTP methods somewhat inconsistently, and use a body where it's not expected.
     * Normally whether parameters go as query parameters or a body depends on the HTTP verb in use, but this method
     * forces the parameters to be sent as a body.
     *
     * @return this request
     */
    public Requester inBody() {
        forceBody = true;
        return this;
    }

    /**
     * Sets an object that the objects in the answer get by its class.
     *
     * @param value
     *            the value
     * @return this request
     */
    public Requester injectMappingValue(@Nonnull Object value) {
        injectedMappingValues.put(value.getClass().getName(), value);
        return this;
    }

    /**
     * Sets the HTTP method.
     *
     * @param method
     *            the method
     * @return this request
     */
    public Requester method(@Nonnull String method) {
        this.method = method;
        return this;
    }

    /**
     * Sets which kind of request GitHub counts this as.
     *
     * @param rateLimitTarget
     *            the kind, or null if GitHub does not count it
     * @return this request
     */
    public Requester rateLimit(@CheckForNull RateLimitTarget rateLimitTarget) {
        this.rateLimitTarget = rateLimitTarget;
        return this;
    }

    /**
     * Sends the request and ignores what GitHub answers.
     */
    public void send() {
        fetchResponse(GitHubResponse::getBodyAsString);
    }

    /**
     * Sends a GraphQL request and ignores the data in the answer. GitHub reports errors with status 200.
     */
    public void sendGraphQL() {
        List<String> errors = fetchResponse(GraphQLResponse.class).requireBody().errorMessages();
        if (!errors.isEmpty()) {
            throw new GHException("GraphQL request failed by:" + errors);
        }
    }

    /**
     * Sets a header, in place of an earlier value.
     *
     * @param name
     *            the name
     * @param value
     *            the value
     * @return this request
     */
    public Requester setHeader(@Nonnull String name, @Nonnull String value) {
        headers.put(name, value);
        return this;
    }

    /**
     * Adds an argument. It goes to the URL or to the JSON in the body, depending on the method.
     *
     * @param key
     *            the key
     * @param value
     *            the value. Null goes to the JSON as null.
     * @return this request
     */
    public Requester with(@Nonnull String key, @CheckForNull Object value) {
        args.add(new SimpleImmutableEntry<>(key, value));
        return this;
    }

    /**
     * Sets the path below the address of the API, or a full URL. A path starts with a slash and gets encoded here.
     *
     * @param urlPath
     *            the path or the URL
     * @return this request
     */
    public Requester withUrlPath(@Nonnull String urlPath) {
        if (!urlPath.startsWith("/")) {
            return setRawUrlPath(urlPath);
        }
        this.urlPath = urlPathEncode(urlPath);
        return this;
    }

    GitHubRequest build() {
        return new GitHubRequest(client.getApiUrl(), this);
    }

    /**
     * Sets the full URL of the request. The URL must be encoded already, except for square brackets in its path.
     * <p>
     * The client sends its credentials to this URL, whatever the host. Pass only URLs that come from GitHub.
     */
    Requester setRawUrlPath(String rawUrlPath) {
        // This method should only work for full urls, which must start with "http"
        if (!rawUrlPath.startsWith("http")) {
            throw new GHException("Raw URL must start with 'http'");
        }
        this.urlPath = encodeBracketsInPath(rawUrlPath);
        return this;
    }
}
