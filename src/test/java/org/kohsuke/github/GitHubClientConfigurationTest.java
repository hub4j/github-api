package org.kohsuke.github;

import org.junit.After;
import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.assertThrows;

/**
 * Checks the system property that users set to configure retries.
 */
public class GitHubClientConfigurationTest {

    private static final String RETRY_COUNT = "org.kohsuke.github.GitHubClient.retryCount";

    /**
     * Clears the property.
     */
    @After
    public void clearRetryCount() {
        System.clearProperty(RETRY_COUNT);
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
