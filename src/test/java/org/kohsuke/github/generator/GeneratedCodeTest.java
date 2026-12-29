package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;
import org.kohsuke.github.GHLabel;
import org.kohsuke.github.GHPageQuery;
import org.kohsuke.github.GHQuery;
import org.kohsuke.github.GHSnapshot;
import org.kohsuke.github.GHTimelineItem;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.PagedIterableV2;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.function.InputStreamFunction;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks every generated getter against sample JSON, every generated setter against the name GitHub expects, and every
 * generated verb against the operation GitHub documents. The samples come from GitHub's description, so a new field in
 * the mapping needs no new test.
 */
public class GeneratedCodeTest {

    private static final class Answer extends GitHubConnectorResponse {
        private final String body;

        Answer(GitHubConnectorRequest request, String body) {
            super(request, body.isEmpty() ? 204 : 200, Map.of());
            this.body = body;
        }

        @Override
        protected InputStream rawBodyStream() {
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");

    /** Every login is "o", every repository is "r", and other keys have the value that {@link #argument} gives. */
    private static String address(String template) {
        return template.replace("collaborators/{username}", "collaborators/text")
                .replaceAll("\\{(owner|org|username)}", "o")
                .replace("{repo}", "r")
                .replace("{workflow_id}", "text") // a file name or an id, and the file name comes first
                .replaceAll("\\{\\w+_(number|id)}", "7")
                .replaceAll("\\{\\w+}", "text");
    }

    private static Object argument(Class<?> type) {
        if (type.isEnum()) {
            return type.getEnumConstants()[0];
        }
        byte[] text = "text".getBytes(StandardCharsets.UTF_8);
        InputStreamFunction<byte[]> reader = InputStream::readAllBytes;
        Map<Class<?>, Object> arguments = new HashMap<>();
        Consumer<Object> nothing = options -> {
        };
        arguments.put(boolean.class, true);
        arguments.put(Consumer.class, nothing);
        arguments.put(byte[].class, text);
        arguments.put(int.class, 7);
        arguments.put(long.class, 7L);
        arguments.put(InputStream.class, new ByteArrayInputStream(text));
        arguments.put(InputStreamFunction.class, reader);
        arguments.put(Instant.class, TIME);
        arguments.put(String.class, "text");
        arguments.put(String[].class, new String[]{ "a", "b" });
        return arguments.get(type);
    }

    /** Makes arguments. A lambda for options sets the first option, and its key goes into the list. */
    private static Object[] arguments(Method method, List<String> keys) {
        List<Object> arguments = new ArrayList<>();
        for (Class<?> type : method.getParameterTypes()) {
            Consumer<Object> fill = options -> {
                // GHPageQuery has only what it inherits
                Class<?> declaring = options instanceof GHPageQuery ? GHQuery.class : options.getClass();
                Method setter = publicMethods(declaring).stream()
                        .filter(m -> m.getParameterCount() > 0)
                        .findFirst()
                        .orElseThrow();
                set(options, setter);
                String text = options.toString();
                keys.add(text.substring(text.indexOf('{') + 1, text.indexOf('=')));
            };
            arguments.add(type == Consumer.class ? fill : argument(type));
        }
        if (method.getName().equals("close")) {
            keys.add("\"state\":\"closed\"");
        }
        return arguments.toArray();
    }

    private static Object call(Object target, Method method, Object... arguments) {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(method + " failed", e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void checkSpelling(Class<?> type, Method method, Object constant, JsonNode schema) throws Exception {
        Object options = type.getConstructor().newInstance();
        if (constant.toString().equals("UNKNOWN")) {
            assertThat(assertThrows(IllegalStateException.class, () -> call(options, method, constant)).getCause(),
                    instanceOf(IllegalArgumentException.class));
            return;
        }
        call(options, method, constant);
        String text = options.toString();
        ArrayNode allowed = (ArrayNode) schema.get("enum");
        List<String> values = new ArrayList<>();
        allowed.forEach(value -> values.add(value.asText()));
        if (constant.toString().equals("INTERNAL")) {
            values.add("internal"); // only GitHub Enterprise has it, and the description is for github.com
        }
        assertThat(method.toString(), text.substring(text.indexOf('=') + 1, text.length() - 1), in(values));
    }

    private static void checkValue(String getter, Object value, List<String> sent) {
        assertThat(getter, value, notNullValue());
        if (value instanceof byte[] bytes) {
            assertThat(getter, new String(bytes, StandardCharsets.UTF_8), equalTo("bytes"));
        } else if (value instanceof Collection<?> list) {
            assertThat(getter, list, hasSize(1));
            assertThrows(getter + " returns a list that cannot change",
                    UnsupportedOperationException.class,
                    list::clear);
            checkValue(getter, list.iterator().next(), sent);
        } else if (value instanceof Enum<?> constant) {
            assertThat(getter, constant.name(), anyOf(equalTo("UNKNOWN"), in(sent)));
        } else if (!value.getClass().getPackageName().equals(GHLabel.class.getPackageName())) {
            assertThat(getter, value.toString().toUpperCase(Locale.ROOT).replace('-', '_'), in(sent));
        }
    }

    private static void collect(JsonNode node, List<String> values) {
        if (node.isValueNode()) {
            values.add(node.asText().toUpperCase(Locale.ROOT).replace('-', '_'));
        }
        node.forEach(child -> collect(child, values));
    }

    private static Mapping.Collection collection(Mapping mapping, String simpleName) {
        return mapping.collections()
                .entrySet()
                .stream()
                .filter(entry -> simpleName(mapping, entry.getKey()).equals(simpleName))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /** Finds the value that each getter must return. */
    private static void expect(String key,
            Mapping.Field field,
            JsonNode schema,
            JsonNode value,
            Map<String, JsonNode> expected) {
        JsonNode item = schema.has("items") ? schema.get("items") : schema;
        if (field.doc() != null) {
            boolean yesOrNo = schema.path("type").asText().equals("boolean");
            expected.put(CodeGenerator.getterName(key, field, yesOrNo ? "Boolean" : ""), value);
        }
        if (field.present() != null) {
            expected.put(field.present().name(), JsonNodeFactory.instance.booleanNode(true));
        }
        if (field.fields() != null) {
            JsonNode object = value.isArray() ? value.get(0) : value;
            field.fields()
                    .forEach((name, child) -> expect(name,
                            child,
                            item.path("properties").get(name),
                            object.get(name),
                            expected));
        }
    }

    private static Map<String, Mapping.Field> fields(Mapping mapping, Mapping.Type type) {
        Map<String, Mapping.Field> fields = new TreeMap<>(type.fields());
        type.groups().forEach(group -> fields.putAll(mapping.groups().get(group)));
        return fields;
    }

    private static List<Method> getters(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.getParameterCount() == 0 && m.getName().matches("(get|is|has|can)[A-Z].*"))
                .toList();
    }

    private static boolean isNoun(Mapping mapping, Method method) {
        String type = method.getReturnType().getSimpleName();
        return Stream.concat(mapping.references().keySet().stream(), mapping.collections().keySet().stream())
                .anyMatch(name -> simpleName(mapping, name).equals(type));
    }

    private static Class<?> javaClass(Mapping mapping, String name) throws ClassNotFoundException {
        return Class.forName(GHLabel.class.getPackageName() + "." + mapping.temporaryNames().getOrDefault(name, name));
    }

    private static Mapping mapping() throws Exception {
        return Mapping.parse(Files.readString(Path.of("src/generator/mapping.yaml")));
    }

    /** Compares options the way that a caller's Mockito matcher does. */
    private static Object matches(Object options, Object others) throws Exception {
        return options.getClass().getMethod("matches", Consumer.class).invoke(options, others);
    }

    private static OpenApi openApi() throws Exception {
        return new OpenApi(new ObjectMapper().readTree(Path.of("src/generator/openapi.json").toFile()));
    }

    private static Map<String, String> operations(Mapping.Collection spec, boolean paged, boolean search) {
        Map<String, String> operations = new TreeMap<>();
        if (!search) {
            operations.put("items", spec.list().operation());
        }
        if (paged) {
            operations.put("query", spec.list().operation());
        }
        if (spec.create() != null) {
            operations.put(spec.create().verb(), spec.create().operation());
        }
        if (spec.add() != null) {
            operations.put("add", spec.add().operation());
        }
        if (spec.remove() != null) {
            operations.put("remove", spec.remove().operation());
        }
        return operations;
    }

    private static Map<String, String> operations(Mapping.Reference spec) {
        Map<String, String> operations = new TreeMap<>();
        if (spec.read() != null) {
            operations.put("read", spec.read());
            operations.put("readOptional", spec.read());
        }
        if (spec.exists() != null) {
            operations.put("exists", spec.exists());
        }
        if (spec.raw() != null) {
            operations.put("readRaw", spec.raw().operation());
        }
        if (spec.update() != null) {
            operations.put("update", spec.update());
        }
        if (spec.delete() != null) {
            operations.put("delete", spec.delete());
        }
        spec.actions()
                .forEach((name, action) -> operations.put(name,
                        action.operation() == null ? spec.update() : action.operation()));
        return operations;
    }

    private static List<Method> publicMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .sorted(Comparator.comparing(Method::toString))
                .toList();
    }

    /** Parts and items of a timeline need more than their own JSON, so they are made from their record. */
    private static Object read(Class<?> type, Mapping.Type spec, JsonNode json) throws Exception {
        if (!spec.isPart() && !GHTimelineItem.class.isAssignableFrom(type)) {
            return GitHub.getMappingObjectReader().forType(type).readValue(json.toString());
        }
        Class<?> record = Class.forName(CodeGenerator.RECORDS + "." + spec.record());
        Object data = GitHub.getMappingObjectReader().forType(record).readValue(json.toString());
        var constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        return constructor.getParameterCount() == 1
                ? constructor.newInstance(data)
                : constructor.newInstance(GitHub.offline(), data);
    }

    /** Makes a value for a field. References to other schemas become an empty object. */
    private static JsonNode sample(String name, JsonNode schema, Mapping.Field field) {
        JsonNodeFactory json = JsonNodeFactory.instance;
        if (schema.path("type").asText().equals("array")) {
            return json.arrayNode().add(sample(name, schema.get("items"), field));
        }
        if (field.fields() != null) {
            ObjectNode object = json.objectNode();
            field.fields()
                    .forEach((key, child) -> object.set(key,
                            sample(name + "-" + key, schema.path("properties").get(key), child)));
            return object;
        }
        if ("encoding".equals(name)) {
            return json.textNode("base64");
        }
        if ("bytes".equals(field.type())) {
            return json.binaryNode("bytes".getBytes(StandardCharsets.UTF_8));
        }
        if (field.type() != null && field.type().startsWith("GH")) {
            return json.objectNode();
        }
        if ("Instant".equals(field.type()) || schema.path("format").asText().equals("date-time")) {
            return json.textNode(TIME.toString());
        }
        if (schema.has("enum")) {
            return schema.get("enum").get(0);
        }
        return switch (schema.path("type").asText()) {
            case "boolean" -> json.booleanNode(true);
            case "integer" -> json.numberNode(name.hashCode() & 0xffff);
            case "string" -> json.textNode(name.equals("full_name")
                    ? "owner/name"
                    : name.endsWith("url") ? "https://api.github.com/repos/owner/name/" + name + "/1" : "text-" + name);
            default -> json.objectNode();
        };
    }

    /** Calls a setter for one value, for a key and a value, or for the parts of an object. */
    private static void set(Object options, Method setter) {
        call(options, setter, Arrays.stream(setter.getParameterTypes()).map(type -> argument(type)).toArray());
    }

    private static String simpleName(Mapping mapping, String name) {
        return mapping.temporaryNames().getOrDefault(name, name);
    }

    /**
     * Every getter returns the value that GitHub sent, and null when GitHub sent nothing.
     *
     * @throws Exception
     *             if a class is missing
     */
    @Test
    public void getters() throws Exception {
        Mapping mapping = mapping();
        OpenApi openApi = openApi();
        for (Map.Entry<String, Mapping.Type> entry : mapping.types().entrySet()) {
            Class<?> type = javaClass(mapping, entry.getKey());
            Map<String, JsonNode> schema = openApi.fields(entry.getValue().schemas().get(0));
            Map<String, Mapping.Field> fields = fields(mapping, entry.getValue());
            ObjectNode json = JsonNodeFactory.instance.objectNode();
            fields.forEach((key, field) -> json.set(key, sample(key, schema.get(key), field)));
            List<Method> getters = getters(type).stream()
                    .filter(m -> entry.getValue().event() == null
                            || !Set.of("getAction", "getEventName").contains(m.getName()))
                    .toList();
            Map<String, JsonNode> expected = new TreeMap<>();
            fields.forEach((key, field) -> expect(key, field, schema.get(key), json.get(key), expected));
            Set<String> wrapped = entry.getValue()
                    .wraps()
                    .entrySet()
                    .stream()
                    .map(field -> CodeGenerator.getterName(field.getKey(), field.getValue(), ""))
                    .collect(Collectors.toSet());
            wrapped.forEach(getter -> expected.put(getter, json));
            for (Mapping.Field field : entry.getValue().wraps().values()) {
                Mapping.Type other = mapping.types().get(field.type());
                Map<String, JsonNode> schemas = openApi.fields(other.schemas().get(0));
                fields(mapping, other).forEach((key, inner) -> json.set(key, sample(key, schemas.get(key), inner)));
            }
            assertThat(type.getName(),
                    getters.stream().map(Method::getName).collect(Collectors.toCollection(TreeSet::new)),
                    equalTo(expected.keySet()));

            Object full = read(type, entry.getValue(), json);
            Object empty = read(type, entry.getValue(), JsonNodeFactory.instance.objectNode());
            if (full instanceof GHSnapshot snapshot) {
                assertThat(type.getName(),
                        snapshot.sameContent((GHSnapshot) read(type, entry.getValue(), json)),
                        is(true));
                assertThat(type.getName(), snapshot.sameContent((GHSnapshot) empty), is(false));
            }
            for (Method getter : getters) {
                List<String> sent = new ArrayList<>();
                collect(expected.get(getter.getName()), sent);
                checkValue(getter.toString(), call(full, getter), sent);
                if (wrapped.contains(getter.getName())) {
                    continue; // its own fields are missing, and it is there
                }
                assertThat(getter.toString(),
                        call(empty, getter),
                        getter.getReturnType() == boolean.class ? equalTo(false) : nullValue());
            }
        }
    }

    /**
     * Every setter sends one value under the name, and in the spelling, that GitHub documents.
     *
     * @throws Exception
     *             if a class is missing
     */
    @Test
    public void setters() throws Exception {
        Mapping mapping = mapping();
        OpenApi openApi = openApi();
        for (Map.Entry<String, Mapping.Options> entry : mapping.options().entrySet()) {
            Class<?> type = javaClass(mapping, entry.getKey());
            Map<String, JsonNode> values = openApi.values(entry.getValue().operations().get(0),
                    entry.getValue().path());
            List<String> sent = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || !Modifier.isPublic(method.getModifiers())) {
                    continue;
                }
                Object options = type.getConstructor().newInstance();
                boolean clear = method.getParameterCount() == 0;
                set(options, method);
                assertThat(method.toString(), matches(options, options), is(true));
                assertThat(method.toString(), matches(options, type.getConstructor().newInstance()), is(false));
                String text = options.toString();
                String name = text.substring(text.indexOf('{') + 1, text.indexOf('='));
                assertThat(method.toString(), values, hasKey(name));
                assertThat(method.toString(), text.endsWith("=null}"), is(clear));
                sent.add(name);
                Class<?> parameter = clear ? void.class : method.getParameterTypes()[0];
                if (parameter.isEnum()) {
                    for (Object constant : parameter.getEnumConstants()) {
                        checkSpelling(type, method, constant, values.get(name));
                    }
                }
            }
            assertThat(type.getName(), sent, hasItems(entry.getValue().values().keySet().toArray(new String[0])));
        }
    }

