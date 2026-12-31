package org.kohsuke.github.v2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import org.kohsuke.github.GHFileNotFoundException;
import org.kohsuke.github.RateLimitTarget;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.function.InputStreamFunction;
import org.kohsuke.github.internal.GitHubClient;
import org.kohsuke.github.internal.GitHubPage;
import org.kohsuke.github.internal.GitHubResponse;
import org.kohsuke.github.internal.Requester;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

import static java.net.HttpURLConnection.HTTP_ACCEPTED;
import static java.net.HttpURLConnection.HTTP_GONE;
import static java.net.HttpURLConnection.HTTP_MULT_CHOICE;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;

/**
 * One address on GitHub, and the only place where the 2.x API sends requests. It turns every {@link IOException} from
 * the layers below into an unchecked {@link GHException}.
 */
final class GHEndpoint {

    /** Reads an answer also if its status is 202, for requests whose answer says what GitHub will make. */
    private record AcceptedBody<T>(
        Class<T> type) implements GitHubClient.BodyHandler<T> {
        @Override
        public T apply(GitHubConnectorResponse response) throws IOException {
            return GitHubResponse.parseBody(response, type);
        }

        @Override
        public boolean readsAccepted() {
            return true;
        }
    }

    interface Call<T> {
        T run() throws IOException;
    }

    /** All items of a list, and the time that GitHub wants to have before the next request for it. */
    record TimedList<T>(
        List<T> items,
        Duration pause) {
    }

    /** The part of an address up to the last login or repository name. GitHub ignores case in it. */
    private static final Pattern IGNORES_CASE = Pattern.compile("/repos/[^/]+/[^/]+(/(collaborators|assignees)/[^/]+)?"
            + "|/orgs/[^/]+(/(teams/[^/]+/)?(members|memberships|public_members)/[^/]+)?|/users/[^/]+"
            + "|/user/memberships/orgs/[^/]+");

    /** Finds the number of the last page in a {@code Link} header. */
    private static final Pattern LAST_PAGE = Pattern.compile("[?&]page=(\\d+)[^>]*>; rel=\"last\"");

    /** Asks for the bytes of a file in a repository. */
    private static final String RAW = "application/vnd.github.raw+json";

    /** The start of an address in a repository or in an organization. */
    private static final Pattern PARENT_PATH = Pattern.compile("/repos/[^/?#]+/[^/?#]+|/orgs/[^/?#]+");

    /** The only address that GitHub answers when no request remains. */
    private static final String RATE_LIMIT = "/rate_limit";

    /** The owner and name segments, wherever the server puts the API. GitHub Enterprise adds a prefix. */
    private static final Pattern REPOSITORY_PATH = Pattern.compile("/repos/[^/?#]+/[^/?#]+");

    /** The login of the organization, in the address of the web page of a team. */
    private static final Pattern TEAM_PAGE = Pattern.compile("/orgs/([^/?#]+)/teams/");

    @CheckForNull
    private static GHEndpoint below(Pattern parent, GitHub root, @CheckForNull String apiUrl, Object... segments) {
        Matcher matcher = apiUrl == null ? null : parent.matcher(apiUrl);
        if (matcher == null || !matcher.find() || Arrays.asList(segments).contains(null)) {
            return null;
        }
        return new GHEndpoint(root, matcher.group()).child(segments);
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
        return convert(requester.toPaginatedEndpoint(type).pages(), GHEndpoint::plainPage);
    }

    private static <T> GHPage<T> plainPage(GitHubPage<T> page) {
        return new GHPage<>(Arrays.asList(page.getItems()));
    }

