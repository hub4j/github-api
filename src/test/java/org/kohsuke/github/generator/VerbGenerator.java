package org.kohsuke.github.generator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Generates references and collections: the classes that have the verbs. Each verb names an operation, and GitHub's
 * description gives its address, HTTP method, response and documentation.
 */
final class VerbGenerator {

    private static final String PAGES = " The first request goes out when you read the first item, and each page loads when you reach it.";

    private static String param(String name, String text) {
        return "@param " + name + "\n           " + text;
    }

    private final CodeGenerator generator;
    private final Mapping mapping;
    private final Map<String, String> methods = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final String name;
    private final OpenApi openApi;

    VerbGenerator(CodeGenerator generator, OpenApi openApi, Mapping mapping, String name) {
        this.generator = generator;
        this.openApi = openApi;
        this.mapping = mapping;
        this.name = name;
    }

    private void addAction(String action, Mapping.Action spec, String path, String type, String what) {
        if (spec.set() != null) {
            method(action,
                    type + " " + action + "()",
                    "return update(options -> options." + java(spec.set()) + ");",
                    spec.doc() + " Sends one request.",
                    "@return " + what + " after the change. This instance stays as it is.");
            return;
        }
        operation(spec.operation(), "put", path + "/" + action, spec.type(), false);
        String result = java(spec.type());
        String options = options(spec.options(), spec.operation());
        String record = mapping.types().get(spec.type()).record();
        method(action,
                result + " " + action + "()",
                "return " + action + "(options -> {\n});",
                spec.doc() + " Sends one request.",
                "@return " + spec.returns(),
                see(spec.operation()));
        method(action + "(options)",
                result + " " + action + "(Consumer<" + options + "> options)",
                "return new " + result + "(endpoint().child(\"" + action + "\").put(" + record
                        + ".class, GHOptions.fill(new " + options + "(), options)));",
                spec.doc() + " Sends one request.",
                param("options", "the optional values, as a lambda or as {@link " + options + "}"),
                "@return " + spec.returns(),
                see(spec.operation()));
    }

    private void addCreate(Mapping.Create spec, String path) {
        operation(spec.operation(), "post", path, spec.type(), false);
        String type = java(spec.type());
        String names = String.join(", ", spec.params().keySet());
        String signature = spec.params().keySet().stream().map(p -> "String " + p).collect(Collectors.joining(", "));
        String puts = spec.params()
                .keySet()
                .stream()
                .map(p -> ".put(\"" + p + "\", " + p + ")")
                .collect(Collectors.joining());
        String doc = "Creates " + spec.noun() + ". Sends one request.";
        String returns = "@return the new " + spec.noun().replaceFirst("^an? ", "");
        List<String> tags = new ArrayList<>();
        spec.params().forEach((param, text) -> tags.add(param(param, text)));
        if (spec.options() != null) {
            Set<String> required = Set.copyOf(mapping.options().get(spec.options()).required());
            if (!required.equals(spec.params().keySet())) {
                throw problem(
                        "create has " + spec.params().keySet() + ", but " + spec.options() + " requires " + required);
            }
            String options = options(spec.options(), spec.operation());
            List<String> more = new ArrayList<>(tags);
            more.add(param("options", "the optional values, as a lambda or as {@link " + options + "}"));
            more.add(returns);
            more.add(see(spec.operation()));
            method("create(options)",
                    type + " create(" + signature + ", Consumer<" + options + "> options)",
                    "return endpoint.post(" + type + ".class, RequestValues.copyOf(GHOptions.fill(new " + options
                            + "(), options))" + puts + ");",
                    doc,
                    more.toArray(new String[0]));
        } else if (!spec.params().keySet().containsAll(openApi.required(spec.operation()))) {
            throw problem(spec.operation() + " requires " + openApi.required(spec.operation()));
        }
        tags.add(returns);
        tags.add(see(spec.operation()));
        method("create",
                type + " create(" + signature + ")",
                spec.options() == null
                        ? "return endpoint.post(" + type + ".class, new RequestValues()" + puts + ");"
                        : "return create(" + names + ", options -> {\n});",
                doc,
                tags.toArray(new String[0]));
    }

