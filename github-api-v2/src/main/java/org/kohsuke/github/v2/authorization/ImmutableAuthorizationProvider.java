package org.kohsuke.github.v2.authorization;

/**
 * An {@link AuthorizationProvider} that always returns the same credentials.
 */
public class ImmutableAuthorizationProvider implements AuthorizationProvider {

    /**
     * Uses a JWT, with which a GitHub App signs in.
     *
     * @param jwtToken
     *            the JWT
     * @return the provider
     */
    public static AuthorizationProvider fromJwtToken(String jwtToken) {
        return new ImmutableAuthorizationProvider("Bearer " + jwtToken);
    }

    /**
     * Uses a token of a user, or of the installation of a GitHub App.
     *
     * @param oauthAccessToken
     *            the token
     * @return the provider
     */
    public static AuthorizationProvider fromOauthToken(String oauthAccessToken) {
        return new ImmutableAuthorizationProvider("token " + oauthAccessToken);
    }

    private final String authorization;

    /**
     * Uses a value that you have already.
     *
     * @param authorization
     *            the value of the {@code Authorization} header
     */
    public ImmutableAuthorizationProvider(String authorization) {
        this.authorization = authorization;
    }

    @Override
    public String getEncodedAuthorization() {
        return authorization;
    }
}
