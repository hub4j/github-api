package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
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

    /** What an operation does. */
    record Operation(
        String method,
        String path,
        String documentation,
        boolean list,
        List<String> schemas) {
    }

    private static final Set<String> PAGING = Set.of("page", "per_page");

    /** Names the schemas that an operation returns. */
    private static void addResponse(JsonNode full, JsonNode responses, ObjectNode result) {
        JsonNode response = toMap(responses).entrySet()
                .stream()
                .filter(e -> e.getKey().startsWith("2"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(MissingNode.getInstance());
        JsonNode schema = resolve(full, response).at("/content/application~1json/schema");
        result.put("list", schema.has("items"));
        ArrayNode names = result.putArray("schemas");
        JsonNode item = schema.has("items") ? schema.get("items") : schema;
        List<JsonNode> candidates = new ArrayList<>(List.of(item));
        for (String combination : List.of("allOf", "oneOf", "anyOf")) {
            item.path(combination).forEach(candidates::add);
        }
        candidates.stream()
                .filter(candidate -> candidate.has("$ref"))
                .forEach(candidate -> names.add(candidate.get("$ref").asText().replaceAll(".*/", "")));
    }

    private static void addValues(JsonNode full, JsonNode operation, ObjectNode result) {
        JsonNode body = resolve(full, operation.at("/requestBody/content/application~1json/schema"));
        ObjectNode values = properties(full, body);
        for (JsonNode reference : operation.path("parameters")) {
            JsonNode parameter = resolve(full, reference);
            if (parameter.path("in").asText().equals("query") && !PAGING.contains(parameter.path("name").asText())) {
                values.set(parameter.path("name").asText(), resolve(full, parameter.path("schema")));
            }
        }
        ArrayNode required = result.putArray("required");
        body.path("required").forEach(required::add);
        result.set("values", values);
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
                properties.set(name, schema);
                inline(full, (ObjectNode) item.get("properties"), field.fields());
            }
        });
    }

    private static JsonNode operation(JsonNode full, String id) {
        for (Map.Entry<String, JsonNode> path : toMap(full.path("paths")).entrySet()) {
            for (Map.Entry<String, JsonNode> method : toMap(path.getValue()).entrySet()) {
                if (id.equals(method.getValue().path("operationId").asText())) {
                    ObjectNode result = new ObjectMapper().createObjectNode();
                    result.put("method", method.getKey());
                    result.put("path", path.getKey());
                    result.put("documentation", method.getValue().at("/externalDocs/url").asText());
                    addResponse(full, method.getValue().path("responses"), result);
                    addValues(full, method.getValue(), result);
                    return result;
                }
            }
        }
        throw new IllegalStateException("GitHub has no operation " + id);
    }

    private static ObjectNode properties(JsonNode full, JsonNode schema) {
        JsonNode resolved = resolve(full, schema);
        ObjectNode result = new ObjectMapper().createObjectNode();
        resolved.path("properties").fields().forEachRemaining(p -> {
            // An enum or a simple type has no Java type of its own, so its definition moves to the field
            JsonNode target = resolve(full, p.getValue());
            boolean object = target.has("properties") || target.has("allOf") || target.has("anyOf");
            result.set(p.getKey(), (object ? p.getValue() : target).deepCopy());
        });
        for (String combination : List.of("allOf", "oneOf", "anyOf")) {
            resolved.path(combination).forEach(part -> result.setAll(properties(full, part)));
        }
        return result;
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

    /**
     * Takes the schemas and operations that the mapping names out of GitHub's description, which is too large to
     * commit.
     *
     * @param full
     *            the whole description
     * @param mapping
     *            the mapping
     * @return the part that {@link OpenApi} reads, in a fixed order
     */
    static ObjectNode extract(JsonNode full, Mapping mapping) {
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.put("version", full.at("/info/version").asText());
        ObjectNode schemas = result.putObject("schemas");
        Set<String> names = new TreeSet<>();
        mapping.types().values().forEach(t -> t.schemas().forEach(s -> names.add(s.split("/")[0])));
        names.forEach(
                name -> schemas.set(name, properties(full, require(full.at("/components/schemas/" + name), name))));
        mapping.types()
                .values()
                .forEach(t -> t.schemas()
                        .stream()
                        .filter(schema -> !schema.contains("/"))
                        .forEach(schema -> inline(full, (ObjectNode) schemas.get(schema), t.fields())));
        ObjectNode operations = result.putObject("operations");
        Set<String> ids = new TreeSet<>();
        mapping.options().values().forEach(o -> ids.addAll(o.operations()));
        mapping.references().values().forEach(r -> {
            ids.addAll(Stream.of(r.read(), r.update(), r.delete()).filter(Objects::nonNull).toList());
            r.actions().values().stream().map(Mapping.Action::operation).filter(Objects::nonNull).forEach(ids::add);
        });
        mapping.collections().values().forEach(c -> {
            ids.add(c.list().operation());
            Stream.of(c.add(), c.remove()).filter(Objects::nonNull).forEach(change -> ids.add(change.operation()));
            if (c.create() != null) {
                ids.add(c.create().operation());
            }
        });
        ids.forEach(id -> operations.set(id, operation(full, id)));
        removeExamples(result);
        return result;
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

    /** Gets the fields of a schema, or of an object inside it: {@code pull-request/head}. */
    Map<String, JsonNode> fields(String schema) {
        String[] path = schema.split("/");
        JsonNode fields = require(data.path("schemas").path(path[0]), schema);
        for (int i = 1; i < path.length; i++) {
            fields = require(fields.path(path[i]).path("properties"), schema);
        }
        return toMap(fields);
    }

    Operation operation(String id) {
        JsonNode operation = data.path("operations").path(id);
        if (operation.isMissingNode()) {
            throw new IllegalStateException(
                    "The extract has no operation " + id + ". Pass GitHub's description to update it");
        }
        List<String> schemas = new ArrayList<>();
        operation.get("schemas").forEach(schema -> schemas.add(schema.asText()));
        return new Operation(operation.get("method").asText(),
                operation.get("path").asText(),
                operation.get("documentation").asText(),
                operation.get("list").asBoolean(),
                schemas);
    }

    Set<String> required(String operation) {
        Set<String> names = new TreeSet<>();
        data.path("operations").path(operation).path("required").forEach(name -> names.add(name.asText()));
        return names;
    }

    Map<String, JsonNode> values(String operation) {
        return toMap(data.path("operations").path(operation).path("values"));
    }
}
