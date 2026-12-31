package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes records, data types, options and enums from GitHub's OpenAPI description and {@code src/generator/mapping}. It
 * needs only the libraries, not the classes of this project, so it still runs when generated code does not compile.
 */
final class CodeGenerator {

    /** Generates one data type and its record. */
    private final class Getters {

        /** The type in the record, the type that the getter returns, and the code between them. */
        private record Conversion(
            String stored,
            String result,
            String expression) {
        }
        /** An expression, and whether it is a list. */
        private record Expression(
            String expression,
            boolean list) {
        }
        private final String name;
        private final Map<String, String> nested = new TreeMap<>();
        /** What a call of a static method of GHReference needs. A reference inherits those. */
        private final String prefix;
        /** The client, as the first argument of a constructor. */
        private final String root;
        private final Map<String, String> source = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        /** What comes before the fields: the formatter puts enums and static methods first. */
        private String statics = "";
        private final Mapping.Type type;
        private final String variable;

        private final List<String> components = new ArrayList<>();

        Getters(String name, Mapping.Type type) {
            this.name = name;
            this.type = type;
            this.prefix = type.isPart() ? "GHReference." : "";
            this.root = type.isPart() ? "root, " : "root(), ";
            this.variable = name.endsWith("Summary") ? "summary" : "data";
            List<Map<String, JsonNode>> schemas = openApi.schemas(type);
            if (type.summary() != null) {
                components.add("@JsonUnwrapped " + type(type.summary()).record() + " summary");
                if (type.event() == null) { // an event can lack what most of the others have
                    check(inheritedFields(type), schemas);
                }
            }
            for (Map.Entry<String, Mapping.Field> wrapped : type.wraps().entrySet()) {
                addWrapped(wrapped.getKey(), wrapped.getValue());
            }
            Map<String, Mapping.Field> fields = fieldsOf(type);
            check(fields, schemas);
            Map<String, JsonNode> described = openApi.allFields(type);
            Set<String> inherited = new TreeSet<>();
            type.groups().forEach(group -> inherited.addAll(mapping.groups().get(group).keySet()));
            for (Map.Entry<String, Mapping.Field> field : fields.entrySet()) {
                components.add(add(field.getKey(),
                        field.getValue(),
                        described.get(field.getKey()),
                        new Expression(variable + "." + component(field.getKey(), field.getValue()) + "()", false),
                        type.implemented() != null && inherited.contains(field.getKey())));
            }
            source.putAll(verbs(name).actions(type));
            addEvent();
        }

        /** Adds the getters of a field and returns its record component. */
        private String add(String key, Mapping.Field field, JsonNode schema, Expression path, boolean override) {
            if (!"map".equals(field.type())
                    && (schema.path("additionalProperties").isObject() || JSON.equals(field.type()))) {
                return addOpen(key, field, path.expression());
            }
            boolean list = schema.path("type").asText().equals("array");
            JsonNode item = list ? schema.path("items") : schema;
            String component;
            if (field.record() != null) {
                component = addNested(field, item, new Expression(path.expression(), list || path.list()));
                if (field.present() != null) {
                    source.put(field.present().name(),
                            javadoc(field.present().doc(), "@return " + field.present().returns()) + "public boolean "
                                    + field.present().name() + "() {\nreturn " + path.expression() + " != null;\n}\n");
                }
            } else {
                component = addValue(key,
                        field,
                        item,
                        new Expression(path.expression(), list || path.list()),
                        override);
            }
            // the mapper expects names such as created_at
            String annotation = KEYWORDS.contains(key) || !key.equals(key.toLowerCase(Locale.ROOT))
                    || field.component() != null ? "@JsonProperty(\"" + key + "\") " : "";
            return annotation + (list ? "List<" + component + ">" : component) + " " + component(key, field);
        }

        /**
         * Adds what only payloads have. The enum for the action belongs to the event, so it cannot be a field: the text
         * is in the record of the parent, and Jackson gives a value to one record only.
         */
        private void addEvent() {
            Map<String, Mapping.Type> events = new TreeMap<>();
            mapping.types().forEach((key, other) -> {
                if (other.event() != null && name.equals(other.summary())) {
                    events.put(key, other);
                }
            });
            if (type.event() == null && events.isEmpty()) {
                return;
            }
            source.put("bind",
                    javadoc("Binds this payload to a client. Sends no request.",
                            "@param github\n           the client",
                            "@return a payload with the same content, whose objects can send requests")
                            + "@CheckReturnValue\n@Override\npublic " + name
                            + " bind(GitHub github) {\nreturn bind(github, " + name + ".class);\n}\n");
            if (type.event() == null) {
                statics = "/** Finds the type for an event. An event that nobody mapped is a plain payload. */\nstatic Class<? extends "
                        + name + "> typeOf(String eventName) {\nreturn switch (eventName) {\n"
                        + events.entrySet()
                                .stream()
                                .map(e -> "case \"" + e.getValue().event().name() + "\" -> " + e.getKey() + ".class;\n")
                                .collect(Collectors.joining())
                        + "default -> " + name + ".class;\n};\n}\n";
                return;
            }
            Set<String> sent = new TreeSet<>();
            type.schemas()
                    .stream()
                    .map(schema -> openApi.fields(schema).get("action"))
                    .filter(Objects::nonNull)
                    .forEach(action -> sent.addAll(enumValues(action)));
            Set<String> constants = sent.stream().map(CodeGenerator::constant).collect(Collectors.toSet());
            Map<String, String> actions = new TreeMap<>(type.event().actions());
            if (!actions.keySet().equals(constants)) {
                throw problem(name, type.event().name() + " has the actions " + sent);
            }
            source.put("getEventName",
                    "@Override\npublic String getEventName() {\nreturn \"" + type.event().name() + "\";\n}\n");
            if (actions.isEmpty()) {
                return; // only one thing can happen
            }
            actions.put("UNKNOWN", "An action that this version of the library does not know.");
            statics = "/** What happened. */\n" + enumBody("Action", new Mapping.EnumSpec("What happened.", actions))
                    + "\n";
            source.put("getAction",
                    javadoc("Gets what happened." + aboutUnknown("It", "getActionName"),
                            "@return the action, or null if GitHub did not send it")
                            + "@CheckForNull\npublic Action getAction() {\n"
                            + "return EnumText.parse(getActionName(), Action.UNKNOWN);\n}\n");
        }

        private String addNested(Mapping.Field field, JsonNode schema, Expression path) {
            String record = type.record() + "." + field.record();
            Map<String, JsonNode> schemas = OpenApi.toMap(schema.path("properties"));
            check(field.fields(), List.of(schemas));
            if (field.fields().values().stream().anyMatch(Mapping.Field::secret)) {
                throw problem(name, field.record() + " cannot hold a secret, because only the whole record hides it");
            }
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, Mapping.Field> child : field.fields().entrySet()) {
                String step = prefix + (path.list() ? "map(" : "get(") + path.expression() + ", " + record + "::"
                        + component(child.getKey(), child.getValue()) + ")";
                parts.add(add(child.getKey(),
                        child.getValue(),
                        schemas.get(child.getKey()),
                        new Expression(step, path.list()),
                        false));
            }
            String declaration = "/** " + field.recordDoc() + " */\npublic record " + field.record() + "("
                    + String.join(", ", parts) + ") {\n" + constructor(field.record(), parts) + "}\n";
            String previous = nested.put(field.record(), declaration);
            if (previous != null && !previous.equals(declaration)) {
                throw problem(name, "two different records are named " + field.record());
            }
            return field.record();
        }

