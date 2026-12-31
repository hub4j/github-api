package org.kohsuke.github.v2;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectReader;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.internal.GitHubClient;
import org.kohsuke.github.v2.internal.Requester;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import javax.annotation.CheckForNull;
import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * The way into the 2.x API: a connection to one server.
 *
 * <pre>
 * GitHub github = new GitHubBuilder().withOAuthToken(token).build();
 * GHRepository repository = github.repository("hub4j/github-api").read();
 * </pre>
 *
 * A {@code GitHub} never changes, and threads can share it.
 */
public final class GitHub {

    private static final class Offline {
        // the address belongs to no server, so its objects are at no address of a real one
        static final GitHub INSTANCE = new GitHubBuilder().withEndpoint("https://api.github.invalid")
                .withConnector(GitHubConnector.OFFLINE)
                .build();
    }

    /**
     * Gets a reader for the objects of this library, in the type of the Jackson version you use. The objects that it
     * reads have no connection. For objects with one, use {@link #parse(String, Class)}.
     *
     * @param <T>
     *            the reader type
     * @param readerType
     *            {@code com.fasterxml.jackson.databind.ObjectReader} from Jackson 2
     * @return the reader
     * @throws IllegalArgumentException
     *             for any other type
     */
    @Nonnull
    public static <T> T getMappingObjectReader(@Nonnull Class<T> readerType) {
        return jacksonType(readerType, "com.fasterxml.jackson.databind.ObjectReader", () -> offline().reader());
    }

    /**
     * Gets a writer for the objects of this library, in the type of the Jackson version you use.
     *
     * @param <T>
     *            the writer type
     * @param writerType
     *            {@code com.fasterxml.jackson.databind.ObjectWriter} from Jackson 2
     * @return the writer
     * @throws IllegalArgumentException
     *             for any other type
     */
    @Nonnull
    public static <T> T getMappingObjectWriter(@Nonnull Class<T> writerType) {
        return jacksonType(writerType,
                "com.fasterxml.jackson.databind.ObjectWriter",
                GitHubClient::getMappingObjectWriter);
    }

    /**
     * Gets an instance without a connection. It can {@link #parse(String, Class) parse}, and every request fails.
     *
     * @return the instance
     */
    @Nonnull
    public static GitHub offline() {
        return Offline.INSTANCE;
    }

    /** Compares names, so that it never loads a Jackson version that the application does not have. */
    private static <T> T jacksonType(Class<T> requested, String supported, Supplier<?> supplier) {
        if (!requested.getName().equals(supported)) {
            throw new IllegalArgumentException("Unsupported type " + requested.getName() + ". Supported: " + supported);
        }
        return requested.cast(supplier.get());
    }

    private final GitHubClient client;

    /** Null leaves the page size to GitHub. */
    @CheckForNull
    private final Integer defaultPageSize;

    GitHub(GitHubClient client, @CheckForNull Integer defaultPageSize) {
        this.client = client;
        this.defaultPageSize = defaultPageSize;
    }

    /**
     * Gets the GitHub App that the credentials belong to. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHAuthenticatedAppReference app() {
        return new GHAuthenticatedAppReference(this, new GHEndpoint(this, "/app"));
    }

    /**
     * Gets one GitHub App. Sends no request.
     *
     * @param slug
     *            the name of the app in addresses, for example {@code dependabot}
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHAppReference app(@Nonnull String slug) {
        return new GHAppReference(this, new GHEndpoint(this, "/apps").child(slug));
    }

    /**
     * Gets the manifest of a new GitHub App. Sends no request.
     *
     * @param code
     *            the code that GitHub gave to the user who accepted the manifest
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHAppManifest appManifest(@Nonnull String code) {
        return new GHAppManifest(this, new GHEndpoint(this, "/app-manifests").child(code));
    }

    /**
     * Checks that the address of this connection is a GitHub API and that the credentials work there. Sends one
     * request, and a second one if the first fails.
     *
     * @throws HttpException
     *             if the server refuses, for example with status 401 for wrong credentials
     * @throws GHException
     *             if nothing answers or the answer is not from a GitHub API
     */
    public void checkApiUrlValidity() {
        client.checkApiUrlValidity();
    }

