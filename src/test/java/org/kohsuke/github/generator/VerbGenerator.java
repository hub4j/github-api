package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Generates references and collections: the classes that have the verbs. Each verb names an operation, and GitHub's
 * description gives its address, HTTP method, response and documentation.
 */
final class VerbGenerator {

    /** The code around the request of a {@code create}, which depends on what GitHub answers. */
    private record CreateAnswer(
        String result,
        String keyword,
        String open,
        String type,
        String close,
        List<String> tags) {
    }

    /** A parameter that the caller has to give. The JSON name is not always a Java name. */
    record Param(
        String type,
        String json,
        String doc) {

        /** Reads {@code name}, {@code byte[] content} or {@code Map<String, String> files}. */
        static Param of(String declaration, String doc) {
            int space = declaration.lastIndexOf(' ');
            return new Param(space < 0 ? "String" : declaration.substring(0, space),
                    declaration.substring(space + 1),
                    doc);
        }

        String declaration() {
            return type + " " + java();
        }

        String java() {
            return CodeGenerator.camel(json.substring(json.indexOf('.') + 1));
        }

        String put(String value) {
            return "." + CodeGenerator.put(json, value);
        }
    }

    private static final String PAGES = " Sends no request: each page loads when you reach it.";

    /** What every address in a repository starts with. */
    private static final String REPOSITORY = "/repos/{owner}/{repo}/";

    /** Text between what a method returns and when it returns nothing. */
    private static final String EMPTY_IF = ", or empty if ";

    /** What a verb does that starts something and returns at once. */
    private static final String NO_WAIT = " Sends one request and does not wait.";

    /** Gets the code before and after a request, for an answer that needs a constructor or can be missing. */
    private static List<String> around(String type, boolean part, String client, boolean optional) {
        String construct = "new " + type + "(" + client;
        if (optional) {
            return List.of("Optional.ofNullable(", part ? ").map(value -> " + construct + "value))" : ")");
        }
        return part ? List.of(construct, ")") : List.of("", "");
    }

    /** The same as {@link #around} for a list that GitHub does not split into pages. */
    private static List<String> aroundList(String type, boolean part, String client) {
        return part
                ? List.of("map(List.of(", "), value -> new " + type + "(" + client + "value))")
                : List.of("List.of(", ")");
    }

    /** Writes {@code git/refs/{}} for the path of a reference. */
    private static String template(String path) {
        return path.substring(REPOSITORY.length()).replaceAll("\\{\\w+}", "{}");
    }

    /** Sends null for values that GitHub requires. */
    static String nulls(List<String> names) {
        return names.isEmpty() ? "" : ".orNull(\"" + String.join("\", \"", names) + "\")";
    }

    static String param(String name, String text) {
        return "@param " + name + "\n           " + text;
    }

    static List<Param> params(Map<String, String> params) {
        return params.entrySet().stream().map(e -> Param.of(e.getKey(), e.getValue())).toList();
    }

