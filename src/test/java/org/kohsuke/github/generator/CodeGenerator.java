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
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Writes records, data types, options and enums from GitHub's OpenAPI description and {@code mapping.yaml}. It needs
 * only the libraries, not the classes of this project, so it still runs when generated code does not compile.
 */
final class CodeGenerator {

    /** Generates one data type and its record. */
    private final class Getters {

        /** An expression, and whether it is a list. */
        private record Expression(String expression, boolean list) {
        }
        private final String name;
        private final Map<String, String> nested = new TreeMap<>();
        private final Map<String, String> source = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Mapping.Type type;
        private final String variable;

        private final List<String> components = new ArrayList<>();

        Getters(String name, Mapping.Type type) throws IOException {
            this.name = name;
            this.type = type;
            this.variable = name.endsWith("Summary") ? "summary" : "data";
            List<Map<String, JsonNode>> schemas = type.schemas().stream().map(openApi::fields).toList();
            if (type.summary() != null) {
                components.add("@JsonUnwrapped " + type(type.summary()).record() + " summary");
                check(fieldsOf(type(type.summary())), schemas);
            }
            Map<String, Mapping.Field> fields = fieldsOf(type);
            check(fields, schemas);
            Set<String> inherited = new TreeSet<>();
            type.groups().forEach(group -> inherited.addAll(mapping.groups().get(group).keySet()));
            for (Map.Entry<String, Mapping.Field> field : fields.entrySet()) {
                components.add(add(field.getKey(),
                        field.getValue(),
                        schemas.get(0).get(field.getKey()),
                        new Expression(variable + "." + component(field.getKey()) + "()", false),
                        inherited.contains(field.getKey())));
            }
        }

        /** Adds the getters of a field and returns its record component. */
        private String add(String key, Mapping.Field field, JsonNode schema, Expression path, boolean override)
                throws IOException {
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
            String annotation = KEYWORDS.contains(key) ? "@JsonProperty(\"" + key + "\") " : "";
            return annotation + (list ? "List<" + component + ">" : component) + " " + component(key);
        }

        private String addNested(Mapping.Field field, JsonNode schema, Expression path) throws IOException {
            String record = type.record() + "." + field.record();
            Map<String, JsonNode> schemas = OpenApi.toMap(schema.path("properties"));
            check(field.fields(), List.of(schemas));
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, Mapping.Field> child : field.fields().entrySet()) {
                String step = (isReference() ? "" : "GHReference.") + (path.list() ? "map(" : "get(")
                        + path.expression() + ", " + record + "::" + component(child.getKey()) + ")";
                parts.add(add(child.getKey(),
                        child.getValue(),
                        schemas.get(child.getKey()),
                        new Expression(step, path.list()),
                        false));
            }
            String declaration = "/** " + field.recordDoc() + " */\nrecord " + field.record() + "("
                    + String.join(", ", parts) + ") {\n}\n";
            String previous = nested.put(field.record(), declaration);
            if (previous != null && !previous.equals(declaration)) {
                throw problem(name, "two different records are named " + field.record());
            }
            return field.record();
        }

