package org.kohsuke.github.generator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Generates references and collections: the classes that have the verbs. Each verb names an operation, and GitHub's
 * description gives its address, HTTP method, response and documentation.
 */
final class VerbGenerator {

    /** A parameter that the caller has to give. The JSON name is not always a Java name. */
    record Param(
        String type,
        String json,
        String doc) {

        /** Reads {@code name} or {@code byte[] content}. */
        static Param of(String declaration, String doc) {
            int space = declaration.indexOf(' ');
            return new Param(space < 0 ? "String" : declaration.substring(0, space),
                    declaration.substring(space + 1),
                    doc);
        }

        String declaration() {
            return type + " " + java();
        }

        String java() {
            return CodeGenerator.camel(json);
        }

        String put() {
            return ".put(\"" + json + "\", " + java() + ")";
        }
    }

    private static final String PAGES = " Sends no request: each page loads when you reach it.";

    /** Text between what a method returns and when it returns nothing. */
    private static final String EMPTY_IF = ", or empty if ";

    /** Gets the code before and after a request, for an answer that needs a constructor or can be missing. */
    private static List<String> around(String type, boolean part, String client, boolean optional) {
        String construct = "new " + type + "(" + client;
        if (optional) {
            return List.of("Optional.ofNullable(", part ? ").map(value -> " + construct + "value))" : ")");
        }
        return part ? List.of(construct, ")") : List.of("", "");
    }

    static String param(String name, String text) {
        return "@param " + name + "\n           " + text;
    }

    static List<Param> params(Map<String, String> params) {
        return params.entrySet().stream().map(e -> Param.of(e.getKey(), e.getValue())).toList();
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
        if (spec.expression() != null) {
            method(action,
                    java(spec.type()) + " " + action + "()",
                    "return " + spec.expression() + ";",
                    spec.doc() + " Sends no request.",
                    "@return " + spec.returns());
            return;
        }
        OpenApi.Operation operation = operation(spec.operation(), null, null, spec.type(), false);
        String below = operation.path().equals(path) ? "" : operation.path().replace(path + "/", "");
        if (below.contains("{") || operation.path().equals(below)) {
            throw problem(spec.operation() + " has path " + operation.path() + ", which is not an action of " + path);
        }
        if (spec.type() == null && !Set.of("empty-object").containsAll(operation.schemas())) {
            throw problem(spec.operation() + " returns " + operation.schemas() + ", so " + action + " needs a type");
        }
        Set<String> required = openApi.required(spec.operation());
        List<Param> params = params(spec.params());
        Set<String> sent = Stream
                .of(params.stream().map(Param::json), spec.sends().keySet().stream(), spec.nulls().stream())
                .flatMap(names -> names)
                .collect(Collectors.toSet());
        if (!sent.containsAll(required)) {
            throw problem(spec.operation() + " requires " + required);
        }
        String answer = spec.type() == null ? "void" : java(spec.type());
        String result = spec.emptyWhen() == null ? answer : "Optional<" + answer + ">";
        String keyword = spec.type() == null ? "" : "return ";
        String signature = params.stream().map(Param::declaration).collect(Collectors.joining(", "));
        String doc = spec.doc() + " Sends one request.";
        List<String> tags = new ArrayList<>(params.stream().map(p -> param(p.java(), p.doc())).toList());
        List<String> last = new ArrayList<>();
        if (spec.type() != null) {
            last.add("@return " + spec.returns() + (spec.emptyWhen() == null ? "" : EMPTY_IF + spec.emptyWhen()));
        }
        last.add(see(spec.operation()));
        String puts = params.stream().map(Param::put).collect(Collectors.joining())
                + new TreeMap<>(spec.sends()).entrySet()
                        .stream()
                        .map(e -> ".put(\"" + e.getKey() + "\", " + e.getValue() + ")")
                        .collect(Collectors.joining())
                + (spec.nulls().isEmpty() ? "" : ".orNull(\"" + String.join("\", \"", spec.nulls()) + "\")");
        String target = "endpoint()" + (below.isEmpty() ? "" : ".child(\"" + below.replace("/", "\", \"") + "\")") + "."
                + operation.method() + "(";
        Mapping.Type type2 = mapping.types().get(spec.type());
        boolean part = type2 != null && type2.isPart();
        String client = part && generator.needsClient(type2) ? "root(), " : "";
        List<String> around = around(answer, part, client, spec.emptyWhen() != null);
        String open = around.get(0);
        String close = around.get(1);
        target = operation.method().equals("get") ? target.replaceFirst("get\\($", "read(") : target;
        String response = spec.type() == null ? "" : (part ? type2.record() : answer) + ".class, ";
        if (operation.method().equals("delete") && spec.type() == null && sent.isEmpty()) {
            method(action, "void " + action + "()", target + ");", doc, see(spec.operation()));
            return;
        }
        if (spec.options() == null) {
            method(action,
                    result + " " + action + "(" + signature + ")",
                    keyword + open + target + response + "new RequestValues()" + puts + ")" + close + ";",
                    doc,
                    Stream.concat(tags.stream(), last.stream()).toArray(String[]::new));
            return;
        }
        String options = options(spec.options(), spec.operation());
        String filled = "GHOptions.fill(new " + options + "(), options)";
        method(action,
                result + " " + action + "(" + signature + ")",
                keyword + action + "(" + params.stream().map(p -> p.java() + ", ").collect(Collectors.joining())
                        + "options -> {\n});",
                doc,
                Stream.concat(tags.stream(), last.stream()).toArray(String[]::new));
        tags.add(param("options", "the optional values, as a lambda or as {@link " + options + "}"));
        method(action + "(options)",
                result + " " + action + "(" + (signature.isEmpty() ? "" : signature + ", ") + "Consumer<" + options
                        + "> options)",
                keyword + open + target + response
                        + (puts.isEmpty() ? filled : "RequestValues.copyOf(" + filled + ")" + puts) + ")" + close + ";",
                doc,
                Stream.concat(tags.stream(), last.stream()).toArray(String[]::new));
    }

