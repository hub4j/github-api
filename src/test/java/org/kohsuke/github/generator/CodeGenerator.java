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
import java.util.function.Function;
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

        /** An expression, and whether it is a list. */
        private record Expression(
            String expression,
            boolean list) {
        }
        private final String name;
        private final Map<String, String> nested = new TreeMap<>();
        private final Map<String, String> source = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        /** What comes before the fields: the formatter puts enums and static methods first. */
        private String statics = "";
        private final Mapping.Type type;
        private final String variable;

        private final List<String> components = new ArrayList<>();

        Getters(String name, Mapping.Type type) throws IOException {
            this.name = name;
            this.type = type;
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
            Set<String> inherited = new TreeSet<>();
            type.groups().forEach(group -> inherited.addAll(mapping.groups().get(group).keySet()));
            for (Map.Entry<String, Mapping.Field> field : fields.entrySet()) {
                components.add(add(field.getKey(),
                        field.getValue(),
                        schemas.get(0).get(field.getKey()),
                        new Expression(variable + "." + component(field.getKey(), field.getValue()) + "()", false),
                        type.implemented() != null && inherited.contains(field.getKey())));
            }
            source.putAll(verbs(name).actions(type));
            addEvent();
        }

        /** Adds the getters of a field and returns its record component. */
        private String add(String key, Mapping.Field field, JsonNode schema, Expression path, boolean override)
                throws IOException {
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
                        list,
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
            source.put("connect",
                    javadoc("Connects this payload to GitHub. Sends no request.",
                            "@param github\n           the client",
                            "@return a payload with the same content, whose objects can send requests")
                            + "@Override\npublic " + name + " connect(GitHub github) {\nreturn connect(github, " + name
                            + ".class);\n}\n");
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
                    javadoc("Gets what happened.", "@return the action, or null if GitHub did not send it")
                            + "@CheckForNull\npublic Action getAction() {\n"
                            + "return EnumUtils.getNullableEnumOrDefault(Action.class, getActionName(), Action.UNKNOWN);\n}\n");
        }

        private String addNested(Mapping.Field field, JsonNode schema, Expression path) throws IOException {
            String record = type.record() + "." + field.record();
            Map<String, JsonNode> schemas = OpenApi.toMap(schema.path("properties"));
            check(field.fields(), List.of(schemas));
            if (field.fields().values().stream().anyMatch(Mapping.Field::secret)) {
                throw problem(name, field.record() + " cannot hold a secret, because only the whole record hides it");
            }
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, Mapping.Field> child : field.fields().entrySet()) {
                String step = (isReference() ? "" : "GHReference.") + (path.list() ? "map(" : "get(")
                        + path.expression() + ", " + record + "::" + component(child.getKey(), child.getValue()) + ")";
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
        private String addOpen(String key, Mapping.Field field, String expression) throws IOException {
            boolean json = JSON.equals(field.type());
            String prefix = isReference() ? "" : "GHReference.";
            String client = json || !needsClient(type(field.type())) ? "" : isReference() ? "root(), " : "root, ";
            String getter = getterName(key, field, "Map");
            source.put(getter,
                    javadoc(field.doc(), "@return " + field.returnText()) + "@CheckForNull\npublic "
                            + (json ? "String" : "Map<String, " + field.type() + ">") + " " + getter + "() {\nreturn "
                            + prefix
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

        private String addValue(String key,
                Mapping.Field field,
                JsonNode schema,
                Expression path,
                boolean ownList,
                boolean override) throws IOException {
            String stored = scalar(key, schema);
            String result = stored;
            String expression = path.expression();
            String target = field.type() == null ? referenced(schema) : field.type();
            String prefix = isReference() ? "" : "GHReference.";
            if (field.enumName() != null) {
                checkEnum(name, field.enumName(), enumSpec(name, field.enumName()), enumValues(schema));
                result = field.enumName();
                expression = constants(expression, prefix + (path.list() ? "map(" : "get("), enumValues(schema));
                String convert = "EnumUtils.getNullableEnumOrDefault(" + result + ".class, @, " + result + ".UNKNOWN)";
                expression = path.list()
                        ? prefix + "map(" + expression + ", value -> " + convert.replace("@", "value") + ")"
                        : convert.replace("@", expression);
            } else if (target != null && mapping.types().containsKey(target)) {
                Mapping.Type other = type(target);
                stored = other.record();
                result = target;
                String client = isReference() ? "root(), " : "root, ";
                expression = prefix + (path.list() ? "map(" : "get(") + expression + ", value -> new " + result + "("
                        + (needsClient(other) ? client : "") + "value))";
            } else if ("bytes".equals(target)) {
                result = "byte[]";
                expression = prefix + "decode(" + variable + ".encoding(), " + expression + ")";
            } else if ("Boolean".equals(target) && "String".equals(stored)) {
                result = target;
                expression = prefix + "get(" + expression + ", \"1\"::equals)";
            } else if ("map".equals(target)) {
                stored = "Map<String, String>";
                result = stored;
            } else if (Set.of("Instant", "Long").contains(String.valueOf(target))) {
                stored = target;
                result = target;
            } else if (target != null && !Set.of("String", "URI").contains(target)) {
                throw problem(name, key + " has unknown type " + target);
            } else if (field.doc() != null && target == null && key.endsWith("_url") && !schema.has("format")) {
                throw problem(name, key + " has no format, so it needs type URI or String");
            } else if (!path.list()
                    && (target == null ? schema.path("format").asText().equals("uri") : target.equals("URI"))) {
                result = "URI";
                expression = prefix + "parseUri(" + expression + ")";
            } else if (stored == null) {
                throw problem(name, key + " needs a type or a record");
            }
            if (field.doc() != null) {
                String getter = getterName(key, field, path.list() ? "List" : result);
                source.put(getter,
                        javadoc(field.doc(), "@return " + field.returnText()) + "@CheckForNull\n"
                                + (override ? "@Override\n" : "") + "public "
                                + (path.list() ? "List<" + result + ">" : result) + " " + getter + "() {\nreturn "
                                + expression + ";\n}\n");
            }
            return stored;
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
            for (int i = 0; i < schemas.size(); i++) {
                for (String field : fields.keySet()) {
                    if (!schemas.get(i).containsKey(field)) {
                        throw problem(name, type.schemas().get(i) + " has no field " + field);
                    }
                }
            }
        }

        /** Tells whether another type wraps this one and gives it an address. */
        private boolean isPlaced() {
            return mapping.types()
                    .values()
                    .stream()
                    .flatMap(other -> other.wraps().values().stream())
                    .anyMatch(wrapped -> name.equals(wrapped.type()) && wrapped.address() != null);
        }

        private boolean isReference() {
            return !type.isPart();
        }

        private String scalar(String key, JsonNode schema) {
            return switch (schema.path("type").asText()) {
                case "boolean" -> "Boolean";
                case "integer" ->
                    key.equals("id") || key.endsWith("_id") || schema.path("format").asText().equals("int64")
                            ? "Long"
                            : "Integer";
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
                body.append("\n@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n" + name
                        + "(@JacksonInject GitHub root, " + type.record() + " " + variable + ") {\nsuper(root, "
                        + (type.summary() == null ? address(type.address()) : variable + ".summary()") + ");\n");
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

    static final Path SOURCES = Path.of("src/main/java/org/kohsuke/github/v2");

    static final Path REFLECTION = Path
            .of("src/main/resources/META-INF/native-image/org.kohsuke/github-api/reflect-config.json");
    static final Path NO_REFLECTION = Path.of("src/test/resources/no-reflect-and-serialization-list");
    static final Path OLD_API = Path.of("src/generator/old-api.csv");
    static final Path UNCOVERED = Path.of("src/generator/uncovered.txt");
    static final Path UNMAPPED = Path.of("src/generator/unmapped.txt");
    private static final Path EXTRACT = Path.of("src/generator/openapi.json");
    static final Path MAPPING = Path.of("src/generator/mapping");
    private static final String HEADER = "// Generated by CodeGenerator. Do not edit: see docs/v2/generator.md\n";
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
                    "org.kohsuke.github.function.InputStreamFunction",
                    "org.kohsuke.github.internal.EnumUtils",
                    "org.kohsuke.github.internal.GitHubClient"),
            List.of("java.io.InputStream",
                    "java.net.URI",
                    "java.time.Instant",
                    "java.util.Collections",
                    "java.util.List",
                    "java.util.Map",
                    "java.util.Optional",
                    "java.util.function.Consumer",
                    "java.util.stream.LongStream"),
            List.of("javax.annotation.CheckForNull"));

    /** The type of a field that the caller reads by itself. */
    private static final String JSON = "JSON";

    private static final Set<String> KEYWORDS = Set.of("private", "default", "public", "protected", "package");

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

    /**
     * Says how to send an enum: GHOptions writes {@code long-running} unless told otherwise. A few enums follow no
     * rule, such as one with {@code reactions-+1} and {@code reactions-thinking_face}, or {@code 2fa_disabled}. Those
     * need a text for each exception.
     */
    private static String spelling(String type, Set<String> values) {
        if (values.stream().allMatch(value -> value.equals(value.toUpperCase(Locale.ROOT)))) {
            return "toUpperCase(@)";
        }
        boolean snake = values.stream().noneMatch(value -> value.contains("-"))
                && values.stream().anyMatch(value -> value.contains("_"));
        char separator = snake ? '_' : '-';
        String exceptions = new TreeSet<>(values).stream()
                .filter(value -> !constant(value).toLowerCase(Locale.ROOT).replace('_', separator).equals(value))
                .map(value -> "@ == " + type + "." + constant(value) + " ? \"" + value + "\" : ")
                .collect(Collectors.joining());
        // not a switch, because javac adds a class for a switch on an enum
        return exceptions + (snake ? "toSnakeCase(@)" : "@");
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

    /**
     * Generates an option that takes the parts of an object as parameters. It has a second method for the optional
     * part, or for the options of the object.
     */
    private void addObject(Map<String, String> methods,
            String type,
            Mapping.Options options,
            String method,
            String key,
            Mapping.Value value) {
        List<VerbGenerator.Param> all = VerbGenerator.params(value.parts());
        List<VerbGenerator.Param> fewer = all.stream().filter(part -> !part.json().equals(value.optional())).toList();
        Function<List<VerbGenerator.Param>, String> puts = parts -> parts.stream()
                .map(p -> p.put(partExpression(type, options, key, p)))
                .collect(Collectors.joining()) + VerbGenerator.sends(value.sends()) + VerbGenerator.nulls(value.nulls())
                + ".snapshot()";
        String send = "return " + (value.append() ? "add" : "put") + "(\"" + key + "\", ";
        String inner = value.options();
        if (inner != null) {
            Stream<String> tags = all.stream().map(p -> VerbGenerator.param(p.java(), p.doc()));
            methods.put(method + "(options)",
                    javadoc(value.doc(),
                            Stream.concat(tags,
                                    Stream.of(
                                            "@param options\n           the optional values, as a lambda or as {@link "
                                                    + inner + "}",
                                            "@return these options"))
                                    .toArray(String[]::new))
                            + "public " + type + " " + method + "("
                            + all.stream().map(p -> p.declaration() + ", ").collect(Collectors.joining()) + "Consumer<"
                            + inner + "> options) {\n" + send + "RequestValues.copyOf(GHOptions.fill(new " + inner
                            + "(), options))" + puts.apply(all) + ");\n}\n");
        }
        for (List<VerbGenerator.Param> parts : Set.copyOf(List.of(all, fewer))) {
            // only RequestValues knows how GitHub spells an enum, and a map from Map.of cannot hold null
            Stream<String> entries = Stream.concat(
                    parts.stream().map(p -> "\"" + p.json() + "\", " + partExpression(type, options, key, p)),
                    new TreeMap<>(value.sends()).entrySet()
                            .stream()
                            .map(e -> "\"" + e.getKey() + "\", " + e.getValue()));
            String object = !value.nulls().isEmpty()
                    || parts.stream().anyMatch(part -> mapping.enums().containsKey(part.type()))
                            ? "new RequestValues()" + puts.apply(parts)
                            : "Map.of(" + entries.collect(Collectors.joining(", ")) + ")";
            Stream<String> tags = parts.stream().map(p -> VerbGenerator.param(p.java(), p.doc()));
            methods.put(method + "(" + parts.size() + ")",
                    javadoc(value.doc(), Stream.concat(tags, Stream.of("@return these options")).toArray(String[]::new))
                            + "public " + type + " " + method + "("
                            + parts.stream().map(VerbGenerator.Param::declaration).collect(Collectors.joining(", "))
                            + ") {\n" + send + object + ");\n}\n");
        }
    }

    private void addOption(Map<String, String> methods,
            String owner,
            Mapping.Options options,
            String key,
            Mapping.Value value) throws IOException {
        JsonNode schema = null;
        Set<String> enumValues = Set.of();
        for (String operation : options.operations()) {
            schema = values(options, operation).get(key);
            if (schema == null) {
                throw problem(owner, operation + " has no value " + key);
            }
            if (value.enumName() != null) {
                enumValues = enumValues(schema);
                if (!enumValues.containsAll(value.mistakes())) {
                    throw problem(owner,
                            key + " accepts only " + enumValues + ", so remove the mistakes from the mapping");
                }
                enumValues.removeAll(value.mistakes());
                checkOptionEnum(owner, options, value.enumName(), enumValues);
            }
        }
        if (key.contains(".") && value.clear() != null) {
            throw problem(owner, key + " is inside an object, so clear cannot remove it");
        }
        String method = value.name() == null ? camel(key.substring(key.indexOf('.') + 1)) : value.name();
        value.more().forEach((name, other) -> addParts(methods, owner, options, name, key, other));
        if (value.options() != null) {
            checkNested(owner, options, key, value);
        }
        if (value.append() || value.map() || !value.parts().isEmpty()) {
            addParts(methods, owner, options, method, key, value);
            return;
        }
        if (value.options() != null) {
            String inner = value.options();
            String defaults = value.defaults().isEmpty()
                    ? "snapshot()"
                    : "snapshotWith(Map.of(" + new TreeMap<>(value.defaults()).entrySet()
                            .stream()
                            .map(e -> "\"" + e.getKey() + "\", " + e.getValue())
                            .collect(Collectors.joining(", ")) + "))";
            methods.put(method,
                    javadoc(value.doc(),
                            "@param options\n           the settings, as a lambda or as {@link " + inner + "}",
                            "@return these options") + "public " + owner + " " + method + "(Consumer<" + inner
                            + "> options) {\nreturn put(\"" + key + "\", GHOptions.fill(new " + inner + "(), options)."
                            + defaults + ");\n}\n");
            return;
        }
        String param = value.param() == null ? method : value.param();
        String type;
        String expression = param;
        if (value.enumName() != null) {
            type = value.enumName();
            expression = spelling(type, enumValues).replace("@", param);
        } else if (value.type() != null) {
            type = value.type();
        } else if (value.csv()) {
            type = "String...";
            expression = "String.join(\",\", " + param + ")";
        } else if (schema.at("/items/type").asText().equals("integer")) {
            type = "long...";
            expression = "LongStream.of(" + param + ").boxed().toList()";
        } else if (schema.path("type").asText().equals("array")) {
            type = "String...";
            expression = "List.of(" + param + ")";
        } else if (schema.path("format").asText().equals("date-time")) {
            type = "Instant";
            expression = "GitHubClient.printInstant(" + param + ")";
        } else {
            type = switch (schema.path("type").asText()) {
                case "boolean" -> "boolean";
                case "integer" ->
                    key.endsWith("_id") || schema.path("format").asText().equals("int64") ? "long" : "int";
                case "string" -> "String";
                default -> throw problem(owner, key + " needs a type");
            };
        }
        if (value.expression() != null) {
            expression = value.expression();
        }
        String returns = "@return these options";
        methods.put(method,
                javadoc(value.doc(), "@param " + param + "\n           " + value.value(), returns) + "public " + owner
                        + " " + method + "(" + type + " " + param + ") {\nreturn " + put(key, expression) + ";\n}\n");
        if (value.clear() != null) {
            String clear = "clear" + capitalize(method);
            methods.put(clear,
                    javadoc(value.clear(), returns) + "public " + owner + " " + clear + "() {\nreturn clear(\"" + key
                            + "\");\n}\n");
        }
    }

    /** Generates an option that is an object. The caller gives its parts, and also its key in a map. */
    private void addParts(Map<String, String> methods,
            String owner,
            Mapping.Options options,
            String method,
            String key,
            Mapping.Value value) {
        if (value.map()) {
            methods.put(method, mapOption(owner, method, key, value));
        } else {
            addObject(methods, owner, options, method, key, value);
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

    /** Checks that options fit the object that they go into. */
    private void checkNested(String owner, Mapping.Options options, String key, Mapping.Value value) {
        Mapping.Options inner = mapping.options().get(value.options());
        if (inner == null) {
            throw problem(owner, "the mapping has no options " + value.options());
        }
        List<String> path = Stream.concat(options.path().stream(), Stream.of(key)).toList();
        for (String operation : options.operations()) {
            Set<String> allowed = openApi.values(operation, path).keySet();
            if (!allowed.containsAll(inner.values().keySet())) {
                throw problem(owner, key + " has only " + allowed + ", which does not fit " + value.options());
            }
            Set<String> required = openApi.required(operation, path);
            if (!value.parts().isEmpty()) {
                Set<String> parts = VerbGenerator.params(value.parts())
                        .stream()
                        .map(VerbGenerator.Param::json)
                        .collect(Collectors.toSet());
                if (!allowed.containsAll(parts) || !parts.containsAll(required)) {
                    throw problem(owner,
                            key + " takes " + allowed + " and requires " + required + ", which does not fit " + parts);
                }
            } else if (!value.defaults().keySet().equals(required)) {
                throw problem(owner, key + " requires " + required + ", so it needs a default for each");
            }
        }
    }

    private void checkOptionEnum(String owner, Mapping.Options options, String name, Set<String> values)
            throws IOException {
        Mapping.EnumSpec own = options.enums().get(name);
        checkEnum(owner, name, own == null ? enumSpec(owner, name) : own, values);
        Set<String> constants = values.stream().map(CodeGenerator::constant).collect(Collectors.toSet());
        if (own != null && !constants.containsAll(own.values().keySet())) {
            throw problem(owner, name + " has values that GitHub does not accept: it accepts " + values);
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

    /** Generates an option that adds an entry to an object. The caller chooses the key. */
    private String mapOption(String type, String method, String key, Mapping.Value value) {
        Set<String> names = value.parts().keySet();
        if (!names.contains("key")) {
            throw problem(type, key + " needs a text for key");
        }
        String chosen = value.param() == null ? "key" : value.param();
        List<String> tags = new ArrayList<>();
        value.parts()
                .forEach((name, text) -> tags
                        .add("@param " + (name.equals("key") ? chosen : name) + "\n           " + text));
        tags.add("@return these options");
        String signature = names.stream()
                .map(n -> "String " + (n.equals("key") ? chosen : n))
                .collect(Collectors.joining(", "));
        String entries = names.stream()
                .filter(n -> !n.equals("key"))
                .map(n -> "\"" + n + "\", " + n)
                .collect(Collectors.joining(", "));
        String object = names.contains("value") ? "value" : "Map.of(" + entries + ")";
        String expression = (entries.isEmpty() ? "clearIn(\"" : "putInto(\"") + key + "\", " + chosen
                + (entries.isEmpty() ? "" : ", " + object) + ")";
        return javadoc(value.doc(), tags.toArray(new String[0])) + "public " + type + " " + method + "(" + signature
                + ") {\nreturn " + expression + ";\n}\n";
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

    private String optionsSource(String name, Mapping.Options options) throws IOException {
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
                .anyMatch(c -> c.list() != null && name.equals(c.list().options()));
        source.append(
                "public class " + name + (query ? " extends GHQuery<" : " extends GHOptions<") + name + "> {\n\n");
        for (Map.Entry<String, Mapping.EnumSpec> entry : new TreeMap<>(options.enums()).entrySet()) {
            source.append("/** " + entry.getValue().doc() + " */\n")
                    .append(enumBody(entry.getKey(), entry.getValue()))
                    .append("\n");
        }
        source.append(javadoc("Creates options with nothing set.") + "public " + name + "() {\n}\n\n");
        Map<String, String> methods = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, Mapping.Value> entry : options.values().entrySet()) {
            addOption(methods, name, options, entry.getKey(), entry.getValue());
        }
        methods.values().forEach(method -> source.append(method).append("\n"));
        return source + "@Override\n" + name + " newInstance() {\nreturn new " + name + "();\n}\n"
                + ownerMethod(name, options) + "}\n";
    }

    /** Writes one part of an object. The operation decides how to spell an enum. */
    private String partExpression(String owner, Mapping.Options options, String key, VerbGenerator.Param part) {
        if (!mapping.enums().containsKey(part.type())) {
            return part.type().equals("Instant") ? "GitHubClient.printInstant(" + part.java() + ")" : part.java();
        }
        List<String> path = Stream.concat(options.path().stream(), Stream.of(key)).toList();
        return enumParameter(owner,
                part.type(),
                part.java(),
                openApi.values(options.operations().get(0), path).get(part.json()));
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
        return spelling(type, values).replaceFirst("^to", "GHOptions.to").replace("@", parameter);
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
        return !type.isPart() || type.fields().entrySet().stream().anyMatch(field -> {
            JsonNode schema = openApi.fields(type, type.schemas().get(0)).get(field.getKey());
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
        for (Map.Entry<String, Boolean> name : names.entrySet()) {
            if (name.getValue()) {
                entries.add("  {\n    \"name\": \"" + name.getKey() + "\"" + flags + "\n  }");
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
