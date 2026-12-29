package org.kohsuke.github.v2;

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
        this(message, 404, null);
    }

    GHNotFoundException(String message, int statusCode, Throwable cause) {
        super(message, statusCode, cause);
    }
}