        private String address() {
            return Pattern.compile("\\{(\\w+)}").matcher(type.address()).replaceAll(field -> {
                if (!fieldsOf(type).containsKey(field.group(1))) {
                    throw problem(name, "the address uses " + field.group(1) + ", which is not in the mapping");
                }
                return variable + "." + component(field.group(1)) + "()";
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
                result = temporary(field.enumName());
                expression = "EnumUtils.getNullableEnumOrDefault(" + result + ".class, " + expression + ", " + result
                        + ".UNKNOWN)";
            } else if (target != null && mapping.types().containsKey(target)) {
                Mapping.Type other = type(target);
                stored = other.record();
                result = temporary(target);
                expression = prefix + (path.list() ? "map(" : "get(") + expression + ", value -> new " + result + "("
                        + (isReference() ? "root()" : "root") + ", value))";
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
                String getter = field.name() != null
                        ? field.name()
                        : (result.equals("Boolean") ? "is" : "get") + capitalize(camel(key));
                source.put(getter,
                        javadoc(temporary(field.doc()), "@return " + field.returnText()) + "@CheckForNull\n"
                                + (override ? "@Override\n" : "") + "public "
                                + (path.list() ? "List<" + result + ">" : result) + " " + getter + "() {\nreturn "
                                + expression + ";\n}\n");
            }
            return stored;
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

        private boolean isReference() {
            return !type.isPart();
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
                    .orElseThrow(() -> problem(name, "no type has schema " + schemaName));
        }

        private String scalar(String key, JsonNode schema) {
            return switch (schema.path("type").asText()) {
                case "boolean" -> "Boolean";
                case "integer" ->
                    key.equals("id") || schema.path("format").asText().equals("int64") ? "Long" : "Integer";
                case "number" -> "Double";
                case "string" -> schema.path("format").asText().equals("date-time") ? "Instant" : "String";
                default -> null;
            };
        }

        String classSource() {
            String java = temporary(name);
            boolean part = type.isPart();
            boolean root = !part || String.join("", source.values()).contains("root");
            String parent = part
                    ? ""
                    : " extends " + temporary(type.summary() == null ? type.reference() : type.summary());
            String interfaces = part || type.summary() != null
                    ? ""
                    : " implements " + (type.implemented() == null ? "GHSnapshot" : type.implemented());
            StringBuilder body = new StringBuilder(javadoc(classDoc(name, type.doc())));
            body.append("public class " + java + parent + interfaces + " {\n\n");
            body.append("private final " + type.record() + " " + variable + ";\n");
            if (part && root) {
                body.append("private final GitHub root;\n");
            }
            if (part) {
                body.append("\n" + java + "(" + (root ? "GitHub root, " : "") + type.record() + " " + variable + ") {\n"
                        + (root ? "this.root = root;\n" : ""));
            } else {
                body.append("\n@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n" + java
                        + "(@JacksonInject GitHub root, " + type.record() + " " + variable + ") {\nsuper(root, "
                        + (type.summary() == null ? address() : variable + ".summary()") + ");\n");
            }
            body.append("this." + variable + " = " + variable + ";\n}\n\n");
            body.append(String.join("\n", source.values()));
            if (!part) {
                body.append("\n@Override\nRecord record() {\nreturn " + variable + ";\n}\n");
            }
            return body + "}\n";
        }

        String recordSource() {
            String names = type.schemas().stream().map(s -> "{@code " + s + "}").collect(Collectors.joining(" and "));
            String doc = type.recordDoc() != null
                    ? type.recordDoc()
                    : type.schemas().size() == 1
                            ? "Mirrors GitHub's " + names + " schema."
                            : "The fields that GitHub's " + names + " schemas share.";
            return "/** " + doc + " */\nrecord " + type.record() + "(" + String.join(", ", components) + ") {\n"
                    + (nested.isEmpty() ? "" : "\n") + String.join("\n", nested.values()) + "}\n";
        }
    }
    static final Path SOURCES = Path.of("src/main/java/org/kohsuke/github");
    static final Path UNMAPPED = Path.of("src/generator/unmapped.txt");
    private static final Path EXTRACT = Path.of("src/generator/openapi.json");

    private static final Path MAPPING = Path.of("src/generator/mapping.yaml");

    private static final String HEADER = "// Generated by CodeGenerator. Do not edit: see docs/v2/generator.md\n"
            + "package org.kohsuke.github;\n\n";

    /** Groups of imports, in the order that the formatter uses. */
    private static final List<List<String>> IMPORTS = List.of(
            List.of("com.fasterxml.jackson.annotation.JacksonInject",
                    "com.fasterxml.jackson.annotation.JsonCreator",
                    "com.fasterxml.jackson.annotation.JsonProperty",
                    "com.fasterxml.jackson.annotation.JsonUnwrapped",
                    "org.kohsuke.github.internal.EnumUtils"),
            List.of("java.net.URI", "java.time.Instant", "java.util.List"),
            List.of("javax.annotation.CheckForNull"));

    private static final Set<String> KEYWORDS = Set.of("private", "default", "public", "protected", "package");

    /**
     * Writes the generated files.
     *
     * @param args
     *            nothing, or the path of GitHub's description to take a new extract from
     * @throws IOException
     *             if a file cannot be read or written
     */
    public static void main(String[] args) throws IOException {
        if (args.length > 0) {
            JsonNode full = new ObjectMapper().readTree(Path.of(args[0]).toFile());
            Files.writeString(EXTRACT,
                    new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                            .writeValueAsString(OpenApi.extract(full, Mapping.parse(Files.readString(MAPPING))))
                            + "\n");
        }
        CodeGenerator generator = fromRepository();
        for (Map.Entry<String, String> file : generator.generate().entrySet()) {
            Files.writeString(SOURCES.resolve(file.getKey() + ".java"), file.getValue());
        }
        Files.writeString(UNMAPPED, generator.unmapped());
    }

    private static String camel(String name) {
        return Pattern.compile("_(\\w)").matcher(name).replaceAll(m -> m.group(1).toUpperCase(Locale.ROOT));
    }

    private static String capitalize(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String component(String field) {
        return KEYWORDS.contains(field) ? "is" + capitalize(field) : camel(field);
    }

    private static String constant(String value) {
        return value.toUpperCase(Locale.ROOT).replace('-', '_');
    }

    private static Set<String> enumValues(JsonNode schema) {
        Set<String> values = new TreeSet<>();
        schema.path("enum").forEach(value -> values.add(value.asText()));
        return values;
    }

    private static String javadoc(String text, String... tags) {
        return "/**\n * " + text + "\n" + (tags.length == 0 ? "" : " *\n")
                + Pattern.compile("^", Pattern.MULTILINE)
                        .matcher(String.join("\n", tags))
                        .replaceAll(" * ")
                        .replaceFirst("^ \\* $", "")
                + (tags.length == 0 ? "" : "\n") + " */\n";
    }

    private static IllegalStateException problem(String owner, String text) {
        return new IllegalStateException(owner + ": " + text);
    }

    static CodeGenerator fromRepository() throws IOException {
        return new CodeGenerator(new OpenApi(new ObjectMapper().readTree(EXTRACT.toFile())),
                Mapping.parse(Files.readString(MAPPING)));
    }
    private final Mapping mapping;

    private final OpenApi openApi;

    CodeGenerator(OpenApi openApi, Mapping mapping) {
        this.openApi = openApi;
        this.mapping = mapping;
    }

    private void add(Map<String, String> files, String name, String source) {
        String code = source.replaceAll("(?s)/\\*.*?\\*/", "");
        String imports = IMPORTS.stream()
                .map(group -> group.stream()
                        .filter(i -> Pattern.compile("(?<![\\w.])" + i.substring(i.lastIndexOf('.') + 1) + "\\b")
                                .matcher(code)
                                .find())
                        .map(i -> "import " + i + ";\n")
                        .collect(Collectors.joining()))
                .filter(group -> !group.isEmpty())
                .map(group -> group + "\n")
                .collect(Collectors.joining());
        if (files.put(temporary(name), HEADER + imports + source) != null) {
            throw problem(name, "generated twice");
        }
    }

    private void addOption(Map<String, String> methods,
            String owner,
            Mapping.Options options,
            String key,
            Mapping.Value value) throws IOException {
        JsonNode schema = null;
        for (String operation : options.operations()) {
            schema = openApi.values(operation).get(key);
            if (schema == null) {
                throw problem(owner, operation + " has no value " + key);
            }
            if (value.enumName() != null) {
                checkOptionEnum(owner, options, value.enumName(), enumValues(schema));
            }
        }
        String method = value.name() == null ? camel(key) : value.name();
        String param = value.param() == null ? method : value.param();
        String type;
        String expression = param;
        if (value.enumName() != null) {
            type = temporary(value.enumName());
        } else if (value.csv()) {
            type = "String...";
            expression = "String.join(\",\", " + param + ")";
        } else if (schema.path("type").asText().equals("array")) {
            type = "String...";
            expression = "List.of(" + param + ")";
        } else if (schema.path("format").asText().equals("date-time")) {
            type = "Instant";
            expression = "GitHubClient.printInstant(" + param + ")";
        } else {
            type = switch (schema.path("type").asText()) {
                case "boolean" -> "boolean";
                case "integer" -> schema.path("format").asText().equals("int64") ? "long" : "int";
                case "object" -> throw problem(owner, key + " is an object, which options do not support");
                default -> "String";
            };
        }
        String returns = "@return these options";
        String optionsType = temporary(owner);
        methods.put(method,
                javadoc(temporary(value.doc()), "@param " + param + "\n           " + temporary(value.value()), returns)
                        + "public " + optionsType + " " + method + "(" + type + " " + param + ") {\nreturn put(\"" + key
                        + "\", " + expression + ");\n}\n");
        if (value.clear() != null) {
            String clear = "clear" + capitalize(method);
            methods.put(clear,
                    javadoc(value.clear(), returns) + "public " + optionsType + " " + clear + "() {\nreturn clear(\""
                            + key + "\");\n}\n");
        }
    }

    /** Checks that an enum has a constant for every value that GitHub documents. */
    private void checkEnum(String owner, String name, Mapping.EnumSpec spec, Set<String> values) throws IOException {
        Set<String> constants = new TreeSet<>();
        if (spec.external()) {
            Matcher matcher = Pattern.compile("(?m)^ +([A-Z][A-Z_]*)[,;(]?\\s*$")
                    .matcher(Files.readString(SOURCES.resolve(name + ".java")));
            while (matcher.find()) {
                constants.add(matcher.group(1));
            }
        } else {
            constants.addAll(spec.values().keySet());
        }
        for (String value : values) {
            if (!constants.contains(constant(value))) {
                throw problem(owner, name + " has no value for " + value);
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
        for (String value : values) {
            // GHOptions turns every other underscore into a hyphen
            if (value.contains("_") && !value.equals("full_name") && !name.equals("GHIssueStateReason")
                    || !value.equals(value.toLowerCase(Locale.ROOT))) {
                throw problem(owner, "GHOptions cannot send " + value + " of " + name);
            }
        }
    }

    private String classDoc(String name, String doc) {
        return temporary(doc)
                + (mapping.temporaryNames().containsKey(name) ? " Named {@code " + name + "} in the 2.x package." : "");
    }

    private String enumBody(String name, Mapping.EnumSpec spec) {
        return "public enum " + temporary(name) + " {\n"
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

    private String optionsSource(String name, Mapping.Options options) throws IOException {
        for (String operation : options.operations()) {
            for (String required : openApi.required(operation)) {
                if (!options.required().contains(required) && !options.values().containsKey(required)) {
                    throw problem(name, operation + " requires " + required);
                }
            }
        }
        String type = temporary(name);
        StringBuilder source = new StringBuilder(javadoc(classDoc(name, options.doc())));
        source.append("public class " + type + " extends GHOptions<" + type + "> {\n\n");
        for (Map.Entry<String, Mapping.EnumSpec> entry : new TreeMap<>(options.enums()).entrySet()) {
            source.append("/** " + entry.getValue().doc() + " */\n")
                    .append(enumBody(entry.getKey(), entry.getValue()))
                    .append("\n");
        }
        source.append(javadoc("Creates options with nothing set.") + "public " + type + "() {\n}\n\n");
        Map<String, String> methods = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, Mapping.Value> entry : options.values().entrySet()) {
            addOption(methods, name, options, entry.getKey(), entry.getValue());
        }
        methods.values().forEach(method -> source.append(method).append("\n"));
        return source + "@Override\n" + type + " newInstance() {\nreturn new " + type + "();\n}\n}\n";
    }

    private String temporary(String text) {
        String result = text;
        for (Map.Entry<String, String> name : mapping.temporaryNames().entrySet()) {
            result = result.replaceAll("\\b" + name.getKey() + "\\b", name.getValue());
        }
        return result;
    }

    private Mapping.Type type(String name) {
        Mapping.Type type = mapping.types().get(name);
        if (type == null) {
            throw new IllegalStateException("The mapping has no type " + name);
        }
        return type;
    }

    /** Generates every file, by class name. */
    Map<String, String> generate() throws IOException {
        Map<String, String> files = new TreeMap<>();
        for (Map.Entry<String, Mapping.EnumSpec> entry : mapping.enums().entrySet()) {
            if (!entry.getValue().external()) {
                add(files,
                        entry.getKey(),
                        javadoc(classDoc(entry.getKey(), entry.getValue().doc()))
                                + enumBody(entry.getKey(), entry.getValue()));
            }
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
        return files;
    }

    /** Lists what GitHub has and the mapping lacks, so that a new extract shows new fields. */
    String unmapped() {
        Map<String, Set<String>> missing = new TreeMap<>();
        mapping.types().forEach((name, type) -> {
            Set<String> fields = new TreeSet<>();
            type.schemas().forEach(schema -> fields.addAll(openApi.fields(schema).keySet()));
            fields.removeAll(fieldsOf(type).keySet());
            if (type.summary() != null) {
                fields.removeAll(fieldsOf(type(type.summary())).keySet());
            }
            missing.put(name, fields);
        });
        mapping.options().forEach((name, options) -> {
            Set<String> values = new TreeSet<>();
            options.operations().forEach(operation -> values.addAll(openApi.values(operation).keySet()));
            values.removeAll(options.values().keySet());
            values.removeAll(options.required());
            missing.put(name, values);
        });
        return missing.entrySet()
                .stream()
                .flatMap(e -> e.getValue().stream().map(field -> e.getKey() + ": " + field + "\n"))
                .collect(Collectors.joining());
    }
}
