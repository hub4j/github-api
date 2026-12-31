package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.kohsuke.github.v2.internal.GitHubClient;

import java.net.URI;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.IntStream;

import javax.annotation.CheckForNull;

/**
 * The address of one GitHub object. Every object from GitHub is also a reference to itself, so whatever a reference can
 * do, the object can do.
 * <p>
 * Methods that start with {@code get}, {@code is}, {@code has} or {@code can} never send a request, and nouns such as
 * {@code comments()} do not either.
 */
public abstract class GHReference {

    /** The fields of a record, with the names that GitHub uses. Two records of different types have the same names. */
    private static ObjectNode fields(Record record) {
        return GitHub.offline().parse(toJson(record), ObjectNode.class);
    }

    private static boolean missing(JsonNode value) {
        return value.isNull() || value.isMissingNode() || value.isArray() && value.isEmpty();
    }

    /** Compares the values that both sides have, also inside objects and lists. */
    private static boolean sameWhereBothHave(JsonNode left, JsonNode right) {
        if (missing(left) || missing(right)) {
            return true;
        }
        if (left.isObject() && right.isObject()) {
            Iterator<String> names = left.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (!sameWhereBothHave(left.path(name), right.path(name))) {
                    return false;
                }
            }
            return true;
        }
        if (left.isArray() && right.isArray()) {
            return left.size() == right.size()
                    && IntStream.range(0, left.size()).allMatch(i -> sameWhereBothHave(left.get(i), right.get(i)));
        }
        return left.equals(right);
    }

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
        try {
            return value == null ? null : GitHubClient.getMappingObjectWriter().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new GHException("Failed to write JSON: " + e.getMessage(), e);
        }
    }

    @CheckForNull
    private final GHEndpoint endpoint;

    private final GitHub root;

    GHReference(GitHub root, @CheckForNull GHEndpoint endpoint) {
        this.root = root;
        this.endpoint = endpoint;
    }

    /**
     * Compares the fields that both objects have, like {@code ==} in JavaScript. The addresses must be the same. For
     * each field that both objects have a value for, the values must be equal. A field that is null on one side is
     * missing there, and so is an empty list. The same applies to the fields of nested objects. Lists with items on
     * both sides must have the same number of them. A reference has no fields, so it corresponds to any object at its
     * address. An object without an address corresponds only to itself.
     * <p>
     * This is a comparison for code, not for sets or maps. It is not transitive. It does not use {@link #hashCode()},
     * and it does not change what {@link #hashCode()} returns, which is based only on the address and the record, as
     * for {@link #equals(Object)}.
     *
     * @param other
     *            the reference to compare with, or null
     * @return true if the addresses are the same and no field that both have is different
     */
    public final boolean correspondsTo(@CheckForNull GHReference other) {
        if (this == other) {
            return true;
        }
        if (!isAddressEqual(other)) {
            return false;
        }
        Record mine = record();
        Record theirs = other.record();
        if (mine == null || theirs == null) {
            return true;
        }
        // The addresses are the same already, and GitHub writes one address in several ways: a push has the web address
        // of its repository in this field, and a commit from Git has the address of the Git data
        return sameWhereBothHave(fields(mine).without("url"), fields(theirs).without("url"));
    }

    /**
     * Compares the address and the data. Two objects are equal when they have the same address and the same record. A
     * reference has no record, so it equals another reference at the same address, and it never equals an object that
     * has data. A summary never equals a full object, because their records have different types. Use this for sets and
     * maps. Use {@link #correspondsTo(GHReference)} to compare only the fields that both objects have.
     */
    @Override
    public final boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof GHReference) || !isAddressEqual((GHReference) o)) {
            return false;
        }
        Record mine = record();
        Record theirs = ((GHReference) o).record();
        return mine == null ? theirs == null : mine.equals(theirs);
    }

    /**
     * Gets the hash code of the address and the record, which agrees with {@link #equals(Object)}. It does not use
     * {@link #correspondsTo(GHReference)}.
     */
    @Override
    public final int hashCode() {
        return Objects.hash(endpoint, record());
    }

    /**
     * Tells whether two references have the same address, including the server. It does not compare content: a
     * reference and the object read from it have the same address, but they are not equal.
     *
     * @param other
     *            the reference to compare with, or null
     * @return true if both have an address and it is the same
     */
    public final boolean isAddressEqual(@CheckForNull GHReference other) {
        return other != null && endpoint != null && endpoint.equals(other.endpoint);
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
