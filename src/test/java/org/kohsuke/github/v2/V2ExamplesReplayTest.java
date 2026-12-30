package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Reads GitHub's own example responses, for the GET operations that the mapping reads, through the v2 read path. Writes
 * what was read back to JSON, and checks that every value of the example is there. The only exceptions are the keys
 * that the mapping gives a reason for, in {@code omitted} or in {@code droppedFromExamples}.
 *
 * The examples come from github/rest-api-description (MIT). docs/v2/extract_examples.py writes them.
 */
public class V2ExamplesReplayTest {

    /**
     * Where a value of the example is, and the Java type that keeps it, or null if the type is unknown. The mapping
     * names a key by its path in the v2 type, such as {@code GHHook.config.secret}. The object can be inside objects of
     * other types, and then has a path in each of them.
     */
    private record Place(
        String path,
        Type type,
        Set<String> inOwnType,
        Set<String> inOuterTypes) {

        /** A place at the start of a record. */
        static Place of(Class<?> record, String path, Set<String> outer) {
            Set<String> own = new TreeSet<>(Set.of(""));
            for (Class<?> part : withUnwrapped(record, false)) {
                REASONS.types.getOrDefault(part.getSimpleName(), Set.of()).forEach(type -> own.add(type + "."));
            }
            return new Place(path, record, own, outer);
        }

        Place child(String key) {
            Type child = type instanceof Class<?> owner && owner.isRecord()
                    ? components(owner).get(key)
                    : type instanceof ParameterizedType map && map.getRawType() == Map.class
                            ? map.getActualTypeArguments()[1]
                            : null;
            Type item = child instanceof ParameterizedType list && list.getRawType() == List.class
                    ? list.getActualTypeArguments()[0]
                    : child;
            Set<String> own = prefix(inOwnType, key + ".");
            Set<String> outer = prefix(inOuterTypes, key + ".");
            if (item instanceof Class<?> next && next.isRecord() && !next.isMemberClass()) {
                own.remove(key + ".");
                outer.addAll(own);
                return of(next, path + key + ".", outer);
            }
            return new Place(path + key + ".", item, own, outer);
        }

        boolean keeps(String key) {
            return child(key).type != null;
        }

        String describe() {
            return path.isEmpty() ? "the value" : path.substring(0, path.length() - 1);
        }
    }

