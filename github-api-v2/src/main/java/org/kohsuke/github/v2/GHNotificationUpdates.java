package org.kohsuke.github.v2;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import javax.annotation.CheckReturnValue;

/**
 * Notifications that are new or changed since the last time, and the way to the next ones.
 *
 * @see GHNotifications#poll
 */
public final class GHNotificationUpdates {

    /** One state of the search for something new. */
    private record Search(
        GHEndpoint endpoint,
        GHNotificationQuery query,
        Map<Long, Instant> seen) {

        /** GitHub sends the notifications of the last second again, so this leaves out what the caller has. */
        GHPending.Answer<GHNotificationUpdates> ask() {
            GHEndpoint.TimedList<GHNotification> answer = endpoint.readTimed(GHNotification[].class, query);
            List<GHNotification> found = answer.items()
                    .stream()
                    .filter(thread -> !changedAt(thread).equals(seen.get(thread.getId())))
                    .sorted(Comparator.comparing(GHNotificationUpdates::changedAt))
                    .toList();
            return new GHPending.Answer<>(
                    found.isEmpty() ? null : new GHNotificationUpdates(this, answer.items(), found, answer.pause()),
                    answer.pause());
        }
    }

    /** GitHub always sends the time, and its description does not promise that. */
    private static Instant changedAt(GHNotification notification) {
        return Objects.requireNonNullElse(notification.getUpdatedAt(), Instant.EPOCH);
    }

    static GHPending<GHNotificationUpdates> poll(GHEndpoint endpoint, GHNotificationQuery query) {
        Search search = new Search(endpoint, query, Map.of());
        return new GHPending<>(search.ask(), search::ask, GHPending.NO_LIMIT);
    }

    private final Search following;
    private final List<GHNotification> notifications;
    private final long pauseEnd;

    private GHNotificationUpdates(Search search, List<GHNotification> all, List<GHNotification> found, Duration pause) {
        Instant last = changedAt(found.get(found.size() - 1));
        Map<Long, Instant> seen = all.stream()
                .filter(thread -> changedAt(thread).equals(last))
                .collect(Collectors.toMap(GHNotification::getId, GHNotificationUpdates::changedAt, (one, two) -> one));
        this.following = new Search(search.endpoint(),
                GHOptions.fill(new GHNotificationQuery(), search.query()).since(last),
                seen);
        this.notifications = Collections.unmodifiableList(found);
        this.pauseEnd = System.nanoTime() + pause.toNanos();
    }

    /**
     * Gets the notifications, with the oldest change first.
     *
     * @return the notifications, at least one, in a list that cannot change
     */
    public List<GHNotification> getNotifications() {
        return notifications;
    }

    /**
     * Prepares the search for what comes after these. Sends no request. GitHub names a pause between two requests, for
     * example a minute, and {@code await} respects that. {@code next().await()} waits until something new arrives,
     * without a time limit. If you set a limit, use more than a minute.
     *
     * @return the next notifications, which are ready when there is at least one
     */
    @CheckReturnValue
    public GHPending<GHNotificationUpdates> next() {
        Duration pause = Duration.ofNanos(Math.max(0, pauseEnd - System.nanoTime()));
        return new GHPending<>(new GHPending.Answer<>(null, pause), following::ask, GHPending.NO_LIMIT);
    }
}
