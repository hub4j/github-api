package org.kohsuke.github.v2;

import java.time.Duration;

/**
 * How long to wait before each request while GitHub works on something. The library waits at least a second between two
 * requests, and longer if GitHub asks for that.
 *
 * @see GHPending#await(Duration, GHPollStrategy)
 */
@FunctionalInterface
public interface GHPollStrategy {

    /**
     * Waits a short time first, and twice as long after each request until it reaches a limit.
     *
     * @param first
     *            the time before the first request
     * @param longest
     *            the limit
     * @return the strategy
     */
    static GHPollStrategy backoff(Duration first, Duration longest) {
        if (first.isZero() || first.isNegative() || first.compareTo(longest) > 0) {
            throw new IllegalArgumentException("Expected 0 < first <= longest, not " + first + " and " + longest);
        }
        return attempt -> {
            Duration delay = first;
            for (int i = 1; i < attempt && delay.compareTo(longest) < 0; i++) {
                delay = delay.multipliedBy(2);
            }
            return delay.compareTo(longest) < 0 ? delay : longest;
        };
    }

    /**
     * Gets the time to wait before a request.
     *
     * @param attempt
     *            the number of the request, starting with 1 in each call of {@code await}
     * @return the time
     */
    Duration delayBefore(int attempt);
}
