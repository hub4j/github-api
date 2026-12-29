package org.kohsuke.github.v2;

/**
 * GitHub answered a request with an error status.
 */
public class HttpException extends GHException {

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
    public HttpException(String message, int statusCode) {
        this(message, statusCode, null);
    }

    HttpException(String message, int statusCode, Throwable cause) {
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