    private void addCreate(Mapping.Create spec, String path) {
        String method = spec.key() == null ? "post" : "put";
        OpenApi.Operation operation = operation(spec
                .operation(), method, spec.key() == null ? path : null, spec.type(), false);
        String prefix = path.replaceFirst("/\\{\\w+}$", "");
        if (!operation.path().startsWith(prefix)) {
            throw problem(spec.operation() + " has path " + operation.path() + ", which is not below " + prefix);
        }
        String type = java(spec.type());
        List<Param> params = params(spec.params());
        List<Param> all = new ArrayList<>(params);
        if (spec.key() != null) {
            all.add(0, Param.of(spec.key(), spec.keyDoc()));
        }
        if (spec.upload()) {
            all.add(Param.of("String contentType", "the media type, for example {@code application/zip}"));
            all.add(Param.of("InputStream content", "the content. This method reads all of it and closes it."));
        }
        Set<String> names = params.stream().map(Param::json).collect(Collectors.toSet());
        String signature = all.stream().map(Param::declaration).collect(Collectors.joining(", "));
        String puts = params.stream().map(Param::put).collect(Collectors.joining());
        String verb = spec.verb();
        String doc = (spec.doc() == null ? "Creates " + spec.noun() + "." : spec.doc()) + " Sends one request.";
        String returns = "@return "
                + (spec.returns() == null ? "the new " + spec.noun().replaceFirst("^an? ", "") : spec.returns())
                + (spec.emptyWhen() == null ? "" : EMPTY_IF + spec.emptyWhen());
        Mapping.Type target = mapping.types().get(spec.type());
        List<String> around = around(type,
                target.isPart(),
                target.isPart() && generator.needsClient(target) ? "root, " : "",
                spec.emptyWhen() != null);
        String result = spec.emptyWhen() == null ? type : "Optional<" + type + ">";
        String call = "return " + around.get(0) + "endpoint."
                + (spec.key() == null ? "" : "child(" + all.get(0).java() + ").") + (spec.upload() ? "upload" : method)
                + "(" + (target.isPart() ? target.record() : type) + ".class, "
                + (spec.upload() ? "contentType, content, " : "");
        String end = ")" + around.get(1) + ";";
        List<String> tags = new ArrayList<>(all.stream().map(p -> param(p.java(), p.doc())).toList());
        if (spec.options() != null) {
            Set<String> required = Set.copyOf(mapping.options().get(spec.options()).required());
            if (!required.equals(names)) {
                throw problem(verb + " has " + names + ", but " + spec.options() + " requires " + required);
            }
            String options = options(spec.options(), spec.operation());
            List<String> more = new ArrayList<>(tags);
            more.add(param("options", "the optional values, as a lambda or as {@link " + options + "}"));
            more.add(returns);
            more.add(see(spec.operation()));
            method(verb + "(options)",
                    result + " " + verb + "(" + signature + ", Consumer<" + options + "> options)",
                    call + "RequestValues.copyOf(GHOptions.fill(new " + options + "(), options))" + puts + end,
                    doc,
                    more.toArray(new String[0]));
        } else if (!names.containsAll(openApi.required(spec.operation()))) {
            throw problem(spec.operation() + " requires " + openApi.required(spec.operation()));
        }
        tags.add(returns);
        tags.add(see(spec.operation()));
        method(verb,
                result + " " + verb + "(" + signature + ")",
                spec.options() == null
                        ? call + "new RequestValues()" + puts + end
                        : "return " + verb + "(" + all.stream().map(Param::java).collect(Collectors.joining(", "))
                                + ", options -> {\n});",
                doc,
                tags.toArray(new String[0]));
    }