    /**
     * Gets what happened in all public repositories. Sends no request.
     *
     * @return the events
     */
    @CheckReturnValue
    @Nonnull
    public GHEvents events() {
        return new GHEvents(new GHEndpoint(this, "/events"));
    }

    /**
     * Gets the address of the API.
     *
     * @return the address, for example {@code https://api.github.com}
     */
    @Nonnull
    public String getApiUrl() {
        return client.getApiUrl();
    }

    /**
     * Gets how many items each request for a list loads, unless the query says otherwise.
     *
     * @return the page size, or empty if GitHub decides
     * @see #withDefaultPageSize(int)
     */
    @Nonnull
    public Optional<Integer> getDefaultPageSize() {
        return Optional.ofNullable(defaultPageSize);
    }

    /**
     * Gets one gist. Sends no request.
     *
     * @param id
     *            the id, which is the last part of the address of its web page
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHGistReference gist(@Nonnull String id) {
        return new GHGistReference(this, new GHEndpoint(this, "/gists").child(id));
    }

    /**
     * Gets the installation of a GitHub App that the token belongs to. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHAuthenticatedInstallation installation() {
        return new GHAuthenticatedInstallation(this, new GHEndpoint(this, "/installation"));
    }

    /**
     * Tells whether this instance has no connection.
     *
     * @return true if every request fails
     */
    public boolean isOffline() {
        return client.isOffline();
    }

    /**
     * Gets one open source license. Sends no request.
     *
     * @param key
     *            the key, for example {@code apache-2.0}
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHLicenseReference license(@Nonnull String key) {
        return new GHLicenseReference(this, new GHEndpoint(this, "/licenses").child(key));
    }

    /**
     * Gets the open source licenses that GitHub knows. Sends no request.
     *
     * @return the collection
     */
    @CheckReturnValue
    @Nonnull
    public GHLicenses licenses() {
        return new GHLicenses(new GHEndpoint(this, "/licenses"));
    }

    /**
     * Gets what converts Markdown to HTML. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHMarkdown markdown() {
        return new GHMarkdown(this, new GHEndpoint(this, "/markdown"));
    }

    /**
     * Gets what the app of the credentials sells on the marketplace. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHMarketplace marketplace() {
        return new GHMarketplace(this, new GHEndpoint(this, "/marketplace_listing"));
    }

    /**
     * Gets the addresses and keys that GitHub uses, for example for a firewall. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHMetaReference meta() {
        return new GHMetaReference(this, new GHEndpoint(this, "/meta"));
    }

    /**
     * Gets the user that the credentials belong to. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHMyselfReference myself() {
        return new GHMyselfReference(this, new GHEndpoint(this, "/user"));
    }

    /**
     * Gets one notification. Sends no request.
     *
     * @param id
     *            its id
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHNotificationReference notification(long id) {
        return new GHNotificationReference(this, new GHEndpoint(this, "/notifications/threads").child(id));
    }

    /**
     * Gets the notifications of the user that the credentials belong to. For those of one repository, use
     * {@link GHRepositoryReference#notifications()}. Sends no request.
     *
     * @return the notifications
     */
    @CheckReturnValue
    @Nonnull
    public GHNotifications notifications() {
        return new GHNotifications(new GHEndpoint(this, "/notifications"));
    }

    /**
     * Gets one organization. Sends no request.
     *
     * @param login
     *            the login
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHOrganizationReference organization(@Nonnull String login) {
        return new GHOrganizationReference(this, GHEndpoint.ofOrganization(this, login));
    }

    /**
     * Gets <b>all</b> organizations on GitHub, not only yours. There are millions, and each page is a request. So
     * {@link PagedIterable#toList()} throws here: use {@code stream().limit(n)}, or stop a loop when you have enough.
     * For the ones of the authenticated user, use {@link GHMyselfReference#organizations()}. Sends no request.
     *
     * @return the organizations
     */
    @CheckReturnValue
    @Nonnull
    public GHOrganizations organizations() {
        return new GHOrganizations(new GHEndpoint(this, "/organizations"));
    }