    /**
     * Every verb sends one request, to the address and with the HTTP method that GitHub documents, and it sends the
     * arguments and the options. Every noun sends none.
     *
     * @throws Exception
     *             if a class is missing
     */
    @Test
    public void verbs() throws Exception {
        Mapping mapping = mapping();
        OpenApi openApi = openApi();
        List<GitHubConnectorRequest> requests = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        String[] answer = { "" };
        GitHub gitHub = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            requests.add(request);
            bodies.add(request.hasBody() ? new String(request.body().readAllBytes(), StandardCharsets.UTF_8) : "");
            return new Answer(request, answer[0]);
        }).build();

        Map<String, Object> targets = new TreeMap<>();
        Deque<Object> open = new ArrayDeque<>(List.of(gitHub.user("o"),
                gitHub.myself(),
                gitHub.organization("o"),
                gitHub.repository("o/r"),
                gitHub.search().code(),
                gitHub.search().issues()));
        while (!open.isEmpty()) {
            Object target = open.pop();
            if (targets.putIfAbsent(target.getClass().getSimpleName(), target) != null) {
                continue;
            }
            for (Method noun : publicMethods(target.getClass())) {
                if (isNoun(mapping, noun)) {
                    open.add(call(target,
                            noun,
                            Arrays.stream(noun.getParameterTypes()).map(type -> argument(type)).toArray()));
                }
            }
        }
        assertThat("nouns send no request", requests, empty());

