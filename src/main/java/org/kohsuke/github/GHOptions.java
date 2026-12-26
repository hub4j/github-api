package org.kohsuke.github;

import org.kohsuke.github.internal.EnumUtils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Values for one kind of request. Options hold only data: they know neither the repository nor the connection, and they
 * cannot send anything. One instance can serve many calls. Each call copies the values when it starts, so later changes
 * affect only later calls. Instances are not safe to change from several threads at once.
 * <p>
 * Methods that take options accept a lambda or an instance, because an instance is also a {@link Consumer} that copies
 * its values. {@code query.andThen(q -> q.base("main"))} adds to a query and leaves the original as it is.
 *
 * @param <S>
 *            the concrete options type, which every setter returns
 */
public abstract class GHOptions<S extends GHOptions<S>> implements Consumer<S> {

    private static <E extends Enum<?>> E known(E value) {
        if (value.name().equals("UNKNOWN")) {
            throw new IllegalArgumentException("Cannot send " + value.getDeclaringClass().getSimpleName() + ".UNKNOWN");
        }
        return value;
    }

    /**
     * Fills in new options. For an instance this makes a copy, so that later changes do not affect the request.
     */
    static <O extends GHOptions<O>> O fill(O options, Consumer<O> consumer) {
        consumer.accept(options);
        return options;
    }

    /** Writes an enum the way GitHub writes state reasons: {@code not_planned}. */
    static String toSnakeCase(Enum<?> value) {
        return EnumUtils.toLowerCaseName(known(value));
    }

    /** Writes an enum the way GitHub writes merge commit titles: {@code PR_TITLE}. */
    static String toUpperCase(Enum<?> value) {
        return known(value).name();
    }

    private final Map<String, Object> values = new LinkedHashMap<>();

    GHOptions() {
    }

    /**
     * Copies the values into other options.
     *
     * @param target
     *            the options to change
     */
    @Override
    public final void accept(S target) {
        ((GHOptions<?>) target).values.putAll(values);
    }

    /**
     * Compares the type and the values, so that tests can check which options some code produced.
     */
    @Override
    public final boolean equals(Object o) {
        return o != null && getClass() == o.getClass() && values.equals(((GHOptions<?>) o).values);
    }

    @Override
    public final int hashCode() {
        return values.hashCode();
    }

    /**
     * Tells whether a lambda or an instance sets the same values as these options. Use it to match arguments in tests,
     * for example {@code argThat(expected::matches)} with Mockito.
     *
     * @param options
     *            a lambda or an instance
     * @return true if both would send the same values
     */
    public final boolean matches(Consumer<S> options) {
        return options != null && equals(fill(newInstance(), options));
    }

    @Override
    public final String toString() {
        return getClass().getSimpleName() + values;
    }

    /** Sends an explicit null, which tells GitHub to remove the value. */
    final S clear(String name) {
        values.put(name, null);
        return self();
    }

    abstract S newInstance();

    final S put(String name, Object value) {
        Objects.requireNonNull(value, name);
        values.put(name, value instanceof Enum ? toSnakeCase((Enum<?>) value).replace('_', '-') : value);
        return self();
    }

    @SuppressWarnings("unchecked")
    final S self() {
        return (S) this;
    }

    final Map<String, Object> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