        /** Adds an object whose keys are data, or one whose shape depends on something else. */
        private String addOpen(String key, Mapping.Field field, String expression) {
            boolean json = JSON.equals(field.type());
            String client = json || !needsClient(type(field.type())) ? "" : root;
            String getter = getterName(key, field, "Map");
            source.put(getter,
                    javadoc(field.doc(), "@return " + (json ? field.returnText() : collectionText(field, "map")))
                            + "@CheckForNull\npublic " + (json ? "String" : "Map<String, " + field.type() + ">") + " "
                            + getter + "() {\nreturn " + prefix
                            + (json
                                    ? "toJson(" + expression + ")"
                                    : "mapValues(" + expression + ", value -> new " + field.type() + "(" + client
                                            + "value))")
                            + ";\n}\n");
            return (json ? "Object" : "Map<String, " + type(field.type()).record() + ">") + " " + component(key, field);
        }

        private String address(String address) {
            return Pattern.compile("\\{(\\w+)}").matcher(address).replaceAll(field -> {
                if (type.wraps().containsKey(field.group(1))) {
                    return variable + "." + field.group(1) + "()";
                }
                if (!fieldsOf(type).containsKey(field.group(1))) {
                    throw problem(name, "the address uses " + field.group(1) + ", which is not in the mapping");
                }
                return variable + "." + component(field.group(1), fieldsOf(type).get(field.group(1))) + "()";
            });
        }

        /** Adds the text beside an enum, because the constant for a new value does not say what GitHub sent. */
        private void addText(String getter, Mapping.Field field, Expression path, boolean override) {
            source.put(getter + "String",
                    javadoc("Gets the " + (path.list() ? "texts" : "text") + " that GitHub sent for {@link #" + getter
                            + "()}.",
                            "@return " + (path.list() ? "the texts" + readOnly("list") : "the text") + field.nullText())
                            + "@CheckForNull\n" + (override ? "@Override\n" : "") + "public "
                            + (path.list() ? "List<String>" : "String") + " " + getter + "String() {\nreturn "
                            + path.expression() + ";\n}\n");
        }

        private String addValue(String key, Mapping.Field field, JsonNode schema, Expression path, boolean override) {
            Conversion value = convert(key, field, schema, path);
            if (field.returns() != null && field.returns().contains(". ")) {
                throw problem(name, "the text about null has to fit behind this: " + field.returns());
            }
            if (field.doc() != null) {
                String getter = getterName(key, field, path.list() ? "List" : value.result());
                String kind = path.list() ? "list" : value.result().startsWith("Map<") ? "map" : null;
                String returns = kind == null ? field.returnText() : collectionText(field, kind);
                String unknown = "";
                if (field.enumName() != null) {
                    unknown = aboutUnknown(path.list() ? "An item" : "It", getter + "String");
                    addText(getter, field, path, override);
                }
                source.put(getter,
                        javadoc(field.doc() + unknown, "@return " + returns) + "@CheckForNull\n"
                                + (override ? "@Override\n" : "") + "public "
                                + (path.list() ? "List<" + value.result() + ">" : value.result()) + " " + getter
                                + "() {\nreturn " + value.expression() + ";\n}\n");
            }
            return value.stored();
        }

        /** Adds an object whose fields are beside the others, and the getter for it. */
        private void addWrapped(String component, Mapping.Field field) {
            components.add("@JsonUnwrapped " + type(field.type()).record() + " " + component);
            String getter = getterName(component, field, "");
            String result = field.type();
            String missing = field.nullWithout() == null
                    ? ""
                    : variable + "." + component + "()." + camel(field.nullWithout()) + "() == null ? null : ";
            source.put(getter,
                    javadoc(field.doc(), "@return " + (missing.isEmpty() ? field.returns() : field.returnText()))
                            + (missing.isEmpty() ? "" : "@CheckForNull\n") + "public " + result + " " + getter
                            + "() {\nreturn " + missing + "new " + result + "(root(), "
                            + (field.address() == null ? "" : address(field.address()) + ", ") + variable + "."
                            + component + "());\n}\n");
        }

        private void check(Map<String, Mapping.Field> fields, List<Map<String, JsonNode>> schemas) {
            fields.forEach((field, spec) -> {
                if (!type.schemas().containsAll(spec.onlyIn())) {
                    throw problem(name,
                            field + " is onlyIn " + spec.onlyIn() + ", and the type has the schemas " + type.schemas());
                }
                for (int i = 0; i < schemas.size(); i++) {
                    String schema = type.schemas().get(i);
                    boolean expected = spec.onlyIn().isEmpty() || spec.onlyIn().contains(schema);
                    boolean present = schemas.get(i).containsKey(field);
                    if (expected && !present) {
                        throw problem(name, schema + " has no field " + field);
                    }
                    if (present && !expected) {
                        throw problem(name, schema + " has the field " + field + " too, so change onlyIn");
                    }
                }
            });
        }

        /** Checks that a field without a type of its own has one in GitHub's description. */
        private void checkFormat(String key, Mapping.Field field, JsonNode schema, String stored) {
            if (field.doc() != null && key.endsWith("_url") && !schema.has("format")) {
                throw problem(name, key + " has no format, so it needs type URI or String");
            }
            if (field.doc() != null && key.endsWith("_at") && "String".equals(stored)) {
                throw problem(name, key + " has no format, so it needs type Instant or String");
            }
        }

        /** The text of a getter of a list or a map. The record makes each of them read-only. */
        private String collectionText(Mapping.Field field, String kind) {
            if (field.returns().contains("cannot change")) {
                throw problem(name,
                        "the generator says that it cannot change, so leave that out of: " + field.returns());
            }
            return field.returnText(readOnly(kind));
        }

        private Conversion convert(String key, Mapping.Field field, JsonNode schema, Expression path) {
            String expression = path.expression();
            String stored = scalar(key, schema);
            if (field.enumName() != null) {
                return convertEnum(stored, field.enumName(), schema, path);
            }
            String target = field.type() == null ? referenced(schema) : field.type();
            if (target == null) {
                checkFormat(key, field, schema, stored);
                target = schema.path("format").asText().equals("uri") ? "URI" : "String";
            }
            if (mapping.types().containsKey(target)) {
                return convertObject(target, path);
            }
            return switch (target) {
                case "bytes" -> new Conversion(stored,
                        "byte[]",
                        prefix + "decode(" + variable + ".encoding(), " + expression + ")");
                case "Boolean" -> {
                    if (!"String".equals(stored)) {
                        throw problem(name, key + " is no text, so it cannot have the type Boolean");
                    }
                    yield new Conversion(stored, target, prefix + "get(" + expression + ", \"1\"::equals)");
                }
                case "Instant", "Long" -> new Conversion(target, target, expression);
                case "map" -> new Conversion("Map<String, String>", "Map<String, String>", expression);
                case "String", "URI" -> {
                    if (stored == null) {
                        throw problem(name, key + " needs a type or a record");
                    }
                    yield target.equals("URI") && !path.list()
                            ? new Conversion(stored, target, prefix + "parseUri(" + expression + ")")
                            : new Conversion(stored, stored, expression);
                }
                default -> throw problem(name, key + " has unknown type " + target);
            };
        }

