package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.connector.GitHubConnectorRequest;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Pattern;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;

/**
 * Reads GitHub's own example responses, for the GET operations that the mapping reads, through the v2 read path. Checks
 * that each example reads without an exception, and that every key with a value in the example reaches a component of
 * the record that the v2 type keeps. The keys that the mapping omits on purpose are the only exceptions.
 *
 * The examples come from github/rest-api-description (MIT). docs/v2/extract_examples.py writes them.
 */
public class V2ExamplesReplayTest {

    /** One example, as the extraction script wrote it. */
    record Example(
        String operationId,
        String type,
        boolean array,
        String file) {
    }

    /**
     * The index of the examples. The omitted keys are patterns, as the mapping writes them. The record types map each
     * record class to the v2 type that wraps it.
     */
    record Index(
        Map<String, String> omitted,
        Map<String, String> recordTypes,
        List<Example> reads) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Walks the example, and reports each key with a value that the record does not keep. The path is from the root of
     * the example, and the base is where the record of this object starts in that path.
     */
    private static void check(JsonNode node,
            Class<?> record,
            String prefix,
            String base,
            Index index,
            Example example,
            List<String> problems) {
        if (!node.isObject()) {
            return;
        }
        String typeName = index.recordTypes().getOrDefault(record.getSimpleName(), record.getSimpleName());
        Map<String, RecordComponent> components = components(record);
        Iterator<Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Entry<String, JsonNode> field = fields.next();
            JsonNode value = field.getValue();
            if (value == null || value.isNull()) {
                continue;
            }
            String path = prefix + field.getKey();
            String inRecord = path.substring(base.length());
            if (isOmitted(field.getKey(), inRecord, path, typeName, index.omitted())) {
                continue;
            }
            RecordComponent component = components.get(field.getKey());
            if (component == null) {
                problems.add(example.operationId() + " (" + typeName + "): key " + path + " is not kept");
                continue;
            }
            if (value.isObject() && component.getType().isRecord()) {
                check(value, component.getType(), path + ".", path + ".", index, example, problems);
            } else if (value.isArray()) {
                Class<?> element = elementOf(component);
                if (element != null && element.isRecord()) {
                    for (JsonNode item : value) {
                        check(item, element, path + ".", path + ".", index, example, problems);
                    }
                }
            }
        }
    }

    /** The components that JSON keys can reach, with the components of unwrapped records at the same level. */
    private static Map<String, RecordComponent> components(Class<?> record) {
        Map<String, RecordComponent> components = new HashMap<>();
        for (RecordComponent component : record.getRecordComponents()) {
            if (component.getType().isRecord() && isUnwrapped(component)) {
                components.putAll(components(component.getType()));
            } else {
                components.put(jsonName(component), component);
            }
        }
        return components;
    }

    /** The class of the items of a list component, or null if it is not a list of one class. */
    private static Class<?> elementOf(RecordComponent component) {
        Type generic = component.getGenericType();
        if (component.getType().isArray()) {
            return component.getType().getComponentType();
        }
        if (generic instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments()[0] instanceof Class<?> item) {
            return item;
        }
        return null;
    }

    private static boolean globMatches(String glob, String text) {
        StringBuilder regex = new StringBuilder();
        for (String part : glob.split("\\*", -1)) {
            if (regex.length() > 0) {
                regex.append(".*");
            }
            regex.append(Pattern.quote(part));
        }
        return Pattern.compile(regex.toString()).matcher(text).matches();
    }

    private static boolean hasCreator(Class<?> type) {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (constructor.isAnnotationPresent(JsonCreator.class)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isUnwrapped(RecordComponent component) {
        return component.getAccessor().isAnnotationPresent(JsonUnwrapped.class);
    }

    /** The name that Jackson reads the component from: the annotation, or the snake case of the name. */
    private static String jsonName(RecordComponent component) {
        JsonProperty property = component.getAccessor().getAnnotation(JsonProperty.class);
        if (property != null && !property.value().isEmpty()) {
            return property.value();
        }
        return component.getName().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    /** The record that a v2 type reads its data into: the parameter of its creator or wrapper that is a record. */
    private static Class<?> recordOf(Class<?> type) {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            for (Class<?> parameter : constructor.getParameterTypes()) {
                if (parameter.isRecord()) {
                    return parameter;
                }
            }
        }
        return null;
    }

    /** Reads one example through the v2 type and returns what goes wrong with it. */
    private static List<String> replay(Example example, String body, Index index) throws Exception {
        List<String> problems = new ArrayList<>();
        Class<?> type;
        try {
            type = Class.forName("org.kohsuke.github.v2." + example.type());
        } catch (ClassNotFoundException e) {
            problems.add(example.operationId() + ": no v2 type " + example.type());
            return problems;
        }
        Class<?> record = recordOf(type);
        if (record == null) {
            problems.add(example.operationId() + " (" + example.type() + "): no record to check against");
            return problems;
        }
        GitHub gitHub = GitHub.of(new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            return new V2TestBase.Response(request, 200, body, new HashMap<>());
        }).build());
        GHEndpoint endpoint = new GHEndpoint(gitHub, "/examples/" + example.operationId());
        JsonNode node = JSON.readTree(body);
        try {
            if (hasCreator(type)) {
                // The v2 type reads itself, as the tests read it.
                Class<?> readAs = example.array() ? type.arrayType() : type;
                endpoint.read(readAs);
            } else {
                // A row or a summary has no creator: its record is read, and the v2 type wraps it.
                Class<?> readAs = example.array() ? record.arrayType() : record;
                Object data = endpoint.read(readAs);
                List<Object> items = new ArrayList<>();
                if (example.array()) {
                    for (int i = 0; i < java.lang.reflect.Array.getLength(data); i++) {
                        items.add(java.lang.reflect.Array.get(data, i));
                    }
                } else {
                    items.add(data);
                }
                Constructor<?> wrap = wrapper(type, record);
                for (Object item : items) {
                    wrap(wrap, gitHub, endpoint, item);
                }
            }
        } catch (Exception e) {
            problems.add(example.operationId() + " (" + example.type() + "): read threw " + e);
            return problems;
        }
        if (example.array()) {
            for (JsonNode item : node) {
                check(item, record, "", "", index, example, problems);
            }
        } else {
            check(node, record, "", "", index, example, problems);
        }
        return problems;
    }

    private static InputStream resource(String name) throws IOException {
        InputStream in = V2ExamplesReplayTest.class.getClassLoader().getResourceAsStream(name);
        if (in == null) {
            throw new IOException("missing test resource " + name);
        }
        return in;
    }

    /** Builds a wrapper of the record, with the arguments that its constructor takes before the record. */
    private static Object wrap(Constructor<?> constructor, GitHub gitHub, GHEndpoint endpoint, Object data)
            throws Exception {
        Class<?>[] parameters = constructor.getParameterTypes();
        Object[] arguments = new Object[parameters.length];
        arguments[parameters.length - 1] = data;
        if (parameters.length == 3) {
            arguments[0] = gitHub;
            arguments[1] = endpoint;
        } else if (parameters.length == 2) {
            arguments[0] = gitHub;
        }
        return constructor.newInstance(arguments);
    }

    /**
     * The constructor that wraps a record. Its last parameter is the record. Before it come the GitHub root and the
     * request, when the type has them.
     */
    private static Constructor<?> wrapper(Class<?> type, Class<?> record) throws NoSuchMethodException {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length > 0 && parameters[parameters.length - 1] == record) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        throw new NoSuchMethodException(type.getName() + " has no constructor for " + record.getName());
    }

    /**
     * Tells whether the mapping omits the key on purpose. A pattern without a dot matches the key at any depth. A
     * pattern whose first part starts with GH applies to the v2 type of the record, with the rest matched against the
     * path inside that record. Any other pattern with a dot matches the path from the root of the example. A pattern
     * that starts with *. also matches the key at the root, so *.assignee covers assignee as well as a nested one.
     */
    static boolean isOmitted(String key, String inRecord, String fromRoot, String type, Map<String, String> omitted) {
        for (String pattern : omitted.keySet()) {
            int dot = pattern.indexOf('.');
            if (dot < 0) {
                if (globMatches(pattern, key)) {
                    return true;
                }
            } else if (pattern.startsWith("GH")) {
                if (globMatches(pattern.substring(0, dot), type) && globMatches(pattern.substring(dot + 1), inRecord)) {
                    return true;
                }
            } else if (globMatches(pattern, fromRoot)
                    || pattern.startsWith("*.") && globMatches(pattern.substring(2), fromRoot)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void replaysEveryExample() throws Exception {
        Index index;
        try (InputStream in = resource("v2-examples/index.json")) {
            index = JSON.readValue(in, Index.class);
        }
        List<String> failures = new ArrayList<>();
        for (Example example : index.reads()) {
            String body;
            try (InputStream in = resource("v2-examples/" + example.file())) {
                body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            failures.addAll(replay(example, body, index));
        }
        assertThat("keys that a v2 record drops, or examples that do not read:\n" + String.join("\n", failures),
                failures,
                empty());
    }
}
