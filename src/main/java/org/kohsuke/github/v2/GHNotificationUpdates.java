package org.kohsuke.github.v2;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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
            GHEndpoint.TimedList<GHThread> answer = endpoint.readTimed(GHThread[].class, query);
            List<GHThread> found = answer.items()
                    .stream()
                    .filter(thread -> !thread.getUpdatedAt().equals(seen.get(thread.getId())))
                    .sorted(Comparator.comparing(GHThread::getUpdatedAt))
                    .toList();
            return new GHPending.Answer<>(
                    found.isEmpty() ? null : new GHNotificationUpdates(this, answer.items(), found, answer.pause()),
                    answer.pause());
        }
    }

    static GHPending<GHNotificationUpdates> poll(GHEndpoint endpoint, GHNotificationQuery query) {
        return GHPending.start(new Search(endpoint, query, Map.of())::ask);
    }

    private final Search following;
    private final List<GHThread> notifications;
    private final long pauseEnd;

    private GHNotificationUpdates(Search search, List<GHThread> all, List<GHThread> found, Duration pause) {
        Instant last = found.get(found.size() - 1).getUpdatedAt();
        Map<Long, Instant> seen = all.stream()
                .filter(thread -> thread.getUpdatedAt().equals(last))
                .collect(Collectors.toMap(GHThread::getId, GHThread::getUpdatedAt, (one, two) -> one));
        this.following = new Search(search.endpoint(),
                GHOptions.fill(new GHNotificationQuery(), search.query()).since(last),
                seen);
        this.notifications = Collections.unmodifiableList(found);
        this.pauseEnd = System.nanoTime() + pause.toNanos();
    }

    /**
     * Gets the notifications, with the oldest change first.
     *
     * @return the notifications, at least one
     */
    public List<GHThread> getNotifications() {
        return notifications;
    }

    /**
     * Prepares the search for what comes after these. Sends no request. GitHub wants a pause between two requests,
     * usually a minute, and {@code await} respects that. So give it more time than its usual minute.
     *
     * @return the next notifications, which are ready when there is at least one
     */
    public GHPending<GHNotificationUpdates> next() {
        Duration pause = Duration.ofNanos(Math.max(0, pauseEnd - System.nanoTime()));
        return new GHPending<>(new GHPending.Answer<>(null, pause), following::ask);
    }
}
