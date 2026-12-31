package org.kohsuke.github.v2.internal;

import org.kohsuke.github.v2.RateLimitChecker;
import org.kohsuke.github.v2.RateLimitTarget;

import java.io.InterruptedIOException;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

import javax.annotation.Nonnull;

/**
 * Has the {@link RateLimitChecker} for each kind of request. It never changes.
 */
public final class GitHubRateLimitChecker {

    private final Map<RateLimitTarget, RateLimitChecker> checkers;

    /**
     * Creates an instance that checks nothing.
     */
    public GitHubRateLimitChecker() {
        this(new EnumMap<>(RateLimitTarget.class));
    }

    private GitHubRateLimitChecker(Map<RateLimitTarget, RateLimitChecker> checkers) {
        this.checkers = checkers;
    }

    /**
     * Sets the checker for one kind of request.
     *
     * @param checker
     *            the checker
     * @param target
     *            the kind of request
     * @return a copy of this instance with the checker
     */
    @Nonnull
    public GitHubRateLimitChecker with(@Nonnull RateLimitChecker checker, @Nonnull RateLimitTarget target) {
        Map<RateLimitTarget, RateLimitChecker> copy = new EnumMap<>(checkers);
        copy.put(Objects.requireNonNull(target, "target"), Objects.requireNonNull(checker, "checker"));
        return new GitHubRateLimitChecker(copy);
    }

    /**
     * Asks the checker until it allows the request. Sends requests to {@code /rate_limit} if the client does not know
     * how many requests are left.
     */
    void checkRateLimit(GitHubClient client, RateLimitTarget target) throws InterruptedIOException {
        RateLimitChecker checker = checkers.getOrDefault(target, RateLimitChecker.NONE);
        if (checker == RateLimitChecker.NONE) {
            return;
        }
        // For the first check, accept the current limit if a valid one is already present.
        RateLimits.Limit limit = client.rateLimit(target);
        long waitCount = 0;
        try {
            while (checker.checkRateLimit(limit.toRecord(), waitCount)) {
                waitCount++;

                // Reset time is only accurate to the second, so adding a one second buffer for safety is a good idea.
                // This also keeps polling clients from querying too often.
                Thread.sleep(1000);

                // After the first wait, always request a new rate limit from the server.
                limit = client.getRateLimit(target);
            }
        } catch (InterruptedException e) {
            throw (InterruptedIOException) new InterruptedIOException(e.getMessage()).initCause(e);
        }
    }
}
