package org.kohsuke.github.v2;

import org.kohsuke.github.v2.authorization.AuthorizationProvider;
import org.kohsuke.github.v2.authorization.ImmutableAuthorizationProvider;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.internal.GitHubClient;
import org.kohsuke.github.v2.internal.GitHubRateLimitChecker;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * Makes a {@link GitHub} with a connection.
 *
 * <pre>
 * GitHub github = new GitHubBuilder().withOAuthToken("token").build();
 * </pre>
 *
 * Without credentials, GitHub answers fewer requests. A later call for the credentials replaces an earlier one.
 */
public final class GitHubBuilder {

    /**
     * Reads the environment variables {@code GITHUB_OAUTH}, {@code GITHUB_JWT} and {@code GITHUB_ENDPOINT}, whatever
     * their case.
     *
     * @return a builder with the credentials and the address
     * @see #fromProperties(Properties)
     */
    @Nonnull
    public static GitHubBuilder fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    /**
     * Reads the properties {@code oauth}, {@code jwt} and {@code endpoint}. All of them can be missing. With both
     * {@code oauth} and {@code jwt}, the second wins.
     *
     * @param properties
     *            the properties
     * @return a builder with the credentials and the address
     */
    @Nonnull
    public static GitHubBuilder fromProperties(@Nonnull Properties properties) {
        GitHubBuilder builder = new GitHubBuilder();
        String token = properties.getProperty("oauth");
        if (token != null) {
            builder.withOAuthToken(token);
        }
        String jwt = properties.getProperty("jwt");
        if (jwt != null) {
            builder.withJwtToken(jwt);
        }
        return builder.withEndpoint(properties.getProperty("endpoint", GitHubClient.GITHUB_URL));
    }

    /**
     * Reads the file {@code .github} in the home directory of the user.
     *
     * @return a builder with the credentials and the address
     * @throws GHException
     *             if the file is missing or not readable
     * @see #fromProperties(Properties)
     */
    @Nonnull
    public static GitHubBuilder fromPropertyFile() {
        return fromPropertyFile(Path.of(System.getProperty("user.home"), ".github").toString());
    }

    /**
     * Reads a file with properties.
     *
     * @param propertyFileName
     *            the name of the file
     * @return a builder with the credentials and the address
     * @throws GHException
     *             if the file is missing or not readable
     * @see #fromProperties(Properties)
     */
    @Nonnull
    public static GitHubBuilder fromPropertyFile(@Nonnull String propertyFileName) {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Path.of(propertyFileName))) {
            properties.load(in);
        } catch (IOException e) {
            throw new GHException("Cannot read " + propertyFileName, e);
        }
        return fromProperties(properties);
    }

    static GitHubBuilder fromEnvironment(Map<String, String> environment) {
        Properties properties = new Properties();
        environment.forEach((variable, value) -> {
            String name = variable.toLowerCase(Locale.ROOT);
            if (name.startsWith("github_")) {
                properties.put(name.substring("github_".length()), value);
            }
        });
        return fromProperties(properties);
    }

    private GitHubAbuseLimitHandler abuseLimitHandler = GitHubAbuseLimitHandler.WAIT;
    private AuthorizationProvider authorizationProvider = AuthorizationProvider.ANONYMOUS;
    private GitHubConnector connector = GitHubConnector.DEFAULT;
    private String endpoint = GitHubClient.GITHUB_URL;
    private GitHubRateLimitChecker rateLimitChecker = new GitHubRateLimitChecker();
    private GitHubRateLimitHandler rateLimitHandler = GitHubRateLimitHandler.WAIT;

    /**
     * Prepares a connection to {@code https://api.github.com} without credentials.
     */
    public GitHubBuilder() {
    }

    /**
     * Makes the {@link GitHub}. Sends no request: use {@link GitHub#checkApiUrlValidity()} to test the connection.
     *
     * @return the way into the API, with a page size of 100
     */
    @CheckReturnValue
    @Nonnull
    public GitHub build() {
        return new GitHub(
                new GitHubClient(endpoint,
                        connector,
                        rateLimitHandler,
                        abuseLimitHandler,
                        rateLimitChecker,
                        authorizationProvider),
                GHQuery.MAX_PAGE_SIZE);
    }

    /**
     * Sets what happens when GitHub refuses requests because too many arrived in a short time. Without this, the client
     * waits and tries again.
     *
     * @param handler
     *            the handler
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withAbuseLimitHandler(@Nonnull GitHubAbuseLimitHandler handler) {
        this.abuseLimitHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }

    /**
     * Signs in with the token of an installation of a GitHub App. The token works for one hour. A program that runs
     * longer needs an {@link org.kohsuke.github.v2.authorization.AppInstallationAuthorizationProvider}.
     *
     * @param token
     *            the token
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withAppInstallationToken(@Nonnull String token) {
        return withOAuthToken(token);
    }

    /**
     * Signs in with credentials that can change.
     *
     * @param provider
     *            the provider
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withAuthorizationProvider(@Nonnull AuthorizationProvider provider) {
        this.authorizationProvider = Objects.requireNonNull(provider, "provider");
        return this;
    }

    /**
     * Sets how the client sends requests. Without this, it uses the HTTP client of Java.
     *
     * @param connector
     *            the connector
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withConnector(@Nonnull GitHubConnector connector) {
        this.connector = Objects.requireNonNull(connector, "connector");
        return this;
    }

    /**
     * Sets the address of the API.
     *
     * @param endpoint
     *            the address, for example {@code https://github.example.com/api/v3} for GitHub Enterprise Server
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withEndpoint(@Nonnull String endpoint) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        return this;
    }

    /**
     * Signs in as a GitHub App. A JWT works for ten minutes. A program that runs longer needs a
     * {@link org.kohsuke.github.v2.authorization.JWTTokenProvider}.
     *
     * @param jwt
     *            the JWT
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withJwtToken(@Nonnull String jwt) {
        return withAuthorizationProvider(ImmutableAuthorizationProvider.fromJwtToken(jwt));
    }

    /**
     * Signs in as a user, with a personal access token or the token of an OAuth app.
     *
     * @param token
     *            the token
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withOAuthToken(@Nonnull String token) {
        return withAuthorizationProvider(ImmutableAuthorizationProvider.fromOauthToken(token));
    }

    /**
     * Checks before most requests how many are left. For searches and GraphQL, use
     * {@link #withRateLimitChecker(RateLimitChecker, RateLimitTarget)}.
     *
     * @param checker
     *            the checker, for example a {@link RateLimitChecker.LiteralValue}
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withRateLimitChecker(@Nonnull RateLimitChecker checker) {
        return withRateLimitChecker(checker, RateLimitTarget.CORE);
    }

    /**
     * Checks before the requests of one kind how many are left. Without this, the client sends every request.
     *
     * @param checker
     *            the checker
     * @param target
     *            the kind of request
     * @return this builder
     */
    @Nonnull
    public GitHubBuilder withRateLimitChecker(@Nonnull RateLimitChecker checker, @Nonnull RateLimitTarget target) {
        this.rateLimitChecker = rateLimitChecker.with(checker, target);
        return this;
    }

    /**
     * Sets what happens when no requests are left. Without this, the client waits until GitHub allows new ones.
     *
     * @param handler
     *            the handler
     * @return this builder
     * @see #withRateLimitChecker(RateLimitChecker)
     */
    @Nonnull
    public GitHubBuilder withRateLimitHandler(@Nonnull GitHubRateLimitHandler handler) {
        this.rateLimitHandler = Objects.requireNonNull(handler, "handler");
        return this;
    }
}
