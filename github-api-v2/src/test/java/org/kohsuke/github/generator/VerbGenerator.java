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

    /**
     * The code around a request, which depends on what GitHub answers. The response is the class that Jackson makes,
     * and the first argument of the request.
     */
    private record Answer(
        String result,
        String response,
        String open,
        String close) {

        private static final Answer NOTHING = new Answer("void", "", "", "");

        String body(String request) {
            return keyword() + open + request + close + ";";
        }

        String keyword() {
            return result.equals("void") ? "" : "return ";
        }
    }

    /** The kinds of lists with pages: what a collection extends, what a query returns, and what prepares both. */
    private enum Pages {
        /** Each page counts, and GitHub links to the last one or sends the total. */
        COUNTED("GHCountedCollection", "CountedQuery", "listCounted"),
        /** Only GitHub knows what the next page is. */
        CURSOR("GHCollection", "PagedQuery", "list"),
        /** The same, and GitHub decides how many items a page has. */
        CURSOR_FIXED_SIZE("GHCollection", "PagedQuery", "listFixedSize"),
        /** Each page has a number. */
        NUMBERED("GHNumberedCollection", "NumberedQuery", "listNumbered");

        final String collection;
        final String lister;
        final String query;

        Pages(String collection, String query, String lister) {
            this.collection = collection;
            this.query = query;
            this.lister = lister;
        }
    }

    /** What a collection extends, and how its constructor calls that one. */
    private record Superclass(
        String declaration,
        String call) {

        private static final Superclass NONE = new Superclass("", "");
    }

    /** A parameter that the caller has to give. The JSON name is not always a Java name, or not one that fits. */
    record Param(
        String type,
        String json,
        String java,
        String doc) {

        Param(String type, String java, String doc) {
            this(type, java, java, doc);
        }

        /** Reads {@code name}, {@code byte[] content}, {@code config.url} or {@code String... labels as names}. */
        static Param of(String declaration, String doc) {
            String[] names = declaration.split(" as ");
            int space = names[0].lastIndexOf(' ');
            String json = names[0].substring(space + 1);
            return new Param(space < 0 ? "String" : declaration.substring(0, space),
                    json,
                    names.length > 1 ? names[1] : CodeGenerator.camel(json.substring(json.indexOf('.') + 1)),
                    doc);
        }

        String declaration() {
            return type + " " + java;
        }

        String put(String value) {
            return "." + CodeGenerator.put(json, value);
        }
    }

    /** Who ignores the result of such a method waits for a request that never goes out. */
    private static final String NO_REQUEST = " Sends no request";

    private static final String PAGES = NO_REQUEST + ": each page loads when you reach it.";

    /** What a change returns. It takes a text for the object. */
    private static final String AFTER = "@return %s after the change. This instance stays as it is.";

    private static final String HOW_TO_WAIT = ". See {@link GHPending} for how to wait.";

    private static final String ONE_REQUEST = " Sends one request.";

    /** What every address in a repository starts with. */
    private static final String REPOSITORY = "/repos/{owner}/{repo}/";

    /** Text between what a method returns and when it returns nothing. */
    private static final String EMPTY_IF = ", or empty if ";

    /** The answers that are not JSON: a status and a text. */
    private static final Set<String> PLAIN = Set.of("boolean", "String");

    /** What a verb does that starts something and returns at once. */
    private static final String NO_WAIT = " Sends one request and does not wait.";

    /** What a verb does that lists things without pages. */
    private static final String ONE_LIST = NO_REQUEST + ": the only request goes out when you reach the first item.";

    /** Writes a call. It leaves out empty arguments. */
    private static String call(String method, String... arguments) {
        return "." + method + "("
                + Stream.of(arguments).filter(argument -> !argument.isEmpty()).collect(Collectors.joining(", ")) + ")";
    }

    private static String child(String path) {
        return call("child", "\"" + path.replace("/", "\", \"") + "\"");
    }

    /** Gets what the caller of a {@code create} gives: the key comes first and the content last. */
    private static List<Param> parametersOf(Mapping.Create spec) {
        List<Param> all = new ArrayList<>(params(spec.params()));
        if (spec.key() != null) {
            all.add(0, Param.of(spec.key(), spec.keyDoc()));
        }
        if (spec.upload()) {
            all.add(Param.of("String contentType", "the media type, for example {@code application/zip}"));
            all.add(Param.of("InputStream content", "the content. This method reads all of it and closes it."));
        }
        return all;
    }

    private static String returns(String text, String emptyWhen) {
        return "@return " + text + (emptyWhen == null ? "" : EMPTY_IF + emptyWhen);
    }

    /** Writes {@code git/refs/{}} for the path of a reference. */
    private static String template(String path) {
        return path.substring(REPOSITORY.length()).replaceAll("\\{\\w+}", "{}");
    }

    private static String withoutToList(Mapping.ListVerb list) {
        return list.tooLong() ? ".withoutToList()" : "";
    }

    /**
     * Adds a method with its Javadoc. The result can have a type parameter. It leaves out tags that are null. A method
     * whose text says that it can return null or that it sends nothing has the annotation too.
     */
    static void addMethod(Map<String, String> methods,
            String result,
            String name,
            List<Param> params,
            String body,
            String doc,
            String... tags) {
        Stream<String> before = result.startsWith("<T> ")
                ? Stream.of("@param <T>\n           the type of the result")
                : Stream.empty();
        Stream<String> described = params.stream().map(p -> "@param " + p.java() + "\n           " + p.doc());
        String[] all = Stream.of(before, described, Stream.of(tags).filter(Objects::nonNull))
                .flatMap(part -> part)
                .toArray(String[]::new);
        String signature = name + "(" + params.stream().map(Param::declaration).collect(Collectors.joining(", ")) + ")";
        boolean nullable = Stream.of(all).anyMatch(tag -> tag.startsWith("@return ") && tag.contains(", or null if "));
        methods.put(signature,
                CodeGenerator.javadoc(doc.replace("\n", "\n * "), all) + (nullable ? "@CheckForNull\n" : "")
                        + (doc.contains(NO_REQUEST) ? "@CheckReturnValue\n" : "") + "public " + result + " " + signature
                        + " {\n" + body + "\n}\n");
    }

    /** The parameter for options, which the caller fills. */
    static Param consumer(String options, String name, String text) {
        return new Param("Consumer<" + options + ">", name, text + ", as a lambda or as {@link " + options + "}");
    }

    /** Sends values that GitHub requires, if the caller left them out. */
    static String defaults(Map<String, String> defaults) {
        return new TreeMap<>(defaults).entrySet()
                .stream()
                .map(value -> ".orDefault(\"" + value.getKey() + "\", " + value.getValue() + ")")
                .collect(Collectors.joining());
    }

    /** Creates options and lets the caller fill them. */
    static String fill(String options, String parameter) {
        return "GHOptions.fill(new " + options + "(), " + parameter + ")";
    }

    static Set<String> names(List<Param> params) {
        return params.stream().map(Param::json).collect(Collectors.toSet());
    }

    /** Sends null for values that GitHub requires. */
    static String nulls(List<String> names) {
        return names.isEmpty() ? "" : ".orNull(\"" + String.join("\", \"", names) + "\")";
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

    /** Sends what the caller sets in the options, if there are any, and then the other values. */
    static String values(String options, String parameter, String puts) {
        return options == null
                ? "new RequestValues()" + puts
                : "RequestValues.copyOf(" + fill(options, parameter) + ")" + puts;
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
            method(type,
                    action,
                    List.of(),
                    "return update(options -> options." + spec.set() + ");",
                    spec.doc() + ONE_REQUEST,
                    AFTER.formatted(what));
        } else if (spec.expression() != null) {
            addExpression(action, spec);
        } else if (spec.mutation() != null) {
            addMutation(action, spec);
        } else if (spec.pending()) {
            addPending(action, spec, path);
        } else {
            addRequest(action, spec, path);
        }
    }

    /** Generates a method that asks whether an object exists. */
    private void addCheck(Mapping.Reference spec, String path) {
        operation(spec.check(), "get", path, null, false);
        method("boolean",
                "check",
                List.of(),
                "return endpoint().exists();",
                "Asks whether this is " + spec.noun() + "." + ONE_REQUEST,
                "@return true if it is, false if it is not or the credentials do not allow access",
                see(spec.check()));
    }

    private void addCreate(Mapping.Create spec, String path) {
        String verb = spec.verb();
        OpenApi.Operation operation = operation(spec.operation(),
                spec.key() == null ? "post" : "put",
                spec.key() == null && !spec.elsewhere() ? path : null,
                spec.pending() == null ? spec.type() : null, // the extract leaves out answers with status 202
                false);
        if (spec.type() == null && !operation.isSilent()) {
            throw problem(spec.operation() + " returns " + operation.schemas() + ", so " + verb + " needs a type");
        }
        String target = createTarget(spec, path, operation);
        List<Param> params = params(spec.params());
        Set<String> sent = names(params);
        sent.addAll(spec.sends().keySet());
        Param options = createOptions(spec, sent);
        String puts = puts(params.stream().filter(p -> !spec.sends().containsKey(p.json())).toList(), spec.operation())
                + sends(spec.sends());
        Answer answer = spec.pending() == null
                ? answer(spec.type(), false, spec.emptyWhen() != null)
                : new Answer(spec.pending(), spec.type() + ".class", "new " + spec.pending() + "(", ")");
        // the options have a value that nobody can leave out
        boolean needsOptions = !sent.containsAll(openApi.required(spec.operation()));
        verb(verb,
                parametersOf(spec),
                options,
                needsOptions,
                answer,
                target + call(spec.upload() ? "upload" : spec.pending() == null ? operation.method() : "postAccepted",
                        answer.response(),
                        spec.upload() ? "contentType, content" : "",
                        values(spec.options(), "options", puts)),
                (spec.doc() == null ? "Creates " + spec.noun() + "." : spec.doc())
                        + (spec.pending() == null ? ONE_REQUEST : NO_WAIT),
                createReturns(spec),
                see(spec.operation()));
    }

    /** Generates a method that sends nothing. Its own type parameter can be in the result. */
    private void addExpression(String action, Mapping.Action spec) {
        String type = spec.pending() ? "GHPending<" + spec.type() + ">" : spec.type();
        method(spec.emptyWhen() == null ? type : "Optional<" + type + ">",
                action,
                params(spec.params()),
                "return " + spec.expression() + ";",
                spec.doc()
                        + (spec.pending() ? NO_WAIT : type.startsWith("PagedIterable<") ? ONE_LIST : NO_REQUEST + "."),
                returns(spec.returns(), spec.emptyWhen()),
                spec.operation() == null ? null : see(spec.operation()));
    }

    /** Generates the items of a list, and the query. The other methods are in the superclass. */
    private void addItems(Mapping.Collection spec, String response, String returns) {
        Mapping.ListVerb list = spec.list();
        Pages pages = pages(list);
        if (pages == Pages.CURSOR_FIXED_SIZE && list.options() == null) {
            throw problem(list.operation() + " takes no page size, so its query needs options");
        }
        String item = spec.item();
        boolean owner = list.options() != null
                && mapping.options().get(list.options()).values().values().stream().anyMatch(Mapping.Value::owner);
        methods.put("items()",
                CodeGenerator.javadoc(itemsDoc(spec) + PAGES, returns, see(list.operation()))
                        + "@CheckReturnValue\n@Override\npublic PagedIterable<" + item
                        + "> items() {\nreturn super.items();\n}\n");
        Param query = consumer(pageOptions(list),
                "query",
                list.options() == null
                        ? "the page size"
                        : pages == Pages.CURSOR_FIXED_SIZE ? "the filters" : "the filters and the page size");
        method(pages.query + "<" + item + ">",
                "query",
                List.of(query),
                "return " + lister(list)
                        + call(pages.lister,
                                response,
                                fill(pageOptions(list), "query") + (owner ? ".withOwner(endpoint.owner())" : ""))
                        + withoutToList(list) + ";",
                (list.options() == null
                        ? "Gets all " + spec.noun() + ", with another page size."
                        : "Gets the " + spec.noun() + " that match.") + PAGES
                        + " Later changes to the query do not affect the result.",
                returns,
                see(list.operation()));
    }

    /** Generates the verbs of a list, and gets the superclass that has the others. */
    private Superclass addList(Mapping.Collection spec) {
        Mapping.ListVerb list = spec.list();
        boolean direct = list.schema() == null && list.within() == null;
        OpenApi.Operation operation = operation(list.operation(), "get", null, direct ? spec.item() : null, true);
        if (list.schema() != null && !operation.returns(List.of(list.schema()), true)) {
            throw problem(list.operation() + " does not list " + list.schema());
        }
        if (list.within() != null) {
            checkWithin(spec, operation);
        }
        String item = spec.item();
        if (mapping.types().get(item).isPart()) {
            throw problem(item + " is a part of another object, so it cannot be an item without a reference");
        }
        String page = pageName(spec);
        String response = page == null ? item + "[].class" : page + ".class, " + item + ".class";
        String returns = "@return the " + spec.noun();
        if (operation.search()) {
            addSearch(spec, response, returns);
            return Superclass.NONE;
        }
        if (operation.paging() != null) {
            addItems(spec, response, returns);
            Pages pages = pages(list);
            return new Superclass(" extends " + pages.collection + "<" + item + ">",
                    "super(" + lister(list) + call(pages.lister, response, "new RequestValues()") + withoutToList(list)
                            + ");\n");
        }
        if (list.options() != null) {
            throw problem(list.operation() + " has no pages, so it cannot have " + list.options());
        }
        method("PagedIterable<" + item + ">",
                "items",
                List.of(),
                "return " + lister(list) + call("listAll", response) + ";",
                itemsDoc(spec) + ONE_LIST,
                returns,
                see(list.operation()));
        return Superclass.NONE;
    }

    /** Generates a change that only GraphQL has. It returns nothing: GraphQL would send the object in another form. */
    private void addMutation(String action, Mapping.Action spec) {
        Param options = spec.options() == null ? null : consumer(spec.options(), "options", "the optional values");
        verb(action,
                List.of(),
                options,
                spec.needsOptions(),
                Answer.NOTHING,
                self() + call("mutate",
                        "\"" + spec.mutation() + "\"",
                        values(spec.options(), "options", sends(spec.sends()))),
                spec.doc() + ONE_REQUEST,
                "@see <a href=\"https://docs.github.com/graphql/reference/mutations#"
                        + spec.mutation().toLowerCase(Locale.ROOT) + "\">GitHub's documentation</a>");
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
        method(type,
                spec.name() == null ? noun : spec.name(),
                params,
                "return new " + type + "(" + (reference || needsRoot(spec.to()) ? root() : "") + endpoint + ");",
                spec.doc() + NO_REQUEST + ".",
                "@return the " + (reference
                        ? "reference"
                        : Objects.requireNonNull(mapping.collections().get(spec.to()).noun(),
                                spec.to() + " needs a noun")));
    }

    /** Generates an action that GitHub answers with status 202 until it has the result. */
    private void addPending(String action, Mapping.Action spec, String path) {
        OpenApi.Operation operation = openApi.operation(spec.operation());
        // GitHub's description does not say what a finished report holds
        operation(spec.operation(), "get", null, operation.schemas().isEmpty() ? null : spec.type(), operation.list());
        Answer answer = answer(spec.type(), operation.list(), false);
        method("GHPending<" + answer.result() + ">",
                action,
                List.of(),
                "return " + self() + below(spec.operation(), path)
                        + call("readPending",
                                answer.response(),
                                "answer -> " + answer.open() + "answer" + answer.close())
                        + ";",
                spec.doc() + NO_WAIT,
                returns(spec.returns(), null) + HOW_TO_WAIT,
                see(spec.operation()));
    }

    /** Generates a method that reads the bytes of an address. */
    private void addRaw(Mapping.Raw spec, String path) {
        String child = spec.child();
        String bytes = operation(spec.operation(), "get", child == null ? path : null, null, false).path();
        if (child != null && !bytes.matches("\\Q" + path + "\\E/\\{\\w+}")) {
            throw problem(spec.operation() + " has path " + bytes + ", which does not end with a value for " + child);
        }
        boolean pending = spec.pending();
        method(pending ? "<T> GHPending<T>" : "<T> T",
                "readRaw",
                List.of(new Param("InputStreamFunction<T>",
                        "reader",
                        "reads the stream. It can throw an {@link java.io.IOException}."
                                + (pending ? " It cannot return null." : ""))),
                "return endpoint()" + (child == null ? "" : child(child))
                        + call(pending ? "readRawPending" : "readRaw",
                                spec.accept() == null ? "null" : "\"" + spec.accept() + "\"",
                                "reader")
                        + ";",
                spec.doc() + (pending
                        ? NO_WAIT + " Closes the stream when the function returns."
                        : " Sends one request, and closes the stream when the function returns."),
                "@return the result of the function" + (pending ? HOW_TO_WAIT : ""),
                see(spec.operation()));
    }

    private void addRead(Mapping.Reference spec, String path) {
        String type = spec.type();
        String what = "the " + spec.noun();
        String readPath = operation(spec.read(), "get", null, type, false).path();
        String endpoint = "endpoint()" + (readPath.equals(path) ? "" : moved(path, readPath));
        method(type,
                "read",
                List.of(),
                "return " + endpoint + ".read(" + type + ".class);",
                "Reads " + what + " as it is now, with all its fields." + ONE_REQUEST,
                "@return " + what,
                "@throws GHNotFoundException\n            if it does not exist or the credentials do not allow access",
                see(spec.read()));
        method("Optional<" + type + ">",
                "readOptional",
                List.of(),
                "return " + endpoint + ".readOptional(" + type + ".class);",
                "Reads " + what
                        + " if it exists. Sends one request. Any other error still throws.\n<p>\nGitHub gives the "
                        + "same answer when " + what
                        + " is missing, when its parent is missing, and when the credentials do not allow access.",
                "@return " + what + ", or empty if it is not found or not visible",
                see(spec.read()));
    }

    private void addRemove(Mapping.Collection spec, String path) {
        Mapping.Remove remove = spec.remove();
        boolean silent = openApi.operation(remove.operation()).schemas().isEmpty();
        operation(remove.operation(), "delete", null, silent ? null : spec.item(), true);
        Param key = Param.of(remove.param(), remove.value());
        Answer answer = answer(silent ? null : spec.item(), true, false);
        method(answer.result(),
                "remove",
                List.of(key),
                answer.body(
                        "endpoint." + item(remove.operation(), path, key.java()) + call("delete", answer.response())),
                remove.doc() + ONE_REQUEST,
                silent ? null : "@return all " + spec.noun() + " after the change",
                silent ? null : "@throws GHNotFoundException\n            if it is not there",
                see(remove.operation()));
    }

    /** Generates an action that sends one request to its own operation. */
    private void addRequest(String action, Mapping.Action spec, String path) {
        OpenApi.Operation operation = openApi.operation(spec.operation());
        boolean plain = PLAIN.contains(String.valueOf(spec.type()));
        operation(spec.operation(),
                "boolean".equals(spec.type()) ? "get" : null,
                null,
                plain ? null : spec.type(),
                operation.list());
        String target = spec.endpoint() == null ? self() + below(spec.operation(), path) : spec.endpoint();
        checkAnswer(action, spec, operation);
        List<Param> params = params(spec.params());
        // A parameter that is in the address of the operation is not in the body
        List<Param> body = params.stream().filter(p -> !operation.path().contains("{" + p.json() + "}")).toList();
        Set<String> sent = names(body);
        sent.addAll(spec.sends().keySet());
        sent.addAll(spec.nulls());
        sent.addAll(spec.defaults().keySet());
        checkRequired(spec.operation(), sent);
        Param options = spec.options() == null
                ? null
                : consumer(options(spec.options(), spec.operation()),
                        "options",
                        spec.needsOptions() ? "the values" : "the optional values");
        String method = requestMethod(operation, spec.type());
        String values = values(spec.options(),
                "options",
                puts(body, spec.operation()) + sends(spec.sends()) + nulls(spec.nulls()) + defaults(spec.defaults()));
        if (sent.isEmpty() && options != null) {
            values = fill(spec.options(), "options");
        } else if (sent.isEmpty() && Set.of("exists", "delete").contains(method)) {
            values = "";
        }
        Answer answer = answer(spec.type(), operation.list(), spec.emptyWhen() != null);
        verb(action,
                params,
                options,
                spec.needsOptions(),
                answer,
                target + call(method, answer.response(), values),
                spec.doc() + ONE_REQUEST,
                answer == Answer.NOTHING ? null : returns(spec.returns(), spec.emptyWhen()),
                see(spec.operation()));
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
    private void addSearch(Mapping.Collection spec, String response, String returns) {
        Mapping.ListVerb list = spec.list();
        List<Param> params = params(list.params());
        if (!names(params).equals(openApi.required(list.operation()))) {
            throw problem(list.operation() + " requires " + openApi.required(list.operation()));
        }
        Param query = consumer(pageOptions(list), "query", "the order and the page size");
        verb("query",
                params,
                query,
                false,
                new Answer("GHSearchResults<" + spec.item() + ">", response, "", ""),
                "endpoint"
                        + call("search", response, values(pageOptions(list), "query", puts(params, list.operation()))),
                list.doc() + PAGES,
                returns,
                see(list.operation()));
    }

    private void addUpdate(Mapping.Reference spec, String path) {
        boolean silent = openApi.operation(spec.update()).isSilent();
        operation(spec.update(), "patch", path, silent ? null : spec.type(), false);
        String what = "the " + spec.noun();
        Param options = consumer(options(spec.updateOptions(), spec.update()), "options", "the values to change");
        Answer answer = answer(silent ? null : spec.type(), false, false);
        method(answer.result(),
                "update",
                List.of(options),
                answer.body("endpoint()" + call("patch",
                        answer.response(),
                        "GHOptions.fillSome(new " + spec.updateOptions() + "(), options)")),
                "Changes " + what + ". Sends one request, whatever the number of values.",
                silent ? null : AFTER.formatted(what),
                see(spec.update()));
    }

    /** Gets the code for an answer of a type, or for no answer. A part needs a constructor call. */
    private Answer answer(String type, boolean list, boolean optional) {
        if (type == null) {
            return Answer.NOTHING;
        }
        Mapping.Type spec = mapping.types().get(type);
        boolean part = spec != null && spec.isPart(); // a text or a number needs no class
        String response = spec == null ? "" : (part ? spec.record() : type) + (list ? "[].class" : ".class");
        String construct = part ? "new " + type + "(" + (generator.needsClient(spec) ? root() : "") : "";
        if (list) {
            return new Answer("List<" + type + ">",
                    response,
                    part ? "map(List.of(" : "List.of(",
                    part ? "), value -> " + construct + "value))" : ")");
        }
        if (optional) {
            return new Answer("Optional<" + type + ">",
                    response,
                    "Optional.ofNullable(",
                    part ? ").map(value -> " + construct + "value))" : ")");
        }
        return new Answer(type, response, construct, part ? ")" : "");
    }

    /** Derives how to get from an object to an action of it. */
    private String below(String operation, String path) {
        String target = openApi.operation(operation).path();
        if (target.equals(path)) {
            return "";
        }
        if (!target.startsWith(path + "/") || target.indexOf('{', path.length()) >= 0) {
            throw problem(operation + " has path " + target + ", which is not an action of " + path);
        }
        return child(target.substring(path.length() + 1));
    }

    /**
     * Checks that every verb works below the other parents too, and has the same answer there. If all that a class does
     * is to read its own address, the address can have any form.
     */
    private void checkAlso(List<String> own, List<String> also) {
        if (also.isEmpty()) {
            return;
        }
        String thing = openApi.operation(own.get(0)).thing();
        Mapping.Reference reference = mapping.references().get(name);
        boolean anyForm = reference != null && own.equals(List.of(String.valueOf(reference.read())));
        Function<String, String> task = id -> {
            OpenApi.Operation operation = openApi.operation(id);
            return (anyForm ? operation.method() + " " + operation.schemas() : operation.task(thing))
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

    /** Checks that an action has the type that fits what GitHub answers. */
    private void checkAnswer(String action, Mapping.Action spec, OpenApi.Operation operation) {
        boolean text = "String".equals(spec.type());
        if (operation.list() && operation.paging() != null) {
            throw problem(spec.operation() + " has pages, so it needs a collection and not an action");
        }
        if (text != operation.text()) {
            throw problem(spec.operation() + (text
                    ? " does not answer with text, so " + action + " cannot have the type String"
                    : " answers with text, so " + action + " needs the type String"));
        }
        if (spec.type() == null && !operation.isSilent()) {
            throw problem(spec.operation() + " returns " + operation.schemas() + ", so " + action + " needs a type");
        }
        if (operation.list() && spec.emptyWhen() != null) {
            throw problem(action + " returns a list, which is never missing. Remove emptyWhen");
        }
    }

    private void checkRequired(String operation, Set<String> sent) {
        if (!sent.containsAll(openApi.required(operation))) {
            throw problem(operation + " requires " + openApi.required(operation));
        }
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
        if ("page".equals(operation.paging()) && within.total() == null && !Boolean.FALSE.equals(spec.list().total())) {
            throw problem(
                    spec.list().operation() + " has pages, so within needs the total, or the list needs total: false");
        }
    }

    private String classSource(String doc, String parent, String fields, String parameters, String assignment) {
        return CodeGenerator.javadoc(doc) + "public class " + name + parent + " {\n\n" + fields + name + "("
                + parameters + ") {\n" + assignment + "\n}\n\n" + String.join("\n", methods.values()) + "}\n";
    }

    /** Gets the parameter for the options, or null. The other values have to be all that the options require. */
    private Param createOptions(Mapping.Create spec, Set<String> sent) {
        if (spec.options() == null) {
            checkRequired(spec.operation(), sent);
            return null;
        }
        String options = options(spec.options(), spec.operation());
        Set<String> required = Set.copyOf(mapping.options().get(options).required());
        if (!required.equals(sent)) {
            throw problem(spec.verb() + " has " + sent + ", but " + options + " requires " + required);
        }
        return consumer(options, "options", "the optional values");
    }

    private String createReturns(Mapping.Create spec) {
        if (spec.type() == null) {
            return null;
        }
        if (spec.pending() != null) {
            return returns(spec.returns(), null) + HOW_TO_WAIT;
        }
        return returns(spec.returns() == null ? "the new " + spec.noun().replaceFirst("^an? ", "") : spec.returns(),
                spec.emptyWhen());
    }

    private String createTarget(Mapping.Create spec, String path, OpenApi.Operation operation) {
        if (spec.elsewhere()) {
            return "endpoint" + moved(path, operation.path());
        }
        return spec.key() == null
                ? "endpoint"
                : "endpoint." + item(spec.operation(), path, Param.of(spec.key(), spec.keyDoc()).java());
    }

    /** Finds the filter that hides items unless the caller sets it, such as the state of an issue. */
    private String hidingFilter(String operation) {
        return openApi.values(operation).entrySet().stream().filter(value -> {
            String usual = value.getValue().path("default").asText("all");
            return !usual.equals("all") && StreamSupport.stream(value.getValue().path("enum").spliterator(), false)
                    .anyMatch(allowed -> allowed.asText().equals("all"));
        }).map(Map.Entry::getKey).findFirst().orElse(null);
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

    private void method(String result, String name, List<Param> params, String body, String doc, String... tags) {
        addMethod(methods, result, name, params, body, doc, tags);
    }

    /** Derives another address in the same repository, with the same key or without one. */
    private String moved(String from, String to) {
        if (!to.startsWith(REPOSITORY)) {
            throw problem(to + " is not in a repository, so the library cannot derive it");
        }
        String target = to.substring(REPOSITORY.length());
        return target.contains("{")
                ? ".moved(\"" + template(from) + "\", \"" + template(to) + "\")"
                : ".repository()" + child(target);
    }

    /** Tells whether a collection has the client, because it creates parts that hold it. */
    private boolean needsRoot(String collection) {
        Mapping.Collection spec = mapping.collections().get(collection);
        return spec != null && Stream
                .concat(Stream.ofNullable(spec.create()).map(Mapping.Create::type),
                        spec.actions().values().stream().map(Mapping.Action::type))
                .filter(Objects::nonNull)
                .map(mapping.types()::get)
                .anyMatch(type -> type != null && type.isPart() && generator.needsClient(type));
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

    /**
     * Finds the kind of a list. GitHub gives the total beside the items, or as the number of the last page. Without
     * numbers there is no last page.
     */
    private Pages pages(Mapping.ListVerb list) {
        OpenApi.Operation operation = openApi.operation(list.operation());
        boolean beside = list.within() == null ? operation.itemsKey() != null : list.within().total() != null;
        if (operation.paging().equals("cursor")) {
            if (beside) {
                throw problem(
                        list.operation() + " sends the total, but no collection has a total without page numbers");
            }
            if (list.total() != null) {
                throw problem(list.operation() + " has no number of the last page, so total is not needed");
            }
            return operation.fixedSize() ? Pages.CURSOR_FIXED_SIZE : Pages.CURSOR;
        }
        if (beside == (list.total() != null)) {
            throw problem(list.operation() + (beside
                    ? " sends the total, so total is not needed"
                    : " needs total: true if GitHub links to the last page, and total: false if not"));
        }
        return beside || list.total() ? Pages.COUNTED : Pages.NUMBERED;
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

    /** Names the method of the endpoint that sends a request. The answer decides how to read it. */
    private String requestMethod(OpenApi.Operation operation, String type) {
        if ("boolean".equals(type)) {
            return "exists";
        }
        return operation.text()
                ? operation.method() + "Text"
                : operation.method().equals("get") ? "read" : operation.method();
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

    /**
     * Generates a verb that sends one request. With options it has two methods, and the shorter one calls the other
     * without values. If GitHub needs one of the options, there is only the longer one.
     */
    private void verb(String name,
            List<Param> params,
            Param options,
            boolean needsOptions,
            Answer answer,
            String request,
            String doc,
            String... tags) {
        List<Param> all = new ArrayList<>(params);
        if (options != null) {
            all.add(options);
            if (!needsOptions) {
                method(answer.result(),
                        name,
                        params,
                        answer.keyword() + name + "("
                                + params.stream().map(p -> p.java() + ", ").collect(Collectors.joining())
                                + "options -> {\n});",
                        doc,
                        tags);
            }
        }
        method(answer.result(), name, all, answer.body(request), doc, tags);
    }

    /** Generates the verbs that need the data of an object, by method. Some objects have no address. */
    Map<String, String> actions(Mapping.Type spec) {
        spec.actions()
                .forEach((action, target) -> addAction(target.method(
                        action), target, target.operation() == null ? null : pathOf(referenceOf(spec)), null, null));
        return methods;
    }

    String collection(Mapping.Collection spec) {
        String path = openApi.operation(spec.operation()).path();
        checkAlso(spec.operations(), spec.also());
        Superclass parent = spec.list() == null ? Superclass.NONE : addList(spec);
        if (spec.create() != null) {
            addCreate(spec.create(), path);
        }
        if (spec.remove() != null) {
            addRemove(spec, path);
        }
        spec.nouns().forEach((noun, target) -> addNoun(noun, target, path));
        spec.actions().forEach((action, target) -> addAction(target.method(action), target, path, null, null));
        boolean root = needsRoot(name);
        return classSource(spec.doc() + " Getting this object sends no request.",
                parent.declaration(),
                "private final GHEndpoint endpoint;\n\n" + (root ? "private final GitHub root;\n\n" : ""),
                (root ? "GitHub root, " : "") + "GHEndpoint endpoint",
                parent.call() + "this.endpoint = endpoint;" + (root ? "\nthis.root = root;" : ""));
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
        String what = "the " + spec.noun();
        if (spec.read() != null) {
            addRead(spec, path);
        }
        if (spec.check() != null) {
            addCheck(spec, path);
        }
        if (spec.raw() != null) {
            addRaw(spec.raw(), path);
        }
        if (spec.update() != null) {
            addUpdate(spec, path);
        }
        if (spec.delete() != null) {
            operation(spec.delete(), "delete", path, null, false);
            method("void",
                    "delete",
                    List.of(),
                    "endpoint().delete();",
                    "Deletes " + what + "." + ONE_REQUEST,
                    see(spec.delete()));
        }
        spec.nouns().forEach((noun, target) -> addNoun(noun, target, path));
        spec.actions().forEach((action, target) -> addAction(target.method(action), target, path, spec.type(), what));
        boolean elsewhere = spec.also().stream().anyMatch(id -> !openApi.operation(id).path().startsWith(REPOSITORY));
        if (path.startsWith(REPOSITORY) && !elsewhere) {
            method("GHRepositoryReference",
                    "repository",
                    List.of(),
                    "return new GHRepositoryReference(root(), endpoint().repository());",
                    "Gets the repository. Sends no request.",
                    "@return the reference");
        }
        return classSource(
                spec.doc() + " A reference holds only an address. Getting one sends no request, so it does "
                        + "not show that the object exists.",
                " extends GHReference",
                "",
                "GitHub root, GHEndpoint endpoint",
                "super(root, endpoint);");
    }
}