    /** Generates the items of a list, and the query. The other methods are in the superclass. */
    private void addItems(Mapping.Collection spec, String response, String returns) {
        Mapping.ListVerb list = spec.list();
        boolean counted = isCounted(list);
        if (!openApi.operation(list.operation()).paging().equals("page")) {
            throw problem(list.operation() + " takes no page number, so pages(from) cannot work");
        }
        String item = java(spec.item());
        String options = pageOptions(list);
        boolean owner = list.options() != null
                && mapping.options().get(list.options()).values().values().stream().anyMatch(Mapping.Value::owner);
        method("items",
                "PagedIterableV2<" + item + "> items()",
                "return super.items();",
                itemsDoc(spec) + PAGES,
                returns,
                see(list.operation()));
        methods.computeIfPresent("items", (key, code) -> code.replace("public Paged", "@Override\npublic Paged"));
        method("query",
                (counted ? "CountedQuery<" : "PagedQuery<") + item + "> query(Consumer<" + options + "> query)",
                "return endpoint." + (counted ? "listCounted(" : "list(") + response + "GHOptions.fill(new " + options
                        + "(), query)" + (owner ? ".withOwner(endpoint.repositoryOwner())" : "") + ");",
                (list.options() == null
                        ? "Gets all " + spec.noun() + ", with another page size."
                        : "Gets the " + spec.noun() + " that match.") + PAGES
                        + " Later changes to the query do not affect the result.",
                param("query",
                        (list.options() == null ? "the page size" : "the filters and the page size")
                                + ", as a lambda or as {@link " + options + "}"),
                returns,
                see(list.operation()));
    }

    private void addNoun(String noun, Mapping.Noun spec, String path) {
        boolean reference = mapping.references().containsKey(spec.to());
        String key = spec.key() == null ? null : spec.key().split(" ")[1];
        String endpoint = spec.endpoint() == null ? address(path, pathOf(spec.to()), key) : spec.endpoint();
        String type = java(spec.to());
        String root = mapping.collections().containsKey(name) ? "root, " : "root(), ";
        List<String> tags = new ArrayList<>();
        if (key != null) {
            tags.add(param(key, spec.value()));
        }
        tags.add("@return the " + (reference ? "reference" : mapping.collections().get(spec.to()).noun()));
        String called = spec.name() == null ? noun : spec.name();
        method(key == null ? called : called + "(" + spec.key().toLowerCase(Locale.ROOT) + ")",
                type + " " + called + "(" + (key == null ? "" : spec.key()) + ")",
                "return new " + type + "(" + (reference || needsRoot(spec.to()) ? root : "") + endpoint + ");",
                spec.doc() + " Sends no request.",
                tags.toArray(new String[0]));
    }

