package org.kohsuke.github.v2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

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

    /** Adds to an object, and replaces everything else. The values of one option all have the same form. */
    private static Object merge(Object old, Object added) {
        if (added instanceof Map<?, ?> newParts) {
            Map<Object, Object> parts = new LinkedHashMap<>((Map<?, ?>) old);
            parts.putAll(newParts);
            return Collections.unmodifiableMap(parts);
        }
        return added;
    }

    private static String refusal(String setter, String parameter) {
        return setter + "() does not accept null as " + parameter + ". Leave out the call to send nothing";
    }

    /**
     * Fills in new options. For an instance this makes a copy, so that later changes do not affect the request.
     */
    static <O extends GHOptions<O>> O fill(O options, Consumer<O> consumer) {
        Objects.requireNonNull(consumer, "The options are null. Give a lambda that sets the values, or an instance.");
        consumer.accept(options);
        return options;
    }

    /** Fills in new options for an update, which is a mistake if it changes nothing. */
    static <O extends GHOptions<O>> O fillSome(O options, Consumer<O> consumer) {
        if (fill(options, consumer).snapshot().isEmpty()) {
            throw new IllegalArgumentException(
                    "Nothing to update, because the options are empty. Set at least one value.");
        }
        return options;
    }

    /** Writes several enums as one text with commas. */
    static <E extends Enum<?>> String join(E[] values, Function<E, String> spelling) {
        return Arrays.stream(values).map(spelling).collect(Collectors.joining(","));
    }

    /** Checks an argument of a setter. */
    static void notNull(Object value, String setter, String parameter) {
        if (value == null) {
            throw new NullPointerException(refusal(setter, parameter) + ".");
        }
    }

    /** Checks an argument of a setter whose value another method can remove. */
    static void notNull(Object value, String setter, String parameter, String clear) {
        if (value == null) {
            throw new NullPointerException(
                    refusal(setter, parameter) + ", or call " + clear + "() to remove the value.");
        }
    }

    /** Writes an enum the way GitHub writes state reasons: {@code not_planned}. */
    static String toSnakeCase(Enum<?> value) {
        return EnumText.toLowerCaseName(known(value));
    }

    /** Writes an enum the way GitHub writes merge commit titles: {@code PR_TITLE}. */
    static String toUpperCase(Enum<?> value) {
        return known(value).name();
    }

    /** Puts each value into an object of its own, for a map that GitHub wants as {@code {"a": {"content": "b"}}}. */
    static Map<String, Object> wrapEach(String name, Map<String, String> values) {
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> result.put(key, Map.of(name, value)));
        return result;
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

    /** Changes an object. The old one stays as it is, because a copy can share it. */
    private S change(String name, Consumer<Map<Object, Object>> change) {
        Map<Object, Object> entries = new LinkedHashMap<>();
        if (values.get(name) instanceof Map<?, ?> old) {
            entries.putAll(old);
        }
        change.accept(entries);
        values.put(name, Collections.unmodifiableMap(entries));
        return self();
    }

    /** Adds to a list of objects. The old list stays as it is, because a copy can share it. */
    final S add(String name, Map<String, Object> item) {
        List<Object> items = new ArrayList<>();
        if (values.get(name) instanceof List<?> old) {
            items.addAll(old);
        }
        items.add(item);
        values.put(name, Collections.unmodifiableList(items));
        return self();
    }

    /** Sends an explicit null, which tells GitHub to remove the value. */
    final S clear(String name) {
        values.put(name, null);
        return self();
    }

    /** Sends null for one key of an object, which tells GitHub to remove it. */
    final S clearIn(String name, String key) {
        return change(name, entries -> entries.put(Objects.requireNonNull(key, "key"), null));
    }

    abstract S newInstance();

    final S put(String name, Object value) {
        Objects.requireNonNull(value, name);
        values.put(name, value instanceof Enum ? toSnakeCase((Enum<?>) value).replace('_', '-') : value);
        return self();
    }

    /**
     * Adds to an object whose keys the caller chooses. If the value is an object too, it adds to the one that the key
     * already has.
     */
    final S putInto(String name, String key, Object value) {
        Objects.requireNonNull(value, key);
        return change(name, entries -> entries.merge(Objects.requireNonNull(key, "key"), value, GHOptions::merge));
    }

    @SuppressWarnings("unchecked")
    final S self() {
        return (S) this;
    }

    final Map<String, Object> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** Gets the values, with a default for each one that GitHub requires here and the caller left out. */
    final Map<String, Object> snapshotWith(Map<String, Object> defaults) {
        Map<String, Object> all = new LinkedHashMap<>(defaults);
        all.putAll(values);
        return Collections.unmodifiableMap(all);
    }
}