    /**
     * Reads JSON that GitHub sent, such as a webhook payload, or an object that you stored. The objects use this
     * instance for their requests. Sends no request.
     *
     * @param <T>
     *            the type
     * @param json
     *            the JSON
     * @param type
     *            a type of this library, or your own with types of this library inside
     * @return the object
     * @throws GHException
     *             if the JSON does not fit the type
     */
    @CheckReturnValue
    @Nonnull
    public <T> T parse(@Nonnull String json, @Nonnull Class<T> type) {
        try {
            T result = reader().forType(type).readValue(json);
            if (result == null) {
                throw new GHException("The JSON is null, not a " + type.getSimpleName());
            }
            if (result instanceof GHWebhookDelivery delivery) {
                delivery.keep(json);
            }
            return result;
        } catch (JsonProcessingException e) {
            throw new GHException("This is not the JSON of a " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    /**
     * Gets <b>all</b> public repositories on GitHub, not only yours. There are millions, and each page of 100 is a
     * request. So {@link PagedIterable#toList()} throws here: use {@code stream().limit(n)}, or stop a loop when you
     * have enough. For the repositories of one account, use {@link GHMyselfReference#repositories()},
     * {@link GHOrganizationReference#repositories()} or {@link GHUserReference#repositories()}. Sends no request.
     *
     * @return the repositories
     */
    @CheckReturnValue
    @Nonnull
    public GHPublicRepositories publicRepositories() {
        return new GHPublicRepositories(new GHEndpoint(this, "/repositories"));
    }

    /**
     * Gets how many requests remain. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHRateLimitReference rateLimit() {
        return new GHRateLimitReference(this, new GHEndpoint(this, "/rate_limit"));
    }

    /**
     * Gets a repository by its id. The id stays the same when someone renames or transfers the repository. Sends no
     * request.
     *
     * @param id
     *            the id: see {@link GHRepositorySummary#getId()}
     * @return the reference, which can only read
     */
    @CheckReturnValue
    public GHRepositoryByIdReference repository(long id) {
        return new GHRepositoryByIdReference(this, new GHEndpoint(this, "/repositories").child(id));
    }

    /**
     * Gets one repository. Sends no request.
     *
     * @param fullName
     *            the owner and the name, for example {@code hub4j/github-api}
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHRepositoryReference repository(@Nonnull String fullName) {
        return new GHRepositoryReference(this, GHEndpoint.ofRepository(this, fullName));
    }

    /**
     * Gets the searches. Sends no request.
     *
     * @return the searches
     */
    @CheckReturnValue
    @Nonnull
    public GHSearch search() {
        return new GHSearch(this);
    }

    /**
     * Gets one user. Sends no request.
     *
     * @param login
     *            the login of a user, an organization or a bot
     * @return the reference
     */
    @CheckReturnValue
    @Nonnull
    public GHUserReference user(@Nonnull String login) {
        return new GHUserReference(this, GHEndpoint.ofUser(this, login));
    }

    /**
     * Gets <b>all</b> users on GitHub, with organizations. There are millions, and each page is a request. So
     * {@link PagedIterable#toList()} throws here: use {@code stream().limit(n)}, or stop a loop when you have enough.
     * Sends no request.
     *
     * @return the users
     */
    @CheckReturnValue
    @Nonnull
    public GHUsers users() {
        return new GHUsers(new GHEndpoint(this, "/users"));
    }

    /**
     * Sets how many items each request for a list loads, unless the query says otherwise. Without this, it is 100, the
     * most that GitHub allows. Sends no request.
     *
     * @param size
     *            from 1 to 100
     * @return a copy of this instance with the page size, on the same connection
     * @see #withoutDefaultPageSize()
     */
    @CheckReturnValue
    @Nonnull
    public GitHub withDefaultPageSize(int size) {
        return new GitHub(client, GHQuery.checkPageSize(size));
    }

    /**
     * Leaves the page size to GitHub, which loads 30 items for most lists. A query can still set one. Sends no request.
     *
     * @return a copy of this instance without a page size, on the same connection
     * @see #withDefaultPageSize(int)
     */
    @CheckReturnValue
    @Nonnull
    public GitHub withoutDefaultPageSize() {
        return new GitHub(client, null);
    }

    private ObjectReader reader() {
        Map<String, Object> injected = new HashMap<>();
        injected.put(GitHub.class.getName(), this);
        injected.put(GHEndpoint.class.getName(), null); // no request that could tell where an object belongs
        return GitHubClient.getMappingObjectReader(injected);
    }

    /** Prepares a request, and gives this instance to the objects in the answer. */
    Requester createRequest() {
        return new Requester(client).injectMappingValue(this);
    }
}