        private Conversion convertEnum(String stored, String type, JsonNode schema, Expression path) {
            Set<String> values = enumValues(schema);
            checkEnum(name, type, enumSpec(name, type), values);
            String expression = constants(path.expression(), prefix + (path.list() ? "map(" : "get("), values);
            String constant = "EnumText.parse(" + (path.list() ? "value" : expression) + ", " + type + ".UNKNOWN)";
            return new Conversion(stored,
                    type,
                    path.list() ? prefix + "map(" + expression + ", value -> " + constant + ")" : constant);
        }

        private Conversion convertObject(String target, Expression path) {
            Mapping.Type other = type(target);
            // the object inside another one can belong elsewhere, so the request does not say where it is
            String client = needsClient(other) ? root + (isPlacedByRequest(other) ? "null, " : "") : "";
            return new Conversion(other.record(),
                    target,
                    prefix + (path.list() ? "map(" : "get(") + path.expression() + ", value -> new " + target + "("
                            + client + "value))");
        }

        /** Tells whether another type wraps this one and gives it an address. */
        private boolean isPlaced() {
            return mapping.types()
                    .values()
                    .stream()
                    .flatMap(other -> other.wraps().values().stream())
                    .anyMatch(wrapped -> name.equals(wrapped.type()) && wrapped.address() != null);
        }

        private String scalar(String key, JsonNode schema) {
            return switch (schema.path("type").asText()) {
                case "boolean" -> "Boolean";
                case "integer" -> isLarge(key, schema) ? "Long" : "Integer";
                case "number" -> "Double";
                case "string" -> schema.path("format").asText().equals("date-time") ? "Instant" : "String";
                default -> null;
            };
        }

        /** Generates a text without the values, so that a secret does not end up in logs. */
        private String secret() {
            return fieldsOf(type).values().stream().anyMatch(Mapping.Field::secret)
                    ? "/** Leaves out the values, because one of them is a secret. */\n@Override\npublic String toString() {\nreturn \""
                            + type.record() + "(secret)\";\n}\n"
                    : "";
        }

        /** Tells Jackson which class to make for each item of a list. */
        private String subtypes() {
            if (type.subtypes() == null) {
                return "";
            }
            String types = type.subtypes()
                    .types()
                    .entrySet()
                    .stream()
                    .map(entry -> "@JsonSubTypes.Type(value = " + entry.getKey() + ".class, names = {"
                            + entry.getValue().stream().map(v -> "\"" + v + "\"").collect(Collectors.joining(", "))
                            + "})")
                    .collect(Collectors.joining(",\n"));
            return "@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = \""
                    + type.subtypes().property() + "\", visible = true, defaultImpl = " + type.subtypes().other()
                    + ".class)\n@JsonSubTypes({" + types + "})\n";
        }

        String classSource() {
            boolean part = type.isPart();
            boolean root = needsClient(type);
            boolean request = isPlacedByRequest(type);
            String parent = part ? "" : " extends " + (type.summary() == null ? type.reference() : type.summary());
            String interfaces = part || type.summary() != null
                    ? ""
                    : " implements " + (type.implemented() == null ? "GHSnapshot" : type.implemented());
            StringBuilder body = new StringBuilder(javadoc(type.doc()));
            body.append(subtypes());
            body.append("public class " + name + parent + interfaces + " {\n\n" + statics);
            body.append("private final " + type.record() + " " + variable + ";\n");
            if (part && root) {
                body.append("private final GitHub root;\n");
            }
            if (part) {
                body.append("\n" + name + "(" + (root ? "GitHub root, " : "") + type.record() + " " + variable + ") {\n"
                        + (root ? "this.root = root;\n" : ""));
            } else {
                body.append(
                        "\n@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n" + name + "(@JacksonInject GitHub root, "
                                + (request ? "@CheckForNull @JacksonInject GHEndpoint request, " : "") + type.record()
                                + " " + variable + ") {\nsuper(root, "
                                + (type.summary() == null
                                        ? address(type.address())
                                        : (request ? "request, " : "") + variable + ".summary()")
                                + ");\n");
            }
            body.append("this." + variable + " = " + variable + ";\n}\n\n");
            if (isPlaced()) {
                body.append(name + "(GitHub root, GHEndpoint endpoint, " + type.record() + " " + variable
                        + ") {\nsuper(root, endpoint);\nthis." + variable + " = " + variable + ";\n}\n\n");
            }
            body.append(String.join("\n", source.values()));
            if (!part) {
                body.append("\n@Override\nRecord record() {\nreturn " + variable + ";\n}\n");
            }
            return body + "}\n";
        }

