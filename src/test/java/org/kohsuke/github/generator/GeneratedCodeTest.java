package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;
import org.kohsuke.github.GHLabel;
import org.kohsuke.github.GitHub;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks every generated getter against sample JSON, and every generated setter against the name GitHub expects. The
 * samples come from GitHub's description, so a new field in the mapping needs no new test.
 */
public class GeneratedCodeTest {

    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");

    private static Object argument(Class<?> type) {
        if (type.isEnum()) {
            return type.getEnumConstants()[0];
        }
        return Map
                .<Class<?>, Object>of(boolean.class,
                        true,
                        int.class,
                        7,
                        long.class,
                        7L,
                        String.class,
                        "text",
                        String[].class,
                        new String[]{ "a", "b" },
                        Instant.class,
                        TIME)
                .get(type);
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
        if (value instanceof Collection<?> list) {
            assertThat(getter, list, hasSize(1));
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

    private static Class<?> javaClass(Mapping mapping, String name) throws ClassNotFoundException {
        return Class.forName(GHLabel.class.getPackageName() + "." + mapping.temporaryNames().getOrDefault(name, name));
    }

    private static Mapping mapping() throws Exception {
        return Mapping.parse(Files.readString(Path.of("src/generator/mapping.yaml")));
    }

    private static OpenApi openApi() throws Exception {
        return new OpenApi(new ObjectMapper().readTree(Path.of("src/generator/openapi.json").toFile()));
    }

    /** Parts of other objects have no JSON constructor, so they are made from their record. */
    private static Object read(Class<?> type, Mapping.Type spec, JsonNode json) throws Exception {
        if (!spec.isPart()) {
            return GitHub.getMappingObjectReader().forType(type).readValue(json.toString());
        }
        Class<?> record = Class.forName(GHLabel.class.getPackageName() + "." + spec.record());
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

    /** Every getter returns the value that GitHub sent, and null when GitHub sent nothing. */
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
            List<Method> getters = getters(type);
            Map<String, JsonNode> expected = new TreeMap<>();
            fields.forEach((key, field) -> expect(key, field, schema.get(key), json.get(key), expected));
            assertThat(type.getName(),
                    getters.stream().map(Method::getName).collect(Collectors.toCollection(TreeSet::new)),
                    equalTo(expected.keySet()));

            Object full = read(type, entry.getValue(), json);
            Object empty = read(type, entry.getValue(), JsonNodeFactory.instance.objectNode());
            for (Method getter : getters) {
                List<String> sent = new ArrayList<>();
                collect(expected.get(getter.getName()), sent);
                checkValue(getter.toString(), call(full, getter), sent);
                assertThat(getter.toString(),
                        call(empty, getter),
                        getter.getReturnType() == boolean.class ? equalTo(false) : nullValue());
            }
        }
    }

    /** Every setter sends one value under the name, and in the spelling, that GitHub documents. */
    @Test
    public void setters() throws Exception {
        Mapping mapping = mapping();
        OpenApi openApi = openApi();
        for (Map.Entry<String, Mapping.Options> entry : mapping.options().entrySet()) {
            Class<?> type = javaClass(mapping, entry.getKey());
            Map<String, JsonNode> values = openApi.values(entry.getValue().operations().get(0));
            List<String> sent = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || !Modifier.isPublic(method.getModifiers())) {
                    continue;
                }
                Object options = type.getConstructor().newInstance();
                boolean clear = method.getParameterCount() == 0;
                call(options, method, clear ? new Object[0] : new Object[]{ argument(method.getParameterTypes()[0]) });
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
}