        Map<String, Map<String, String>> operations = new TreeMap<>();
        mapping.references().forEach((name, spec) -> operations.put(simpleName(mapping, name), operations(spec)));
        mapping.collections().forEach((name, spec) -> {
            OpenApi.Operation list = openApi.operation(spec.list().operation());
            operations.put(simpleName(mapping, name), operations(spec, list.paging() != null, list.search()));
        });
        assertThat("every reference and collection can be reached", targets.keySet(), equalTo(operations.keySet()));

        for (Map.Entry<String, Object> target : targets.entrySet()) {
            Set<String> called = new TreeSet<>();
            for (Method verb : publicMethods(target.getValue().getClass())) {
                if (isNoun(mapping, verb)) {
                    continue;
                }
                String id = operations.get(target.getKey()).get(verb.getName());
                assertThat(verb + " is in the mapping", id, notNullValue());
                OpenApi.Operation operation = openApi.operation(id);
                requests.clear();
                bodies.clear();
                boolean list = operation.list() || List.of("items", "query").contains(verb.getName());
                answer[0] = verb.getReturnType() == void.class
                        ? ""
                        : operation.itemsKey() != null
                                ? "{\"total_count\":0,\"" + operation.itemsKey() + "\":[]}"
                                : list ? "[]" : "{}";

                List<String> keys = new ArrayList<>();
                Object result = call(target.getValue(), verb, arguments(verb, keys));
                if (result instanceof PagedIterableV2<?>) {
                    Iterable<?> items = (Iterable<?>) result;
                    assertThat(verb + " waits for the first item", requests, empty());
                    assertThat(items.iterator().hasNext(), is(false));
                }

                assertThat(verb.toString(), requests, hasSize(1));
                Mapping.Collection collection = collection(mapping, target.getKey());
                Mapping.Create create = collection != null && collection.create() != null
                        && collection.create().verb().equals(verb.getName()) ? collection.create() : null;
                String path = create != null && create.key() != null
                        ? address(openApi.operation(collection.list().operation()).path()) + "/text"
                        : address(operation.path());
                assertThat(verb.toString(),
                        requests.get(0).method().toLowerCase(Locale.ROOT) + " " + requests.get(0).url().getPath(),
                        equalTo(operation.method() + " " + path));
                String sent = requests.get(0).url().getQuery() + bodies.get(0);
                if (List.of(verb.getParameterTypes()).contains(Consumer.class)) {
                    assertThat(verb + " uses the options", keys, not(empty()));
                }
                keys.forEach(key -> assertThat(verb.toString(), sent, containsString(key)));
                if (create != null) {
                    for (String param : create.params().keySet()) {
                        String name = param.substring(param.indexOf(' ') + 1);
                        String value = param.startsWith("byte[] ") ? "dGV4dA==" : "text";
                        assertThat(verb.toString(),
                                sent,
                                containsString(
                                        create.upload() ? name + "=" + value : "\"" + name + "\":\"" + value + "\""));
                    }
                } else if (verb.getName().equals("add")) {
                    assertThat(sent, containsString("\"" + collection.add().key() + "\":[\"a\",\"b\"]"));
                }
                called.add(verb.getName());
            }
            assertThat(target.getKey(), called, equalTo(operations.get(target.getKey()).keySet()));
        }
    }
}