        String recordSource() {
            String names = type.schemas()
                    .stream()
                    .map(s -> "{@code " + s.replace("+", "} and {@code ") + "}")
                    .collect(Collectors.joining(" and "));
            String one = names.contains(" and ")
                    ? "The fields of GitHub's " + names + " schemas."
                    : "Mirrors GitHub's " + names + " schema.";
            String doc = type.recordDoc() != null
                    ? type.recordDoc()
                    : type.schemas().size() == 1 ? one : "The fields that GitHub's " + names + " schemas share.";
            String row = type.row()
                    ? "@JsonFormat(shape = JsonFormat.Shape.ARRAY)\n@JsonPropertyOrder({"
                            + type.fields().keySet().stream().map(f -> '"' + f + '"').collect(Collectors.joining(", "))
                            + "})\n"
                    : "";
            return "/** " + doc + " */\n" + row + "public record " + type.record() + "(" + String.join(", ", components)
                    + ") {\n" + constructor(type.record(), components) + (nested.isEmpty() ? "" : "\n") + secret()
                    + String.join("\n", nested.values()) + "}\n";
        }
    }

    /** Generates the methods of one class of options. */
    private final class Setters {

        /** What the caller gives, and what to send for it. */
        private record Argument(
            String type,
            String expression) {
        }
        private final Map<String, String> methods = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final String name;
        private final Mapping.Options options;

        Setters(String name, Mapping.Options options) {
            this.name = name;
            this.options = options;
            for (Map.Entry<String, Mapping.Value> entry : options.values().entrySet()) {
                add(entry.getKey(), entry.getValue());
            }
        }

        private void add(String key, Mapping.Value value) {
            JsonNode schema = null;
            for (String operation : options.operations()) {
                schema = values(options, operation).get(key);
                if (schema == null) {
                    throw problem(name, operation + " has no value " + key);
                }
            }
            String method = value.name() == null ? camel(key.substring(key.indexOf('.') + 1)) : value.name();
            value.more().forEach((other, spec) -> addObject(other, key, spec));
            if (value.options() != null) {
                checkNested(key, value);
            }
            if (value.map() || !value.parts().isEmpty()) {
                addObject(method, key, value);
            } else if (value.options() != null) {
                addNested(method, key, value);
            } else {
                addValue(method, key, value, schema);
            }
        }

        /** Adds an entry to an object. The caller chooses the key. */
        private void addEntry(String method, String key, Mapping.Value value) {
            if (!value.parts().containsKey("key")) {
                throw problem(name, key + " needs a text for key");
            }
            String chosen = value.param() == null ? "key" : value.param();
            List<VerbGenerator.Param> params = new ArrayList<>();
            Map<String, String> entries = new LinkedHashMap<>();
            value.parts().forEach((part, text) -> {
                params.add(VerbGenerator.Param.of(part.equals("key") ? chosen : part, text));
                entries.put(part, part);
            });
            entries.remove("key");
            String start = "(\"" + key + "\", " + chosen;
            if (entries.isEmpty()) {
                setter(method, params, "clearIn" + start + ")", value.doc());
            } else {
                setter(method,
                        params,
                        "putInto" + start + ", " + (entries.containsKey("value") ? "value" : mapOf(entries)) + ")",
                        value.doc());
            }
        }

        /** Adds a method for an object that has only options. GitHub can require some, and those have defaults. */
        private void addNested(String method, String key, Mapping.Value value) {
            VerbGenerator.Param inner = VerbGenerator.consumer(value.options(), "options", "the settings");
            setter(method,
                    List.of(inner),
                    "put(\"" + key + "\", " + VerbGenerator.fill(value.options(), "options")
                            + (value.defaults().isEmpty()
                                    ? ".snapshot()"
                                    : ".snapshotWith(" + mapOf(new TreeMap<>(value.defaults())) + ")")
                            + ")",
                    value.doc());
        }

        /**
         * Adds a method that takes the parts of an object as parameters. There is a second one for the optional part,
         * or for the options of the object.
         */
        private void addObject(String method, String key, Mapping.Value value) {
            if (value.map()) {
                addEntry(method, key, value);
                return;
            }
            String start = (value.append() ? "add" : "put") + "(\"" + key + "\", ";
            List<VerbGenerator.Param> parts = VerbGenerator.params(value.parts());
            setter(method, parts, start + object(key, value, parts) + ")", value.doc());
            if (value.optional() != null) {
                List<VerbGenerator.Param> fewer = parts.stream()
                        .filter(part -> !part.json().equals(value.optional()))
                        .toList();
                setter(method, fewer, start + object(key, value, fewer) + ")", value.doc());
            }
            if (value.options() != null) {
                VerbGenerator.Param inner = VerbGenerator.consumer(value.options(), "options", "the optional values");
                setter(method,
                        Stream.concat(parts.stream(), Stream.of(inner)).toList(),
                        start + VerbGenerator.values(value.options(), "options", puts(key, value, parts))
                                + ".snapshot())",
                        value.doc());
            }
        }

        private void addValue(String method, String key, Mapping.Value value, JsonNode schema) {
            if (key.contains(".") && value.clear() != null) {
                throw problem(name, key + " is inside an object, so clear cannot remove it");
            }
            String param = value.param() == null ? method : value.param();
            Argument argument = value.enumName() == null
                    ? argument(key, value, schema, param)
                    : enumArgument(key, value, param);
            if (value.emptyText() && !argument.type().equals("String")) {
                throw problem(name, key + " is no text, so emptyText cannot remove it");
            }
            setter(method,
                    List.of(new VerbGenerator.Param(argument.type(), param, value.value())),
                    put(key, value.expression() == null ? argument.expression() : value.expression()),
                    value.doc(),
                    value.clear() == null ? null : "clear" + capitalize(method));
            if (value.clear() != null) {
                setter("clear" + capitalize(method),
                        List.of(),
                        value.emptyText() ? put(key, "\"\"") : "clear(\"" + key + "\")",
                        value.clear());
            }
        }

        private Argument argument(String key, Mapping.Value value, JsonNode schema, String param) {
            if (value.type() != null) {
                return new Argument(value.type(), param);
            }
            if (value.csv()) {
                return new Argument("String...", "String.join(\",\", " + param + ")");
            }
            return switch (schema.path("type").asText()) {
                case "array" -> schema.at("/items/type").asText().equals("integer")
                        ? new Argument("long...", "LongStream.of(" + param + ").boxed().toList()")
                        : new Argument("String...", "List.of(" + param + ")");
                case "boolean" -> new Argument("boolean", param);
                case "integer" -> new Argument(isLarge(key, schema) ? "long" : "int", param);
                case "string" -> schema.path("format").asText().equals("date-time")
                        ? new Argument("Instant", "GitHubClient.printInstant(" + param + ")")
                        : new Argument("String", param);
                default -> throw problem(name, key + " needs a type");
            };
        }

        /** Checks that options fit the object that they go into. */
        private void checkNested(String key, Mapping.Value value) {
            Mapping.Options inner = mapping.options().get(value.options());
            if (inner == null) {
                throw problem(name, "the mapping has no options " + value.options());
            }
            for (String operation : options.operations()) {
                Set<String> allowed = openApi.values(operation, pathOf(key)).keySet();
                if (!allowed.containsAll(inner.values().keySet())) {
                    throw problem(name, key + " has only " + allowed + ", which does not fit " + value.options());
                }
                Set<String> required = openApi.required(operation, pathOf(key));
                if (!value.parts().isEmpty()) {
                    Set<String> parts = VerbGenerator.names(VerbGenerator.params(value.parts()));
                    if (!allowed.containsAll(parts) || !parts.containsAll(required)) {
                        throw problem(name,
                                key + " takes " + allowed + " and requires " + required + ", which does not fit "
                                        + parts);
                    }
                } else if (!value.defaults().keySet().equals(required)) {
                    throw problem(name, key + " requires " + required + ", so it needs a default for each");
                }
            }
        }

        private void checkOptionEnum(String type, Set<String> values) {
            Mapping.EnumSpec own = options.enums().get(type);
            checkEnum(name, type, own == null ? enumSpec(name, type) : own, values);
            Set<String> constants = values.stream().map(CodeGenerator::constant).collect(Collectors.toSet());
            if (own != null && !constants.containsAll(own.values().keySet())) {
                throw problem(name, type + " has values that GitHub does not accept: it accepts " + values);
            }
        }

        private Argument enumArgument(String key, Mapping.Value value, String param) {
            String type = value.enumName();
            if (value.csv()) {
                // GitHub describes the parts of a text with commas in words only
                Set<String> values = options.enums()
                        .get(type)
                        .values()
                        .keySet()
                        .stream()
                        .map(constant -> constant.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet());
                return new Argument(type + "...",
                        "join(" + param + ", value -> " + spelling(type, values, "", "value") + ")");
            }
            Set<String> values = Set.of();
            for (String operation : options.operations()) {
                values = enumValues(values(options, operation).get(key));
                if (!values.containsAll(value.mistakes())) {
                    throw problem(name, key + " accepts only " + values + ", so remove the mistakes from the mapping");
                }
                values.removeAll(value.mistakes());
                checkOptionEnum(type, values);
            }
            return new Argument(type, spelling(type, values, "", param));
        }

        /** Writes an object. Only RequestValues knows how GitHub spells an enum, and Map.of cannot hold null. */
        private String object(String key, Mapping.Value value, List<VerbGenerator.Param> parts) {
            if (!value.nulls().isEmpty() || parts.stream().anyMatch(part -> mapping.enums().containsKey(part.type()))) {
                return VerbGenerator.values(null, null, puts(key, value, parts)) + ".snapshot()";
            }
            Map<String, String> entries = new LinkedHashMap<>();
            parts.forEach(part -> entries.put(part.json(), partExpression(key, part)));
            entries.putAll(new TreeMap<>(value.sends()));
            return mapOf(entries);
        }

        /** Writes one part of an object. The operation decides how to spell an enum. */
        private String partExpression(String key, VerbGenerator.Param part) {
            if (!mapping.enums().containsKey(part.type())) {
                return part.type().equals("Instant") ? "GitHubClient.printInstant(" + part.java() + ")" : part.java();
            }
            return enumParameter(name,
                    part.type(),
                    part.java(),
                    openApi.values(options.operations().get(0), pathOf(key)).get(part.json()));
        }

        private List<String> pathOf(String key) {
            return Stream.concat(options.path().stream(), Stream.of(key)).toList();
        }

        private String puts(String key, Mapping.Value value, List<VerbGenerator.Param> parts) {
            return parts.stream().map(part -> part.put(partExpression(key, part))).collect(Collectors.joining())
                    + VerbGenerator.sends(value.sends()) + VerbGenerator.nulls(value.nulls());
        }

        private void setter(String method, List<VerbGenerator.Param> params, String expression, String doc) {
            setter(method, params, expression, doc, null);
        }

        /**
         * Adds a method that checks its arguments first. The message names what removes the value, if anything does.
         */
        private void setter(String method,
                List<VerbGenerator.Param> params,
                String expression,
                String doc,
                String clear) {
            String checks = params.stream()
                    .filter(param -> !PRIMITIVES.contains(param.type()))
                    .map(param -> "notNull(" + param.java() + ", \"" + method + "\", \"" + param.java() + "\""
                            + (clear == null ? "" : ", \"" + clear + "\"") + ");\n")
                    .collect(Collectors.joining());
            VerbGenerator.addMethod(methods,
                    name,
                    method,
                    params,
                    checks + "return " + expression + ";",
                    doc,
                    "@return these options");
        }
    }

    /** Fields other than ids whose numbers can exceed an int. GitHub's description gives no range for them. */
    private static final Set<String> LARGE = Set.of("disk_usage", "download_count", "size", "size_in_bytes", "space");

    private static final Set<String> PRIMITIVES = Set.of("boolean", "int", "long");

    static final Path SOURCES = Path.of("src/main/java/org/kohsuke/github/v2");

    static final Path REFLECTION = Path
            .of("src/main/resources/META-INF/native-image/org.kohsuke/github-api-v2/reflect-config.json");

    static final Path NO_REFLECTION = Path.of("src/test/resources/v2-no-reflection-list");
    static final Path OLD_API = Path.of("src/generator/old-api.csv");
    static final Path UNCOVERED = Path.of("src/generator/uncovered.txt");
    static final Path UNMAPPED = Path.of("src/generator/unmapped.txt");
    private static final Path EXTRACT = Path.of("src/generator/openapi.json");
    static final Path MAPPING = Path.of("src/generator/mapping");
    private static final String HEADER = "// Generated by CodeGenerator. Do not edit: see docs/generator.md\n";
    private static final String PACKAGE = "org.kohsuke.github.v2";
    static final String RECORDS = PACKAGE + ".internal.records";
    /** Groups of imports, in the order that the formatter uses. */
    private static final List<List<String>> IMPORTS = List.of(
            List.of("com.fasterxml.jackson.annotation.JacksonInject",
                    "com.fasterxml.jackson.annotation.JsonCreator",
                    "com.fasterxml.jackson.annotation.JsonFormat",
                    "com.fasterxml.jackson.annotation.JsonProperty",
                    "com.fasterxml.jackson.annotation.JsonPropertyOrder",
                    "com.fasterxml.jackson.annotation.JsonSubTypes",
                    "com.fasterxml.jackson.annotation.JsonTypeInfo",
                    "com.fasterxml.jackson.annotation.JsonUnwrapped",
                    "org.kohsuke.github.v2.internal.GitHubClient"),
            List.of("java.io.InputStream",
                    "java.net.URI",
                    "java.time.Instant",
                    "java.util.Collections",
                    "java.util.List",
                    "java.util.Map",
                    "java.util.Optional",
                    "java.util.function.Consumer",
                    "java.util.stream.LongStream"),
            List.of("javax.annotation.CheckForNull", "javax.annotation.CheckReturnValue"));

    /** The type of a field that the caller reads by itself. */
    private static final String JSON = "JSON";

    private static final Set<String> KEYWORDS = Set.of("private", "default", "public", "protected", "package");

    /** The records of the 2.x API. A native image reads their components, so their entries list all of them. */
    static final String RECORDS_PACKAGE = "org.kohsuke.github.v2.internal.records.";

    /**
     * Writes the generated files.
     *
     * @param args
     *            nothing, or the paths of GitHub's descriptions to take a new extract from, github.com first
     * @throws IOException
     *             if a file cannot be read or written
     */
    public static void main(String[] args) throws IOException {
        if (args.length > 0) {
            JsonNode full = new ObjectMapper().readTree(Path.of(args[0]).toFile());
            Map<String, JsonNode> others = new TreeMap<>();
            for (String file : List.of(args).subList(1, args.length)) {
                JsonNode other = new ObjectMapper().readTree(Path.of(file).toFile());
                others.put(other.at("/info/x-github-plan").asText(), other);
            }
            Files.writeString(EXTRACT,
                    new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                            .writeValueAsString(OpenApi.extract(full, others, Mapping.read(MAPPING))) + "\n");
        }
        CodeGenerator generator = fromRepository();
        for (Map.Entry<String, String> file : generator.generate().entrySet()) {
            Files.createDirectories(path(file).getParent());
            Files.writeString(path(file), file.getValue());
        }
        Files.writeString(UNMAPPED, generator.unmapped());
        Files.writeString(UNCOVERED, generator.uncovered(Files.readAllLines(OLD_API)));
        Files.writeString(REFLECTION, generator.reflectionConfig(Files.readString(REFLECTION)));
        Files.writeString(NO_REFLECTION, generator.noReflectionList(Files.readString(NO_REFLECTION)));
    }

    /** Says where the text is that an enum does not know. */
    private static String aboutUnknown(String subject, String getter) {
        return " " + subject + " is {@code UNKNOWN} for a value that this version does not know, and {@link #" + getter
                + "()} has the text.";
    }

    private static void addMissing(String prefix,
            Map<String, Mapping.Field> fields,
            Map<String, JsonNode> schema,
            Set<String> missing) {
        schema.forEach((key, value) -> {
            Mapping.Field field = fields.get(key);
            if (field == null) {
                missing.add(prefix + key);
            } else if (field.fields() != null) {
                JsonNode object = value.has("items") ? value.get("items") : value;
                addMissing(prefix + key + ".", field.fields(), OpenApi.toMap(object.path("properties")), missing);
            }
        });
    }

    private static String capitalize(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String component(String key, Mapping.Field field) {
        if (field.component() != null) {
            return field.component();
        }
        return KEYWORDS.contains(key) ? "is" + capitalize(key) : camel(key);
    }

    private static String constant(String value) {
        return value.replace("+1", "plus_one")
                .replaceFirst("(^|-)-1$", "$1minus_one")
                .replaceFirst("^2fa", "two_factor") // no Java name starts with a digit
                .replaceAll("(?<=[a-z])(?=[A-Z])", "_")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[- ]", "_");
    }

    /** Translates the values that differ from the names of their constants, such as {@code +1}. */
    private static String constants(String expression, String apply, Set<String> values) {
        String names = values.stream()
                .filter(value -> !constant(value).equalsIgnoreCase(value))
                .map(value -> "\"" + value + "\", \"" + constant(value) + "\"")
                .collect(Collectors.joining(", "));
        return names.isEmpty()
                ? expression
                : apply + expression + ", value -> Map.of(" + names + ").getOrDefault(value, value))";
    }

    /** Generates a constructor that makes the lists and maps of a record read-only. Other records need none. */
    private static String constructor(String record, List<String> components) {
        String lists = components.stream()
                .filter(component -> component.matches(".*\\b(List|Map)<.*"))
                .map(component -> {
                    String name = component.substring(component.lastIndexOf(' ') + 1);
                    return name + " = " + name + " == null ? null : Collections.unmodifiable"
                            + (component.contains("Map<") ? "Map(" : "List(") + name + ");\n";
                })
                .collect(Collectors.joining());
        return lists.isEmpty() ? "" : "\npublic " + record + " {\n" + lists + "}\n";
    }

    private static Set<String> enumValues(JsonNode schema) {
        Set<String> values = new TreeSet<>();
        schema.path("enum").forEach(value -> {
            if (!value.isNull()) {
                values.add(value.asText());
            }
        });
        return values;
    }

    private static boolean isGenerated(String name, Map<String, Boolean> names) {
        return names.containsKey(name.replaceFirst("\\$.*", ""));
    }

    private static boolean isLarge(String key, JsonNode schema) {
        return key.equals("id") || key.endsWith("_id") || LARGE.contains(key)
                || schema.path("format").asText().equals("int64");
    }

    private static String mapOf(Map<String, String> entries) {
        return "Map.of(" + entries.entrySet()
                .stream()
                .map(entry -> "\"" + entry.getKey() + "\", " + entry.getValue())
                .collect(Collectors.joining(", ")) + ")";
    }

    private static void omit(String omitted, Map<String, Set<String>> missing) {
        Pattern pattern = Pattern.compile(omitted.replace(".", "\\.").replace("*", ".*"));
        boolean used = false;
        for (Map.Entry<String, Set<String>> entry : missing.entrySet()) {
            used |= entry.getValue()
                    .removeIf(field -> pattern.matcher(field).matches()
                            || pattern.matcher(entry.getKey() + "." + field).matches());
        }
        if (!used) {
            throw problem("omitted", "no field matches " + omitted);
        }
    }

    /** Generates the method that adds the owner to a value like {@code owner:branch}. */
    private static String ownerMethod(String type, Mapping.Options options) {
        return options.values()
                .entrySet()
                .stream()
                .filter(value -> value.getValue().owner())
                .map(value -> "\n/** Adds the owner to {@code " + value.getKey()
                        + "} if it has none. GitHub ignores the value otherwise. */\n" + type
                        + " withOwner(String owner) {\nObject value = snapshot().get(\"" + value.getKey()
                        + "\");\nreturn value == null || value.toString().contains(\":\") ? this : put(\""
                        + value.getKey() + "\", owner + \":\" + value);\n}\n")
                .collect(Collectors.joining());
    }

    private static String packageOf(String source) {
        Matcher matcher = Pattern.compile("(?m)^package (.*);$").matcher(source);
        if (!matcher.find()) {
            throw new IllegalStateException("No package in " + source);
        }
        return matcher.group(1);
    }

    private static IllegalStateException problem(String owner, String text) {
        return new IllegalStateException(owner + ": " + text);
    }

    private static String readOnly(String kind) {
        return ", in a " + kind + " that cannot change";
    }

    /**
     * Says how to send an enum: GHOptions writes {@code long-running} unless told otherwise. A few enums follow no
     * rule, such as one with {@code reactions-+1} and {@code reactions-thinking_face}, or {@code 2fa_disabled}. Those
     * need a text for each exception. Outside of options, the methods for it need a prefix.
     */
    private static String spelling(String type, Set<String> values, String prefix, String variable) {
        if (values.stream().allMatch(value -> value.equals(value.toUpperCase(Locale.ROOT)))) {
            return prefix + "toUpperCase(" + variable + ")";
        }
        boolean snake = values.stream().noneMatch(value -> value.contains("-"))
                && values.stream().anyMatch(value -> value.contains("_"));
        char separator = snake ? '_' : '-';
        String exceptions = new TreeSet<>(values).stream()
                .filter(value -> !constant(value).toLowerCase(Locale.ROOT).replace('_', separator).equals(value))
                .map(value -> variable + " == " + type + "." + constant(value) + " ? \"" + value + "\" : ")
                .collect(Collectors.joining());
        // not a switch, because javac adds a class for a switch on an enum
        return exceptions + (snake ? prefix + "toSnakeCase(" + variable + ")" : variable);
    }

    static String camel(String name) {
        return Pattern.compile("_(\\w)").matcher(name).replaceAll(m -> m.group(1).toUpperCase(Locale.ROOT));
    }

    static CodeGenerator fromRepository() throws IOException {
        return new CodeGenerator(new OpenApi(new ObjectMapper().readTree(EXTRACT.toFile())), Mapping.read(MAPPING));
    }

    /** Names a getter: {@code hasWiki}, {@code canMembersFork}, {@code isTemplate} or {@code getSize}. */
    static String getterName(String key, Mapping.Field field, String type) {
        if (field.name() != null) {
            return field.name();
        }
        String name = field.component() == null ? camel(key) : field.component();
        if (!type.equals("Boolean")) {
            return "get" + capitalize(name);
        }
        if (key.startsWith("has_") || key.startsWith("is_")) {
            return name;
        }
        return key.contains("_can_")
                ? "can" + capitalize(name.replaceFirst("Can(?=[A-Z])", ""))
                : "is" + capitalize(name);
    }
    static String javadoc(String text, String... tags) {
        return "/**\n * " + text + "\n" + (tags.length == 0 ? "" : " *\n")
                + Pattern.compile("^", Pattern.MULTILINE)
                        .matcher(String.join("\n", tags))
                        .replaceAll(" * ")
                        .replaceFirst("^ \\* $", "")
                + (tags.length == 0 ? "" : "\n") + " */\n";
    }

    /** Finds where a generated file goes, from its package. */
    static Path path(Map.Entry<String, String> file) {
        String below = packageOf(file.getValue()).substring(PACKAGE.length())
                .replaceFirst("^\\.", "")
                .replace('.', '/');
        return SOURCES.resolve(below).resolve(file.getKey() + ".java");
    }

    /** Generates the call that sets a value, at the top or inside an object. */
    static String put(String key, String expression) {
        return key.contains(".")
                ? "putInto(\"" + key.replace(".", "\", \"") + "\", " + expression + ")"
                : "put(\"" + key + "\", " + expression + ")";
    }

    private final Mapping mapping;

    private final OpenApi openApi;

    CodeGenerator(OpenApi openApi, Mapping mapping) {
        this.openApi = openApi;
        this.mapping = mapping;
    }

    private void add(Map<String, String> files, String name, String source) {
        String code = source.replaceAll("(?s)/\\*.*?\\*/", "");
        Set<String> records = mapping.types().values().stream().map(Mapping.Type::record).collect(Collectors.toSet());
        boolean isRecord = records.contains(name);
        List<List<String>> known = new ArrayList<>(IMPORTS);
        if (!isRecord) {
            known.set(0,
                    Stream.concat(IMPORTS.get(0).stream(), records.stream().sorted().map(r -> RECORDS + "." + r))
                            .toList());
        }
        String imports = known.stream()
                .map(group -> group.stream()
                        .filter(i -> Pattern.compile("(?<![\\w.])" + i.substring(i.lastIndexOf('.') + 1) + "\\b")
                                .matcher(code)
                                .find())
                        .map(i -> "import " + i + ";\n")
                        .collect(Collectors.joining()))
                .filter(group -> !group.isEmpty())
                .map(group -> group + "\n")
                .collect(Collectors.joining());
        String text = HEADER + "package " + (isRecord ? RECORDS : PACKAGE) + ";\n\n" + imports + source;
        String previous = files.put(name, text);
        if (previous != null && !previous.equals(text)) {
            throw problem(name, "generated twice, with different content");
        }
    }

    /** Checks that an enum has a constant for every value that GitHub documents. */
    private void checkEnum(String owner, String name, Mapping.EnumSpec spec, Set<String> values) {
        for (String value : values) {
            if (!spec.values().containsKey(constant(value))) {
                throw problem(owner, name + " has no value for " + value);
            }
        }
    }

    /** Names every generated class, including nested ones, and tells whether Jackson uses it. */
    private Map<String, Boolean> classNames() throws IOException {
        Map<String, Boolean> names = new TreeMap<>();
        for (Map.Entry<String, String> file : generate().entrySet()) {
            Matcher matcher = Pattern.compile("(?m)^(?:public |final )?(class|record|enum) (\\w+)")
                    .matcher(file.getValue());
            boolean mapped = file.getValue().contains("Record") || file.getKey().endsWith("Reference")
                    || file.getValue().contains(" extends GHPageData<");
            while (matcher.find()) {
                boolean nested = !matcher.group(2).equals(file.getKey());
                names.put(packageOf(file.getValue()) + "." + file.getKey() + (nested ? "$" + matcher.group(2) : ""),
                        mapped);
            }
        }
        return names;
    }

    private String enumBody(String name, Mapping.EnumSpec spec) {
        return "public enum " + name + " {\n"
                + new TreeMap<>(spec.values()).entrySet()
                        .stream()
                        .map(value -> "/** " + value.getValue() + " */\n" + value.getKey())
                        .collect(Collectors.joining(",\n"))
                + "\n}\n";
    }

    private Mapping.EnumSpec enumSpec(String owner, String name) {
        Mapping.EnumSpec spec = mapping.enums().get(name);
        if (spec == null) {
            throw problem(owner, "the mapping has no enum " + name);
        }
        return spec;
    }

    private Map<String, Mapping.Field> fieldsOf(Mapping.Type type) {
        Map<String, Mapping.Field> fields = new LinkedHashMap<>();
        type.groups().forEach(group -> fields.putAll(mapping.groups().get(group)));
        fields.putAll(type.fields());
        return fields;
    }

    /** Finds the fields of the types that a type extends. */
    private Map<String, Mapping.Field> inheritedFields(Mapping.Type type) {
        Map<String, Mapping.Field> fields = new LinkedHashMap<>();
        for (String parent = type.summary(); parent != null; parent = type(parent).summary()) {
            fields.putAll(fieldsOf(type(parent)));
        }
        return fields;
    }

    /** Tells whether GitHub does not say where the object is, so that it needs the address of the request. */
    private boolean isPlacedByRequest(Mapping.Type type) {
        return type.summary() != null
                ? isPlacedByRequest(mapping.types().get(type.summary()))
                : type.address() != null && type.address().contains("(request, ");
    }

    private Set<String> missingFields(String name, Mapping.Type type) {
        Set<String> fields = new TreeSet<>();
        List<Map<String, JsonNode>> schemas = openApi.schemas(type);
        addMissing("", fieldsOf(type), schemas.get(0), fields);
        schemas.forEach(schema -> fields.removeIf(field -> !schema.containsKey(field.split("\\.")[0])));
        fields.removeAll(inheritedFields(type).keySet());
        type.wraps()
                .values()
                .forEach(wrapped -> fields.removeAll(openApi.fields(type(wrapped.type()).schemas().get(0)).keySet()));
        // One schema can serve a summary and its full type
        mapping.types()
                .values()
                .stream()
                .filter(full -> name.equals(full.summary()) && full.schemas().equals(type.schemas()))
                .forEach(full -> fields.removeAll(fieldsOf(full).keySet()));
        return fields;
    }

    private String optionsSource(String name, Mapping.Options options) {
        for (String operation : options.operations()) {
            for (String required : openApi.required(operation, options.path())) {
                if (!options.has(required)) {
                    throw problem(name, operation + " requires " + required);
                }
            }
        }
        StringBuilder source = new StringBuilder(javadoc(options.doc()));
        boolean query = mapping.collections()
                .values()
                .stream()
                .anyMatch(c -> c.list() != null && name.equals(c.list().options())
                        && !openApi.operation(c.list().operation()).fixedSize());
        source.append(
                "public class " + name + (query ? " extends GHQuery<" : " extends GHOptions<") + name + "> {\n\n");
        for (Map.Entry<String, Mapping.EnumSpec> entry : new TreeMap<>(options.enums()).entrySet()) {
            source.append("/** " + entry.getValue().doc() + " */\n")
                    .append(enumBody(entry.getKey(), entry.getValue()))
                    .append("\n");
        }
        source.append(javadoc("Creates options with nothing set.") + "public " + name + "() {\n}\n\n");
        new Setters(name, options).methods.values().forEach(method -> source.append(method).append("\n"));
        return source + "@Override\n" + name + " newInstance() {\nreturn new " + name + "();\n}\n"
                + ownerMethod(name, options) + "}\n";
    }

    /** Finds the type for a schema that GitHub refers to by name. */
    private String referenced(JsonNode schema) {
        if (!schema.has("$ref")) {
            return null;
        }
        String schemaName = schema.get("$ref").asText().replaceAll(".*/(nullable-)?", "");
        return mapping.types()
                .entrySet()
                .stream()
                .filter(e -> e.getValue().schemas().contains(schemaName))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No type has schema " + schemaName));
    }

    private Mapping.Type type(String name) {
        Mapping.Type type = mapping.types().get(name);
        if (type == null) {
            throw new IllegalStateException("The mapping has no type " + name);
        }
        return type;
    }

    /** Gets what a request accepts. What is inside an object has its own entry if the mapping reaches into it. */
    private Map<String, JsonNode> values(Mapping.Options options, String operation) {
        Map<String, JsonNode> values = openApi.values(operation, options.path());
        Stream.concat(options.required().stream(), options.values().keySet().stream())
                .filter(key -> key.contains("."))
                .map(key -> key.substring(0, key.indexOf('.')))
                .distinct()
                .toList()
                .forEach(object -> OpenApi.toMap(values.remove(object).path("properties"))
                        .forEach((key, value) -> values.put(object + "." + key, value)));
        return values;
    }

    private VerbGenerator verbs(String name) {
        return new VerbGenerator(this, openApi, mapping, name);
    }

    /** Writes a parameter that is an enum the way that GitHub spells it. */
    String enumParameter(String owner, String type, String parameter, JsonNode schema) {
        Set<String> values = schema == null ? Set.of() : enumValues(schema);
        if (values.isEmpty()) {
            throw problem(owner, "GitHub lists no values for " + parameter + ", so it cannot be a " + type);
        }
        checkEnum(owner, type, enumSpec(owner, type), values);
        return spelling(type, values, "GHOptions.", parameter);
    }

    /** Generates every file, by class name. */
    Map<String, String> generate() throws IOException {
        Map<String, String> files = new TreeMap<>();
        for (Map.Entry<String, Mapping.EnumSpec> entry : mapping.enums().entrySet()) {
            add(files, entry.getKey(), javadoc(entry.getValue().doc()) + enumBody(entry.getKey(), entry.getValue()));
        }
        for (Map.Entry<String, Mapping.Type> entry : mapping.types().entrySet()) {
            Mapping.Type type = entry.getValue();
            Getters getters = new Getters(entry.getKey(), type);
            add(files, type.record(), getters.recordSource());
            add(files, entry.getKey(), getters.classSource());
        }
        for (Map.Entry<String, Mapping.Options> entry : mapping.options().entrySet()) {
            add(files, entry.getKey(), optionsSource(entry.getKey(), entry.getValue()));
        }
        for (Map.Entry<String, Mapping.Reference> entry : mapping.references().entrySet()) {
            add(files, entry.getKey(), verbs(entry.getKey()).reference(entry.getValue()));
        }
        for (Map.Entry<String, Mapping.Collection> entry : mapping.collections().entrySet()) {
            add(files, entry.getKey(), verbs(entry.getKey()).collection(entry.getValue()));
            verbs(entry.getKey()).page(entry.getValue()).forEach((name, page) -> add(files, name, page));
        }
        return files;
    }

    /** Tells whether a type holds the client: every reference does, and a part that contains other objects. */
    boolean needsClient(Mapping.Type type) {
        Map<String, JsonNode> described = openApi.allFields(type);
        return !type.isPart() || type.fields().entrySet().stream().anyMatch(field -> {
            JsonNode schema = described.get(field.getKey());
            String target = field.getValue().type() != null
                    ? field.getValue().type()
                    : schema == null ? null : referenced(schema.has("items") ? schema.get("items") : schema);
            return mapping.types().containsKey(String.valueOf(target)) && needsClient(type(target));
        });
    }

    /** Replaces the generated classes in the list of classes that need no reflection. */
    String noReflectionList(String current) throws IOException {
        Map<String, Boolean> names = classNames();
        List<String> lines = new ArrayList<>(
                current.lines().filter(line -> !isGenerated(line.strip(), names)).toList());
        names.forEach((name, mapped) -> {
            if (!mapped) {
                lines.add(name);
            }
        });
        return String.join("\n", lines) + "\n";
    }

    /** Replaces the entries of generated classes in the list of classes that a native image can reflect on. */
    String reflectionConfig(String current) throws IOException {
        Map<String, Boolean> names = classNames();
        List<String> entries = new ArrayList<>();
        String flags = null;
        for (JsonNode entry : new ObjectMapper().readTree(current)) {
            StringBuilder text = new StringBuilder();
            entry.fields().forEachRemaining(f -> {
                if (!f.getKey().equals("name")) {
                    text.append(",\n    \"" + f.getKey() + "\": " + f.getValue());
                }
            });
            flags = flags == null ? text.toString() : flags;
            String name = entry.get("name").asText();
            if (!isGenerated(name, names)) {
                entries.add("  {\n    \"name\": \"" + name + "\"" + text + "\n  }");
            }
        }
        String recordFlags = flags + ",\n    \"allRecordComponents\": true";
        for (Map.Entry<String, Boolean> name : names.entrySet()) {
            if (name.getValue()) {
                String entryFlags = name.getKey().startsWith(RECORDS_PACKAGE) ? recordFlags : flags;
                entries.add("  {\n    \"name\": \"" + name.getKey() + "\"" + entryFlags + "\n  }");
            }
        }
        return "[\n" + String.join(",\n", entries) + "\n]\n";
    }

    /**
     * Lists the operations that the old API reaches and this one does not, so that the gap can only shrink. It leaves
     * out those that need no mapping, for a reason that the mapping gives.
     *
     * @param oldApi
     *            lines with an operation, a comma and the group that maps it
     */
    String uncovered(List<String> oldApi) {
        List<String[]> missing = oldApi.stream()
                .map(line -> line.split(","))
                .filter(line -> !openApi.has(line[0]))
                .toList();
        mapping.settled().keySet().forEach(operation -> {
            if (missing.stream().noneMatch(line -> line[0].equals(operation))) {
                throw problem("settled", operation + " is no operation that the old API has and the mapping lacks");
            }
        });
        return missing.stream()
                .filter(line -> !mapping.settled().containsKey(line[0]))
                .map(line -> line[1] + ": " + line[0] + "\n")
                .sorted()
                .collect(Collectors.joining());
    }

    /** Lists what GitHub has and the mapping neither uses nor omits, so that a new extract shows new fields. */
    String unmapped() {
        Map<String, Set<String>> missing = new TreeMap<>();
        mapping.types().forEach((name, type) -> missing.put(name, missingFields(name, type)));
        mapping.options().forEach((name, options) -> {
            Set<String> values = new TreeSet<>(values(options, options.operations().get(0)).keySet());
            options.operations().forEach(operation -> values.retainAll(values(options, operation).keySet()));
            values.removeAll(options.values().keySet());
            values.removeAll(options.required());
            missing.put(name, values);
        });
        mapping.omitted().keySet().forEach(omitted -> omit(omitted, missing));
        return missing.entrySet()
                .stream()
                .flatMap(e -> e.getValue().stream().map(field -> e.getKey() + ": " + field + "\n"))
                .collect(Collectors.joining());
    }
}
