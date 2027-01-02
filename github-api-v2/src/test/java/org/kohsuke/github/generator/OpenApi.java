package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The part of GitHub's OpenAPI description that the mapping uses.
 */
final class OpenApi {

    /**
     * What an operation does. Some lists are inside an object, under the items key, and some schemas are arrays. A
     * search also tells whether GitHub found everything. Numbers are an object with keys that GitHub does not list. A
     * list with a fixed size ignores the size that a caller asks for.
     */
    record Operation(
        String method,
        String path,
        String documentation,
        boolean list,
        boolean search,
        boolean numbers,
        boolean text,
        String paging,
        boolean fixedSize,
        String itemsKey,
        List<String> schemas,
        List<String> arrays) {

        /** The name in the path of the thing that this reads or lists, such as {@code hooks}. */
        String thing() {
            return path.replaceFirst("(/\\{\\w+})*$", "").replaceFirst(".*/", "");
        }

        /** The path of the repository, the comment or the other object that has the thing. */
        String parent(String thing) {
            return path.substring(0, path.length() - below(thing).length());
        }

        /** What the operation does below the parent, such as {@code delete /hooks/{hook_id}} for {@code hooks}. */
        String task(String thing) {
            return method + " " + below(thing);
        }

        private String below(String thing) {
            return path.replaceFirst("^.*(?=/\\Q" + thing + "\\E(/|$))", "");
        }

        /** Tells whether the answer says nothing that a caller would miss. */
        boolean isSilent() {
            return !list && !numbers && !text && arrays.isEmpty() && Set.of("empty-object").containsAll(schemas);
        }

        /** Tells whether the answer can be one of the schemas, or a list of them. */
        boolean returns(List<String> expected, boolean asList) {
            return schemas.stream().anyMatch(expected::contains) && list == asList
                    || asList && arrays.stream().anyMatch(expected::contains);
        }
    }

    private static final String JSON = "/application~1json/schema";

    /** The parameters that only a list with pages takes, apart from the number of the page. */
    private static final Set<String> CURSORS = Set.of("after", "before", "cursor", "per_page");

    private static final Set<String> PAGING = Set.of("page", "per_page");

    /**
     * Tells how GitHub splits a list. With {@code page}, the caller can ask for each page by its number. With
     * {@code cursor}, only GitHub knows what comes next: it takes a cursor, the last id of the page before, or a token
     * that it calls a page. A list without any of these comes all at once.
     */
    private static void addPaging(Map<String, JsonNode> parameters, ObjectNode result) {
        boolean token = parameters.getOrDefault("page", MissingNode.getInstance())
                .path("description")
                .asText()
                .toLowerCase(Locale.ROOT)
                .contains("token");
        // elsewhere, since is a time that filters
        boolean lastId = parameters.getOrDefault("since", MissingNode.getInstance())
                .at("/schema/type")
                .asText()
                .equals("integer");
        if (parameters.containsKey("page") && !token) {
            result.put("paging", "page");
        } else if (token || lastId || !Collections.disjoint(parameters.keySet(), CURSORS)) {
            result.put("paging", "cursor");
            if (!parameters.containsKey("per_page")) {
                result.put("fixedSize", true);
            }
        }
    }

    /** Names the schemas that an operation returns. */
    private static void addResponse(JsonNode full, JsonNode operation, ObjectNode result) {
        JsonNode content = content(full, operation);
        JsonNode schema = content.at(JSON);
        if (schema.isMissingNode() && content.has("text/html")) {
            result.put("text", true);
        }
        List<String> lists = toMap(schema.path("properties")).entrySet()
                .stream()
                .filter(e -> e.getValue().has("items"))
                .map(Map.Entry::getKey)
                .toList();
        if (schema.at("/properties/total_count").isObject() && (lists.size() == 1 || lists.contains("items"))) {
            String itemsKey = lists.size() == 1 ? lists.get(0) : "items";
            result.put("itemsKey", itemsKey);
            if (schema.at("/properties/incomplete_results").isObject()) {
                result.put("search", true);
            }
            schema = schema.path("properties").get(itemsKey);
        }
        if (resolve(full, schema).at("/additionalProperties/type").asText().equals("integer")) {
            result.put("numbers", true);
        }
        result.put("list", schema.has("items"));
        ArrayNode names = result.putArray("schemas");
        JsonNode item = schema.has("items") ? schema.get("items") : schema;
        List<JsonNode> candidates = new ArrayList<>(List.of(item));
        for (String combination : List.of("allOf", "oneOf", "anyOf")) {
            item.path(combination).forEach(candidates::add);
        }
        List<String> arrays = new ArrayList<>();
        // the answer can be one of several lists, by media type
        candidates.stream()
                .filter(candidate -> candidate != item && candidate.path("items").has("$ref"))
                .forEach(candidate -> arrays.add(candidate.at("/items/$ref").asText().replaceAll(".*/", "")));
        candidates.stream().filter(candidate -> candidate.has("$ref")).forEach(candidate -> {
            String name = candidate.get("$ref").asText().replaceAll(".*/", "");
            if (resolve(full, candidate).has("items")) {
                arrays.add(name);
            } else {
                names.add(name);
            }
        });
        if (!arrays.isEmpty()) {
            arrays.forEach(result.putArray("arrays")::add);
        }
    }

