package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonValue;
import org.kohsuke.github.internal.GitHubClient;

import java.net.URI;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.CheckForNull;

/**
 * The address of one GitHub object. Every object from GitHub is also a reference to itself, so whatever a reference can
 * do, the object can do.
 * <p>
 * Methods that start with {@code get}, {@code is}, {@code has} or {@code can} never send a request, and nouns such as
 * {@code comments()} do not either.
 */
public abstract class GHReference {

    /**
     * Decodes the content of a file.
     *
     * @return the bytes, or null if GitHub left them out
     */
    @CheckForNull
    static byte[] decode(String encoding, String content) {
        return "base64".equals(encoding) && content != null ? Base64.getMimeDecoder().decode(content) : null;
    }

    /** Applies a function unless the value is missing. */
    static <A, B> B get(A value, Function<? super A, ? extends B> function) {
        return value == null ? null : function.apply(value);
    }

    /** Converts a list. A missing list stays missing, and an empty one stays empty. */
    static <A, B> List<B> map(List<A> values, Function<? super A, ? extends B> function) {
        return values == null ? null : values.stream().<B>map(function).toList();
    }

    /** Converts the values of a map. A missing map stays missing. */
    static <A, B> Map<String, B> mapValues(Map<String, A> values, Function<? super A, ? extends B> function) {
        if (values == null) {
            return null;
        }
        Map<String, B> result = new LinkedHashMap<>();
        values.forEach((key, value) -> result.put(key, function.apply(value)));
        return Collections.unmodifiableMap(result);
    }

    /**
     * Parses an address from GitHub. GitHub does not escape the brackets in bot names, such as
     * {@code users/dependabot[bot]}, and {@link URI} rejects them.
     */
    static URI parseUri(String uri) {
        return uri == null ? null : URI.create(uri.replace("[", "%5B").replace("]", "%5D"));
    }

    /** Writes an object as JSON, for data whose shape the library does not know. */
    static String toJson(Object value) {
        return get(value,
                json -> GHEndpoint.call(() -> GitHubClient.getMappingObjectWriter().writeValueAsString(json)));
    }

    @CheckForNull
    private final GHEndpoint endpoint;

    private final GitHub root;

    GHReference(GitHub root, @CheckForNull GHEndpoint endpoint) {
        this.root = root;
        this.endpoint = endpoint;
    }

    /**
     * Compares addresses, including the server. Two objects are equal when they describe the same GitHub object, even
     * if they were read at different times or one of them is a summary or only a reference. To compare what they
     * contain, use {@link GHSnapshot#sameContent(GHSnapshot)}.
     * <p>
     * An object read before someone renamed it does not equal one read afterwards.
     */
    @Override
    public final boolean equals(Object o) {
        return this == o || o instanceof GHReference && endpoint != null && endpoint.equals(((GHReference) o).endpoint);
    }

    @Override
    public final int hashCode() {
        return endpoint == null ? System.identityHashCode(this) : endpoint.hashCode();
    }

    @Override
    public final String toString() {
        return getClass().getSimpleName() + "(" + (endpoint == null ? "no address" : endpoint) + ")";
    }

    final GHEndpoint endpoint() {
        if (endpoint == null) {
            throw new GHException("GitHub sent no address for this " + getClass().getSimpleName());
        }
        return endpoint;
    }

    /** Gets the data, which writes back to the JSON form. Null for a plain reference. */
    @JsonValue
    Record record() {
        return null;
    }

    final GitHub root() {
        return root;
    }
}
