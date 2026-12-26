package org.kohsuke.github;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

import static java.net.HttpURLConnection.HTTP_GONE;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;

/**
 * One address on GitHub, and the only place where the 2.x API sends requests. It turns every {@link IOException} from
 * the layers below into an unchecked {@link GHException}.
 */
final class GHEndpoint {

    private interface Call<T> {
        T run() throws IOException;
    }

    /** The owner and name segments, wherever the server puts the API. GitHub Enterprise adds a prefix. */
    private static final Pattern REPOSITORY_PATH = Pattern.compile("/repos/[^/?#]+/[^/?#]+");

    private static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (IOException e) {
            throw convert(e);
        }
    }

    static GHException convert(IOException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof GHFileNotFoundException) {
                return new GHNotFoundException(e.getMessage(), HTTP_NOT_FOUND, e);
            }
            if (cause instanceof HttpException && ((HttpException) cause).getResponseCode() > 0) {
                int status = ((HttpException) cause).getResponseCode();
                return status == HTTP_GONE
                        ? new GHNotFoundException(e.getMessage(), status, e)
                        : new HttpExceptionV2(e.getMessage(), status, e);
            }
        }
        return new GHException(e.getMessage(), e);
    }

    /**
     * Gets the endpoint of an object from the address that GitHub sent for it. The server decides the owner and the
     * name, so they are current even if the caller used an old name.
     *
     * @return the endpoint, or null if GitHub sent no usable address
     */
    @CheckForNull
    static GHEndpoint inRepository(GitHub root, @CheckForNull String apiUrl, Object... segments) {
        Matcher matcher = apiUrl == null ? null : REPOSITORY_PATH.matcher(apiUrl);
        if (matcher == null || !matcher.find() || Arrays.asList(segments).contains(null)) {
            return null;
        }
        return new GHEndpoint(root, matcher.group()).child(segments);
    }

    @CheckForNull
    static GHEndpoint ofOrganization(GitHub root, @CheckForNull String login) {
        return login == null ? null : new GHEndpoint(root, "/orgs").child(login);
    }

    static GHEndpoint ofRepository(GitHub root, String fullName) {
        String[] parts = fullName.split("/", -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Expected owner/name, not " + fullName);
        }
        return new GHEndpoint(root, "/repos").child(parts[0], parts[1]);
    }

    /**
     * Gets the endpoint of a repository from its data. Webhook payloads can have a web address in {@code url}, so the
     * name goes first.
     */
    @CheckForNull
    static GHEndpoint ofRepository(GitHub root, @CheckForNull String fullName, @CheckForNull String apiUrl) {
        return fullName == null ? inRepository(root, apiUrl) : ofRepository(root, fullName);
    }

    @CheckForNull
    static GHEndpoint ofUser(GitHub root, @CheckForNull String login) {
        return login == null ? null : new GHEndpoint(root, "/users").child(login);
    }

    private final String path;

    @Nonnull
    private final GitHub root;

    GHEndpoint(GitHub root, String path) {
        this.root = root;
        this.path = path;
    }

    /**
     * Compares the server and the path. GitHub ignores case in owners and in repository names.
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof GHEndpoint && key().equals(((GHEndpoint) o).key());
    }

    @Override
    public int hashCode() {
        return key().hashCode();
    }

    @Override
    public String toString() {
        return path;
    }

    private String key() {
        List<String> parts = Arrays.asList(path.split("/"));
        int ignoringCase = path.startsWith("/repos/")
                ? 4
                : path.startsWith("/users/") || path.startsWith("/orgs/") ? 3 : 0;
        for (int i = 0; i < ignoringCase; i++) {
            parts.set(i, parts.get(i).toLowerCase(Locale.ROOT));
        }
        return root.getApiUrl() + String.join("/", parts);
    }

    private Requester request(String method) {
        return root.createRequest().method(method).withUrlPath(path);
    }

    private Requester request(String method, GHOptions<?> options) {
        Requester requester = request(method);
        for (Map.Entry<String, Object> value : options.snapshot().entrySet()) {
            requester.withNullable(value.getKey(), value.getValue());
        }
        return requester;
    }

    /** Gets the organization with the same login as this user. */
    GHEndpoint asOrganization() {
        return ofOrganization(root, path.substring(path.lastIndexOf('/') + 1));
    }

    GHEndpoint child(Object... segments) {
        StringBuilder childPath = new StringBuilder(path);
        for (Object segment : segments) {
            // GitHub has no such names
            for (String part : segment.toString().split("/", -1)) {
                if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                    throw new IllegalArgumentException("Invalid name below " + path + ": " + segment);
                }
            }
            childPath.append('/').append(segment);
        }
        return new GHEndpoint(root, childPath.toString());
    }

    void delete() {
        call(() -> {
            request("DELETE").send();
            return null;
        });
    }

    <T> T delete(Class<T> type) {
        return call(() -> request("DELETE").fetch(type));
    }

    /** Gets the object with the same number in another collection of the repository. */
    GHEndpoint inSameRepository(String collection) {
        String[] parts = path.split("/");
        String repository = String.join("/", Arrays.asList(parts).subList(0, 4));
        return new GHEndpoint(root, repository).child(collection, parts[parts.length - 1]);
    }

    /**
     * Prepares a list. The first request happens when the caller reads the first item.
     */
    <T> PagedIterableV2<T> list(Class<T[]> type, GHOptions<?> query) {
        return new PagedIterableV2<>(pageSize -> {
            Requester requester = request("GET", query);
            if (pageSize > 0) {
                requester.with("per_page", pageSize);
            }
            return requester.toIterable(type, null);
        }, 0);
    }

    <T> T patch(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PATCH", options).fetch(type));
    }

    <T> T post(Class<T> type, GHOptions<?> options) {
        return call(() -> request("POST", options).fetch(type));
    }

    <T> T put(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PUT", options).fetch(type));
    }

    <T> T read(Class<T> type) {
        return call(() -> request("GET").fetch(type));
    }

    <T> Optional<T> readOptional(Class<T> type) {
        try {
            return Optional.ofNullable(read(type));
        } catch (GHNotFoundException e) {
            return Optional.empty();
        }
    }

    /** Gets the owner from an endpoint in a repository, whose path starts with {@code /repos/owner/name}. */
    String repositoryOwner() {
        return path.split("/")[2];
    }

    /** Gets an object from a collection beside this one. */
    GHEndpoint sibling(Object... segments) {
        return new GHEndpoint(root, path.substring(0, path.lastIndexOf('/'))).child(segments);
    }
}