    /** Finds the branch, tag or commit in an address from GitHub, such as {@code .../contents/a.txt?ref=main}. */
    @CheckForNull
    private static String refOf(String apiUrl) {
        Matcher matcher = Pattern.compile("[?&]ref=([^&#]*)").matcher(apiUrl);
        return matcher.find() ? URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8) : null;
    }

    /** Reads a header with a number of seconds. HTTP also allows a date there, which GitHub does not send. */
    private static Duration seconds(GitHubResponse<?> response, String header) {
        String value = response.header(header);
        return Duration.ofSeconds(value != null && value.matches("\\d{1,9}") ? Long.parseLong(value) : 0);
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

    /**
     * Gets the endpoint of an object whose data does not say where it is. It belongs to the repository or to the
     * organization of the request that it came with.
     *
     * @return the endpoint, or null if the object did not come with a request
     */
    @CheckForNull
    static GHEndpoint besideRequest(@CheckForNull GHEndpoint request, Object... segments) {
        return request == null ? null : below(PARENT_PATH, request.root, request.path, segments);
    }

    static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (IOException e) {
            throw convert(e);
        } catch (org.kohsuke.github.GHException e) {
            throw convert(e);
        }
    }

    static GHException convert(IOException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof GHFileNotFoundException missing) {
                return new GHNotFoundException(e.getMessage(), HTTP_NOT_FOUND, e)
                        .withHeaders(missing.getResponseHeaderFields());
            }
            if (cause instanceof org.kohsuke.github.HttpException answer && answer.getResponseCode() > 0) {
                int status = answer.getResponseCode();
                if (status < HTTP_MULT_CHOICE && answer.getCause() != null) {
                    return new GHException(unreadable(answer.getUrl(), answer.getCause()), e);
                }
                HttpException problem = status == HTTP_GONE
                        ? new GHNotFoundException(e.getMessage(), status, e)
                        : new HttpException(e.getMessage(), status, e);
                return problem.withHeaders(answer.getResponseHeaderFields());
            }
        }
        return new GHException(e.getMessage(), e);
    }

    /** The paging code wraps the cause, which hides the status from the caller. */
    static GHException convert(org.kohsuke.github.GHException e) {
        return e.getCause() instanceof IOException cause ? convert(cause) : new GHException(e.getMessage(), e);
    }

    /** GitHub Enterprise Server has GraphQL beside the REST API, and the other servers have it below. */
    static String graphqlUrl(String apiUrl) {
        return apiUrl.replaceFirst("/api/v3$", "/api") + "/graphql";
    }

    /** Gets the endpoint of something in a repository that GitHub names, for objects whose own address is unusual. */
    @CheckForNull
    static GHEndpoint inNamedRepository(GitHub root, @CheckForNull String fullName, Object... segments) {
        return fullName == null || Arrays.asList(segments).contains(null)
                ? null
                : ofRepository(root, fullName).child(segments);
    }

    /** Gets the endpoint of something in an organization, for objects whose own address has ids or is missing. */
    @CheckForNull
    static GHEndpoint inOrganization(GitHub root, @CheckForNull String login, Object... segments) {
        return login == null || Arrays.asList(segments).contains(null)
                ? null
                : new GHEndpoint(root, "/orgs").child(login).child(segments);
    }

    /**
     * Gets the endpoint of an object from the address that GitHub sent for it. The server decides the owner and the
     * name, so they are current even if the caller used an old name.
     *
     * @return the endpoint, or null if GitHub sent no usable address
     */
    @CheckForNull
    static GHEndpoint inRepository(GitHub root, @CheckForNull String apiUrl, Object... segments) {
        return below(REPOSITORY_PATH, root, apiUrl, segments);
    }

    /** Does the same as {@link #inRepository} for objects that an organization can have too, such as webhooks. */
    @CheckForNull
    static GHEndpoint inRepositoryOrOrganization(GitHub root, @CheckForNull String apiUrl, Object... segments) {
        return below(PARENT_PATH, root, apiUrl, segments);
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

    /** Gets the endpoint of a subscription from its address, which is the only place that has the id of the thread. */
    @CheckForNull
    static GHEndpoint ofNotificationSubscription(GitHub root, @CheckForNull String apiUrl) {
        Matcher matcher = Pattern.compile("/notifications/threads/(\\d+)/subscription").matcher(String.valueOf(apiUrl));
        return matcher.find() ? new GHEndpoint(root, matcher.group()) : null;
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

    /** Gets the endpoint of what a notification is about, if it is of the kind that the caller asks for. */
    static Optional<GHEndpoint> ofSubject(GitHub root, boolean fits, @CheckForNull URI apiUrl) {
        return Optional.ofNullable(fits ? ofRepositoryPath(root, String.valueOf(apiUrl)) : null);
    }

    /**
     * Gets the endpoint of a team. Its API address has the ids of the organization and the team, and only the address
     * of its web page has the login of the organization.
     *
     * @return the endpoint, or null if the address of the page names no organization
     */
    @CheckForNull
    static GHEndpoint ofTeam(GitHub root, @CheckForNull String htmlUrl, @CheckForNull String slug) {
        Matcher matcher = TEAM_PAGE.matcher(htmlUrl == null ? "" : htmlUrl);
        return matcher.find() ? inOrganization(root, matcher.group(1), "teams", slug) : null;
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

    /** The media type that the requests ask for, or null for the usual one. */
    @CheckForNull
    private final String accept;

    private final String path;

    /** A branch, a tag or a commit. Only addresses of files have one, and null means the default branch. */
    @CheckForNull
    private final String ref;

    @Nonnull
    private final GitHub root;

    private GHEndpoint(GitHub root, String path, @CheckForNull String ref) {
        this(root, path, ref, null);
    }

    private GHEndpoint(GitHub root, String path, @CheckForNull String ref, @CheckForNull String accept) {
        this.root = root;
        this.path = path;
        this.ref = ref;
        this.accept = accept;
    }

    GHEndpoint(GitHub root, String path) {
        this(root, path, null);
    }

    /**
     * Compares the server, the path and the branch. GitHub ignores case in logins and in repository names.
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

    private <T> GitHubResponse<T> fetchRaw(@CheckForNull String accept, InputStreamFunction<T> reader) {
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
        }));
    }

    private String key() {
        Matcher names = IGNORES_CASE.matcher(path);
        String same = names.lookingAt() ? names.group().toLowerCase(Locale.ROOT) + path.substring(names.end()) : path;
        return root.getApiUrl() + same + (ref == null ? "" : "?ref=" + ref);
    }

    /** Prepares a list. The stream sends the request when somebody asks its iterator for an item. */
    private <T> PagedIterable<T> listOnce(Function<GHEndpoint, Stream<T>> read) {
        return new PagedIterable<>(() -> Stream.of(this).flatMap(read).iterator());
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

    /** Sends the request now, and again each time when the caller asks whether GitHub is ready. */
    private <D, T> GHPending<T> pending(Supplier<GitHubResponse<D>> request, Function<D, T> toResult) {
        return GHPending.start(() -> {
            GitHubResponse<D> answer = request.get();
            return answer.statusCode() == HTTP_ACCEPTED
                    ? new GHPending.Answer<>(null, seconds(answer, "Retry-After"))
                    : new GHPending.Answer<>(
                            toResult.apply(Objects.requireNonNull(answer.body(), "The function returned null")),
                            Duration.ZERO);
        });
    }

    private Requester request() {
        if (root.isOffline()) {
            throw new GHException("This object has no connection to GitHub. If it comes from a webhook, call "
                    + "bind(github) on the payload and use the objects of the payload that it returns");
        }
        return root.createRequest().injectMappingValue(this);
    }

    private Requester request(String method) {
        Requester requester = request().method(method).withUrlPath(path);
        if (accept != null) {
            requester.setHeader("Accept", accept);
        }
        if (path.equals(RATE_LIMIT)) {
            requester.rateLimit(RateLimitTarget.NONE);
        } else if (path.startsWith("/search/")) {
            requester.rateLimit(RateLimitTarget.SEARCH);
        }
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

    /** Sends a request whose answer says nothing. */
    private void send(String method, GHOptions<?> options) {
        call(() -> {
            request(method, options).send();
            return null;
        });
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

    /** Gets the same address, for requests that ask for another media type. */
    GHEndpoint accepting(String mediaType) {
        return new GHEndpoint(root, path, ref, mediaType);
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

    /**
     * Gets the address where a template makes repositories, on the connection of this endpoint. The template can come
     * from another one, whose credentials are not the ones that the caller creates with.
     */
    GHEndpoint fromTemplate(GHRepositoryReference template) {
        return new GHEndpoint(root, template.endpoint().path).child("generate");
    }

    /** Gets the object with the same number in another collection of the repository. */
    GHEndpoint inSameRepository(String collection) {
        return repository().child(collection, path.substring(path.lastIndexOf('/') + 1));
    }

    /** Prepares a list that GitHub sends inside an object, and whose pages have no number. */
    <T, P extends GHPageData<T>> PagedQuery<T> list(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new PagedQuery<>(source(pageType, type, query, GHEndpoint::<T>plainPage).pages(1));
    }

    /**
     * Prepares a list whose pages have no number. The first request happens when the caller reads the first item, and
     * GitHub's links lead to the next pages.
     */
    <T> PagedQuery<T> list(Class<T[]> type, GHOptions<?> query) {
        return new PagedQuery<>(source(type, query).pages(1));
    }

    /** Prepares a list that GitHub sends inside an object, and does not split into pages. */
    <T, P extends GHPageData<T>> PagedIterable<T> listAll(Class<P> pageType, Class<T> type) {
        return new PagedIterable<>(() -> PageSource.items(
                convert(request("GET").toPaginatedEndpoint(pageType, type, null).pages(), GHEndpoint::<T>plainPage)));
    }

    /** Prepares a list that GitHub does not split into pages. */
    <T> PagedIterable<T> listAll(Class<T[]> type) {
        return new PagedIterable<>(() -> PageSource.items(pages(request("GET"), type)));
    }

    /** Prepares a list that GitHub sends inside an object, together with the total. */
    <T, P extends GHPageData<T>> CountedQuery<T> listCounted(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new CountedQuery<>(source(pageType, type, query, GHEndpoint::<T>plainPage));
    }

    /** Prepares a list for which GitHub links to the last page, and so tells the total. */
    <T> CountedQuery<T> listCounted(Class<T[]> type, GHOptions<?> query) {
        return new CountedQuery<>(source(type, query));
    }

    /** Prepares a list like {@link #list(Class, GHOptions)}, but GitHub does not let anyone choose the page size. */
    <T> PagedQuery<T> listFixedSize(Class<T[]> type, GHOptions<?> query) {
        return new PagedQuery<>(() -> pages(request("GET", query), type));
    }

    /** Prepares a list of values that GitHub sends inside an object, and all at once. */
    <D, T> PagedIterable<T> listInside(Class<D> type, Function<D, List<T>> toItems) {
        return listOnce(endpoint -> Stream.ofNullable(toItems.apply(endpoint.read(type))).flatMap(List::stream));
    }

    /** Prepares a list that GitHub sends inside an object, without the total. Its pages have numbers. */
    <T, P extends GHPageData<T>> NumberedQuery<T> listNumbered(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new NumberedQuery<>(source(pageType, type, query, GHEndpoint::<T>plainPage));
    }

    /** Prepares a list whose pages have numbers. GitHub does not tell the total. */
    <T> NumberedQuery<T> listNumbered(Class<T[]> type, GHOptions<?> query) {
        return new NumberedQuery<>(source(type, query));
    }

    /** Prepares a list that GitHub sends as an object, with names as keys and numbers as values. Keeps the order. */
    <T> PagedIterable<T> listNumbers(BiFunction<String, Long, T> toItem) {
        return listOnce(endpoint -> endpoint.read(JsonNode.class)
                .properties()
                .stream()
                .map(number -> toItem.apply(number.getKey(), number.getValue().longValue())));
    }

    /** Prepares a list that GitHub sends all at once, of values without an address. */
    <D, T> PagedIterable<T> listValues(Class<D[]> type, Function<D, T> toItem) {
        return listOnce(endpoint -> Arrays.stream(endpoint.read(type, new RequestValues())).map(toItem));
    }

    /**
     * Gets another address with the same key, because GitHub reads some objects at one address and changes them at
     * another. Both templates are below the repository, with braces for the key: {@code git/refs/{}}.
     */
    GHEndpoint moved(String from, String to) {
        int prefix = repository().path.length() + 1 + from.indexOf("{}");
        int suffix = from.length() - from.indexOf("{}") - 2;
        String key = path.substring(prefix, path.length() - suffix);
        return repository().child(to.replace("{}", key));
    }

    /**
     * Makes a change that only GraphQL has. The address of this endpoint does not matter, because the input names the
     * object. GraphQL wants to know which field of the answer to send, and every mutation has this one.
     *
     * @param mutation
     *            the name of the mutation. GitHub names the type of its input after it.
     */
    void mutate(String mutation, GHOptions<?> input) {
        String type = mutation.substring(0, 1).toUpperCase(Locale.ROOT) + mutation.substring(1) + "Input";
        String document = "mutation($input: " + type + "!) { " + mutation + "(input: $input) { clientMutationId } }";
        call(() -> {
            request().method("POST")
                    .rateLimit(RateLimitTarget.GRAPHQL)
                    .withUrlPath(graphqlUrl(root.getApiUrl()))
                    .with("query", document)
                    .with("variables", Map.of("input", input.snapshot()))
                    .sendGraphQL();
            return null;
        });
    }

    /** Gets the owner from an endpoint whose path starts with {@code /repos/owner/name} or {@code /orgs/owner}. */
    String owner() {
        return path.split("/")[2];
    }

    <T> T patch(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PATCH", options).fetch(type));
    }

    /** Changes something that GitHub does not send back. */
    void patch(GHOptions<?> options) {
        send("PATCH", options);
    }

    <T> T post(Class<T> type, GHOptions<?> options) {
        return call(() -> request("POST", options).fetch(type));
    }

    /** Starts something, and ignores the answer because GitHub sends none that says anything. */
    void post(GHOptions<?> options) {
        send("POST", options);
    }

    /** Asks for something that GitHub makes later, and gets what GitHub says about it now. */
    <T> T postAccepted(Class<T> type, GHOptions<?> options) {
        return call(() -> request("POST", options).fetchResponse(new AcceptedBody<>(type)).body());
    }

    /** Sends values and gets text, for the few addresses that do not answer with JSON. */
    String postText(GHOptions<?> options) {
        return call(() -> request("POST", options).fetchResponse(GitHubResponse::getBodyAsString).body());
    }

    <T> T put(Class<T> type, GHOptions<?> options) {
        return call(() -> request("PUT", options).fetch(type));
    }

    /** Sets something that GitHub does not send back. */
    void put(GHOptions<?> options) {
        send("PUT", options);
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

    /** Reads something once GitHub made it. It answers with status 202 until then. */
    <D, T> GHPending<T> readPending(Class<D> type, Function<D, T> toResult) {
        return pending(
                () -> call(() -> request("GET").fetchResponse(response -> GitHubResponse.parseBody(response, type))),
                toResult);
    }

    /**
     * Reads the bytes instead of the object.
     *
     * @param accept
     *            the media type that asks GitHub for the bytes, or null if the address has nothing else
     */
    <T> T readRaw(@CheckForNull String accept, InputStreamFunction<T> reader) {
        return fetchRaw(accept, reader).body();
    }

    /** Reads the bytes once GitHub made them. It answers with status 202 until then. */
    <T> GHPending<T> readRawPending(@CheckForNull String accept, InputStreamFunction<T> reader) {
        return pending(() -> fetchRaw(accept, reader), Function.identity());
    }

    /** Reads all pages of a list for which GitHub says how often to ask. */
    <T> TimedList<T> readTimed(Class<T[]> type, GHOptions<?> query) {
        return call(() -> {
            GitHubResponse<T[]> first = page(query, 1)
                    .fetchResponse(response -> GitHubResponse.parseBody(response, type));
            List<T> items = new ArrayList<>(Arrays.asList(first.body()));
            String link = first.header("Link");
            if (link != null && link.contains("rel=\"next\"")) {
                source(type, query).pages(2).get().forEachRemaining(page -> items.addAll(page.getItems()));
            }
            return new TimedList<>(items, seconds(first, "X-Poll-Interval"));
        });
    }

    /** Gets the repository of an endpoint, whose path starts with {@code /repos/owner/name}. */
    GHEndpoint repository() {
        return new GHEndpoint(root, String.join("/", Arrays.asList(path.split("/")).subList(0, 4)));
    }

    /** Prepares a search. Its pages also say whether GitHub found everything. */
    <T, P extends GHPageData<T>> GHSearchResults<T> search(Class<P> pageType, Class<T> type, GHOptions<?> query) {
        return new GHSearchResults<>(source(pageType, type, query, GHSearchPage::new));
    }

    /** Gets an object from a collection beside this one. */
    GHEndpoint sibling(Object... segments) {
        return new GHEndpoint(root, path.substring(0, path.lastIndexOf('/'))).child(segments);
    }

    /** Gets the address where the user of the credentials stars this repository. */
    GHEndpoint starred() {
        String[] parts = path.split("/");
        return new GHEndpoint(root, "/user/starred").child(parts[2], parts[3]);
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
            return request().method("POST")
                    .contentType(contentType)
                    .with(content)
                    .withUrlPath(url.toString())
                    .fetch(type);
        });
    }

    /** Gets everything from an address that otherwise takes the start of a name. It has to end with a slash. */
    GHEndpoint withEmptyKey() {
        return new GHEndpoint(root, path + "/");
    }
}
