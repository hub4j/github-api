package org.kohsuke.github;

import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import org.kohsuke.github.function.InputStreamFunction;
import org.kohsuke.github.internal.GitHubResponse;
import org.kohsuke.github.internal.Requester;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

import static java.net.HttpURLConnection.HTTP_GONE;
import static java.net.HttpURLConnection.HTTP_MULT_CHOICE;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;

/**
 * One address on GitHub, and the only place where the 2.x API sends requests. It turns every {@link IOException} from
 * the layers below into an unchecked {@link GHException}.
 */
final class GHEndpoint {

    private interface Call<T> {
        T run() throws IOException;
    }

    /** Finds the number of the last page in a {@code Link} header. */
    private static final Pattern LAST_PAGE = Pattern.compile("[?&]page=(\\d+)[^>]*>; rel=\"last\"");

    /** Asks for the bytes of a file in a repository. */
    private static final String RAW = "application/vnd.github.raw+json";

    /** The owner and name segments, wherever the server puts the API. GitHub Enterprise adds a prefix. */
    private static final Pattern REPOSITORY_PATH = Pattern.compile("/repos/[^/?#]+/[^/?#]+");

    private static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (IOException e) {
            throw convert(e);
        }
    }

    private static <P, R> Iterator<R> convert(Iterator<P> pages, Function<P, R> toPage) {
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return pages.hasNext();
            }

            @Override
            public R next() {
                return toPage.apply(pages.next());
            }
        };
    }

    private static <T> Iterator<GHPage<T>> pages(Requester requester, Class<T[]> type) {
        return convert(requester.toPaginatedEndpoint(type).pages(),
                page -> new GHPage<>(Arrays.asList(page.getItems())));
    }

    /** Finds the branch, tag or commit in an address from GitHub, such as {@code .../contents/a.txt?ref=main}. */
    @CheckForNull
    private static String refOf(String apiUrl) {
        Matcher matcher = Pattern.compile("[?&]ref=([^&#]*)").matcher(apiUrl);
        return matcher.find() ? URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8) : null;
    }

    /** Finds the total in the answer to a request for one item per page. The number of the last page is the total. */
    private static long total(@CheckForNull String link, int items) {
        Matcher last = LAST_PAGE.matcher(link == null ? "" : link);
        if (last.find()) {
            return Long.parseLong(last.group(1));
        }
        if (link != null && link.contains("rel=\"next\"")) {
            throw new GHException("GitHub did not say how many items there are");
        }
        return items;
    }

    /** Explains why the library failed to read the answer to a request that worked. */
    private static String unreadable(String url, Throwable problem) {
        for (Throwable cause = problem; cause != null; cause = cause.getCause()) {
            // an empty path means the whole answer, not one field of it
            if (cause instanceof MismatchedInputException && ((MismatchedInputException) cause).getPath().isEmpty()) {
                boolean list = ((MismatchedInputException) cause).getTargetType().isArray();
                return url + " holds " + (list ? "one object, not a list" : "a list, not one object");
            }
        }
        return problem.getMessage();
    }

    static GHException convert(IOException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof GHFileNotFoundException) {
                return new GHNotFoundException(e.getMessage(), HTTP_NOT_FOUND, e);
            }
            if (cause instanceof HttpException && ((HttpException) cause).getResponseCode() > 0) {
                int status = ((HttpException) cause).getResponseCode();
                if (status < HTTP_MULT_CHOICE && cause.getCause() != null) {
                    return new GHException(unreadable(((HttpException) cause).getUrl(), cause.getCause()), e);
                }
                return status == HTTP_GONE
                        ? new GHNotFoundException(e.getMessage(), status, e)
                        : new HttpExceptionV2(e.getMessage(), status, e);
            }
        }
        return new GHException(e.getMessage(), e);
    }

    /** Gets the endpoint of something in a repository that GitHub names, for objects whose own address is unusual. */
    @CheckForNull
    static GHEndpoint inNamedRepository(GitHub root, @CheckForNull String fullName, Object... segments) {
        return fullName == null || Arrays.asList(segments).contains(null)
                ? null
                : ofRepository(root, fullName).child(segments);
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

    /** Gets the endpoint of a file. GitHub always names the branch, also when the request did not. */
    @CheckForNull
    static GHEndpoint ofContents(GitHub root, @CheckForNull String apiUrl, @CheckForNull String path) {
        GHEndpoint endpoint = inRepository(root, apiUrl, "contents", path);
        return endpoint == null ? null : new GHEndpoint(root, endpoint.path, refOf(apiUrl));
    }

    /**
     * Gets the endpoint of a file in a search result. Its address has the id of the repository in place of the name.
     */
    @CheckForNull
    static GHEndpoint ofContents(GitHub root,
            @CheckForNull String fullName,
            @CheckForNull String apiUrl,
            @CheckForNull String path) {
        GHEndpoint endpoint = inNamedRepository(root, fullName, "contents", path);
        return endpoint == null || apiUrl == null ? null : new GHEndpoint(root, endpoint.path, refOf(apiUrl));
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

    /** Gets the endpoint that an address names, for objects that do not say which branch they belong to. */
    @CheckForNull
    static GHEndpoint ofRepositoryPath(GitHub root, @CheckForNull String apiUrl) {
        Matcher matcher = apiUrl == null ? null : REPOSITORY_PATH.matcher(apiUrl);
        if (matcher == null || !matcher.find() || !apiUrl.startsWith("/", matcher.end())) {
            return null;
        }
        String below = apiUrl.substring(matcher.end() + 1).replaceFirst("[?#].*", "").replace("+", "%2B");
        return new GHEndpoint(root, matcher.group()).child(URLDecoder.decode(below, StandardCharsets.UTF_8));
    }

    @CheckForNull
    static GHEndpoint ofUser(GitHub root, @CheckForNull String login) {
        return login == null ? null : new GHEndpoint(root, "/users").child(login);
    }

    /** GitHub Enterprise Server has the uploads beside the API, and the other servers have a host for them. */
    static String uploadUrl(String apiUrl) {
        return apiUrl.endsWith("/api/v3")
                ? apiUrl.replaceFirst("/v3$", "/uploads")
                : apiUrl.replaceFirst("^(https?://)api\\.", "$1uploads.");
    }

    private final String path;

    /** A branch, a tag or a commit. Only addresses of files have one, and null means the default branch. */
    @CheckForNull
    private final String ref;

    @Nonnull
    private final GitHub root;

    private GHEndpoint(GitHub root, String path, @CheckForNull String ref) {
        this.root = root;
        this.path = path;
        this.ref = ref;
    }

    GHEndpoint(GitHub root, String path) {
        this(root, path, null);
    }

    /**
     * Compares the server, the path and the branch. GitHub ignores case in owners and in repository names.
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
        return ref == null ? path : path + "?ref=" + ref;
    }

    private String key() {
        List<String> parts = Arrays.asList(path.split("/"));
        int ignoringCase = path.startsWith("/repos/")
                ? 4
                : path.startsWith("/users/") || path.startsWith("/orgs/") ? 3 : 0;
        for (int i = 0; i < ignoringCase; i++) {
            parts.set(i, parts.get(i).toLowerCase(Locale.ROOT));
        }
        return root.getApiUrl() + String.join("/", parts) + (ref == null ? "" : "?ref=" + ref);
    }

    /** Prepares the request for one page, with the default size unless the caller chose one. */
    private Requester page(GHOptions<?> query, int number) {
        RequestValues values = RequestValues.copyOf(query);
        if (number > 1) {
            values.put("page", number);
        }
        if (!values.snapshot().containsKey(GHQuery.PAGE_SIZE)) {
            root.getDefaultPageSize().ifPresent(size -> values.put(GHQuery.PAGE_SIZE, size));
        }
        return request("GET", values);
    }

    private Requester request(String method) {
        if (root.isOffline()) {
            throw new GHException("This object has no connection to GitHub. If it comes from a webhook, call "
                    + "connect(github) on the payload and use the objects of the payload that it returns");
        }
        Requester requester = root.createRequest().method(method).withUrlPath(path);
        if (ref != null) {
            requester.with(method.equals("GET") ? "ref" : "branch", ref);
        }
        return requester;
    }

    private Requester request(String method, GHOptions<?> options) {
        Requester requester = request(method);
        for (Map.Entry<String, Object> value : options.snapshot().entrySet()) {
            requester.withNullable(value.getKey(), value.getValue());
        }
        return requester;
    }

    private <T, P extends GHPageData<T>, R extends GHPage<T>> PageSource<T, R> source(Class<P> pageType,
            Class<T> type,
            GHOptions<?> query,
            Function<P, R> toPage) {
        return new PageSource<>(
                from -> convert(page(query, from).toPaginatedEndpoint(pageType, type, null).pages(), toPage),
                () -> call(() -> request("GET", RequestValues.copyOf(query).put(GHQuery.PAGE_SIZE, 1)).fetch(pageType))
                        .totalCount());
    }

    private <T> PageSource<T, GHPage<T>> source(Class<T[]> type, GHOptions<?> query) {
        return new PageSource<>(from -> pages(page(query, from), type), () -> call(() -> {
            GitHubResponse<T[]> onePerPage = request("GET", RequestValues.copyOf(query).put(GHQuery.PAGE_SIZE, 1))
                    .fetchResponse(response -> GitHubResponse.parseBody(response, type));
            return total(onePerPage.header("Link"), onePerPage.body().length);
        }));
    }

    /** Gets the organization with the same login as this user. */
    GHEndpoint asOrganization() {
        return ofOrganization(root, path.substring(path.lastIndexOf('/') + 1));
    }

    /** Gets the same path on a branch, a tag or a commit. */
    GHEndpoint at(String newRef) {
        return new GHEndpoint(root, path, Objects.requireNonNull(newRef, "ref"));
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
        return new GHEndpoint(root, childPath.toString(), ref);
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

    <T> T delete(Class<T> type, GHOptions<?> options) {
        return call(() -> request("DELETE", options).inBody().fetch(type));
    }

    /** Asks GitHub whether something exists that it does not describe any further. */
    boolean exists() {
        try {
            call(() -> {
                request("GET").send();
                return null;
            });
            return true;
        } catch (GHNotFoundException e) {
            return false;
        }
    }

    /** Gets the object with the same number in another collection of the repository. */
    GHEndpoint inSameRepository(String collection) {
        String[] parts = path.split("/");
        String repository = String.join("/", Arrays.asList(parts).subList(0, 4));
        return new GHEndpoint(root, repository).child(collection, parts[parts.length - 1]);
    }

    /** Prepares a list. The first request happens when the caller reads the first item. */
    <T> PagedQuery<T> list(Class<T[]> type, GHOptions<?> query) {
        return new PagedQuery<>(source(type, query));
    }

    /** Prepares a list that GitHub does not split into pages. */
    <T> PagedIterableV2<T> listAll(Class<T[]> type) {
        return new PagedIterableV2<>(() -> PageSource.items(pages(request("GET"), type)));
    }

    /** Prepares a list that GitHub sends inside an object, together with the total. */
    <T, P extends GHPageData<T>> CountedQuery<T> listCounted(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new CountedQuery<>(source(pageType, type, query, page -> new GHPage<>(Arrays.asList(page.getItems()))));
    }

    /** Prepares a list for which GitHub links to the last page, and so tells the total. */
    <T> CountedQuery<T> listCounted(Class<T[]> type, GHOptions<?> query) {
        return new CountedQuery<>(source(type, query));
    }

    <T> T patch(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PATCH", options).fetch(type));
    }

    <T> T post(Class<T> type, GHOptions<?> options) {
        return call(() -> request("POST", options).fetch(type));
    }

    /** Starts something, and ignores the answer because GitHub sends none that says anything. */
    void post(GHOptions<?> options) {
        call(() -> {
            request("POST", options).send();
            return null;
        });
    }

    <T> T put(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PUT", options).fetch(type));
    }

    <T> T read(Class<T> type) {
        return call(() -> request("GET").fetch(type));
    }

    <T> T read(Class<T> type, GHOptions<?> options) {
        return call(() -> request("GET", options).fetch(type));
    }

    <T> Optional<T> readOptional(Class<T> type) {
        try {
            return Optional.ofNullable(read(type));
        } catch (GHNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Reads the bytes instead of the object.
     *
     * @param accept
     *            the media type that asks GitHub for the bytes, or null if the address has nothing else
     */
    <T> T readRaw(@CheckForNull String accept, InputStreamFunction<T> reader) {
        Objects.requireNonNull(reader, "reader");
        Requester requester = request("GET");
        if (accept != null) {
            requester.setHeader("Accept", accept);
        }
        return call(() -> requester.fetchResponse(response -> {
            // GitHub has no bytes for a directory or a submodule, and sends their description
            String type = response.header("Content-Type");
            if (RAW.equals(accept) && type != null && type.startsWith("application/json")) {
                throw new GHException(this + " is not a file");
            }
            return reader.apply(response.bodyStream());
        }).body());
    }

    /** Gets the owner from an endpoint in a repository, whose path starts with {@code /repos/owner/name}. */
    String repositoryOwner() {
        return path.split("/")[2];
    }

    /** Prepares a search. Its pages also say whether GitHub found everything. */
    <T, P extends GHPageData<T>> GHSearchResults<T> search(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new GHSearchResults<>(source(pageType, type, query, GHSearchPage::new));
    }

    /** Gets an object from a collection beside this one. */
    GHEndpoint sibling(Object... segments) {
        return new GHEndpoint(root, path.substring(0, path.lastIndexOf('/'))).child(segments);
    }

    /** Sends a file to the server for uploads, which has the same paths as the API. */
    <T> T upload(Class<T> type, String contentType, InputStream content, GHOptions<?> query) {
        return call(() -> {
            StringBuilder url = new StringBuilder(uploadUrl(root.getApiUrl()) + path);
            query.snapshot()
                    .forEach((name, value) -> url.append(url.indexOf("?") < 0 ? '?' : '&')
                            .append(name)
                            .append('=')
                            .append(URLEncoder.encode(value.toString(), StandardCharsets.UTF_8)));
            return root.createRequest()
                    .method("POST")
                    .contentType(contentType)
                    .with(content)
                    .withUrlPath(url.toString())
                    .fetch(type);
        });
    }
}