    private void addRead(Mapping.Reference spec, String type, String what) {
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

    /** Generates a search. It needs terms, and can tell for each page whether GitHub found everything. */
    private void addSearch(Mapping.Collection spec, String response, String options, String returns) {
        Mapping.ListVerb list = spec.list();
        List<Param> params = params(list.params());
        Set<String> names = params.stream().map(Param::json).collect(Collectors.toSet());
        if (!names.equals(openApi.required(list.operation()))) {
            throw problem(list.operation() + " requires " + openApi.required(list.operation()));
        }
        String signature = params.stream().map(Param::declaration).collect(Collectors.joining(", "));
        String puts = params.stream().map(Param::put).collect(Collectors.joining());
        String result = "GHSearchResults<" + java(spec.item()) + "> query(" + signature;
        String doc = list.doc() + PAGES;
        List<String> tags = new ArrayList<>(params.stream().map(p -> param(p.java(), p.doc())).toList());
        List<String> more = new ArrayList<>(tags);
        more.add(param("query", "the order and the page size, as a lambda or as {@link " + options + "}"));
        method("query(options)",
                result + ", Consumer<" + options + "> query)",
                "return endpoint.search(" + response + "RequestValues.copyOf(GHOptions.fill(new " + options
                        + "(), query))" + puts + ");",
                doc,
                Stream.concat(more.stream(), Stream.of(returns, see(list.operation()))).toArray(String[]::new));
        method("query",
                result + ")",
                "return query(" + params.stream().map(Param::java).collect(Collectors.joining(", "))
                        + ", options -> {\n});",
                doc,
                Stream.concat(tags.stream(), Stream.of(returns, see(list.operation()))).toArray(String[]::new));
    }

    private String classSource(String doc, String parent, String fields, String parameters, String assignment) {
        String type = java(name);
        return CodeGenerator.javadoc(generator.temporary(doc)) + "public class " + type + parent + " {\n\n" + fields
                + type + "(" + parameters + ") {\n" + assignment + "\n}\n\n" + String.join("\n", methods.values())
                + "}\n";
    }

    /** Finds the filter that hides items unless the caller sets it, such as the state of an issue. */
    private String hidingFilter(String operation) {
        return openApi.values(operation).entrySet().stream().filter(value -> {
            String usual = value.getValue().path("default").asText("all");
            return !usual.equals("all") && StreamSupport.stream(value.getValue().path("enum").spliterator(), false)
                    .anyMatch(allowed -> allowed.asText().equals("all"));
        }).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /** Tells whether GitHub gives the total: beside the items, or as the number of the last page. */
    private boolean isCounted(Mapping.ListVerb list) {
        boolean beside = openApi.operation(list.operation()).itemsKey() != null;
        if (beside == (list.total() != null)) {
            throw problem(list.operation() + (beside
                    ? " sends the total, so total is not needed"
                    : " needs total: true if GitHub links to the last page, and total: false if not"));
        }
        return beside || list.total();
    }

    /** Describes the items that GitHub lists without a query. The reader has to know when that is not all of them. */
    private String itemsDoc(Mapping.Collection spec) {
        if (spec.list().doc() != null) {
            return spec.list().doc();
        }
        String filter = hidingFilter(spec.list().operation());
        if (filter != null) {
            throw problem(spec.list().operation() + " hides items unless the query sets " + filter
                    + ", so the list needs a doc");
        }
        return "Gets all " + spec.noun() + ".";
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

    /** Tells whether a collection has the client, because it creates parts that hold it. */
    private boolean needsRoot(String collection) {
        Mapping.Collection spec = mapping.collections().get(collection);
        return spec != null && spec.create() != null && mapping.types().get(spec.create().type()).isPart();
    }

    /** Finds an operation, and checks that it does what the mapping says. */
    private OpenApi.Operation operation(String id, String method, String path, String type, boolean list) {
        OpenApi.Operation operation = openApi.operation(id);
        if (method != null && !operation.method().equals(method)) {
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
            if (!operation.returns(spec.schemas(), list)) {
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

    private String pageName(String item) {
        return item + "Page";
    }

    private String pageOptions(Mapping.ListVerb list) {
        return list.options() == null ? "GHPageQuery" : options(list.options(), list.operation());
    }

    private String pathOf(String target) {
        if (mapping.references().containsKey(target)) {
            return openApi.operation(mapping.references().get(target).reader()).path();
        }
        if (mapping.collections().containsKey(target)) {
            return openApi.operation(mapping.collections().get(target).list().operation()).path();
        }
        throw problem("the mapping has no " + target);
    }

    private IllegalStateException problem(String text) {
        return new IllegalStateException(name + ": " + text);
    }

    private String referenceOf(Mapping.Type spec) {
        return spec.reference() == null ? referenceOf(mapping.types().get(spec.summary())) : spec.reference();
    }

    private String see(String operation) {
        return "@see <a href=\"" + openApi.operation(operation).documentation() + "\">GitHub's documentation</a>";
    }

    /** Generates the verbs that need the data of an object, by method. */
    Map<String, String> actions(Mapping.Type spec) {
        spec.actions().forEach((action, target) -> addAction(action, target, pathOf(referenceOf(spec)), null, null));
        return methods;
    }

    String collection(Mapping.Collection spec) {
        Mapping.ListVerb list = spec.list();
        String path = operation(list.operation(), "get", null, list.schema() == null ? spec.item() : null, true).path();
        if (list.schema() != null && !openApi.operation(list.operation()).returns(List.of(list.schema()), true)) {
            throw problem(list.operation() + " does not list " + list.schema());
        }
        OpenApi.Operation operation = openApi.operation(list.operation());
        String item = java(spec.item());
        String response = operation.itemsKey() == null
                ? item + "[].class, "
                : pageName(spec.item()) + ".class, " + item + ".class, ";
        String returns = "@return the " + spec.noun();
        boolean paged = operation.paging() != null;
        if (operation.search()) {
            addSearch(spec, response, pageOptions(list), returns);
        } else if (paged) {
            addItems(spec, response, returns);
        } else if (list.options() != null) {
            throw problem(list.operation() + " has no pages, so it cannot have " + list.options());
        } else {
            method("items",
                    "PagedIterableV2<" + item + "> items()",
                    "return endpoint.listAll(" + item + "[].class);",
                    itemsDoc(spec) + " Sends no request: the only request goes out when you reach the first item.",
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
            boolean silent = openApi.operation(spec.remove().operation()).schemas().isEmpty();
            String removed = operation(spec.remove().operation(), "delete", null, silent ? null : spec.item(), true)
                    .path();
            if (!removed.matches("\\Q" + path + "\\E/\\{\\w+}")) {
                throw problem(spec.remove().operation() + " has path " + removed + ", which is not an item of " + path);
            }
            String deleted = "endpoint.child(" + spec.remove().param() + ").delete(";
            method("remove",
                    (silent ? "void" : "List<" + item + ">") + " remove(String " + spec.remove().param() + ")",
                    silent ? deleted + ");" : "return List.of(" + deleted + item + "[].class));",
                    spec.remove().doc() + " Sends one request.",
                    Stream.of(param(spec.remove().param(), spec.remove().value()),
                            silent ? null : "@return all " + spec.noun() + " after the change",
                            silent ? null : "@throws GHNotFoundException\n            if it is not there",
                            see(spec.remove().operation())).filter(Objects::nonNull).toArray(String[]::new));
        }
        spec.nouns().forEach((noun, target) -> addNoun(noun, target, path));
        boolean root = spec.create() != null && mapping.types().get(spec.create().type()).isPart();
        boolean collection = paged && !operation.search();
        return classSource(spec.doc() + " Getting this object sends no request.",
                collection
                        ? " extends " + (isCounted(list) ? "GHCountedCollection<" : "GHCollection<") + item + ">"
                        : "",
                "private final GHEndpoint endpoint;\n\n" + (root ? "private final GitHub root;\n\n" : ""),
                (root ? "GitHub root, " : "") + "GHEndpoint endpoint",
                (collection
                        ? "super(endpoint." + (isCounted(list) ? "listCounted(" : "list(") + response
                                + "new RequestValues()));\n"
                        : "") + "this.endpoint = endpoint;" + (root ? "\nthis.root = root;" : ""));
    }

    /** Generates one page of a list that is inside an object, or null for a plain list. */
    String page(Mapping.Collection spec) {
        String key = openApi.operation(spec.list().operation()).itemsKey();
        if (key == null) {
            return null;
        }
        String page = pageName(spec.item());
        String item = java(spec.item());
        boolean search = openApi.operation(spec.list().operation()).search();
        return CodeGenerator.javadoc("One page of {@link " + item + "}, as GitHub sends it.") + "final class " + page
                + " extends GHPageData<" + item + "> {\n\n@JsonCreator\n" + page
                + "(@JsonProperty(\"total_count\") long totalCount, "
                + (search ? "@JsonProperty(\"incomplete_results\") boolean incomplete, " : "") + "@JsonProperty(\""
                + key + "\") " + item + "[] items) {\nsuper(totalCount, " + (search ? "incomplete, " : "")
                + "items);\n}\n}\n";
    }

    String reference(Mapping.Reference spec) {
        String path = operation(spec.reader(),
                spec.reader().equals(spec.update()) ? "patch" : "get",
                null,
                spec.read() == null ? null : spec.type(),
                false).path();
        String type = spec.type() == null ? null : java(spec.type());
        String what = "the " + spec.noun();
        if (spec.read() != null) {
            addRead(spec, type, what);
        }
        if (spec.exists() != null) {
            operation(spec.exists(), "get", path, null, false);
            method("exists",
                    "boolean exists()",
                    "return endpoint().exists();",
                    "Asks whether this is " + spec.noun() + ". Sends one request.",
                    "@return true if it is, false if it is not or the credentials do not allow access",
                    see(spec.exists()));
        }
        if (spec.raw() != null) {
            operation(spec.raw().operation(), "get", path, null, false);
            method("readRaw",
                    "<T> T readRaw(InputStreamFunction<T> reader)",
                    "return endpoint().readRaw("
                            + (spec.raw().accept() == null ? "null" : "\"" + spec.raw().accept() + "\"") + ", reader);",
                    spec.raw().doc() + " Sends one request, and closes the stream when the function returns.",
                    "@param <T>\n           the type of the result",
                    param("reader", "reads the stream. It can throw an {@link java.io.IOException}."),
                    "@return the result of the function",
                    see(spec.raw().operation()));
        }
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
