package org.kohsuke.github.generator;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;
import org.kohsuke.github.v2.GHLabel;
import org.kohsuke.github.v2.GHPageQuery;
import org.kohsuke.github.v2.GHQuery;
import org.kohsuke.github.v2.GHRepositoryReference;
import org.kohsuke.github.v2.GHSnapshot;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;
import org.kohsuke.github.v2.InputStreamFunction;
import org.kohsuke.github.v2.PagedIterable;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import javax.annotation.CheckForNull;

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

    /** Marks a class that we call again below another parent. */
    private static final String ELSEWHERE = " elsewhere ";

    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");

    /** Gets the actions of a reference, a collection or a type. */
    private static Map<String, Mapping.Action> actions(Mapping mapping, String type) {
        if (mapping.references().containsKey(type)) {
            return mapping.references().get(type).actions();
        }
        return mapping.collections().containsKey(type)
                ? mapping.collections().get(type).actions()
                : mapping.types().get(type).actions();
    }

    /**
     * The first name in an address is "o", and its repository is "r". Other keys have the value that {@link #argument}
     * gives, also if one key is an owner with a repository.
     */
    private static String address(String template) {
        return template.replaceFirst("^/(users|orgs)/\\{\\w+}", "/$1/o")
                .replaceFirst("^/(repos|user/starred)/\\{owner}/\\{repo}", "/$1/o/r")
                .replace("{owner}/{repo}", "text")
                .replace("{basehead}", "text...text")
                .replace("{workflow_id}", "text") // a file name or an id, and the file name comes first
                .replace("{gist_id}", "text") // the only id that is no number
                .replaceAll("\\{\\w+_(number|id)}", "7")
                .replaceAll("\\{\\w+}", "text");
    }

    /** Gets the operations that do the same below another parent. */
    private static List<String> also(Mapping mapping, String type) {
        return mapping.references().containsKey(type)
                ? mapping.references().get(type).also()
                : mapping.collections().get(type).also();
    }

    private static Object argument(Class<?> type) {
        if (type.isEnum()) {
            return type.getEnumConstants()[0];
        }
        if (type.isArray() && type.getComponentType().isEnum()) {
            return type.getComponentType().getEnumConstants();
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
        arguments.put(long[].class, new long[]{ 7 });
        arguments.put(InputStream.class, new ByteArrayInputStream(text));
        arguments.put(InputStreamFunction.class, reader);
        arguments.put(GHRepositoryReference.class, GitHub.offline().repository("o/r"));
        arguments.put(Instant.class, TIME);
        arguments.put(Object.class, "text");
        arguments.put(Map.class, Map.of("text", "text"));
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

    /**
     * Each argument that can be null has a message with the name of the method, and of the method to remove the value.
     */
    private static void checkNull(Class<?> type, Method method) throws Exception {
        for (int i = 0; i < method.getParameterCount(); i++) {
            if (method.getParameterTypes()[i].isPrimitive()) {
                continue;
            }
            Object[] arguments = arguments(method, new ArrayList<>());
            arguments[i] = null;
            Object options = type.getConstructor().newInstance();
            Throwable cause = assertThrows(method.toString(),
                    IllegalStateException.class,
                    () -> call(options, method, arguments)).getCause();
            assertThat(method.toString(), cause, instanceOf(NullPointerException.class));
            assertThat(cause.getMessage(), startsWith(method.getName() + "() does not accept null as "));
            String clear = "clear" + method.getName().substring(0, 1).toUpperCase(Locale.ROOT)
                    + method.getName().substring(1);
            boolean clears = Stream.of(type.getMethods())
                    .anyMatch(m -> m.getName().equals(clear) && m.getParameterCount() == 0);
            assertThat(cause.getMessage(), cause.getMessage().contains("call " + clear + "()"), is(clears));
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
        } else if (value instanceof Boolean && sent.contains("1")) {
            assertThat(getter, value, is(true));
        } else if (value instanceof Map<?, ?> map) {
            assertThrows(getter + " returns a map that cannot change", UnsupportedOperationException.class, map::clear);
            checkValue(getter, map.get("key"), sent);
        } else if (value instanceof Enum<?> constant) {
            boolean undocumented = sent.stream().anyMatch(text -> text.startsWith("TEXT_"));
            assertThat(getter, constant.name(), undocumented ? equalTo("UNKNOWN") : in(sent));
        } else if (!value.getClass().getPackageName().equals(GHLabel.class.getPackageName())) {
            assertThat(getter, value.toString().toUpperCase(Locale.ROOT).replace('-', '_'), in(sent));
        }
    }

    /** Finds the classes in a directory. */
    private static List<Class<?>> classes(Path directory, String below) throws Exception {
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                String name = file.getFileName().toString().replace(".java", "");
                if (!name.equals("package-info")) {
                    classes.add(Class.forName(GHLabel.class.getPackageName() + below + "." + name));
                }
            }
        }
        return classes;
    }

    private static void collect(JsonNode node, List<String> values) {
        if (node.isValueNode()) {
            values.add(node.asText()); // a getter for the text of an enum returns +1 as it is
            values.add(node.asText().replace("+1", "plus_one").toUpperCase(Locale.ROOT).replace('-', '_'));
        }
        node.forEach(child -> collect(child, values));
    }

    private static Mapping.Collection collection(Mapping mapping, String simpleName) {
        return mapping.collections()
                .entrySet()
                .stream()
                .filter(entry -> entry.getKey().equals(simpleName))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /**
     * Parts and items of a list with several types need more than their own JSON, so they are made from their record.
     */
    /** The data of a snapshot as JSON, which leaves out the address. */
    private static String data(Object snapshot) throws Exception {
        return GitHub.getMappingObjectWriter(ObjectWriter.class).writeValueAsString(snapshot);
    }

    /** Finds the enum that a getter returns, alone or in a list. */
    private static Class<?> enumOf(Method getter) {
        Type type = getter.getGenericReturnType() instanceof ParameterizedType list
                ? list.getActualTypeArguments()[0]
                : getter.getReturnType();
        return type instanceof Class<?> result && result.isEnum() ? result : null;
    }

    /** Finds the value that each getter must return. */
    private static void expect(String key,
            Mapping.Field field,
            JsonNode schema,
            JsonNode value,
            Map<String, JsonNode> expected) {
        JsonNode item = schema.has("items") ? schema.get("items") : schema;
        if (field.doc() != null) {
            boolean yesOrNo = "Boolean".equals(field.type()) || schema.path("type").asText().equals("boolean");
            String getter = CodeGenerator.getterName(key, field, yesOrNo ? "Boolean" : "");
            expected.put(getter, value);
            if (field.enumName() != null) {
                expected.put(getter + "String", value);
            }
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
                .anyMatch(name -> name.equals(type));
    }

    /** Tells whether a list holds several types, and Jackson chooses one by a value that each has to have. */
    private static boolean isOneOfSeveral(Class<?> type) {
        return type != null && (type.isAnnotationPresent(JsonTypeInfo.class) || isOneOfSeveral(type.getSuperclass()));
    }

    private static Class<?> javaClass(String name) throws ClassNotFoundException {
        return Class.forName(GHLabel.class.getPackageName() + "." + name);
    }

    private static Mapping mapping() throws Exception {
        return Mapping.read(CodeGenerator.MAPPING);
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
        if (spec.list() != null && !search) {
            operations.put("items", spec.list().operation());
        }
        if (paged) {
            operations.put("query", spec.list().operation());
        }
        spec.actions().forEach((key, action) -> operations.put(action.method(key), action.operation()));
        if (spec.create() != null) {
            operations.put(spec.create().verb(), spec.create().operation());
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
        if (spec.check() != null) {
            operations.put("check", spec.check());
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
                .forEach((key, action) -> operations.put(action.method(key),
                        action.operation() == null ? spec.update() : action.operation()));
        return operations;
    }

    /**
     * Finds the action that a method belongs to, if the collection has another verb of that name. The types of the
     * parameters tell them apart.
     */
    @CheckForNull
    private static Mapping.Action overload(Mapping mapping, String type, Method verb) {
        List<String> given = Arrays.stream(verb.getParameterTypes())
                .filter(parameter -> parameter != Consumer.class)
                .map(Class::getSimpleName)
                .toList();
        return actions(mapping, type).entrySet()
                .stream()
                .filter(action -> !action.getKey().equals(verb.getName())
                        && action.getValue().method(action.getKey()).equals(verb.getName()))
                .map(Map.Entry::getValue)
                .filter(action -> given
                        .equals(VerbGenerator.params(action.params()).stream().map(VerbGenerator.Param::type).toList()))
                .findFirst()
                .orElse(null);
    }

    private static List<Method> publicMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .sorted(Comparator.comparing(Method::toString))
                .toList();
    }

    private static Object read(Class<?> type, Mapping.Type spec, JsonNode json) throws Exception {
        if (!spec.isPart() && !isOneOfSeveral(type)) {
            return GitHub.getMappingObjectReader(ObjectReader.class).forType(type).readValue(json.toString());
        }
        Class<?> record = Class.forName(CodeGenerator.RECORDS + "." + spec.record());
        JsonNode sent = spec.row() ? row(spec, json) : json;
        Object data = GitHub.getMappingObjectReader(ObjectReader.class).forType(record).readValue(sent.toString());
        var constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        return constructor.getParameterCount() == 1
                ? constructor.newInstance(data)
                : constructor.newInstance(GitHub.offline(), data);
    }

    /** GitHub sends some objects as a list of values. */
    private static JsonNode row(Mapping.Type type, JsonNode json) {
        ArrayNode row = JsonNodeFactory.instance.arrayNode();
        type.fields().keySet().stream().filter(json::has).forEach(field -> row.add(json.get(field)));
        return row;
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
        if ("map".equals(field.type())) {
            return json.objectNode().put("key", "value");
        }
        if (schema.path("additionalProperties").isObject() || "JSON".equals(field.type())) {
            return json.objectNode().set("key", json.objectNode());
        }
        if ("Long".equals(field.type())) {
            return json.textNode("7"); // GitHub writes some ids as text
        }
        if ("encoding".equals(name)) {
            return json.textNode("base64");
        }
        if ("Boolean".equals(field.type())) {
            return json.textNode("1");
        }
        if ("bytes".equals(field.type())) {
            return json.binaryNode("bytes".getBytes(StandardCharsets.UTF_8));
        }
        if ("Object".equals(field.type())) {
            return json.textNode("text-" + name);
        }
        if (field.type() != null && field.type().startsWith("GH")) {
            return json.objectNode();
        }
        if ("Instant".equals(field.type()) || schema.path("format").asText().equals("date-time")) {
            return json.textNode(TIME.toString());
        }
        if (schema.has("enum")) {
            return StreamSupport.stream(schema.get("enum").spliterator(), false)
                    .filter(value -> value.asText().matches(".*[a-z]-[a-z].*"))
                    .findFirst()
                    .orElse(schema.get("enum").get(0));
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

    /** Gets the JSON for the value that {@link #argument} gives. */
    private static String sentValue(Mapping mapping, String type) {
        return switch (type) {
            case "", "String" -> "\"text\"";
            case "byte[]" -> "\"dGV4dA==\"";
            case "int", "long" -> "7";
            default ->
                "\"" + new TreeSet<>(mapping.enums().get(type).values().keySet()).first().toLowerCase(Locale.ROOT)
                        + "\"";
        };
    }

    /** Calls a setter for one value, for a key and a value, or for the parts of an object. */
    private static void set(Object options, Method setter) {
        call(options, setter, Arrays.stream(setter.getParameterTypes()).map(type -> argument(type)).toArray());
    }

    /** Gets the name that the thing has in each address, such as {@code hooks}. */
    private static String thing(Mapping mapping, OpenApi openApi, String type) {
        List<String> operations = mapping.references().containsKey(type)
                ? mapping.references().get(type).operations()
                : mapping.collections().get(type).operations();
        return openApi.operation(operations.get(0)).thing();
    }

    /**
     * A caller can see what GitHub sent for every enum, also for a value that this version does not know. A payload has
     * {@code getActionName} for its action. The records hold the text and never the enum.
     *
     * @throws Exception
     *             if a class is missing
     */
    @Test
    public void everyEnumHasItsText() throws Exception {
        int found = 0;
        for (Class<?> type : classes(CodeGenerator.SOURCES, "")) {
            for (Method getter : getters(type)) {
                Class<?> constants = enumOf(getter);
                if (constants == null || getter.isSynthetic()) {
                    continue;
                }
                assertThat(getter.toString(), Arrays.toString(constants.getEnumConstants()), containsString("UNKNOWN"));
                String name = getter.getName().equals("getAction") ? "getActionName" : getter.getName() + "String";
                Method text = type.getMethod(name);
                assertThat(text.toString(),
                        text.getGenericReturnType().getTypeName(),
                        is(getter.getGenericReturnType()
                                .getTypeName()
                                .replace(constants.getTypeName(), "java.lang.String")));
                assertThat(text.toString(), text.isAnnotationPresent(CheckForNull.class), is(true));
                found++;
            }
        }
        assertThat(found, greaterThan(100));
        for (Class<?> type : classes(CodeGenerator.SOURCES.resolve("internal/records"), ".internal.records")) {
            for (Class<?> record : Stream.concat(Stream.of(type), Arrays.stream(type.getDeclaredClasses())).toList()) {
                assertThat(record.getName(), record.isRecord(), is(true));
                for (Method component : record.getDeclaredMethods()) {
                    assertThat(component.toString(), enumOf(component), nullValue());
                }
            }
        }
    }

    /**
     * A public class is a promise to callers. The mapping lists the generated ones, and this test lists the others. If
     * it fails, the new class belongs in the API and in this list, or it should not be public.
     *
     * @throws IOException
     *             if a source file cannot be read
     */
    @Test
    public void everyOtherPublicClassIsIntended() throws IOException {
        List<String> written = new ArrayList<>();
        try (Stream<Path> files = Files.list(CodeGenerator.SOURCES)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                String name = file.getFileName().toString();
                String source = Files.readString(file);
                if (!source.startsWith("// Generated") && Pattern.compile("(?m)^public ").matcher(source).find()) {
                    written.add(name.replace(".java", ""));
                }
            }
        }
        assertThat(written,
                containsInAnyOrder("CountedQuery",
                        "GHCollection",
                        "GHCounted",
                        "GHCountedCollection",
                        "GHException",
                        "GHIssueOrPullRequest",
                        "GHLanguage",
                        "GHNotFoundException",
                        "GHNotificationUpdates",
                        "GHNumberedCollection",
                        "GHOptions",
                        "GHPage",
                        "GHPageQuery",
                        "GHPages",
                        "GHPending",
                        "GHPendingFork",
                        "GHPollStrategy",
                        "GHPullRequestAutoMergeOptions",
                        "GHQuery",
                        "GHReference",
                        "GHRepositoryByIdReference",
                        "GHSearch",
                        "GHSearchPage",
                        "GHSearchPages",
                        "GHSearchResults",
                        "GHSnapshot",
                        "GHTimeoutException",
                        "GHWebhookDelivery",
                        "GitHub",
                        "GitHubAbuseLimitHandler",
                        "GitHubBuilder",
                        "GitHubRateLimitHandler",
                        "HttpException",
                        "InputStreamFunction",
                        "NumberedQuery",
                        "PagedIterable",
                        "PagedQuery",
                        "RateLimitChecker",
                        "RateLimitTarget"));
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
            Class<?> type = javaClass(entry.getKey());
            Map<String, JsonNode> schema = openApi.allFields(entry.getValue());
            Map<String, Mapping.Field> fields = fields(mapping, entry.getValue());
            ObjectNode json = JsonNodeFactory.instance.objectNode();
            fields.forEach((key, field) -> json.set(key, sample(key, schema.get(key), field)));
            List<Method> getters = getters(type).stream()
                    .filter(m -> entry.getValue().event() == null
                            || !Set.of("getAction", "getEventName").contains(m.getName()))
                    .filter(m -> !entry.getValue().actions().containsKey(m.getName())) // an expression is no field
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
                assertThat(type.getName(), data(snapshot), is(data(read(type, entry.getValue(), json))));
                assertThat(type.getName(), data(snapshot).equals(data(empty)), is(json.isEmpty()));
            }
            for (Method getter : getters) {
                List<String> sent = new ArrayList<>();
                collect(expected.get(getter.getName()), sent);
                Object value = call(full, getter);
                if (value instanceof String && expected.get(getter.getName()).isObject()) {
                    sent.add(expected.get(getter.getName()).toString().toUpperCase(Locale.ROOT)); // the JSON itself
                }
                checkValue(getter.toString(), value, sent);
                if (expected.containsKey(getter.getName().replaceFirst("String$", ""))
                        && getter.getName().endsWith("String")) {
                    JsonNode text = new ObjectMapper().valueToTree(value);
                    assertThat(getter.toString(), text, equalTo(expected.get(getter.getName())));
                }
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
            Class<?> type = javaClass(entry.getKey());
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
                String inside = text.replaceFirst("^\\w+\\{(\\w+)=\\{(\\w+)=.*", "$1.$2");
                if (entry.getValue().values().containsKey(inside)) {
                    name = inside;
                }
                Mapping.Value value = entry.getValue().values().get(name);
                String cleared = value != null && value.emptyText() ? "=}" : "=null}";
                assertThat(method.toString(), text.endsWith(cleared), is(clear));
                sent.add(name);
                checkNull(type, method);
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
        Deque<Object> open = new ArrayDeque<>(List.of(gitHub.app(),
                gitHub.app("text"),
                gitHub.appManifest("text"),
                gitHub.installation(),
                gitHub.license("text"),
                gitHub.licenses(),
                gitHub.markdown(),
                gitHub.marketplace(),
                gitHub.meta(),
                gitHub.rateLimit(),
                gitHub.user("o"),
                gitHub.users(),
                gitHub.myself(),
                gitHub.organization("o"),
                gitHub.organizations(),
                gitHub.publicRepositories(),
                gitHub.repository("o/r"),
                gitHub.events(),
                gitHub.gist("text"),
                gitHub.notification(7),
                gitHub.notifications(),
                gitHub.search().code(),
                gitHub.search().commits(),
                gitHub.search().issues(),
                gitHub.search().repositories(),
                gitHub.search().users()));
        while (!open.isEmpty()) {
            Object target = open.pop();
            String tested = target.getClass().getSimpleName();
            if (targets.containsKey(tested)) {
                if (also(mapping, tested).isEmpty()) {
                    continue;
                }
                tested += ELSEWHERE + targets.size();
            }
            targets.put(tested, target);
            // a noun without a key can have the address of a default, which GitHub does not list
            List<Method> withKeyFirst = publicMethods(target.getClass()).stream()
                    .sorted(Comparator.comparing(Method::getParameterCount).reversed())
                    .toList();
            for (Method noun : withKeyFirst) {
                if (isNoun(mapping, noun)) {
                    open.add(call(target,
                            noun,
                            Arrays.stream(noun.getParameterTypes()).map(type -> argument(type)).toArray()));
                }
            }
        }
        assertThat("nouns send no request", requests, empty());

        Map<String, Map<String, String>> operations = new TreeMap<>();
        mapping.references().forEach((name, spec) -> operations.put(name, operations(spec)));
        mapping.collections().forEach((name, spec) -> {
            OpenApi.Operation list = openApi.operation(spec.operation());
            operations.put(name, operations(spec, spec.list() != null && list.paging() != null, list.search()));
        });
        assertThat("every reference and collection can be reached",
                targets.keySet().stream().filter(name -> !name.contains(ELSEWHERE)).collect(Collectors.toSet()),
                equalTo(operations.keySet()));

        Set<String> elsewhere = new TreeSet<>();
        for (Map.Entry<String, Object> target : targets.entrySet()) {
            String tested = target.getKey().replaceFirst(ELSEWHERE + ".*", "");
            Set<String> called = new TreeSet<>();
            Set<String> ids = new TreeSet<>();
            for (Method verb : publicMethods(target.getValue().getClass())) {
                if (isNoun(mapping, verb)) {
                    continue;
                }
                Mapping.Action overload = overload(mapping, tested, verb);
                String id = overload == null ? operations.get(tested).get(verb.getName()) : overload.operation();
                assertThat(verb + " is in the mapping", id, notNullValue());
                ids.add(id);
                OpenApi.Operation operation = openApi.operation(id);
                requests.clear();
                bodies.clear();
                Mapping.Collection collection = collection(mapping, tested);
                boolean list = operation.list() || collection != null && collection.list() != null
                        && List.of("items", "query").contains(verb.getName());
                Mapping.Within within = collection == null || collection.list() == null
                        ? null
                        : collection.list().within();
                answer[0] = within != null
                        ? "{\"" + within.items() + "\":[]}"
                        : verb.getReturnType() == void.class
                                ? ""
                                : operation.itemsKey() != null
                                        ? "{\"total_count\":0,\"" + operation.itemsKey() + "\":[]}"
                                        : list ? "[]" : "{}";

                List<String> keys = new ArrayList<>();
                Object result = call(target.getValue(), verb, arguments(verb, keys));
                if (result instanceof PagedIterable<?>) {
                    Iterable<?> items = (Iterable<?>) result;
                    assertThat(verb + " waits for the first item", requests, empty());
                    assertThat(items.iterator().hasNext(), is(false));
                }

                assertThat(verb.toString(), requests, hasSize(1));
                Mapping.Create create = overload == null && collection != null && collection.create() != null
                        && collection.create().verb().equals(verb.getName()) ? collection.create() : null;
                String path = address(operation.path());
                if (create != null && openApi.operation(collection.operation()).path().equals(operation.path())
                        && create.key() != null) {
                    path += "/text"; // the new object is below the target, and GitHub has one name for both
                }
                Mapping.Reference reference = mapping.references().get(target.getKey());
                if (verb.getName().equals("readRaw") && reference.raw().child() != null) {
                    path = path.replaceFirst("text$", reference.raw().child());
                }
                String line = requests.get(0).method().toLowerCase(Locale.ROOT) + " " + requests.get(0).url().getPath();
                Optional<String> other = also(mapping, tested).stream()
                        .filter(also -> (operations.get(tested).values().stream().distinct().count() == 1
                                || openApi.operation(also)
                                        .task(thing(mapping, openApi, tested))
                                        .equals(operation.task(thing(mapping, openApi, tested))))
                                && line.equals(operation.method() + " " + address(openApi.operation(also).path())))
                        .findFirst();
                if (other.isPresent()) {
                    elsewhere.add(other.get());
                } else {
                    assertThat(verb.toString(), line, equalTo(operation.method() + " " + path));
                }
                String sent = requests.get(0).url().getQuery() + bodies.get(0);
                if (List.of(verb.getParameterTypes()).contains(Consumer.class)) {
                    assertThat(verb + " uses the options", keys, not(empty()));
                }
                keys.forEach(key -> assertThat(verb.toString(), sent, containsString(key)));
                if (create != null) {
                    for (String param : create.params().keySet()) {
                        String name = param.replaceFirst(".*[ .]", "");
                        if (create.sends().containsKey(name)) {
                            assertThat(verb.toString(), sent, containsString("\"" + name + "\":"));
                            continue; // its form differs from the argument
                        }
                        String value = sentValue(mapping, param.substring(0, param.lastIndexOf(' ') + 1).strip());
                        assertThat(verb.toString(),
                                sent,
                                containsString(create.upload()
                                        ? name + "=" + value.replace("\"", "")
                                        : "\"" + name + "\":" + value));
                    }
                }
                Mapping.Action action = actions(mapping, tested).get(verb.getName());
                if (action != null && verb.isVarArgs()) { // one name can have a form with options too
                    VerbGenerator.params(action.params())
                            .stream()
                            .filter(param -> param.type().equals("String..."))
                            .forEach(param -> assertThat(verb.toString(),
                                    sent,
                                    containsString("\"" + param.json() + "\":[\"a\",\"b\"]")));
                }
                called.add(verb.getName());
            }
            assertThat(target.getKey(), called, equalTo(operations.get(tested).keySet()));
            Collection<Mapping.Action> actions = actions(mapping, tested).values();
            assertThat(target.getKey() + " reaches the operation of each action",
                    ids,
                    hasItems(actions.stream()
                            .map(Mapping.Action::operation)
                            .filter(Objects::nonNull)
                            .toArray(String[]::new)));
        }
        assertThat("every verb works below each parent",
                elsewhere,
                equalTo(operations.keySet()
                        .stream()
                        .flatMap(name -> also(mapping, name).stream())
                        .collect(Collectors.toCollection(TreeSet::new))));
    }
}
