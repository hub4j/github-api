package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.kohsuke.github.GHContent;
import org.kohsuke.github.GHException;
import org.kohsuke.github.GHRelease;
import org.kohsuke.github.GitHubRequest;
import org.kohsuke.github.RateLimitTarget;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;
import java.util.AbstractMap.SimpleImmutableEntry;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.WillClose;

/**
 * Class {@link GitHubRequestBuilder} follows the builder pattern for {@link GitHubRequest}.
 *
 * @param <B>
 *            The type of {@link GitHubRequestBuilder} to return from the various "with*" methods.
 */
public class GitHubRequestBuilder<B extends GitHubRequestBuilder<B>> {

    private static final Comparator<String> nullableCaseInsensitiveComparator = Comparator
            .nullsFirst(String.CASE_INSENSITIVE_ORDER);

    /**
     * Transform Java Enum into Github constants given its conventions.
     *
     * @param en
     *            Enum to be transformed
     * @return a String containing the value of a Github constant
     */
    public static String transformEnum(Enum<?> en) {
        // by convention Java constant names are upper cases, but github uses
        // lower-case constants. GitHub also uses '-', which in Java we always
        // replace with '_'
        return EnumUtils.toLowerCaseName(en).replace('_', '-');
    }

    /**
     * Encode square brackets in the path of a full url.
     * <p>
     * GitHub encodes other special characters in the urls it returns, but not square brackets. {@link URI} rejects them
     * in a path. It accepts them in the query and around an IPv6 host, so those stay as they are.
     *
     * @param url
     *            the full url
     * @return the url with encoded square brackets in the path
     */
    private static String encodeBracketsInPath(String url) {
        int pathStart = url.indexOf('/', url.indexOf("://") + 3);
        int queryStart = url.indexOf('?');
        int pathEnd = queryStart < 0 ? url.length() : queryStart;
        if (pathStart < 0 || pathStart > pathEnd) {
            return url;
        }
        String path = url.substring(pathStart, pathEnd).replace("[", "%5B").replace("]", "%5D");
        return url.substring(0, pathStart) + path + url.substring(pathEnd);
    }

    /**
     * Encode the path to url safe string.
     *
     * @param value
     *            string to be path encoded.
     * @return The encoded string.
     */
    private static String urlPathEncode(String value) {
        try {
            return new URI(null, null, value, null, null).toASCIIString();
        } catch (URISyntaxException ex) {
            throw new AssertionError(ex);
        }
    }

    @Nonnull
    private final GitHubPackageAccess access;

    /**
     * The base GitHub API for this request.
     */
    @Nonnull
    private String apiUrl;

    @Nonnull
    private final List<Map.Entry<String, Object>> args;

    private byte[] body;
    private boolean forceBody;

    /**
     * The header values for this request.
     */
    @Nonnull
    private final Map<String, List<String>> headers;

    /**
     * Injected local data map
     */
    @Nonnull
    private final Map<String, Object> injectedMappingValues;
    /**
     * Request method.
     */
    @Nonnull
    private String method;

    @Nonnull
    private RateLimitTarget rateLimitTarget;

    @Nonnull
    private String urlPath;

    /**
     * Creates a builder with initial values.
     *
     * @param access
     *            creates the request
     * @param args
     *            the arguments, in order
     * @param headers
     *            the headers
     * @param injectedMappingValues
     *            the values to inject when reading the response
     * @param apiUrl
     *            the base API URL
     * @param urlPath
     *            the encoded path, or a full URL
     * @param method
     *            the HTTP method
     * @param rateLimitTarget
     *            the rate limit the request counts against
     * @param body
     *            the body, if any
     * @param forceBody
     *            whether to send arguments in the body for every method
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Internal class, bodies can be large")
    public GitHubRequestBuilder(@Nonnull GitHubPackageAccess access,
            @Nonnull List<Map.Entry<String, Object>> args,
            @Nonnull Map<String, List<String>> headers,
            @Nonnull Map<String, Object> injectedMappingValues,
            @Nonnull String apiUrl,
            @Nonnull String urlPath,
            @Nonnull String method,
            @Nonnull RateLimitTarget rateLimitTarget,
            @CheckForNull byte[] body,
            boolean forceBody) {
        this.access = access;
        this.args = new ArrayList<>(args);
        TreeMap<String, List<String>> caseInsensitiveMap = new TreeMap<>(nullableCaseInsensitiveComparator);
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            caseInsensitiveMap.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        this.headers = caseInsensitiveMap;
        this.injectedMappingValues = new LinkedHashMap<>(injectedMappingValues);
        this.apiUrl = apiUrl;
        this.urlPath = urlPath;
        this.method = method;
        this.rateLimitTarget = rateLimitTarget;
        this.body = body;
        this.forceBody = forceBody;
    }

    /**
     * Create a new {@link GitHubRequestBuilder}.
     *
     * @param access
     *            creates the request
     */
    protected GitHubRequestBuilder(@Nonnull GitHubPackageAccess access) {
        this(access,
                new ArrayList<>(),
                new TreeMap<>(nullableCaseInsensitiveComparator),
                new LinkedHashMap<>(),
                GitHubClient.GITHUB_URL,
                "/",
                "GET",
                RateLimitTarget.CORE,
                null,
                false);
    }

