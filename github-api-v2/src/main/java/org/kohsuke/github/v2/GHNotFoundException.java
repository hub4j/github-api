package org.kohsuke.github.v2;

import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

/**
 * GitHub answered 404 or 410. Either the object does not exist or the credentials do not allow access to it: GitHub
 * does not say which.
 */
public class GHNotFoundException extends HttpException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with status 404, for tests.
     *
     * @param message
     *            the message
     */
    public GHNotFoundException(String message) {
        this(message, 404, Map.of());
    }

    /**
     * Creates an exception from an answer.
     *
     * @param message
     *            the message
     * @param statusCode
     *            the HTTP status code, 404 or 410
     * @param headers
     *            the headers of the answer
     */
    public GHNotFoundException(String message, int statusCode, @Nonnull Map<String, List<String>> headers) {
        super(message, statusCode, headers, null);
    }
}
