package org.kohsuke.github.v2.internal;

import org.junit.Test;
import org.kohsuke.github.v2.RateLimitChecker;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.internal.RateLimits.Limit;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertThrows;

/**
 * Tests what the client remembers about the rate limit, and the checkers that use it.
 */
public class RateLimitsTest {

    private static final Instant LATER = Instant.now().plusSeconds(1000);

    private static Limit limit(int remaining, Instant reset) {
        return Limit.of(60, remaining, reset, null);
    }

    /** A missing kind or checker is a mistake that shows at once. */
    @Test
    public void checkerNeedsBoth() {
        GitHubRateLimitChecker checker = new GitHubRateLimitChecker();
        assertThrows(NullPointerException.class, () -> checker.with(null, RateLimitTarget.CORE));
        assertThrows(NullPointerException.class, () -> checker.with(RateLimitChecker.NONE, null));
    }

    /** The clock of this computer can be wrong. The {@code Date} header tells by how much. */
    @Test
    public void clockDifference() {
        Instant now = Instant.ofEpochSecond(Instant.now().getEpochSecond());
        Instant reset = now.plusSeconds(100);
        String date = DateTimeFormatter.RFC_1123_DATE_TIME.format(now.plusSeconds(40).atOffset(ZoneOffset.UTC));

        Duration left = Duration.between(now, Limit.of(60, 1, reset, date).resetAt());

        assertThat(left, greaterThanOrEqualTo(Duration.ofSeconds(60)));
        assertThat(left, lessThan(Duration.ofSeconds(65)));
        assertThat(Limit.of(60, 1, reset, null).resetAt(), is(reset));
        assertThat(Limit.of(60, 1, reset, "not a date").resetAt(), is(reset));
    }

    /**
     * Waits only if few requests are left, and only until GitHub allows new ones.
     *
     * @throws InterruptedException
     *             if somebody stops the test
     */
    @Test
    public void literalValue() throws InterruptedException {
        RateLimitChecker checker = new RateLimitChecker.LiteralValue(10);
        assertThat(checker.checkRateLimit(new RateLimitChecker.Record(60, 11, LATER), 0), is(false));
        assertThat(checker.checkRateLimit(new RateLimitChecker.Record(60, 10, Instant.EPOCH), 0), is(false));
        assertThat(checker.checkRateLimit(new RateLimitChecker.Record(60, 10, Instant.now().plusMillis(50)), 0),
                is(true));
        assertThat(
                new RateLimitChecker.LiteralValue(-1)
                        .checkRateLimit(new RateLimitChecker.Record(60, 0, Instant.now().plusMillis(50)), 0),
                is(true));
        assertThat(RateLimitChecker.NONE.checkRateLimit(new RateLimitChecker.Record(60, 0, LATER), 0), is(false));
    }

    /** Answers can arrive in another order than GitHub sent them. Within one period, fewer requests are newer. */
    @Test
    public void mergeKeepsTheNewest() {
        Limit old = limit(10, LATER);
        assertThat(old.newer(limit(9, LATER)).remaining(), is(9));
        assertThat(old.newer(limit(11, LATER)), sameInstance(old));
        assertThat(old.newer(limit(60, LATER.plusSeconds(1))).remaining(), is(60));
        assertThat(old.newer(limit(1, LATER.minusSeconds(1))), sameInstance(old));

        RateLimits both = RateLimits.of(RateLimitTarget.CORE, old).merge(RateLimits.of(RateLimitTarget.SEARCH, old));
        assertThat(both.get(RateLimitTarget.CORE), is(old));
        assertThat(both.get(RateLimitTarget.SEARCH), is(old));
        assertThat(both.get(RateLimitTarget.GRAPHQL).isExpired(), is(true));
        assertThat(both.toString(), containsString("remaining=10"));
    }

    /** What GitHub said is better than a guess, until it expires. */
    @Test
    public void unknownLimits() {
        Limit known = limit(10, LATER);
        Limit guess = Limit.unknown(LATER.plusSeconds(1));
        assertThat(known.newer(guess), sameInstance(known));
        assertThat(Limit.unknown(Instant.EPOCH).newer(known), sameInstance(known));
        assertThat(limit(10, Instant.EPOCH).newer(guess), sameInstance(guess));
        assertThat(limit(10, Instant.EPOCH.plusSeconds(1)).newer(Limit.EXPIRED).remaining(), is(10));
    }
}