    /**
     * Builds a {@link GitHubRequest} from this builder.
     *
     * @return a {@link GitHubRequest}
     * @throws GHException
     *             wrapping a {@link java.net.MalformedURLException} if the GitHub API URL cannot be constructed
     */
    public GitHubRequest build() {
        return access.createRequest(args,
                headers,
                injectedMappingValues,
                apiUrl,
                urlPath,
                method,
                rateLimitTarget,
                body,
                forceBody);
    }

    /**
     * Content type requester.
     *
     * @param contentType
     *            the content type
     * @return the request builder
     */
    public B contentType(String contentType) {
        this.setHeader("Content-type", contentType);
        return (B) this;
    }

    /**
     * Small number of GitHub APIs use HTTP methods somewhat inconsistently, and use a body where it's not expected.
     * Normally whether parameters go as query parameters or a body depends on the HTTP verb in use, but this method
     * forces the parameters to be sent as a body.
     *
     * @return the request builder
     */
    public B inBody() {
        forceBody = true;
        return (B) this;
    }

    /**
     * Object to inject into binding.
     *
     * @param value
     *            the value
     * @return the request builder
     */
    public B injectMappingValue(@NonNull Object value) {
        return injectMappingValue(value.getClass().getName(), value);
    }

    /**
     * Object to inject into binding.
     *
     * @param name
     *            the name
     * @param value
     *            the value
     * @return the request builder
     */
    public B injectMappingValue(@NonNull String name, Object value) {
        this.injectedMappingValues.put(name, value);
        return (B) this;
    }

    /**
     * Method requester.
     *
     * @param method
     *            the method
     * @return the request builder
     */
    public B method(@Nonnull String method) {
        this.method = method;
        return (B) this;
    }

    /**
     * Method requester.
     *
     * @param rateLimitTarget
     *            the rate limit target for this request. Default is {@link RateLimitTarget#CORE}.
     * @return the request builder
     */
    public B rateLimit(@Nonnull RateLimitTarget rateLimitTarget) {
        this.rateLimitTarget = rateLimitTarget;
        return (B) this;
    }

    /**
     * Removes all arg entries for a specific key.
     *
     * @param key
     *            the key
     * @return the request builder
     */
    public B remove(String key) {
        for (int index = 0; index < args.size();) {
            if (args.get(index).getKey().equals(key)) {
                args.remove(index);
            } else {
                index++;
            }
        }
        return (B) this;
    }

    /**
     * Removes the named request HTTP header.
     *
     * @param name
     *            the name
     * @return the request builder
     */
    public B removeHeader(String name) {
        headers.remove(name);
        return (B) this;
    }

    /**
     * Unlike {@link #with(String, String)}, overrides the existing value.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B set(String key, Object value) {
        remove(key);
        return with(key, value);

    }

    /**
     * Sets the request HTTP header.
     * <p>
     * If a header of the same name is already set, this method overrides it.
     *
     * @param name
     *            the name
     * @param value
     *            the value
     * @return the request builder
     */
    public B setHeader(String name, String value) {
        List<String> field = new ArrayList<>();
        field.add(value);
        headers.put(name, field);
        return (B) this;
    }