    private static void addValues(JsonNode full, JsonNode operation, ObjectNode result) {
        JsonNode body = resolve(full, operation.at("/requestBody/content/application~1json/schema"));
        ObjectNode values = properties(full, body);
        ArrayNode required = result.putArray("required");
        body.path("required").forEach(required::add);
        Map<String, JsonNode> parameters = new TreeMap<>();
        for (JsonNode reference : operation.path("parameters")) {
            JsonNode parameter = resolve(full, reference);
            parameters.put(parameter.path("name").asText(), parameter);
            if (parameter.path("in").asText().equals("query") && !PAGING.contains(parameter.path("name").asText())) {
                values.set(parameter.path("name").asText(), resolve(full, parameter.path("schema")));
                if (parameter.path("required").asBoolean()) {
                    required.add(parameter.path("name").asText());
                }
            }
        }
        result.set("values", values);
        addPaging(parameters, result);
    }

    /** Finds the fields of an answer whose schema has no name. */
    private static ObjectNode answer(JsonNode full, String id) {
        return properties(full,
                full.path("paths")
                        .findParents("operationId")
                        .stream()
                        .filter(operation -> id.equals(operation.get("operationId").asText()))
                        .map(operation -> content(full, operation).at(JSON))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("GitHub has no operation " + id)));
    }

    /** Checks that the mapping turns to another description only for what it uses and the first one lacks. */
    private static void checkDescriptions(JsonNode full, Mapping mapping, Set<String> used) {
        Set<String> operations = Set.copyOf(full.path("paths").findValuesAsText("operationId"));
        mapping.descriptions().keySet().forEach(name -> {
            if (operations.contains(name) || full.at("/components/schemas").has(name)) {
                throw new IllegalStateException("descriptions: " + name + " is in the first description too");
            }
            if (!used.contains(name)) {
                throw new IllegalStateException("descriptions: the mapping does not use " + name);
            }
        });
    }

    /** Gets what an operation sends if it works, by media type. */
    private static JsonNode content(JsonNode full, JsonNode operation) {
        JsonNode response = toMap(operation.path("responses")).entrySet()
                .stream()
                .filter(e -> e.getKey().startsWith("2"))
                .findFirst()
                .filter(e -> !e.getKey().equals("202")) // the engine drops the body of this one
                .map(Map.Entry::getValue)
                .orElse(MissingNode.getInstance());
        return resolve(full, response).path("content");
    }

    /**
     * Drops the inside of objects, except where the mapping reaches into them. Each variant of an event repeats whole
     * pull requests, and other types map them.
     */
    private static void hollow(String path, JsonNode properties, Set<String> reached) {
        toMap(properties).forEach((name, schema) -> {
            JsonNode object = item(schema);
            if (reached.contains(path + "/" + name)) {
                hollow(path + "/" + name, object.path("properties"), reached);
            } else if (isObject(object)) {
                ((ObjectNode) object).removeAll().put("type", "object");
            }
        });
    }

    /** Replaces references to schemas that the mapping reaches into, because the extract has only mapped schemas. */
    private static void inline(JsonNode full, ObjectNode properties, Map<String, Mapping.Field> fields) {
        fields.forEach((name, field) -> {
            if (field.fields() != null && properties.has(name)) {
                ObjectNode schema = resolve(full, properties.get(name)).deepCopy();
                ObjectNode item = schema;
                if (schema.has("items")) {
                    item = resolve(full, schema.get("items")).deepCopy();
                    schema.set("items", item);
                }
                if (!item.has("properties")) {
                    ObjectNode all = properties(full, item); // one of several shapes, and the type has every field
                    item.removeAll().set("properties", all);
                }
                properties.set(name, schema);
                inline(full, (ObjectNode) item.get("properties"), field.fields());
            }
        });
    }

    private static boolean isObject(JsonNode schema) {
        return schema.has("properties") || schema.has("allOf") || schema.has("anyOf");
    }

    /** Gets what a list holds, and anything else as it is. */
    private static JsonNode item(JsonNode schema) {
        return schema.path("items").isObject() ? schema.get("items") : schema;
    }

    private static JsonNode operation(JsonNode full, String id) {
        for (Map.Entry<String, JsonNode> path : toMap(full.path("paths")).entrySet()) {
            for (Map.Entry<String, JsonNode> method : toMap(path.getValue()).entrySet()) {
                if (id.equals(method.getValue().path("operationId").asText())) {
                    ObjectNode result = new ObjectMapper().createObjectNode();
                    result.put("method", method.getKey());
                    // GitHub has other names for the same repository when it is a template
                    result.put("path", path.getKey().replace("{template_", "{"));
                    result.put("documentation", method.getValue().at("/externalDocs/url").asText());
                    addResponse(full, method.getValue(), result);
                    addValues(full, method.getValue(), result);
                    return result;
                }
            }
        }
        throw new IllegalStateException("GitHub has no operation " + id);
    }

    /** Names the operations of actions. Some actions send nothing or are an update. */
    private static List<String> operations(Map<String, Mapping.Action> actions) {
        return actions.values().stream().map(Mapping.Action::operation).filter(Objects::nonNull).toList();
    }

    /** Splits {@code rule+source}, for an object that GitHub describes in two schemas. */
    private static Stream<String> parts(String schema) {
        return Stream.of(schema.split("\\+"));
    }

    private static ObjectNode properties(JsonNode full, JsonNode schema) {
        JsonNode resolved = resolve(full, schema);
        ObjectNode result = new ObjectMapper().createObjectNode();
        resolved.path("properties").fields().forEachRemaining(p -> {
            // An enum or a simple type has no Java type of its own, so its definition moves to the field
            JsonNode target = resolve(full, p.getValue());
            JsonNode field = (isObject(target) ? p.getValue() : target).deepCopy();
            if (field.get("properties") instanceof ObjectNode inner) {
                inner.fields().forEachRemaining(child -> {
                    JsonNode definition = resolve(full, child.getValue());
                    child.setValue(isObject(definition) ? child.getValue() : definition.deepCopy());
                });
            }
            result.set(p.getKey(), field);
        });
        // A variant can repeat a value with fewer choices, so the object itself decides
        ObjectNode own = result.deepCopy();
        for (String combination : List.of("allOf", "oneOf", "anyOf")) {
            resolved.path(combination).forEach(part -> result.setAll(properties(full, part)));
        }
        result.setAll(own);
        return result;
    }

    /** Collects the paths of the objects whose fields the mapping uses, such as {@code webhook-push/commits}. */
    private static void reach(String path, Map<String, Mapping.Field> fields, Set<String> reached) {
        reached.add(path);
        fields.forEach((name, field) -> {
            if (field.fields() != null) {
                reach(path + "/" + name, field.fields(), reached);
            }
        });
    }

    private static void removeExamples(JsonNode node) {
        if (node instanceof ObjectNode object && !object.path("example").has("type")) {
            object.remove(List.of("example", "examples"));
        }
        node.forEach(OpenApi::removeExamples);
    }

    private static JsonNode require(JsonNode node, String name) {
        if (node.isMissingNode()) {
            throw new IllegalStateException("GitHub has no schema " + name);
        }
        return node;
    }

    private static JsonNode resolve(JsonNode full, JsonNode node) {
        return node.has("$ref") ? resolve(full, full.at(node.get("$ref").asText().substring(1))) : node;
    }

    /** Finds the description that has an operation or a schema: the first one, unless the mapping names another. */
    private static JsonNode source(JsonNode full, Map<String, JsonNode> others, Mapping mapping, String name) {
        String description = mapping.descriptions().get(name);
        if (description == null) {
            return full;
        }
        if (!others.containsKey(description)) {
            throw new IllegalStateException(name + " is in the description " + description + ". Pass its path too");
        }
        return others.get(description);
    }

    /**
     * Puts the variants of one object together. A variant can know less than the others, such as only that it is null.
     */
    private static JsonNode union(JsonNode first, JsonNode second) {
        if (first.has("properties") && second.has("properties")) {
            ObjectNode both = first.deepCopy();
            ObjectNode properties = both.putObject("properties");
            properties.setAll((ObjectNode) first.get("properties"));
            second.get("properties")
                    .fields()
                    .forEachRemaining(field -> properties.set(field.getKey(),
                            properties.has(field.getKey())
                                    ? union(properties.get(field.getKey()), field.getValue())
                                    : field.getValue()));
            return both;
        }
        return second.has("type") || second.has("$ref") || second.has("properties") ? second : first;
    }

    /**
     * Takes the schemas and operations that the mapping names out of GitHub's descriptions, which are too large to
     * commit.
     *
     * @param full
     *            the whole description of github.com
     * @param others
     *            the descriptions of other products, by the names that the mapping uses
     * @param mapping
     *            the mapping
     * @return the part that {@link OpenApi} reads, in a fixed order
     */
    static ObjectNode extract(JsonNode full, Map<String, JsonNode> others, Mapping mapping) {
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.put("version", full.at("/info/version").asText());
        ObjectNode schemas = result.putObject("schemas");
        Set<String> names = new TreeSet<>();
        mapping.types()
                .values()
                .stream()
                .filter(t -> t.answer() == null)
                .forEach(t -> t.schemas().stream().flatMap(OpenApi::parts).forEach(s -> names.add(s.split("/")[0])));
        names.forEach(name -> {
            JsonNode source = source(full, others, mapping, name);
            JsonNode schema = require(source.at("/components/schemas/" + name), name);
            ObjectNode properties = properties(source, schema.has("items") ? schema.get("items") : schema);
            if (properties.isEmpty() && schema.has("items")) {
                properties.set("items", schema.get("items").deepCopy()); // a row of values without names
            }
            schemas.set(name, properties);
        });
        mapping.types()
                .values()
                .stream()
                .filter(t -> t.answer() != null)
                .forEach(t -> schemas.set(t.schemas().get(0),
                        answer(source(full, others, mapping, t.answer()), t.answer())));
        mapping.types()
                .values()
                .forEach(t -> t.schemas()
                        .stream()
                        .flatMap(OpenApi::parts)
                        .filter(schema -> !schema.contains("/"))
                        .forEach(schema -> inline(
                                source(full, others, mapping, t.answer() == null ? schema : t.answer()),
                                (ObjectNode) schemas.get(schema),
                                t.fields())));
        Set<String> reached = new TreeSet<>();
        mapping.types()
                .values()
                .forEach(t -> t.schemas().stream().flatMap(OpenApi::parts).forEach(s -> reach(s, t.fields(), reached)));
        names.stream()
                .filter(name -> name.startsWith("webhook-"))
                .forEach(name -> hollow(name, schemas.get(name), reached));
        ObjectNode operations = result.putObject("operations");
        Set<String> ids = new TreeSet<>();
        mapping.options().values().forEach(o -> ids.addAll(o.operations()));
        mapping.references().values().forEach(r -> {
            ids.addAll(r.operations());
            ids.addAll(r.also());
        });
        mapping.types().values().forEach(t -> ids.addAll(operations(t.actions())));
        mapping.collections().values().forEach(c -> {
            ids.addAll(c.operations());
            ids.addAll(c.also());
        });
        Stream.concat(mapping.references().values().stream().map(Mapping.Reference::nouns),
                mapping.collections().values().stream().map(Mapping.Collection::nouns))
                .flatMap(nouns -> nouns.values().stream())
                .map(Mapping.Noun::operation)
                .filter(Objects::nonNull)
                .forEach(ids::add);
        ids.forEach(id -> operations.set(id, operation(source(full, others, mapping, id), id)));
        Set<String> used = new TreeSet<>(names);
        used.addAll(ids);
        mapping.types().values().stream().map(Mapping.Type::answer).filter(Objects::nonNull).forEach(used::add);
        checkDescriptions(full, mapping, used);
        removeExamples(result);
        return result;
    }

    /** Takes everything from one description. */
    static ObjectNode extract(JsonNode full, Mapping mapping) {
        return extract(full, Map.of(), mapping);
    }

    static Map<String, JsonNode> toMap(JsonNode object) {
        Map<String, JsonNode> result = new TreeMap<>();
        object.fields().forEachRemaining(field -> result.put(field.getKey(), field.getValue()));
        return result;
    }

    private final JsonNode data;

    OpenApi(JsonNode extract) {
        this.data = extract;
    }

    private Map<String, JsonNode> fieldsOfPart(String schema) {
        String[] path = schema.split("/");
        JsonNode fields = require(data.path("schemas").path(path[0]), schema);
        for (int i = 1; i < path.length; i++) {
            JsonNode field = fields.path(path[i]);
            JsonNode object = field.has("items") ? field.get("items") : field.path("additionalProperties");
            fields = require((object.has("properties") ? object : field).path("properties"), schema);
        }
        return toMap(fields);
    }

    /** Gets every field that one of the schemas of a type has. The first schema with a field decides its type. */
    Map<String, JsonNode> allFields(Mapping.Type type) {
        Map<String, JsonNode> fields = new TreeMap<>();
        schemas(type).forEach(schema -> schema.forEach(fields::putIfAbsent));
        return fields;
    }

    /** Gets the fields of one schema of a type. A row has no names, so each field of the type has the same values. */
    Map<String, JsonNode> fields(Mapping.Type type, String schema) {
        if (!type.row()) {
            return fields(schema);
        }
        JsonNode value = require(fields(schema).getOrDefault("items", MissingNode.getInstance()),
                schema + " with rows of values");
        Map<String, JsonNode> fields = new TreeMap<>();
        type.fields().keySet().forEach(field -> fields.put(field, value));
        return fields;
    }

    /**
     * Gets the fields of a schema, of an object inside it, or of two schemas together: {@code pull-request/head},
     * {@code rule+source}.
     */
    Map<String, JsonNode> fields(String schema) {
        Map<String, JsonNode> fields = new TreeMap<>();
        parts(schema).forEach(part -> fields.putAll(fieldsOfPart(part)));
        return fields;
    }

    /** Tells whether the mapping uses an operation. */
    boolean has(String operation) {
        return data.path("operations").has(operation);
    }

    Operation operation(String id) {
        JsonNode operation = data.path("operations").path(id);
        if (operation.isMissingNode()) {
            throw new IllegalStateException(
                    "The extract has no operation " + id + ". Pass GitHub's description to update it");
        }
        List<String> schemas = new ArrayList<>();
        operation.get("schemas").forEach(schema -> schemas.add(schema.asText()));
        List<String> arrays = new ArrayList<>();
        operation.path("arrays").forEach(schema -> arrays.add(schema.asText()));
        return new Operation(operation.get("method").asText(),
                operation.get("path").asText(),
                operation.get("documentation").asText(),
                operation.get("list").asBoolean(),
                operation.path("search").asBoolean(),
                operation.path("numbers").asBoolean(),
                operation.path("text").asBoolean(),
                operation.path("paging").asText(null),
                operation.path("fixedSize").asBoolean(),
                operation.path("itemsKey").asText(null),
                schemas,
                arrays);
    }

    Set<String> required(String operation) {
        return required(operation, List.of());
    }

    Set<String> required(String operation, List<String> path) {
        JsonNode object = data.path("operations").path(operation);
        for (int i = 0; i < path.size(); i++) {
            object = item(object.path(i == 0 ? "values" : "properties").path(path.get(i)));
        }
        Set<String> names = new TreeSet<>();
        JsonNode properties = object.path("properties");
        object.path("required").forEach(name -> {
            if (!properties.path(name.asText()).path("deprecated").asBoolean()) {
                names.add(name.asText());
            }
        });
        return names;
    }

    /**
     * Gets the fields of each schema of a type, which has only fields that all of them have. The exception is a
     * payload: its schemas are the actions of one event, and it has every field that one of them has.
     */
    List<Map<String, JsonNode>> schemas(Mapping.Type type) {
        List<Map<String, JsonNode>> schemas = type.schemas().stream().map(schema -> fields(type, schema)).toList();
        if (type.event() == null) {
            return schemas;
        }
        Map<String, JsonNode> all = new TreeMap<>();
        schemas.forEach(schema -> schema.forEach((name, field) -> all.merge(name, field, OpenApi::union)));
        return List.of(all);
    }

    Map<String, JsonNode> values(String operation) {
        return toMap(data.path("operations").path(operation).path("values"));
    }

    /** Gets the values of an object inside the body, or of the objects in a list there. */
    Map<String, JsonNode> values(String operation, List<String> path) {
        Map<String, JsonNode> values = values(operation);
        for (String step : path) {
            values = toMap(item(require(values.getOrDefault(step, MissingNode.getInstance()), operation + "/" + step))
                    .path("properties"));
        }
        return values;
    }
}
