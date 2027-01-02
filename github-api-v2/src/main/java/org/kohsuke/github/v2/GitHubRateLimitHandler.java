package org.kohsuke.github.v2;

import org.kohsuke.github.v2.connector.GitHubConnectorResponse;
import org.kohsuke.github.v2.internal.LimitErrors;

import java.io.IOException;

import javax.annotation.Nonnull;

/**
 * Decides what to do when GitHub refuses a request because no more are left in this hour. GitHub treats clients that do
 * this often harshly, so add a {@link RateLimitChecker}, which waits before that happens.
 *
 * @author Kohsuke Kawaguchi
 * @author Liam Newman
 * @see GitHubBuilder#withRateLimitHandler(GitHubRateLimitHandler)
 * @see GitHubAbuseLimitHandler
 */
@FunctionalInterface
public interface GitHubRateLimitHandler {

    /** Gives up. The caller gets an {@link HttpException} with the status and the headers. */
    GitHubRateLimitHandler FAIL = response -> {
        throw LimitErrors.failure("API rate limit reached", response);
    };

    /** Waits until GitHub allows new requests and tries again. */
    GitHubRateLimitHandler WAIT = LimitErrors::waitForRateLimit;

    /**
     * Handles the refusal. If this method returns, the client sends the request again, so it has to wait before. The
     * client tries three times.
     *
     * @param connectorResponse
     *            the answer of GitHub
     * @throws IOException
     *             to give up. The caller gets an {@link HttpException} with this cause.
     * @see <a href="https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api">Rate limits</a>
     */
    void onError(@Nonnull GitHubConnectorResponse connectorResponse) throws IOException;
}