    /** Sends the values that the library adds. */
    static String sends(Map<String, String> sends) {
        return new TreeMap<>(sends).entrySet()
                .stream()
                .map(e -> "." + CodeGenerator.put(e.getKey(), e.getValue()))
                .collect(Collectors.joining());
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
                    "return update(options -> options." + spec.set() + ");",
                    spec.doc() + " Sends one request.",
                    "@return " + what + " after the change. This instance stays as it is.");
            return;
        }
        if (spec.expression() != null) {
            addExpression(action, spec);
            return;
        }
        if (spec.mutation() != null) {
            addMutation(action, spec);
            return;
        }
        if (spec.pending()) {
            addPending(action, spec, path);
            return;
        }
        boolean text = "String".equals(spec.type());
        boolean status = "boolean".equals(spec.type());
        boolean list = openApi.operation(spec.operation()).list();
        OpenApi.Operation operation = operation(spec
                .operation(), null, null, text || status ? null : spec.type(), list);
        if (list && operation.paging() != null) {
            throw problem(spec.operation() + " has pages, so it needs a collection and not an action");
        }
        if (text != operation.text()) {
            throw problem(spec.operation() + (text
                    ? " does not answer with text, so " + action + " cannot have the type String"
                    : " answers with text, so " + action + " needs the type String"));
        }
        String below = spec.endpoint() != null || operation.path().equals(path)
                ? ""
                : operation.path().replace(path + "/", "");
        if (below.contains("{") || operation.path().equals(below)) {
            throw problem(spec.operation() + " has path " + operation.path() + ", which is not an action of " + path);
        }
        if (spec.type() == null && !operation.numbers() && !operation.isSilent()) {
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
        String answer = spec.type() == null ? "void" : list ? "List<" + spec.type() + ">" : spec.type();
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
        String puts = puts(params, spec.operation()) + sends(spec.sends()) + nulls(spec.nulls());
        String target = (spec.endpoint() == null ? self() : spec.endpoint())
                + (below.isEmpty() ? "" : ".child(\"" + below.replace("/", "\", \"") + "\")") + "." + operation.method()
                + (text ? "Text(" : "(");
        if (status) {
            method(action,
                    "boolean " + action + "()",
                    "return " + target.replaceFirst("get\\($", "exists();"),
                    doc,
                    last.toArray(String[]::new));
            return;
        }
        Mapping.Type type2 = spec.type() == null ? null : mapping.types().get(spec.type());
        boolean part = type2 != null && type2.isPart();
        String client = part && generator.needsClient(type2) ? root() : "";
        List<String> around = list
                ? aroundList(spec.type(), part, client)
                : around(answer, part, client, spec.emptyWhen() != null);
        String open = around.get(0);
        String close = around.get(1);
        target = operation.method().equals("get") ? target.replaceFirst("get\\($", "read(") : target;
        String response = spec.type() == null || text
                ? ""
                : (part ? type2.record() : spec.type()) + (list ? "[]" : "") + ".class, ";
        if (operation.numbers()) {
            method(action,
                    "Map<String, Long> " + action + "()",
                    "return " + target.replaceFirst("read\\($", "readNumbers();"),
                    doc,
                    "@return " + spec.returns(),
                    see(spec.operation()));
            return;
        }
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
        if (!spec.needsOptions()) {
            method(action,
                    result + " " + action + "(" + signature + ")",
                    keyword + action + "(" + params.stream().map(p -> p.java() + ", ").collect(Collectors.joining())
                            + "options -> {\n});",
                    doc,
                    Stream.concat(tags.stream(), last.stream()).toArray(String[]::new));
        }
        tags.add(param("options",
                "the " + (spec.needsOptions() ? "" : "optional ") + "values, as a lambda or as {@link " + options
                        + "}"));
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
        OpenApi.Operation operation = operation(spec.operation(),
                method,
                spec.key() == null && !spec.elsewhere() ? path : null,
                spec.pending() == null ? spec.type() : null, // the extract leaves out answers with status 202
                false);
        String verb = spec.verb();
        if (spec.pending() == null && spec.type() == null && !operation.isSilent()) {
            throw problem(spec.operation() + " returns " + operation.schemas() + ", so " + verb + " needs a type");
        }
        List<Param> params = params(spec.params());
        List<Param> all = new ArrayList<>(params);
        if (spec.key() != null) {
            all.add(0, Param.of(spec.key(), spec.keyDoc()));
        }
        if (spec.upload()) {
            all.add(Param.of("String contentType", "the media type, for example {@code application/zip}"));
            all.add(Param.of("InputStream content", "the content. This method reads all of it and closes it."));
        }
        Set<String> names = Stream.concat(params.stream().map(Param::json), spec.sends().keySet().stream())
                .collect(Collectors.toSet());
        String signature = all.stream().map(Param::declaration).collect(Collectors.joining(", "));
        String puts = puts(params.stream().filter(p -> !spec.sends().containsKey(p.json())).toList(), spec.operation())
                + sends(spec.sends());
        String doc = (spec.doc() == null ? "Creates " + spec.noun() + "." : spec.doc())
                + (spec.pending() == null ? " Sends one request." : NO_WAIT);
        String target = "endpoint" + (spec.elsewhere() ? moved(path, operation.path()) : "") + "."
                + (spec.key() == null ? "" : item(spec.operation(), path, all.get(0).java()) + ".")
                + (spec.upload() ? "upload" : spec.pending() == null ? method : "postAccepted") + "(";
        CreateAnswer answer = answer(spec);
        String call = answer.keyword() + answer.open() + target + answer.type()
                + (spec.upload() ? "contentType, content, " : "");
        String end = ")" + answer.close() + ";";
        List<String> last = new ArrayList<>(answer.tags());
        last.add(see(spec.operation()));
        List<String> tags = new ArrayList<>(all.stream().map(p -> param(p.java(), p.doc())).toList());
        if (spec.options() != null) {
            Set<String> required = Set.copyOf(mapping.options().get(spec.options()).required());
            if (!required.equals(names)) {
                throw problem(verb + " has " + names + ", but " + spec.options() + " requires " + required);
            }
            String options = options(spec.options(), spec.operation());
            List<String> more = new ArrayList<>(tags);
            more.add(param("options", "the optional values, as a lambda or as {@link " + options + "}"));
            more.addAll(last);
            method(verb + "(options)",
                    answer.result() + " " + verb + "(" + signature + (signature.isEmpty() ? "" : ", ") + "Consumer<"
                            + options + "> options)",
                    call + "RequestValues.copyOf(GHOptions.fill(new " + options + "(), options))" + puts + end,
                    doc,
                    more.toArray(new String[0]));
        } else if (!names.containsAll(openApi.required(spec.operation()))) {
            throw problem(spec.operation() + " requires " + openApi.required(spec.operation()));
        }
        if (!names.containsAll(openApi.required(spec.operation()))) {
            return; // the options have a value that GitHub requires, so nobody can leave them out
        }
        tags.addAll(last);
        method(verb,
                answer.result() + " " + verb + "(" + signature + ")",
                spec.options() == null
                        ? call + "new RequestValues()" + puts + end
                        : answer.keyword() + verb + "("
                                + all.stream().map(p -> p.java() + ", ").collect(Collectors.joining())
                                + "options -> {\n});",
                doc,
                tags.toArray(new String[0]));
    }

    /** Generates a method that sends nothing. Its own type parameter can be in the result. */
    private void addExpression(String action, Mapping.Action spec) {
        List<Param> params = params(spec.params());
        boolean optional = spec.emptyWhen() != null;
        String type = spec.pending() ? "GHPending<" + spec.type() + ">" : spec.type();
        List<String> tags = new ArrayList<>(params.stream().map(p -> param(p.java(), p.doc())).toList());
        if (spec.type().startsWith("<T> ")) {
            tags.add(0, param("<T>", "the type of the result"));
        }
        tags.add("@return " + spec.returns() + (optional ? EMPTY_IF + spec.emptyWhen() : ""));
        method(action,
                (optional ? "Optional<" + type + ">" : type) + " " + action + "("
                        + params.stream().map(Param::declaration).collect(Collectors.joining(", ")) + ")",
                "return " + spec.expression() + ";",
                spec.doc() + (spec.pending() ? NO_WAIT : " Sends no request."),
                tags.toArray(String[]::new));
    }

    /** Generates the items of a list, and the query. The other methods are in the superclass. */
    private void addItems(Mapping.Collection spec, String response, String returns) {
        Mapping.ListVerb list = spec.list();
        boolean counted = isCounted(list);
        if (!openApi.operation(list.operation()).paging().equals("page")) {
            throw problem(list.operation() + " takes no page number, so pages(from) cannot work");
        }
        String item = spec.item();
        String options = pageOptions(list);
        boolean owner = list.options() != null
                && mapping.options().get(list.options()).values().values().stream().anyMatch(Mapping.Value::owner);
        method("items",
                "PagedIterable<" + item + "> items()",
                "return super.items();",
                itemsDoc(spec) + PAGES,
                returns,
                see(list.operation()));
        methods.computeIfPresent("items", (key, code) -> code.replace("public Paged", "@Override\npublic Paged"));
        method("query",
                (counted ? "CountedQuery<" : "PagedQuery<") + item + "> query(Consumer<" + options + "> query)",
                "return " + lister(list) + "." + (counted ? "listCounted(" : "list(") + response + "GHOptions.fill(new "
                        + options + "(), query)" + (owner ? ".withOwner(endpoint.repositoryOwner())" : "") + ");",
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

    /** Generates the verbs of a list, and gets the superclass and the call of its constructor. */
    private List<String> addList(Mapping.Collection spec) {
        Mapping.ListVerb list = spec.list();
        boolean direct = list.schema() == null && list.within() == null;
        operation(list.operation(), "get", null, direct ? spec.item() : null, true);
        if (list.schema() != null && !openApi.operation(list.operation()).returns(List.of(list.schema()), true)) {
            throw problem(list.operation() + " does not list " + list.schema());
        }
        OpenApi.Operation operation = openApi.operation(list.operation());
        if (list.within() != null) {
            checkWithin(spec, operation);
        }
        String item = spec.item();
        if (mapping.types().get(item).isPart()) {
            throw problem(item + " is a part of another object, so it cannot be an item without a reference");
        }
        String page = pageName(spec);
        String response = page == null ? item + "[].class, " : page + ".class, " + item + ".class, ";
        String returns = "@return the " + spec.noun();
        if (operation.search()) {
            addSearch(spec, response, pageOptions(list), returns);
            return List.of("", "");
        }
        if (operation.paging() != null) {
            addItems(spec, response, returns);
            boolean counted = isCounted(list);
            return List.of(" extends " + (counted ? "GHCountedCollection<" : "GHCollection<") + item + ">",
                    "super(" + lister(list) + "." + (counted ? "listCounted(" : "list(") + response
                            + "new RequestValues()));\n");
        }
        if (list.options() != null) {
            throw problem(list.operation() + " has no pages, so it cannot have " + list.options());
        }
        method("items",
                "PagedIterable<" + item + "> items()",
                "return " + lister(list) + ".listAll(" + response.replaceFirst(", $", ");"),
                itemsDoc(spec) + " Sends no request: the only request goes out when you reach the first item.",
                returns,
                see(list.operation()));
        return List.of("", "");
    }

    /** Generates a change that only GraphQL has. It returns nothing: GraphQL would send the object in another form. */
    private void addMutation(String action, Mapping.Action spec) {
        String mutate = self() + ".mutate(\"" + spec.mutation() + "\", ";
        String doc = spec.doc() + " Sends one request.";
        String see = "@see <a href=\"https://docs.github.com/graphql/reference/mutations#"
                + spec.mutation().toLowerCase(Locale.ROOT) + "\">GitHub's documentation</a>";
        if (spec.options() == null) {
            method(action,
                    "void " + action + "()",
                    mutate + "new RequestValues()" + sends(spec.sends()) + ");",
                    doc,
                    see);
            return;
        }
        String options = spec.options();
        method(action, "void " + action + "()", action + "(options -> {\n});", doc, see);
        method(action + "(options)",
                "void " + action + "(Consumer<" + options + "> options)",
                mutate + "RequestValues.copyOf(GHOptions.fill(new " + options + "(), options))" + sends(spec.sends())
                        + ");",
                doc,
                param("options", "the optional values, as a lambda or as {@link " + options + "}"),
                see);
    }

    private void addNoun(String noun, Mapping.Noun spec, String path) {
        boolean reference = mapping.references().containsKey(spec.to());
        String key = spec.key() == null ? null : spec.key().split(" ")[1];
        String target = spec.operation() == null
                ? null
                : operation(spec.operation(),
                        "get",
                        null,
                        reference
                                ? mapping.references().get(spec.to()).type()
                                : mapping.collections().get(spec.to()).item(),
                        !reference).path();
        String endpoint = spec.endpoint() == null
                ? address(path, target == null ? pathOf(spec.to()) : target, key)
                : spec.endpoint();
        String type = spec.to();
        List<Param> params = key == null ? params(spec.params()) : List.of(Param.of(spec.key(), spec.value()));
        List<String> tags = new ArrayList<>(params.stream().map(p -> param(p.java(), p.doc())).toList());
        tags.add("@return the " + (reference ? "reference" : mapping.collections().get(spec.to()).noun()));
        String called = spec.name() == null ? noun : spec.name();
        method(key == null ? called : called + "(" + spec.key().toLowerCase(Locale.ROOT) + ")",
                type + " " + called + "(" + params.stream().map(Param::declaration).collect(Collectors.joining(", "))
                        + ")",
                "return new " + type + "(" + (reference || needsRoot(spec.to()) ? root() : "") + endpoint + ");",
                spec.doc() + " Sends no request.",
                tags.toArray(new String[0]));
    }

    /** Generates an action that GitHub answers with status 202 until it has the result. */
    private void addPending(String action, Mapping.Action spec, String path) {
        OpenApi.Operation operation = openApi.operation(spec.operation());
        boolean list = operation.list();
        // GitHub's description does not say what a finished report holds
        operation(spec.operation(), "get", null, operation.schemas().isEmpty() ? null : spec.type(), list);
        if (!operation.path().startsWith(path) || !spec.params().isEmpty() || spec.options() != null) {
            throw problem(action + " is pending, so it must be a GET below " + path + " without values");
        }
        String below = operation.path().substring(path.length()).replaceFirst("^/", "");
        Mapping.Type type = mapping.types().get(spec.type());
        String item = type.isPart() ? type.record() : spec.type();
        List<String> around = list
                ? aroundList(spec.type(), type.isPart(), generator.needsClient(type) ? root() : "")
                : around(spec.type(), type.isPart(), generator.needsClient(type) ? root() : "", false);
        method(action,
                "GHPending<" + (list ? "List<" + spec.type() + ">" : spec.type()) + "> " + action + "()",
                "return " + self() + (below.isEmpty() ? "" : ".child(\"" + below.replace("/", "\", \"") + "\")")
                        + ".readPending(" + item + (list ? "[]" : "") + ".class, answer -> " + around.get(0) + "answer"
                        + around.get(1) + ");",
                spec.doc() + NO_WAIT,
                "@return " + spec.returns() + ". See {@link GHPending} for how to wait.",
                see(spec.operation()));
    }

    private void addRead(Mapping.Reference spec, String type, String what, String endpoint) {
        method("read",
                type + " read()",
                "return " + endpoint + ".read(" + type + ".class);",
                "Reads " + what + " as it is now, with all its fields. Sends one request.",
                "@return " + what,
                "@throws GHNotFoundException\n            if it does not exist or the credentials do not allow access",
                see(spec.read()));
        method("readOptional",
                "Optional<" + type + "> readOptional()",
                "return " + endpoint + ".readOptional(" + type + ".class);",
                "Reads " + what
                        + " if it exists. Sends one request. Any other error still throws.\n<p>\nGitHub gives the "
                        + "same answer when " + what
                        + " is missing, when its parent is missing, and when the credentials " + "do not allow access.",
                "@return " + what + ", or empty if it is not found or not visible",
                see(spec.read()));
    }

    /** Derives how to reach a path: below this object, or beside it. GitHub can name one key in two ways. */
    private String address(String fromPath, String toPath, String key) {
        String from = fromPath.replaceAll("\\{\\w+}", "{key}");
        String to = toPath.replaceAll("\\{\\w+}", "{key}");
        String parent = from.substring(0, from.lastIndexOf('/'));
        String method = to.startsWith(from + "/") ? "child" : "sibling";
        String base = method.equals("child") ? from : parent;
        if (!to.startsWith(base + "/")) {
            throw problem(toPath + " is not below " + base + ", so the noun needs an endpoint");
        }
        List<String> segments = new ArrayList<>();
        for (String segment : to.substring(base.length() + 1).split("/")) {
            if (segment.startsWith("{") && key == null) {
                throw problem(toPath + " needs a key");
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
        String puts = puts(params, list.operation());
        String result = "GHSearchResults<" + spec.item() + "> query(" + signature;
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

    private CreateAnswer answer(Mapping.Create spec) {
        String type = spec.type();
        if (spec.pending() != null) {
            return new CreateAnswer(spec.pending(),
                    "return ",
                    "new " + spec.pending() + "(",
                    type + ".class, ",
                    ")",
                    List.of("@return " + spec.returns() + ". See {@link GHPending} for how to wait."));
        }
        if (type == null) {
            return new CreateAnswer("void", "", "", "", "", List.of());
        }
        String returns = "@return "
                + (spec.returns() == null ? "the new " + spec.noun().replaceFirst("^an? ", "") : spec.returns())
                + (spec.emptyWhen() == null ? "" : EMPTY_IF + spec.emptyWhen());
        Mapping.Type target = mapping.types().get(type);
        List<String> around = around(type,
                target.isPart(),
                target.isPart() && generator.needsClient(target) ? "root, " : "",
                spec.emptyWhen() != null);
        return new CreateAnswer(spec.emptyWhen() == null ? type : "Optional<" + type + ">",
                "return ",
                around.get(0),
                (target.isPart() ? target.record() : type) + ".class, ",
                around.get(1),
                List.of(returns));
    }

    /** Checks that every verb works below the other parents too, and has the same answer there. */
    private void checkAlso(List<String> own, List<String> also) {
        if (also.isEmpty()) {
            return;
        }
        String thing = openApi.operation(own.get(0)).thing();
        Function<String, String> task = id -> {
            OpenApi.Operation operation = openApi.operation(id);
            return operation.task(thing)
                    + (operation.schemas().isEmpty() ? "" : operation.list() ? " list" : " object");
        };
        Set<String> tasks = own.stream().map(task).collect(Collectors.toCollection(TreeSet::new));
        also.stream()
                .collect(Collectors.groupingBy(id -> openApi.operation(id).parent(thing),
                        Collectors.mapping(task, Collectors.toCollection(TreeSet::new))))
                .forEach((parent, others) -> {
                    if (!others.equals(tasks)) {
                        throw problem("the verbs do " + tasks + ", but below " + parent + " there is " + others);
                    }
                });
    }

    /** Checks that an operation returns one object with a list of the items in it. */
    private void checkWithin(Mapping.Collection spec, OpenApi.Operation operation) {
        Mapping.Within within = spec.list().within();
        String around = operation.schemas().get(0);
        JsonNode list = openApi.fields(around).getOrDefault(within.items(), MissingNode.getInstance());
        String item = list.at("/items/$ref").asText(around + "/" + within.items()).replaceAll(".*/schemas/", "");
        if (!list.has("items") || !mapping.types().get(spec.item()).schemas().contains(item)) {
            throw problem(spec.list().operation() + " has no list of " + spec.item() + " in " + within.items());
        }
        if (operation.paging() != null && within.total() == null && !Boolean.FALSE.equals(spec.list().total())) {
            throw problem(
                    spec.list().operation() + " has pages, so within needs the total, or the list needs total: false");
        }
    }

    private String classSource(String doc, String parent, String fields, String parameters, String assignment) {
        return CodeGenerator.javadoc(doc) + "public class " + name + parent + " {\n\n" + fields + name + "("
                + parameters + ") {\n" + assignment + "\n}\n\n" + String.join("\n", methods.values()) + "}\n";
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
        boolean beside = list.within() == null
                ? openApi.operation(list.operation()).itemsKey() != null
                : list.within().total() != null;
        if (beside == (list.total() != null)) {
            throw problem(list.operation() + (beside
                    ? " sends the total, so total is not needed"
                    : " needs total: true if GitHub links to the last page, and total: false if not"));
        }
        return beside || list.total();
    }

    /**
     * Gets the code for the address of one item: below the list, or in a collection beside it, because GitHub lists
     * {@code members} and changes {@code memberships}. One key can hold two values, such as {@code owner/name}.
     */
    private String item(String operation, String list, String key) {
        String item = openApi.operation(operation).path();
        String base = list.replaceFirst("/\\{\\w+}$", "");
        if (item.matches("\\Q" + base + "\\E(/\\{\\w+})+")) {
            return "child(" + key + ")";
        }
        String parent = base.substring(0, base.lastIndexOf('/') + 1);
        if (item.matches("\\Q" + parent + "\\E\\w+(/\\{\\w+})+")) {
            return "sibling(\"" + item.substring(parent.length()).replaceFirst("/.*", "") + "\", " + key + ")";
        }
        throw problem(operation + " has path " + item + ", which is not an item of " + list + " or beside it");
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

    /** Gets the endpoint of a list. With some media types GitHub sends more. */
    private String lister(Mapping.ListVerb list) {
        return "endpoint" + (list.accept() == null ? "" : ".accepting(\"" + list.accept() + "\")");
    }

    private void method(String key, String signature, String body, String doc, String... tags) {
        methods.put(key,
                CodeGenerator.javadoc(doc.replace("\n", "\n * "), tags) + "public " + signature + " {\n" + body
                        + "\n}\n");
    }

    /** Derives another address in the same repository, with the same key or without one. */
    private String moved(String from, String to) {
        if (!to.startsWith(REPOSITORY)) {
            throw problem(to + " is not in a repository, so the library cannot derive it");
        }
        String target = to.substring(REPOSITORY.length());
        return target.contains("{")
                ? ".moved(\"" + template(from) + "\", \"" + template(to) + "\")"
                : ".repository().child(\"" + target.replace("/", "\", \"") + "\")";
    }

    /** Tells whether a collection has the client, because it creates parts that hold it. */
    private boolean needsRoot(String collection) {
        Mapping.Collection spec = mapping.collections().get(collection);
        return spec != null && Stream
                .concat(Stream.ofNullable(spec.create()).map(Mapping.Create::type),
                        spec.actions().values().stream().map(Mapping.Action::type))
                .filter(Objects::nonNull)
                .map(mapping.types()::get)
                .anyMatch(type -> type != null && type.isPart());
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
            boolean unnamed = id.equals(spec.answer()) && operation.list() == list;
            if (!unnamed && !operation.returns(spec.schemas(), list)) {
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
        return options;
    }

    /**
     * Names the class for one page of a list that is inside an object, or gets null for a plain list. The name comes
     * from the items. A search has its own, because only its pages can be incomplete. So has a list without
     * {@code total_count}, because the names inside the object are its own.
     */
    private String pageName(Mapping.Collection spec) {
        OpenApi.Operation operation = openApi.operation(spec.list().operation());
        if (spec.list().within() != null || operation.search()) {
            return name + "Page";
        }
        return operation.itemsKey() == null ? null : spec.item() + "Page";
    }

    private String pageOptions(Mapping.ListVerb list) {
        return list.options() == null ? "GHPageQuery" : options(list.options(), list.operation());
    }

    /** Finds the path of an object: from the operation for it, or from the mapping if there is none. */
    private String pathOf(Mapping.Reference spec) {
        if (spec.reader() == null) {
            if (spec.path() == null) {
                throw problem("no operation gives the path, so it needs path");
            }
            return spec.path();
        }
        if (spec.path() != null) {
            throw problem(spec.reader() + " gives the path, so path is not needed");
        }
        return openApi.operation(spec.reader()).path();
    }

    private String pathOf(String target) {
        if (mapping.references().containsKey(target)) {
            return pathOf(mapping.references().get(target));
        }
        if (mapping.collections().containsKey(target)) {
            return openApi.operation(mapping.collections().get(target).operation()).path();
        }
        throw problem("the mapping has no " + target);
    }

    private IllegalStateException problem(String text) {
        return new IllegalStateException(name + ": " + text);
    }

    /** Sends the parameters. Each operation has its own spelling for an enum. A list is a copy. */
    private String puts(List<Param> params, String operation) {
        StringBuilder puts = new StringBuilder();
        for (Param param : params) {
            puts.append(param.put(mapping.enums().containsKey(param.type())
                    ? generator.enumParameter(name,
                            param.type(),
                            param.java(),
                            openApi.values(operation).get(param.json()))
                    : param.type().endsWith("...") ? "List.of(" + param.java() + ")" : param.java()));
        }
        return puts.toString();
    }

    private String referenceOf(Mapping.Type spec) {
        return spec.reference() == null ? referenceOf(mapping.types().get(spec.summary())) : spec.reference();
    }

    /** Gets the client, as the first argument of a constructor. */
    private String root() {
        return mapping.collections().containsKey(name) ? "root, " : "root(), ";
    }

    private String see(String operation) {
        return "@see <a href=\"" + openApi.operation(operation).documentation() + "\">GitHub's documentation</a>";
    }

    /** Gets the endpoint of this class: a collection has it, and a reference inherits it. */
    private String self() {
        return mapping.collections().containsKey(name) ? "endpoint" : "endpoint()";
    }

    /** Generates the verbs that need the data of an object, by method. Some objects have no address. */
    Map<String, String> actions(Mapping.Type spec) {
        spec.actions()
                .forEach((action, target) -> addAction(action,
                        target,
                        target.operation() == null ? null : pathOf(referenceOf(spec)),
                        null,
                        null));
        return methods;
    }

    String collection(Mapping.Collection spec) {
        String path = openApi.operation(spec.operation()).path();
        checkAlso(spec.operations(), spec.also());
        List<String> parent = spec.list() == null ? List.of("", "") : addList(spec);
        String item = spec.item();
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
            operation(spec.remove().operation(), "delete", null, silent ? null : spec.item(), true);
            Param key = Param.of(spec.remove().param(), spec.remove().value());
            String deleted = "endpoint." + item(spec.remove().operation(), path, key.java()) + ".delete(";
            method("remove",
                    (silent ? "void" : "List<" + item + ">") + " remove(" + key.declaration() + ")",
                    silent ? deleted + ");" : "return List.of(" + deleted + item + "[].class));",
                    spec.remove().doc() + " Sends one request.",
                    Stream.of(param(key.java(), key.doc()),
                            silent ? null : "@return all " + spec.noun() + " after the change",
                            silent ? null : "@throws GHNotFoundException\n            if it is not there",
                            see(spec.remove().operation())).filter(Objects::nonNull).toArray(String[]::new));
        }
        spec.nouns().forEach((noun, target) -> addNoun(noun, target, path));
        spec.actions().forEach((action, target) -> addAction(action, target, path, null, null));
        boolean root = needsRoot(name);
        return classSource(spec.doc() + " Getting this object sends no request.",
                parent.get(0),
                "private final GHEndpoint endpoint;\n\n" + (root ? "private final GitHub root;\n\n" : ""),
                (root ? "GitHub root, " : "") + "GHEndpoint endpoint",
                parent.get(1) + "this.endpoint = endpoint;" + (root ? "\nthis.root = root;" : ""));
    }

    /** Generates one page of a list that is inside an object, by name. A plain list needs none. */
    Map<String, String> page(Mapping.Collection spec) {
        String page = spec.list() == null ? null : pageName(spec);
        if (page == null) {
            return Map.of();
        }
        String item = spec.item();
        OpenApi.Operation operation = openApi.operation(spec.list().operation());
        Mapping.Within within = spec.list().within() == null
                ? new Mapping.Within(operation.itemsKey(), "total_count")
                : spec.list().within();
        boolean search = operation.search();
        return Map.of(page,
                CodeGenerator.javadoc("One page of {@link " + item + "}, as GitHub sends it.") + "final class " + page
                        + " extends GHPageData<" + item + "> {\n\n@JsonCreator\n" + page + "("
                        + (within.total() == null ? "" : "@JsonProperty(\"" + within.total() + "\") long totalCount, ")
                        + (search ? "@JsonProperty(\"incomplete_results\") boolean incomplete, " : "")
                        + "@JsonProperty(\"" + within.items() + "\") " + item + "[] items) {\nsuper("
                        + (within.total() == null ? "0, " : "totalCount, ") + (search ? "incomplete, " : "")
                        + "items);\n}\n}\n");
    }

    String reference(Mapping.Reference spec) {
        String path = pathOf(spec);
        if (spec.reader() != null) {
            operation(spec.reader(),
                    spec.address() != null ? null : spec.reader().equals(spec.update()) ? "patch" : "get",
                    null,
                    spec.address() != null || spec.read() == null ? null : spec.type(),
                    false);
        }
        checkAlso(spec.operations(), spec.also());
        String type = spec.type();
        String what = "the " + spec.noun();
        if (spec.read() != null) {
            String readPath = operation(spec.read(), "get", null, type, false).path();
            addRead(spec, type, what, "endpoint()" + (readPath.equals(path) ? "" : moved(path, readPath)));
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
            String child = spec.raw().child();
            String bytes = operation(spec.raw().operation(), "get", child == null ? path : null, null, false).path();
            if (child != null && !bytes.matches("\\Q" + path + "\\E/\\{\\w+}")) {
                throw problem(spec.raw().operation() + " has path " + bytes + ", which does not end with a value for "
                        + child);
            }
            boolean pending = spec.raw().pending();
            method("readRaw",
                    (pending ? "<T> GHPending<T>" : "<T> T") + " readRaw(InputStreamFunction<T> reader)",
                    "return endpoint()" + (child == null ? "" : ".child(\"" + child + "\")") + ".readRaw"
                            + (pending ? "Pending(" : "(")
                            + (spec.raw().accept() == null ? "null" : "\"" + spec.raw().accept() + "\"") + ", reader);",
                    spec.raw().doc() + (pending
                            ? NO_WAIT + " Closes the stream when the function returns."
                            : " Sends one request, and closes the stream when the function returns."),
                    "@param <T>\n           the type of the result",
                    param("reader",
                            "reads the stream. It can throw an {@link java.io.IOException}."
                                    + (pending ? " It cannot return null." : "")),
                    "@return the result of the function" + (pending ? ". See {@link GHPending} for how to wait." : ""),
                    see(spec.raw().operation()));
        }
        if (spec.update() != null) {
            boolean silent = openApi.operation(spec.update()).isSilent();
            operation(spec.update(), "patch", path, silent ? null : spec.type(), false);
            String options = options(spec.updateOptions(), spec.update());
            method("update",
                    (silent ? "void" : type) + " update(Consumer<" + options + "> options)",
                    (silent ? "endpoint().patch(" : "return endpoint().patch(" + type + ".class, ")
                            + "GHOptions.fill(new " + options + "(), options));",
                    "Changes " + what + ". Sends one request, whatever the number of values.",
                    Stream.of(param("options", "the values to change, as a lambda or as {@link " + options + "}"),
                            silent ? null : "@return " + what + " after the change. This instance stays as it is.",
                            see(spec.update())).filter(Objects::nonNull).toArray(String[]::new));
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
