package org.kohsuke.github.v2.internal;

import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.RateLimitTarget;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * What the client sends to GitHub, and how to read the answer. It never changes: a {@link Requester} makes it.
 *
 * @author Liam Newman
 */
final class GitHubRequest implements GitHubConnectorRequest {

    private static final Set<String> METHODS_WITHOUT_BODY = Set.of("GET", "DELETE");

    /**
     * Rejects {@code .} and {@code ..} in paths. Some HTTP clients resolve them before they send a request, also in
     * their encoded form, and the request then goes to another resource.
     */
    private static void checkPath(String url) {
        String path = url.split("[?#]", 2)[0];
        for (String segment : path.split("[/\\\\]")) {
            if (segment.matches("(?i)(\\.|%2e){1,2}")) {
                throw new GHException("Invalid path, '.' and '..' are not allowed: " + path);
            }
        }
    }

    private static URL toUrl(String apiUrl, String tailApiUrl) {
        checkPath(tailApiUrl);
        try {
            return new URI(tailApiUrl.startsWith("/") ? apiUrl + tailApiUrl : tailApiUrl).toURL();
        } catch (Exception e) {
            // The data going into constructing this URL should be controlled by the GitHub API framework,
            // so a malformed URL here is a framework runtime error.
            throw new GHException("Unable to build GitHub API URL", e);
        }
    }

    final List<Map.Entry<String, Object>> args;
    final byte[] body;
    final boolean forceBody;
    private final Map<String, List<String>> headers;
    final Map<String, Object> injectedMappingValues;
    private final String method;

    /** Null if the request counts against no limit. */
    @CheckForNull
    final RateLimitTarget rateLimitTarget;
    private final URL url;

    /** Starts with a slash, or is a full URL. */
    final String urlPath;

    GitHubRequest(String apiUrl, Requester values) {
        this.args = Collections.unmodifiableList(new ArrayList<>(values.args));
        TreeMap<String, List<String>> caseInsensitiveMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        values.headers.forEach((name, value) -> caseInsensitiveMap.put(name, List.of(value)));
        this.headers = Collections.unmodifiableMap(caseInsensitiveMap);
        this.injectedMappingValues = Collections.unmodifiableMap(new LinkedHashMap<>(values.injectedMappingValues));
        this.urlPath = values.urlPath;
        this.method = values.method;
        this.rateLimitTarget = values.rateLimitTarget;
        this.body = values.body;
        this.forceBody = values.forceBody;
        this.url = toUrl(apiUrl, buildTailApiUrl());
    }

    @Override
    @Nonnull
    public Map<String, List<String>> allHeaders() {
        return headers;
    }

    @Override
    @CheckForNull
    public InputStream body() {
        return body != null && hasBody() ? new ByteArrayInputStream(body) : null;
    }

    @Override
    public String contentType() {
        return header("Content-type");
    }

    /** Tells whether the arguments are in the body and not in the URL. */
    @Override
    public boolean hasBody() {
        return forceBody || !METHODS_WITHOUT_BODY.contains(method);
    }

    @Override
    @CheckForNull
    public String header(String name) {
        List<String> values = headers.get(name);
        return values == null ? null : values.get(0);
    }

    @Override
    @Nonnull
    public String method() {
        return method;
    }

    @Override
    @Nonnull
    public URL url() {
        return url;
    }

    private String buildTailApiUrl() {
        if (hasBody() || args.isEmpty() || !urlPath.startsWith("/")) {
            return urlPath;
        }
        return urlPath + args.stream()
                .map(arg -> URLEncoder.encode(arg.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(arg.getValue().toString(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&", "?", ""));
    }

    /** Reads the answer as JSON, and gives the objects in it what belongs to this request. */
    <T> GitHubClient.BodyHandler<T> parser(Class<T> type) {
        return response -> GitHubResponse.parseBody(response, type, injectedMappingValues);
    }
}
