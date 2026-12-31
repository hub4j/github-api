package org.kohsuke.github.v2.authorization;

import org.kohsuke.github.v2.GHInstallationToken;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Signs in as the installation of a GitHub App. Its tokens work for one hour, so this provider gets a new one a few
 * minutes before that.
 *
 * <pre>
 * GitHub app = new GitHubBuilder().withAuthorizationProvider(new JWTTokenProvider(id, key)).build();
 * var credentials = new AppInstallationAuthorizationProvider(
 *         () -&gt; app.organization("o").installation().read().tokens().create());
 * GitHub github = new GitHubBuilder().withAuthorizationProvider(credentials).build();
 * </pre>
 */
public class AppInstallationAuthorizationProvider implements AuthorizationProvider {

    private static final Duration BEFORE_IT_EXPIRES = Duration.ofMinutes(5);

    private String authorization;

    private final Supplier<GHInstallationToken> newToken;

    private Instant validUntil = Instant.MIN;

    /**
     * Prepares the provider. It sends no request before somebody needs the credentials.
     *
     * @param newToken
     *            creates a token, with a client that is signed in as the app
     */
    public AppInstallationAuthorizationProvider(Supplier<GHInstallationToken> newToken) {
        this.newToken = newToken;
    }

    @Override
    public synchronized String getEncodedAuthorization() {
        if (Instant.now().isAfter(validUntil)) {
            GHInstallationToken token = newToken.get();
            authorization = "token " + Objects.requireNonNull(token.getToken(), "token");
            validUntil = Objects.requireNonNull(token.getExpiresAt(), "expiry").minus(BEFORE_IT_EXPIRES);
        }
        return authorization;
    }
}
