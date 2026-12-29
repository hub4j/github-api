package org.kohsuke.github;

/**
 * GitHub answered a request with an error status. Named {@code HttpException} in the 2.x package.
 */
public class HttpExceptionV2 extends GHException {

    private static final long serialVersionUID = 1L;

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
    public HttpExceptionV2(String message, int statusCode) {
        this(message, statusCode, null);
    }

    HttpExceptionV2(String message, int statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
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