    private void addNoun(String noun, Mapping.Noun spec, String path) {
        boolean reference = mapping.references().containsKey(spec.to());
        String key = spec.key() == null ? null : spec.key().split(" ")[1];
        String endpoint = spec.endpoint() == null ? address(path, pathOf(spec.to()), key) : spec.endpoint();
        String type = java(spec.to());
        List<String> tags = new ArrayList<>();
        if (key != null) {
            tags.add(param(key, spec.value()));
        }
        tags.add("@return the " + (reference ? "reference" : mapping.collections().get(spec.to()).noun()));
        method(noun,
                type + " " + noun + "(" + (key == null ? "" : spec.key()) + ")",
                "return new " + type + "(" + (reference ? "root(), " : "") + endpoint + ");",
                spec.doc() + " Sends no request.",
                tags.toArray(new String[0]));
    }

    /** Derives how to reach a path: below this object, or beside it. */
    private String address(String from, String to, String key) {
        String parent = from.substring(0, from.lastIndexOf('/'));
        String method = to.startsWith(from + "/") ? "child" : "sibling";
        String base = method.equals("child") ? from : parent;
        if (!to.startsWith(base + "/")) {
            throw problem(to + " is not below " + base + ", so the noun needs an endpoint");
        }
        List<String> segments = new ArrayList<>();
        for (String segment : to.substring(base.length() + 1).split("/")) {
            if (segment.startsWith("{") && key == null) {
                throw problem(to + " needs a key");
            }
            segments.add(segment.startsWith("{") ? key : "\"" + segment + "\"");
        }
        return "endpoint()." + method + "(" + String.join(", ", segments) + ")";
    }

    private String classSource(String doc, String parent, String fields, String parameters, String assignment) {
        String type = java(name);
        return CodeGenerator.javadoc(generator.temporary(doc)) + "public class " + type + parent + " {\n\n" + fields
                + type + "(" + parameters + ") {\n" + assignment + "\n}\n\n" + String.join("\n", methods.values())
                + "}\n";
    }

    private String java(String type) {
        return generator.temporary(type);
    }

    private void method(String key, String signature, String body, String doc, String... tags) {
        methods.put(key,
                CodeGenerator.javadoc(generator.temporary(doc).replace("\n", "\n * "),
                        List.of(tags).stream().map(generator::temporary).toArray(String[]::new)) + "public " + signature
                        + " {\n" + body + "\n}\n");
    }

    /** Finds an operation, and checks that it does what the mapping says. */
    private OpenApi.Operation operation(String id, String method, String path, String type, boolean list) {
        OpenApi.Operation operation = openApi.operation(id);
        if (!operation.method().equals(method)) {
            throw problem(id + " is " + operation.method() + ", not " + method);
        }
        if (path != null && !operation.path().equals(path)) {
            throw problem(id + " has path " + operation.path() + ", not " + path);
        }
        if (type != null) {
            Mapping.Type spec = mapping.types().get(type);
            if (spec == null) {
                throw problem("the mapping has no type " + type);
            }
            if (operation.list() != list || operation.schemas().stream().noneMatch(spec.schemas()::contains)) {
                throw problem(id + " returns " + (operation.list() ? "a list of " : "") + operation.schemas() + ", not "
                        + type);
            }
        }
        return operation;
    }

    private String options(String options, String operation) {
        Mapping.Options spec = mapping.options().get(options);
        if (spec == null || !spec.operations().contains(operation)) {
            throw problem(options + " are not options of " + operation);
        }
        return java(options);
    }

    private String pathOf(String target) {
        if (mapping.references().containsKey(target)) {
            return openApi.operation(mapping.references().get(target).read()).path();
        }
        if (mapping.collections().containsKey(target)) {
            return openApi.operation(mapping.collections().get(target).list().operation()).path();
        }
        throw problem("the mapping has no " + target);
    }

    private IllegalStateException problem(String text) {
        return new IllegalStateException(name + ": " + text);
    }

    private String see(String operation) {
        return "@see <a href=\"" + openApi.operation(operation).documentation() + "\">GitHub's documentation</a>";
    }

