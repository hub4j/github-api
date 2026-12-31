package org.kohsuke.github.v2;

import org.kohsuke.github.v2.connector.GitHubConnectorResponse;
import org.kohsuke.github.v2.internal.LimitErrors;

import java.io.IOException;

import javax.annotation.Nonnull;

/**
 * Decides what to do when GitHub refuses a request because the client sent too many in a short time. GitHub calls this
 * the secondary rate limit, and an abuse limit before.
 *
 * @author Kohsuke Kawaguchi
 * @author Liam Newman
 * @see GitHubBuilder#withAbuseLimitHandler(GitHubAbuseLimitHandler)
 * @see GitHubRateLimitHandler
 */
@FunctionalInterface
public interface GitHubAbuseLimitHandler {

    /** Gives up. The caller gets an {@link HttpException} with the status and the headers. */
    GitHubAbuseLimitHandler FAIL = response -> {
        throw LimitErrors.failure("Abuse limit reached", response);
    };

    /** Waits as long as GitHub asks, or a minute if GitHub does not say, and tries again. */
    GitHubAbuseLimitHandler WAIT = LimitErrors::waitForAbuseLimit;

    /**
     * Handles the refusal. If this method returns, the client sends the request again, so it has to wait before. The
     * client tries three times.
     *
     * @param connectorResponse
     *            the answer of GitHub
     * @throws IOException
     *             to give up. The caller gets an {@link HttpException} with this cause.
     * @see <a href=
     *      "https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api#about-secondary-rate-limits">Secondary
     *      rate limits</a>
     */
    void onError(@Nonnull GitHubConnectorResponse connectorResponse) throws IOException;
}
