package org.kohsuke.github.v2.internal;

import org.kohsuke.github.v2.RateLimitChecker;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.internal.records.RateLimitRecord;
import org.kohsuke.github.v2.internal.records.RateLimitResourceRecord;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.CheckForNull;

/**
 * What the client knows about how many requests are left, for each kind of request. It never changes.
 */
final class RateLimits {

    /**
     * What GitHub said about one kind of request.
     *
     * @param limit
     *            how many requests it allows
     * @param remaining
     *            how many are left
     * @param reset
     *            when it allows the full number again, by its own clock
     * @param resetAt
     *            the same by the clock of this computer
     * @param known
     *            false if GitHub said nothing, and the numbers are invented
     */
    record Limit(
        int limit,
        int remaining,
        Instant reset,
        Instant resetAt,
        boolean known) {

        /** Makes a client ask GitHub, because it has expired. */
        static final Limit EXPIRED = unknown(Instant.EPOCH);

        /**
         * @param date
         *            the {@code Date} header of the answer. It tells how much the clock of GitHub differs.
         */
        static Limit of(int limit, int remaining, Instant reset, @CheckForNull String date) {
            // GitHub rounds to seconds, so the result is right or a bit late
            Instant now = Instant.ofEpochSecond(Instant.now().getEpochSecond());
            Instant serverTime = now;
            if (date != null) {
                try {
                    serverTime = ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                } catch (DateTimeException e) {
                    LOGGER.log(Level.FINEST, e, () -> "Malformed Date header value " + date);
                }
            }
            return new Limit(limit, remaining, reset, reset.plus(Duration.between(serverTime, now)), true);
        }

        /**
         * Allows all requests, for a server that does not count them. It expires soon, so that the client asks again
         * now and then.
         */
        static Limit unknown(Instant resetAt) {
            return new Limit(1_000_000, 999_999, resetAt, resetAt, false);
        }

        boolean isExpired() {
            return resetAt.isBefore(Instant.now());
        }

        /**
         * Chooses the newer of two. Answers can arrive in another order than GitHub sent them.
         */
        Limit newer(Limit other) {
            int laterReset = reset.compareTo(other.reset);
            if (laterReset > 0 || (laterReset == 0 && remaining <= other.remaining)) {
                return this;
            }
            // something known gives way to something unknown only after it expired
            return other.known || (isExpired() && !other.isExpired()) ? other : this;
        }

        RateLimitChecker.Record toRecord() {
            return new RateLimitChecker.Record(limit, remaining, resetAt);
        }
    }

    private static final Logger LOGGER = Logger.getLogger(GitHubClient.CONFIGURATION_NAME);

    /** Nothing, so the first check asks GitHub. */
    static final RateLimits NONE = new RateLimits(Map.of());

    private static void put(Map<RateLimitTarget, Limit> limits,
            RateLimitTarget target,
            @CheckForNull RateLimitResourceRecord data,
            @CheckForNull String date) {
        // GitHub Enterprise Server does not have all of them
        if (data != null) {
            limits.put(target, Limit.of(data.limit(), data.remaining(), data.reset(), date));
        }
    }

    static RateLimits of(RateLimitRecord data, @CheckForNull String date) {
        Map<RateLimitTarget, Limit> limits = new EnumMap<>(RateLimitTarget.class);
        put(limits, RateLimitTarget.CORE, data.resources().core(), date);
        put(limits, RateLimitTarget.SEARCH, data.resources().search(), date);
        put(limits, RateLimitTarget.GRAPHQL, data.resources().graphql(), date);
        put(limits, RateLimitTarget.INTEGRATION_MANIFEST, data.resources().integrationManifest(), date);
        return new RateLimits(limits);
    }

    static RateLimits of(RateLimitTarget target, Limit limit) {
        return new RateLimits(Map.of(target, limit));
    }

    private final Map<RateLimitTarget, Limit> limits;

    private RateLimits(Map<RateLimitTarget, Limit> limits) {
        this.limits = limits;
    }

    @Override
    public String toString() {
        return limits.toString();
    }

    Limit get(RateLimitTarget target) {
        return limits.getOrDefault(target, Limit.EXPIRED);
    }

    RateLimits merge(RateLimits observed) {
        Map<RateLimitTarget, Limit> merged = new EnumMap<>(RateLimitTarget.class);
        merged.putAll(limits);
        observed.limits.forEach((target, limit) -> merged.merge(target, limit, Limit::newer));
        return new RateLimits(merged);
    }
}
