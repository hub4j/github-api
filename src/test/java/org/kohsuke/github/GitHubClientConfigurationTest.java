package org.kohsuke.github;

import org.junit.After;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.Assert.assertThrows;

/**
 * Checks the names that users set to configure retries and logging.
 */
public class GitHubClientConfigurationTest {

    private static final String RETRY_COUNT = "org.kohsuke.github.GitHubClient.retryCount";

    private static List<String> logged(String loggerName, ThrowingRunnable action) {
        List<String> messages = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void close() {
                // nothing to close
            }

            @Override
            public void flush() {
                // nothing to flush
            }

            @Override
            public void publish(LogRecord logRecord) {
                messages.add(logRecord.getMessage());
            }
        };
        handler.setLevel(Level.ALL);
        Logger logger = Logger.getLogger(loggerName);
        Level originalLevel = logger.getLevel();
        logger.addHandler(handler);
        logger.setLevel(Level.ALL);
        try {
            action.run();
        } catch (Throwable e) {
            throw new AssertionError(e);
        } finally {
            logger.setLevel(originalLevel);
            logger.removeHandler(handler);
        }
        return messages;
    }

    /**
     * Clears the property.
     */
    @After
    public void clearRetryCount() {
        System.clearProperty(RETRY_COUNT);
    }

    /**
     * Logger names must not change when the classes that write to them move.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void loggerNamesStayTheSame() throws Exception {
        GitHub gitHub = new GitHubBuilder()
                .withConnector(request -> new GitHubConnectorResponse.ByteArrayResponse(request,
                        200,
                        Map.of("Date",
                                List.of("not a date"),
                                "X-RateLimit-Limit",
                                List.of("60"),
                                "X-RateLimit-Remaining",
                                List.of("59"),
                                "X-RateLimit-Reset",
                                List.of("1"))) {
                    @Override
                    protected InputStream rawBodyStream() {
                        return new ByteArrayInputStream("{oops".getBytes(StandardCharsets.UTF_8));
                    }
                })
                .build();
        ThrowingRunnable request = () -> assertThrows(HttpException.class, gitHub::getMeta);

        assertThat(logged("org.kohsuke.github.GitHubClient", request), hasItem(containsString("GET")));
        assertThat(logged("org.kohsuke.github.GitHubResponse", request), hasItem("Failed to deserialize: {oops"));
        assertThat(logged("org.kohsuke.github.Requester", request), hasItem(containsString("not a date")));
    }

    /**
     * The property name must not change when the class that reads it moves.
     *
     * @throws Exception
     *             if the client cannot be created
     */
    @Test
    public void retryCountPropertyControlsRetries() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        GitHub gitHub = new GitHubBuilder().withConnector(request -> {
            requests.incrementAndGet();
            return new GitHubConnectorResponse.ByteArrayResponse(request,
                    403,
                    Map.of("X-RateLimit-Remaining", List.of("0"))) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(new byte[0]);
                }
            };
        }).withRateLimitHandler(new GitHubRateLimitHandler() {
            @Override
            public void onError(GitHubConnectorResponse connectorResponse) {
                // returning asks the client to retry
            }
        }).build();

        System.setProperty(RETRY_COUNT, "4");
        assertThrows(GHIOException.class, () -> gitHub.getMeta());

        assertThat(requests.get(), equalTo(5));
    }
}
