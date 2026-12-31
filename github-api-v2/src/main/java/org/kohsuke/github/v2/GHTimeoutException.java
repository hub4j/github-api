package org.kohsuke.github.v2;

/**
 * GitHub was not ready within the time that the caller gave it. It can still be later: the {@link GHPending} works as
 * before.
 */
public class GHTimeoutException extends GHException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception, also for tests.
     *
     * @param message
     *            the message
     */
    public GHTimeoutException(String message) {
        super(message);
    }
}
