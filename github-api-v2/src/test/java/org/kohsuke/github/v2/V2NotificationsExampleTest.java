package org.kohsuke.github.v2;

import org.apache.commons.io.IOUtils;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;

/**
 * Reads GitHub's example of the notifications of the user through the poll, as a caller does. GitHub sends a JSON array
 * of notification threads, and the result has each of them.
 */
public class V2NotificationsExampleTest extends V2TestBase {

    private static String example() throws IOException {
        try (InputStream in = V2NotificationsExampleTest.class.getClassLoader()
                .getResourceAsStream("v2-examples/activity/list-notifications-for-authenticated-user.json")) {
            if (in == null) {
                throw new IOException("missing the example");
            }
            return IOUtils.toString(in, StandardCharsets.UTF_8);
        }
    }

    /**
     * The threads of GitHub's example arrive through a poll.
     *
     * @throws IOException
     *             if the example is missing
     */
    @Test
    public void pollReadsTheThreadsGitHubSends() throws IOException {
        answers.put("GET /notifications?all=true", example());
        Optional<GHNotificationUpdates> updates = gitHub.notifications().poll(q -> q.all(true)).getResult();
        assertThat(updates.isPresent(), is(true));
        assertThat(updates.get().getNotifications().stream().map(GHNotification::getId).toList(), contains(1L));
        assertThat(updates.get().getNotifications().get(0).getReason(), is("subscribed"));
    }
}
