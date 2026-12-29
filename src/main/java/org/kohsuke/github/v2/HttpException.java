package org.kohsuke.github.v2;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.CheckForNull;

/**
 * GitHub answered a request with an error status.
 */
public class HttpException extends GHException {

    private static final long serialVersionUID = 1L;

    /** What GitHub sent beside the message. It does not survive serialization, because it is only for logs. */
    private transient Map<String, List<String>> headers;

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
        this(message, statusCode, null);
    }

    HttpException(String message, int statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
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

    /** Sets the headers. */
    <E extends HttpException> E withHeaders(@CheckForNull Map<String, List<String>> values) {
        if (values != null) {
            Map<String, List<String>> copy = new TreeMap<>(Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER));
            copy.putAll(values);
            headers = Collections.unmodifiableMap(copy);
        }
        @SuppressWarnings("unchecked")
        E self = (E) this;
        return self;
    }
}