    /**
     * Sets the full URL of the request. The URL must be encoded already, except for square brackets in its path.
     * <p>
     * The client sends its credentials to this URL, whatever the host. Pass only URLs that come from GitHub.
     * <p>
     * Should only be used when passing a literal URL field from a GHObject, such as {@link GHContent#refresh()} or when
     * needing to set query parameters on requests methods that don't usually have them, such as
     * {@link GHRelease#uploadAsset(String, InputStream, String)}.
     *
     * @param rawUrlPath
     *            the full URL
     * @return the request builder
     */
    public B setRawUrlPath(@Nonnull String rawUrlPath) {
        Objects.requireNonNull(rawUrlPath);
        // This method should only work for full urls, which must start with "http"
        if (!rawUrlPath.startsWith("http")) {
            throw new GHException("Raw URL must start with 'http'");
        }
        this.urlPath = encodeBracketsInPath(rawUrlPath);
        return (B) this;
    }

    /**
     * With requester.
     *
     * @param body
     *            the body
     * @return the request builder
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    public B with(@WillClose InputStream body) throws IOException {
        this.body = IOUtils.toByteArray(body);
        IOUtils.closeQuietly(body);
        return (B) this;
    }

    /**
     * With requester.
     *
     * @param map
     *            map of key value pairs to add
     * @return the request builder
     */
    public B with(Map<String, Object> map) {
        if (map != null) {
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                with(entry.getKey(), entry.getValue());
            }
        }
        return (B) this;
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, boolean value) {
        return with(key, (Object) value);
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, Collection<?> value) {
        return with(key, (Object) value);
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param e
     *            the e
     * @return the request builder
     */
    public B with(String key, Enum<?> e) {
        if (e == null)
            return with(key, (Object) null);
        return with(key, transformEnum(e));
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, int value) {
        return with(key, (Object) value);
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, long value) {
        return with(key, (Object) value);
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, Map<?, ?> value) {
        return with(key, (Object) value);
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, Object value) {
        if (value != null) {
            args.add(new SimpleImmutableEntry<>(key, value));
        }
        return (B) this;
    }

    /**
     * With requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B with(String key, String value) {
        return with(key, (Object) value);
    }

    /**
     * With preview.
     *
     * @param name
     *            the name
     * @return the b
     */
    public B withAccept(String name) {
        return withHeader("Accept", name);
    }

    /**
     * With header requester.
     *
     * @param url
     *            the url
     * @return the request builder
     */
    public B withApiUrl(String url) {
        this.apiUrl = url;
        return (B) this;
    }

    /**
     * With header requester.
     *
     * @param name
     *            the name
     * @param value
     *            the value
     * @return the request builder
     */
    public B withHeader(String name, String value) {
        List<String> field = headers.get(name);
        if (field == null) {
            setHeader(name, value);
        } else {
            field.add(value);
        }
        return (B) this;
    }

    /**
     * With nullable requester.
     *
     * @param key
     *            the key
     * @param value
     *            the value
     * @return the request builder
     */
    public B withNullable(String key, Object value) {
        args.add(new SimpleImmutableEntry<>(key, value));
        return (B) this;
    }

    /**
     * Path component of api URL. Appended to api url.
     * <p>
     * If urlPath starts with a slash, it will be URI encoded as a path. If it starts with anything else, it will be
     * used as is.
     *
     * @param urlPath
     *            the url path
     * @param urlPathItems
     *            the content type
     * @return the request builder
     */
    public B withUrlPath(@Nonnull String urlPath, @Nonnull String... urlPathItems) {
        // full url may be set and reset as needed
        if (urlPathItems.length == 0 && !urlPath.startsWith("/")) {
            return setRawUrlPath(urlPath);
        }

        // Once full url is set, do not allow path setting
        if (!this.urlPath.startsWith("/")) {
            throw new GHException("Cannot append to url path after setting a full url");
        }

        String tailUrlPath = urlPath;
        for (String item : urlPathItems) {
            if ("".equals(item)) {
                // This would address the collection instead of one item in it
                throw new GHException("Invalid path, empty name below " + urlPath);
            }
        }
        if (urlPathItems.length != 0) {
            tailUrlPath += "/" + String.join("/", urlPathItems);
        }

        tailUrlPath = StringUtils.prependIfMissing(tailUrlPath, "/");

        this.urlPath = urlPathEncode(tailUrlPath);
        return (B) this;
    }
}