    /**
     * What the mapping says about the keys that a record does not keep, as patterns, and the v2 types of each record
     * class. The generator checks {@code omitted}, which has fields that GitHub describes for a type. This test checks
     * {@code droppedFromExamples}, which has the others.
     */
    private record Reasons(
        Map<String, Pattern> omitted,
        Map<String, Pattern> dropped,
        Map<String, Set<String>> types,
        Map<String, List<String>> known) {

        private static void addPatterns(Map<String, Pattern> patterns, Map<String, Object> reasons) {
            reasons.keySet()
                    .forEach(key -> patterns.put(key, Pattern.compile(key.replace(".", "\\.").replace("*", ".*"))));
        }

        private static List<String> matching(Map<String, Pattern> patterns, Set<String> names) {
            return patterns.entrySet()
                    .stream()
                    .filter(entry -> names.stream().anyMatch(entry.getValue().asMatchPredicate()))
                    .map(Map.Entry::getKey)
                    .toList();
        }

        @SuppressWarnings("unchecked")
        static Reasons read() throws IOException {
            Reasons reasons = new Reasons(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
            try (Stream<Path> files = Files.list(Path.of("src/generator/mapping"))) {
                for (Path file : files.toList()) {
                    Map<String, Map<String, Object>> mapping = new Yaml().load(Files.readString(file));
                    addPatterns(reasons.omitted, mapping.getOrDefault("omitted", Map.of()));
                    addPatterns(reasons.dropped, mapping.getOrDefault("droppedFromExamples", Map.of()));
                    mapping.getOrDefault("types", Map.of())
                            .forEach((name,
                                    type) -> reasons.types
                                            .computeIfAbsent(String.valueOf(((Map<String, Object>) type).get("record")),
                                                    record -> new TreeSet<>())
                                            .add(name));
                }
            }
            return reasons;
        }

        /** Finds the reasons for a key. A pattern of {@code omitted} has the same meaning as in the generator. */
        List<String> of(Place place, String key) {
            return known.computeIfAbsent(place.inOwnType + " " + place.inOuterTypes + " " + key, any -> {
                Set<String> names = prefix(place.inOwnType, key);
                List<String> reasons = new ArrayList<>(matching(omitted, names));
                names.addAll(prefix(place.inOuterTypes, key));
                reasons.addAll(matching(dropped, names));
                return reasons;
            });
        }
    }

    /** One read of an example, with what is wrong and which reasons it needed. */
    private static final class Replay {
        /**
         * Reads the records. Some types have no creator, because they are parts of an object or a row. The library
         * reads their record and wraps it.
         */
        private static List<Record> readItems(GHEndpoint endpoint, Class<?> type, boolean array) {
            Class<?> readAs = creator(type) == null ? recordClass(type) : type;
            Object[] items = array
                    ? (Object[]) endpoint.read(readAs.arrayType())
                    : new Object[]{ endpoint.read(readAs) };
            return Arrays.stream(items).map(Replay::recordOf).toList();
        }

        private static Record recordOf(Object item) {
            if (item instanceof Record record) {
                return record;
            }
            if (item instanceof GHReference reference && reference.record() != null) {
                return reference.record();
            }
            throw new AssertionError("no record in " + item);
        }

        /** The paths of the values that the record lacks, or keeps with another value. */
        final List<String> problems = new ArrayList<>();
        final Set<String> pathsLeftOut = new HashSet<>();

        final Set<String> reasonsUsed = new HashSet<>();

        private final Example example;

        /**
         * Reads the example.
         *
         * @param expected
         *            what the read has to keep
         * @param sent
         *            what GitHub answers, which is the same unless a test wants to see a problem
         */
        Replay(Example example, JsonNode expected, JsonNode sent) {
            this.example = example;
            try {
                ANSWER.set(sent.toString());
                read(new GHEndpoint(GITHUB, "/examples/" + example.name()), expected);
            } catch (Exception | AssertionError e) {
                problems.add(": " + e);
            }
        }

        @Override
        public String toString() {
            return String.join("\n",
                    problems.stream().distinct().map(p -> example.name() + " (" + example.type() + "): " + p).toList());
        }

        private void compare(JsonNode expected, JsonNode kept, Place place) {
            if (expected.isObject()) {
                expected.fields().forEachRemaining(field -> {
                    if (!field.getValue().isNull()) {
                        compareField(field.getKey(), field.getValue(), kept.path(field.getKey()), place);
                    }
                });
                if (!kept.isObject()) {
                    problems.add(place.describe() + " is no object, but " + kept);
                }
            } else if (expected.isArray()) {
                if (!kept.isArray() || kept.size() != expected.size()) {
                    problems.add(place.describe() + " has not the same items");
                    return;
                }
                for (int i = 0; i < expected.size(); i++) {
                    compare(expected.get(i), kept.get(i), place);
                }
            } else if (!isEquivalent(expected, kept)) {
                problems.add(place.describe() + " is " + kept + ", not " + expected);
            }
        }

        private void compareField(String key, JsonNode expected, JsonNode kept, Place place) {
            if (!kept.isMissingNode() && !kept.isNull()) {
                compare(expected, kept, place.child(key));
                return;
            }
            String path = place.path + key;
            List<String> reasons = REASONS.of(place, key);
            if (place.keeps(key)) {
                problems.add(path + " is missing, although the record has it");
            } else if (reasons.isEmpty()) {
                problems.add(path + " is not kept");
            } else {
                pathsLeftOut.add(path);
                reasonsUsed.addAll(reasons);
            }
        }

        private void compareItem(JsonNode expected, Record kept, String path) {
            compare(expected,
                    GitHub.offline().parse(GHReference.toJson(kept), JsonNode.class),
                    Place.of(kept.getClass(), path, Set.of()));
        }

        private void compareItems(JsonNode expected, List<Record> kept, String path) {
            if (kept.size() != expected.size()) {
                problems.add(path + " has not the same items");
                return;
            }
            for (int i = 0; i < kept.size(); i++) {
                compareItem(expected.get(i), kept.get(i), path);
            }
        }

        private void read(GHEndpoint endpoint, JsonNode expected) throws ClassNotFoundException {
            Class<?> type = Class.forName("org.kohsuke.github.v2." + example.type());
            switch (example.shape()) {
                case "object" -> compareItem(expected, readItems(endpoint, type, false).get(0), "");
                case "array" -> compareItems(expected, readItems(endpoint, type, true), "");
                case "page" -> readPage(endpoint, type.asSubclass(GHPageData.class), expected);
                default -> throw new AssertionError("unknown shape " + example.shape());
            }
        }

        /** Compares a page: its constructor names the keys that it reads. Another type can read the other keys. */
        private <P extends GHPageData<?>> void readPage(GHEndpoint endpoint, Class<P> type, JsonNode expected) {
            P page = endpoint.read(type);
            Map<String, Class<?>> keys = new HashMap<>();
            for (Parameter parameter : creator(type).getParameters()) {
                keys.put(parameter.getAnnotation(JsonProperty.class).value(), parameter.getType());
            }
            expected.fields().forEachRemaining(field -> {
                Class<?> kept = keys.get(field.getKey());
                if (kept == long.class) {
                    same(field.getKey(), field.getValue().longValue(), page.totalCount());
                } else if (kept == boolean.class) {
                    same(field.getKey(), field.getValue().booleanValue(), page.incomplete());
                } else if (kept != null) {
                    Object[] items = page.getItems() == null ? new Object[0] : page.getItems();
                    compareItems(field.getValue(),
                            Arrays.stream(items).map(Replay::recordOf).toList(),
                            field.getKey() + ".");
                } else if (READ_AS_OBJECT.contains(example.name())) {
                    pathsLeftOut.add(field.getKey()); // the read of the object checks it
                } else {
                    Place place = new Place("", type, Set.of(type.getSimpleName() + "."), Set.of());
                    compareField(field.getKey(), field.getValue(), MissingNode.getInstance(), place);
                }
            });
        }

        private void same(String key, Object expected, Object kept) {
            if (!expected.equals(kept)) {
                problems.add(key + " is " + kept + ", not " + expected);
            }
        }
    }

    /** One example, and the type that the mapping reads it as. The shape is an object, an array or a page. */
    record Example(
        String name,
        String type,
        String shape) {

        JsonNode body() throws IOException {
            return JSON.readTree(EXAMPLES.resolve(name + ".json").toFile());
        }
    }

    /** What {@link #GITHUB} answers to every request. */
    private static final AtomicReference<String> ANSWER = new AtomicReference<>();

    private static final GitHub GITHUB;

    private static final Path EXAMPLES = Path.of("src/test/resources/v2-examples");

    private static final Map<Class<?>, Map<String, Type>> COMPONENTS = new HashMap<>();

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final List<Example> ALL;

    private static final Set<String> READ_AS_OBJECT = new HashSet<>();

    private static final Reasons REASONS;

    static {
        try {
            ALL = List.of(JSON.readValue(EXAMPLES.resolve("index.json").toFile(), Example[].class));
            REASONS = Reasons.read();
            GITHUB = GitHub.of(new GitHubBuilder()
                    .withConnector((GitHubConnectorRequest request) -> new V2TestBase.Response(request,
                            200,
                            ANSWER.get(),
                            new HashMap<>()))
                    .build());
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
        ALL.stream().filter(e -> e.shape().equals("object")).forEach(e -> READ_AS_OBJECT.add(e.name()));
    }

    /** The JSON keys of a record with the types that keep them. An unwrapped record is at the same level. */
    private static Map<String, Type> components(Class<?> record) {
        Map<String, Type> known = COMPONENTS.get(record);
        if (known != null) {
            return known;
        }
        Map<String, Type> components = new HashMap<>();
        for (Class<?> part : withUnwrapped(record, true)) {
            for (RecordComponent component : part.getRecordComponents()) {
                if (!component.getAccessor().isAnnotationPresent(JsonUnwrapped.class)) {
                    JsonProperty property = component.getAccessor().getAnnotation(JsonProperty.class);
                    components.put(property == null
                            ? component.getName().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT)
                            : property.value(), component.getGenericType());
                }
            }
        }
        COMPONENTS.put(record, components);
        return components;
    }

    private static Constructor<?> creator(Class<?> type) {
        return Stream.of(type.getDeclaredConstructors())
                .filter(constructor -> constructor.isAnnotationPresent(JsonCreator.class))
                .findAny()
                .orElse(null);
    }

    /** Takes the values out of an answer, and leaves the outer lists. */
    private static JsonNode emptied(JsonNode body) {
        if (!body.isArray()) {
            return JsonNodeFactory.instance.objectNode();
        }
        ArrayNode result = JsonNodeFactory.instance.arrayNode();
        body.forEach(item -> result.add(emptied(item)));
        return result;
    }

    /**
     * Tells whether two values are the same. The library keeps times as instants. It keeps some ids as numbers that
     * GitHub sends as text, and what GitHub describes as text as text, also if the example has a number.
     */
    private static boolean isEquivalent(JsonNode expected, JsonNode kept) {
        if (expected.isNumber() && kept.isNumber()) {
            return expected.decimalValue().compareTo(kept.decimalValue()) == 0;
        }
        if (expected.isIntegralNumber() && kept.isTextual()) {
            return expected.asText().equals(kept.textValue());
        }
        if (expected.isTextual() && kept.isNumber()) {
            String text = expected.textValue();
            Instant time = time(text);
            BigDecimal number = kept.decimalValue();
            return time == null
                    ? text.equals(number.toPlainString())
                    : number.compareTo(
                            BigDecimal.valueOf(time.getEpochSecond()).add(BigDecimal.valueOf(time.getNano(), 9))) == 0;
        }
        return expected.equals(kept);
    }

    /** Another value of the same kind. */
    private static JsonNode other(JsonNode value) {
        JsonNodeFactory json = JsonNodeFactory.instance;
        return value.isBoolean()
                ? json.booleanNode(!value.booleanValue())
                : value.isNumber()
                        ? json.numberNode(value.decimalValue().add(BigDecimal.ONE))
                        : json.textNode(value.textValue() + "x");
    }

    private static Set<String> prefix(Set<String> prefixes, String text) {
        return prefixes.stream().map(prefix -> prefix + text).collect(Collectors.toCollection(TreeSet::new));
    }

    /** The record class that a type wraps. */
    private static Class<?> recordClass(Class<?> type) {
        return Stream.of(type.getDeclaredConstructors())
                .flatMap(constructor -> Stream.of(constructor.getParameterTypes()))
                .filter(Class::isRecord)
                .findAny()
                .orElseThrow(() -> new AssertionError(type + " wraps no record"));
    }

    /**
     * Takes one value after the other out of an answer, at every depth, and puts it back. Does the same with another
     * value in its place.
     *
     * @param path
     *            the path of the node, with a dot behind it unless it is empty
     * @param test
     *            gets the path of the value that is not there or not the same
     */
    private static void spoilEach(JsonNode node, String path, Consumer<String> test) {
        if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = array.get(i);
                if (item.isValueNode() && !item.isNull()) {
                    array.set(i, other(item));
                    test.accept(path.replaceAll("\\.$", ""));
                    array.set(i, item);
                }
                spoilEach(item, path, test);
            }
        } else if (node instanceof ObjectNode object) {
            List<String> keys = new ArrayList<>();
            object.fieldNames().forEachRemaining(keys::add);
            for (String key : keys) {
                JsonNode value = object.get(key);
                if (!value.isNull()) {
                    object.remove(key);
                    test.accept(path + key);
                    if (value.isValueNode()) {
                        object.set(key, other(value));
                        test.accept(path + key);
                    }
                    object.set(key, value);
                    spoilEach(value, path + key + ".", test);
                }
            }
        }
    }

    private static Instant time(String text) {
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Lists a record and the records that are at the same level in JSON, with or without those of its summaries. */
    private static List<Class<?>> withUnwrapped(Class<?> record, boolean summaries) {
        List<Class<?>> records = new ArrayList<>(List.of(record));
        for (RecordComponent component : record.getRecordComponents()) {
            if (component.getAccessor().isAnnotationPresent(JsonUnwrapped.class)
                    && (summaries || !component.getName().equals("summary"))) {
                records.addAll(withUnwrapped(component.getType(), summaries));
            }
        }
        return records;
    }

    /**
     * The mapping must not keep a reason for a key that no example has.
     *
     * @throws IOException
     *             if an example is missing
     */
    @Test
    public void everyReasonForExamplesIsNeeded() throws IOException {
        Set<String> unused = new TreeSet<>(REASONS.dropped.keySet());
        for (Example example : ALL) {
            unused.removeAll(new Replay(example, example.body(), example.body()).reasonsUsed);
        }
        assertThat(unused, empty());
    }

    /**
     * The library keeps every value of every example, or the mapping gives a reason.
     *
     * @throws IOException
     *             if an example is missing
     */
    @Test
    public void keepsEveryValue() throws IOException {
        assertThat(ALL, hasSize(greaterThan(150)));
        List<String> failures = new ArrayList<>();
        for (Example example : ALL) {
            Replay replay = new Replay(example, example.body(), example.body());
            if (!replay.problems.isEmpty()) {
                failures.add(replay.toString());
            }
        }
        assertThat("\n" + String.join("\n", failures), failures, empty());
    }

    /**
     * Checks this test: a read that keeps nothing must not pass.
     *
     * @throws IOException
     *             if an example is missing
     */
    @Test
    public void noticesAnEmptyAnswer() throws IOException {
        for (Example example : ALL) {
            JsonNode body = example.body();
            assertThat(example.name(), new Replay(example, body, emptied(body)).problems, not(empty()));
        }
    }

    /**
     * Checks this test: a read that loses or changes one value must not pass, wherever the value is. The exception is
     * {@code incomplete_results} of a search: the library takes a missing value for false.
     *
     * @throws IOException
     *             if an example is missing
     */
    @Test
    public void noticesEachSpoiledValue() throws IOException {
        List<String> unnoticed = new ArrayList<>();
        for (Example example : ALL) {
            JsonNode body = example.body();
            JsonNode sent = body.deepCopy();
            Set<String> leftOut = new Replay(example, body, body).pathsLeftOut;
            spoilEach(sent, "", path -> {
                boolean known = leftOut.stream().anyMatch(out -> (path + ".").startsWith(out + "."))
                        || path.equals("incomplete_results") && !body.path(path).booleanValue() && !sent.has(path);
                if (!known && new Replay(example, body, sent).problems.isEmpty()) {
                    unnoticed.add(example.name() + " (" + example.type() + "): " + path);
                }
            });
        }
        assertThat(String.join("\n", unnoticed), unnoticed, empty());
    }
}