    String collection(Mapping.Collection spec) {
        Mapping.ListVerb list = spec.list();
        String path = operation(list.operation(), "get", null, spec.item(), true).path();
        String item = java(spec.item());
        String result = "PagedIterableV2<" + item + ">";
        String all = (list.doc() == null ? "Lists all " + spec.noun() + "." : list.doc()) + PAGES;
        String returns = "@return the " + spec.noun();
        if (list.options() == null) {
            method("list",
                    result + " list()",
                    "return endpoint.list(" + item + "[].class, new RequestValues());",
                    all,
                    returns,
                    see(list.operation()));
        } else {
            String options = options(list.options(), list.operation());
            boolean owner = mapping.options()
                    .get(list.options())
                    .values()
                    .values()
                    .stream()
                    .anyMatch(Mapping.Value::owner);
            method("list", result + " list()", "return list(query -> {\n});", all, returns, see(list.operation()));
            method("list(options)",
                    result + " list(Consumer<" + options + "> query)",
                    "return endpoint.list(" + item + "[].class, GHOptions.fill(new " + options + "(), query)"
                            + (owner ? ".withOwner(endpoint.repositoryOwner())" : "") + ");",
                    "Lists the " + spec.noun() + " that match. Later changes to the query do not affect the result.",
                    param("query", "the filters, as a lambda or as {@link " + options + "}"),
                    returns,
                    see(list.operation()));
        }
        if (spec.create() != null) {
            addCreate(spec.create(), path);
        }
        if (spec.add() != null) {
            operation(spec.add().operation(), "post", path, spec.item(), true);
            method("add",
                    "List<" + item + "> add(String... " + spec.add().param() + ")",
                    "return List.of(endpoint.post(" + item + "[].class, new RequestValues().put(\"" + spec.add().key()
                            + "\", List.of(" + spec.add().param() + "))));",
                    spec.add().doc() + " Sends one request.",
                    param(spec.add().param(), spec.add().value()),
                    "@return all " + spec.noun() + " after the change",
                    see(spec.add().operation()));
        }
        if (spec.remove() != null) {
            String removed = operation(spec.remove().operation(), "delete", null, spec.item(), true).path();
            if (!removed.matches("\\Q" + path + "\\E/\\{\\w+}")) {
                throw problem(spec.remove().operation() + " has path " + removed + ", which is not an item of " + path);
            }
            method("remove",
                    "List<" + item + "> remove(String " + spec.remove().param() + ")",
                    "return List.of(endpoint.child(" + spec.remove().param() + ").delete(" + item + "[].class));",
                    spec.remove().doc() + " Sends one request.",
                    param(spec.remove().param(), spec.remove().value()),
                    "@return all " + spec.noun() + " after the change",
                    "@throws GHNotFoundException\n            if it is not there",
                    see(spec.remove().operation()));
        }
        return classSource(spec.doc() + " Getting this object sends no request.",
                "",
                "private final GHEndpoint endpoint;\n\n",
                "GHEndpoint endpoint",
                "this.endpoint = endpoint;");
    }

    String reference(Mapping.Reference spec) {
        String path = operation(spec.read(), "get", null, spec.type(), false).path();
        String type = java(spec.type());
        String what = "the " + spec.noun();
        method("read",
                type + " read()",
                "return endpoint().read(" + type + ".class);",
                "Reads " + what + " as it is now, with all its fields. Sends one request.",
                "@return " + what,
                "@throws GHNotFoundException\n            if it does not exist or the credentials do not allow access",
                see(spec.read()));
        method("readOptional",
                "Optional<" + type + "> readOptional()",
                "return endpoint().readOptional(" + type + ".class);",
                "Reads " + what
                        + " if it exists. Sends one request. Any other error still throws.\n<p>\nGitHub gives the "
                        + "same answer when " + what
                        + " is missing, when its parent is missing, and when the credentials " + "do not allow access.",
                "@return " + what + ", or empty if it is not found or not visible",
                see(spec.read()));
        if (spec.update() != null) {
            operation(spec.update(), "patch", path, spec.type(), false);
            String options = options(spec.updateOptions(), spec.update());
            method("update",
                    type + " update(Consumer<" + options + "> options)",
                    "return endpoint().patch(" + type + ".class, GHOptions.fill(new " + options + "(), options));",
                    "Changes " + what + ". Sends one request, whatever the number of values.",
                    param("options", "the values to change, as a lambda or as {@link " + options + "}"),
                    "@return " + what + " after the change. This instance stays as it is.",
                    see(spec.update()));
        }
        if (spec.delete() != null) {
            operation(spec.delete(), "delete", path, null, false);
            method("delete",
                    "void delete()",
                    "endpoint().delete();",
                    "Deletes " + what + ". Sends one request.",
                    see(spec.delete()));
        }
        spec.nouns().forEach((noun, target) -> addNoun(noun, target, path));
        spec.actions().forEach((action, target) -> addAction(action, target, path, type, what));
        return classSource(
                spec.doc() + " A reference holds only an address. Getting one sends no request, so it does "
                        + "not show that the object exists.",
                " extends GHReference",
                "",
                "GitHub root, GHEndpoint endpoint",
                "super(root, endpoint);");
    }
}
