package org.kohsuke.github.v2;

/**
 * Something went wrong between this library and GitHub. Every exception for a failed request extends it.
 *
 * @see HttpException
 * @see GHNotFoundException
 */
public class GHException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception.
     *
     * @param message
     *            what went wrong
     */
    public GHException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a cause.
     *
     * @param message
     *            what went wrong
     * @param cause
     *            the cause
     */
    public GHException(String message, Throwable cause) {
        super(message, cause);
    }
}
