package org.kohsuke.github.v2;

import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.Nonnull;

/**
 * Decides before each request whether enough requests are left, and waits if not.
 * <p>
 * GitHub allows a number of requests per hour, which it calls the rate limit. It prefers that clients stop before they
 * exceed it. If they do exceed it, the client calls the {@link GitHubRateLimitHandler}.
 *
 * @author Liam Newman
 * @see GitHubBuilder#withRateLimitChecker(RateLimitChecker, RateLimitTarget)
 */
@FunctionalInterface
public interface RateLimitChecker {

    /**
     * Waits until GitHub allows new requests, if no more than a number of them is left.
     */
    class LiteralValue implements RateLimitChecker {
        private final int sleepAtOrBelow;

        /**
         * Creates a checker.
         *
         * @param sleepAtOrBelow
         *            how many requests to keep. A negative number is the same as 0.
         */
        public LiteralValue(int sleepAtOrBelow) {
            this.sleepAtOrBelow = Math.max(0, sleepAtOrBelow);
        }

        @Override
        public boolean checkRateLimit(@Nonnull Record rateLimit, long count) throws InterruptedException {
            return rateLimit.getRemaining() <= sleepAtOrBelow && sleepUntilReset(rateLimit);
        }
    }

    /**
     * How many requests of one kind are left, as far as the client knows. If GitHub does not say, both numbers are very
     * high.
     */
    final class Record {
        private final int limit;
        private final int remaining;
        private final Instant resetAt;

        /**
         * Creates a record, for tests.
         *
         * @param limit
         *            how many requests GitHub allows
         * @param remaining
         *            how many of them are left
         * @param resetAt
         *            when GitHub allows the full number again
         */
        public Record(int limit, int remaining, @Nonnull Instant resetAt) {
            this.limit = limit;
            this.remaining = remaining;
            this.resetAt = resetAt;
        }

        /**
         * Gets how many requests GitHub allows.
         *
         * @return the limit
         */
        public int getLimit() {
            return limit;
        }

        /**
         * Gets how many requests are left.
         *
         * @return the number
         */
        public int getRemaining() {
            return remaining;
        }

        /**
         * Gets when GitHub allows the full number again. The client corrects it if the clock of this computer differs
         * from the one of GitHub.
         *
         * @return the time, by the clock of this computer
         */
        @Nonnull
        public Instant getResetAt() {
            return resetAt;
        }
    }

    /** Never waits. */
    RateLimitChecker NONE = (rateLimit, count) -> false;

    /**
     * Waits until GitHub allows the full number of requests again.
     *
     * @param rateLimit
     *            what the client passed to the checker
     * @return true if it waited, and false if that time has passed
     * @throws InterruptedException
     *             if somebody interrupts the thread
     */
    static boolean sleepUntilReset(@Nonnull Record rateLimit) throws InterruptedException {
        long milliseconds = rateLimit.getResetAt().toEpochMilli() - System.currentTimeMillis();
        if (milliseconds <= 0) {
            return false;
        }
        Logger.getLogger(RateLimitChecker.class.getName())
                .log(Level.INFO,
                        "GitHub API - Current quota has {0} remaining of {1}. Waiting for quota to reset at {2}.",
                        new Object[]{ rateLimit.getRemaining(), rateLimit.getLimit(), rateLimit.getResetAt() });
        Thread.sleep(milliseconds);
        return true;
    }

    /**
     * Decides about one request. If too few are left, this method waits and returns true. The client then waits one
     * more second, because GitHub rounds the time to seconds, asks GitHub again how many requests are left and calls
     * this method again.
     *
     * @param rateLimit
     *            how many requests are left
     * @param count
     *            how many times the client has called this method for this request before
     * @return false to send the request, and true to check again
     * @throws InterruptedException
     *             if somebody interrupts the thread
     */
    boolean checkRateLimit(@Nonnull Record rateLimit, long count) throws InterruptedException;
}
