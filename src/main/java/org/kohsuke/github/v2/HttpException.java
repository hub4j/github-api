package org.kohsuke.github.v2;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * GitHub answered a request with an error status.
 */
public class HttpException extends GHException {

    private static final long serialVersionUID = 1L;

    /** What GitHub sent beside the message. It does not survive serialization, because it is only for logs. */
    private final transient Map<String, List<String>> headers;

    /** The HTTP status code. */
    private final int statusCode;

    /**
     * Creates an exception, for tests.
     *
     * @param message
     *            the message
     * @param statusCode
     *            the HTTP status code
     */
    public HttpException(String message, int statusCode) {
        this(message, statusCode, Map.of(), null);
    }

    /**
     * Creates an exception from an answer.
     *
     * @param message
     *            the message
     * @param statusCode
     *            the HTTP status code
     * @param headers
     *            the headers of the answer
     * @param cause
     *            the cause, or null if the answer is the reason
     */
    public HttpException(String message,
            int statusCode,
            @Nonnull Map<String, List<String>> headers,
            @CheckForNull Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        Map<String, List<String>> copy = new TreeMap<>(Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER));
        copy.putAll(headers);
        this.headers = Collections.unmodifiableMap(copy);
    }

    /**
     * Gets the headers of the answer. For example, {@code X-GitHub-Request-Id} helps the support of GitHub to find the
     * request, and {@code X-GitHub-SSO} has the address where the user can allow single sign-on.
     *
     * @return the values by name, whatever the case of the name, in a map that cannot change. It is empty for
     *         exceptions that tests create.
     */
    public Map<String, List<String>> getResponseHeaders() {
        return headers == null ? Map.of() : headers;
    }

    /**
     * Gets the HTTP status code.
     *
     * @return the status code
     */
    public int getStatusCode() {
        return statusCode;
    }
}
