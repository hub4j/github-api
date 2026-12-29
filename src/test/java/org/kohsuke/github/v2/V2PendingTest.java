package org.kohsuke.github.v2;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests how a caller waits for what GitHub makes later.
 */
public class V2PendingTest extends V2TestBase {

    private static final GHPollStrategy AT_ONCE = attempt -> Duration.ZERO;
    private static final String FORK = "{'name':'copy','full_name':'team/copy','default_branch':'dev/main','url':'"
            + API + "/repos/team/copy'}";
    private static final String FORK_BRANCH = "GET /repos/team/copy/branches/dev/main";
    private static final String PUNCH_CARD = "GET /repos/o/r/stats/punch_card";

    private static String thread(int id, String updated) {
        return "{'id':'" + id + "','updated_at':'2026-01-02T03:04:" + updated + "Z'}";
    }

    /** The default strategy starts fast, and slows down until it reaches a limit. */
    @Test
    public void backoff() {
        GHPollStrategy strategy = GHPollStrategy.backoff(Duration.ofSeconds(1), Duration.ofSeconds(10));
        assertThat(
                List.of(1, 2, 3, 4, 5, 6, 1000).stream().map(strategy::delayBefore).map(Duration::toSeconds).toList(),
                contains(1L, 2L, 4L, 8L, 10L, 10L, 10L));
        assertThrows(IllegalArgumentException.class,
                () -> GHPollStrategy.backoff(Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> GHPollStrategy.backoff(Duration.ofSeconds(2), Duration.ofSeconds(1)));
    }

    /** Callers can make one that is complete, to test their own code. */
    @Test
    public void completed() {
        assertThat(GHPending.completed("x").await(), is("x"));
        assertThat(GHPending.completed("x").poll(), is(Optional.of("x")));
        assertThrows(NullPointerException.class, () -> GHPending.completed(null));
    }

    /** An error while waiting goes to the caller, who can go on waiting. */
    @Test
    public void errorWhileWaiting() {
        statuses.put(PUNCH_CARD, 202);
        GHPending<List<GHPunchCardItem>> pending = repository.statistics().readPunchCard();
        statuses.put(PUNCH_CARD, 422);
        assertThrows(HttpException.class, () -> pending.await(Duration.ofSeconds(5), AT_ONCE));
        answers.put(PUNCH_CARD, "[]");
        assertThat(pending.await(Duration.ofSeconds(5), AT_ONCE), empty());
    }

    /** The answer to the request has the name of the fork, so a caller who does not wait can store it. */
    @Test
    public void fork() {
        statuses.put("POST /repos/o/r/forks", 202);
        bodies.put("POST /repos/o/r/forks", FORK);
        GHPendingFork fork = repository.forks().create(f -> f.organization("team").name("copy"));
        assertThat(fork.repository(), is(gitHub.repository("team/copy")));
        assertThat(fork.getResult(), is(Optional.empty()));
        assertThat("the caller did not ask yet", requests, hasSize(1));

        assertThat("GitHub has not copied the commits", fork.poll(), is(Optional.empty()));
        answers.put(FORK_BRANCH, "{'name':'dev/main'}");
        answers.put("GET /repos/team/copy", FORK);
        GHRepository copy = fork.await(Duration.ofSeconds(5), AT_ONCE);
        assertThat(copy.getFullName(), is("team/copy"));
        assertThat(requests,
                sent("POST /repos/o/r/forks {\"organization\":\"team\",\"name\":\"copy\"}",
                        FORK_BRANCH,
                        FORK_BRANCH,
                        "GET /repos/team/copy"));
    }

    /** GitHub says how long to wait. The library does not ask earlier, whatever the strategy says. */
    @Test
    public void honorsRetryAfter() {
        statuses.put(PUNCH_CARD, 202);
        retryAfter.put(PUNCH_CARD, "30");
        GHPending<List<GHPunchCardItem>> pending = repository.statistics().readPunchCard();
        assertThrows(GHTimeoutException.class, () -> pending.await(Duration.ofMillis(20), AT_ONCE));
        assertThat(requests, hasSize(1));
        retryAfter.put(PUNCH_CARD, "Fri, 31 Dec 1999 23:59:59 GMT");
        assertThat("a date is allowed in HTTP, and GitHub does not send one", pending.poll(), is(Optional.empty()));
    }

    /** A thread that waits can be stopped. */
    @Test
    public void interrupted() {
        statuses.put(PUNCH_CARD, 202);
        GHPending<List<GHPunchCardItem>> pending = repository.statistics().readPunchCard();
        Thread.currentThread().interrupt();
        GHException problem = assertThrows(GHException.class, pending::await);
        assertThat(Thread.interrupted(), is(true));
        assertThat(problem, not(instanceOf(GHTimeoutException.class)));
        assertThat(problem.getCause(), instanceOf(InterruptedException.class));
    }

    /** The result is there as soon as something is new, and leads to the next one. */
    @Test
    public void notifications() {
        String first = "GET /notifications?all=true&since=2026-01-02T03%3A04%3A00Z";
        answers.put(first, "[]");
        pollInterval.put(first, "0");
        GHPending<GHNotificationUpdates> pending = gitHub.notifications()
                .poll(q -> q.all(true).since(Instant.parse("2026-01-02T03:04:00Z")));
        assertThat(pending.getResult(), is(Optional.empty()));
        answers.put(first, "[" + thread(2, "07") + "]");
        answers.put("next of " + first, "/notifications?all=true&page=2");
        answers.put(first + "&page=2", "[" + thread(1, "05") + "]");
        GHNotificationUpdates updates = pending.await(Duration.ofSeconds(5), AT_ONCE);
        assertThat("the oldest is first",
                updates.getNotifications().stream().map(GHThread::getId).toList(),
                contains(1L, 2L));

        int before = requests.size();
        String second = "GET /notifications?all=true&since=2026-01-02T03%3A04%3A07Z";
        GHPending<GHNotificationUpdates> next = updates.next();
        assertThat("this sends nothing", requests, hasSize(before));
        answers.put(second, "[" + thread(2, "07") + "]");
        assertThat("GitHub includes the last second again", next.poll(), is(Optional.empty()));
        answers.put(second, "[" + thread(2, "09") + "," + thread(3, "07") + "," + thread(2, "07") + "]");
        assertThat(next.poll().orElseThrow().getNotifications().stream().map(GHThread::getId).toList(),
                contains(3L, 2L));
    }

    /** The caller decides whether and how to wait. */
    @Test
    public void statistics() {
        statuses.put(PUNCH_CARD, 202);
        GHPending<List<GHPunchCardItem>> pending = repository.statistics().readPunchCard();
        assertThat(pending.getResult(), is(Optional.empty()));
        assertThat("this sends nothing", requests, hasSize(1));
        assertThat(pending.poll(), is(Optional.empty()));
        assertThat(requests, hasSize(2));
        GHTimeoutException late = assertThrows(GHTimeoutException.class, () -> pending.await(Duration.ZERO));
        assertThat(late.getMessage(), containsString("PT0S"));
        assertThat("no time, no request", requests, hasSize(2));

        CompletableFuture<List<GHPunchCardItem>> future = CompletableFuture
                .supplyAsync(() -> pending.await(Duration.ofSeconds(20), attempt -> Duration.ofMillis(1)));
        answers.put(PUNCH_CARD, "[[0,13,5]]");
        assertThat(future.join(), hasSize(1));
        int before = requests.size();
        assertThat(pending.poll().orElseThrow(), is(pending.await()));
        assertThat("it asks no more once it is complete", requests, hasSize(before));

        statuses.put("GET /repos/o/r/stats/code_frequency", 422);
        assertThrows(HttpException.class, () -> repository.statistics().readCodeFrequency());
    }
}
