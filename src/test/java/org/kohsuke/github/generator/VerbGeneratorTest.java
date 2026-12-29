package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests references and collections on a small description.
 */
public class VerbGeneratorTest {

    private static final String DESCRIPTION = """
            {"components": {"schemas": {
              "box": {"properties": {"id": {"type": "integer"}}},
              "lid": {"properties": {"id": {"type": "integer"}}},
              "webhook-box-closed": {"properties": {"action": {"type": "string", "enum": ["closed"]},
                "box": {"type": "object", "properties": {"id": {"type": "integer"}}}}},
              "webhook-box-opened": {"properties": {"action": {"type": "string", "enum": ["opened"]},
                "key": {"type": "string"}}},
              "weight": {"properties": {"grams": {"type": "integer"}}}}},
             "paths": {
              "/boxes": {
                "get": {"operationId": "boxes/list", "parameters": [{"name": "page", "in": "query"},
                    {"name": "per_page", "in": "query"}, {"name": "size", "in": "query",
                      "schema": {"type": "string", "enum": ["all", "big"], "default": "DEFAULT"}}], "externalDocs": {"url": "https://docs.example.com/list"},
                  "responses": {"200": {"content": {"application/json": {"schema": {"type": "array",
                    "items": {"$ref": "#/components/schemas/box"}}}}}}},
                "post": {"operationId": "boxes/create", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["name"], "properties": {"name": {"type": "string"}, "size": {"type": "integer"}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/boxes/{id}": {
                "get": {"operationId": "boxes/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}},
                "delete": {"operationId": "boxes/delete", "responses": {"204": {}}}},
              "/boxes/{id}/lid": {
                "get": {"operationId": "lids/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}},
                "delete": {"operationId": "lids/delete", "responses": {"204": {}}}},
              "/boxes/{id}/photo": {
                "get": {"operationId": "boxes/photo", "responses": {"302": {}}}},
              "/boxes/{id}/open": {
                "post": {"operationId": "boxes/open", "responses": {"202": {}}}},
              "/boxes/{id}/weigh": {
                "post": {"operationId": "boxes/weigh", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["scale_name"], "properties": {"scale_name": {"type": "string"},
                      "detailed": {"type": "boolean"}, "labels": {"type": "object"},
                      "owner": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"},
                        "email": {"type": "string"}}},
                      "marks": {"type": "array", "items": {"type": "object"}}}}}}},
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/weight"}}}}}}},
              "/boxes/{id}/keepers": {
                "get": {"operationId": "keepers/list", "parameters": [PAGING], "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/box"}}}}}}}},
              "/boxes/{id}/keepers/{login}": {
                "get": {"operationId": "keepers/check", "responses": {"204": {}}},
                "put": {"operationId": "keepers/add",
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}},
                "delete": {"operationId": "keepers/remove", "responses": {"204": {}}}},
              "/search/boxes": {
                "get": {"operationId": "search/boxes", "parameters": [{"name": "page", "in": "query"},
                    {"name": "q", "in": "query", "required": true, "schema": {"type": "string"}},
                    {"name": "sort", "in": "query", "schema": {"type": "string",
                      "enum": ["best-match", "votes-+1", "votes-long_name"]}}],
                  "responses": {"200": {"content": {"application/json": {"schema": {"properties": {
                    "total_count": {"type": "integer"}, "incomplete_results": {"type": "boolean"},
                    "kinds": {"type": "array", "items": {"type": "string"}},
                    "items": {"type": "array", "items": {"$ref": "#/components/schemas/found-box"}}}}}}}}}},
              "/boxes/{id}/lids": {
                "get": {"operationId": "lids/list", "parameters": [{"name": "page", "in": "query"}], "responses": {"200": {"content": {"application/json": {"schema": {
                    "properties": {"total_count": {"type": "integer"},
                      "lids": {"type": "array", "items": {"$ref": "#/components/schemas/lid"}}}}}}}}}},
              "/boxes/{id}/lids/{path}": {
                "put": {"operationId": "lids/put", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["color"], "properties": {"color": {"type": "string"}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}}}}}
            """;

    private static final String BASE = """
            types:
              GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHBoxReference, address: "a" }
              GHLid: { doc: "x", schemas: [lid], record: LidRecord, reference: GHLidReference, address: "a" }
              GHWeight: { doc: "x", schemas: [weight], record: WeightRecord, fields: { grams: { doc: "Gets it.", returns: "it" } } }
            options:
              GHWeighOptions:
                doc: "x"
                operations: [boxes/weigh]
                required: [scale_name]
                values: { OPTION }
              GHOwnerOptions:
                doc: "x"
                operations: [boxes/weigh]
                path: [owner]
                values: { name: { doc: "x", value: "x" }, email: { doc: "x", value: "x" } }
              GHBoxSearchQuery:
                doc: "x"
                operations: [search/boxes]
                required: [q]
                enums: { Sort: { doc: "x", values: { BEST_MATCH: "x", VOTES_PLUS_ONE: "x", VOTES_LONG_NAME: "x" } } }
                values: { sort: { doc: "x", value: "x", enum: Sort } }
              GHBoxCreateOptions: { doc: "x", operations: [boxes/create], required: [name] }
            collections:
              GHBoxes:
                doc: "Boxes."
                noun: boxes
                item: GHBox
                list: { operation: boxes/list, TOTAL }
                create: { operation: boxes/create, noun: a box, type: GHBox, params: { PARAMS }
              GHKeepers:
                doc: "Keepers."
                noun: keepers
                item: GHBox
                list: { operation: keepers/list }
                create: { verb: add, operation: keepers/add, noun: a keeper, type: GHBox, key: login, keyDoc: "the login", doc: "Adds one.", returns: "the box", emptyWhen: "it has one" }
                remove: { operation: keepers/remove, param: login, value: "the login", doc: "Removes one." }
              GHBoxSearch:
                doc: "Search."
                noun: results
                item: GHBox
                list: { operation: search/boxes, SEARCH, options: GHBoxSearchQuery, doc: "Searches." }
              GHLids:
                doc: "Lids."
                noun: lids
                item: GHLid
                list: { operation: lids/list }
                create: { operation: lids/put, noun: a lid, type: GHLid, LID }
            references:
              GHKeeper: { doc: "x", noun: a keeper, exists: keepers/check }
              GHPhoto: { doc: "x", noun: photo, raw: { operation: boxes/photo, doc: "Reads the photo." } }
              GHLidReference: { doc: "x", noun: lid, type: GHLid, read: lids/get }
              GHBoxReference: { doc: "A box.", noun: box, type: GHBox, READ }
            """
            .replace("LID }", "key: path, params: { color: \"the color\" } }");

    private static final String SEARCH = "schema: found-box, params: { q: \"the terms\" }";

    private static final String LABELS = "labels: { doc: \"Adds a label.\", map: true, parts: { key: \"k\", value: \"v\" } }";

    private static final String READ = "read: boxes/get, delete: boxes/delete";

    private static String action(String action, String file) throws IOException {
        return generate(READ + ", actions: { " + action + " }", "name: \"x\"", file).replaceAll("\\s+", " ");
    }

    private static void checkActionFails(String action, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> action(action, "GHBoxes")).getMessage(),
                containsString(message));
    }

    private static void checkDescriptionFails(String old, String replacement, String message) {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> generate(READ, "name: \"x\"", SEARCH, "GHBoxes", DESCRIPTION.replace(old, replacement)))
                        .getMessage(),
                containsString(message));
    }

    private static void checkFails(String read, String params, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> generate(read, params, "GHBoxes")).getMessage(),
                containsString(message));
    }

    private static void checkOptionFails(String option, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> options(option)).getMessage(),
                containsString(message));
    }

    private static void checkSearchFails(String search, String message) {
        assertThat(
                assertThrows(IllegalStateException.class, () -> generate(READ, "name: \"x\"", search, "GHBoxSearch"))
                        .getMessage(),
                containsString(message));
    }

    private static String generate(String read, String params, String file) throws IOException {
        return generate(read, params, SEARCH, file);
    }

    private static String generate(String read, String params, String search, String file) throws IOException {
        return generate(read, params, search, file, DESCRIPTION);
    }

    private static String generate(String read, String params, String search, String file, String description)
            throws IOException {
        Mapping mapping = Mapping.parse(BASE.replace("OPTION", LABELS)
                .replace("TOTAL", "total: true")
                .replace("SEARCH", search)
                .replace("READ", read)
                .replace("PARAMS }", params + (params.contains("}") ? " }" : " } }")));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(plain(description)), mapping));
        return new CodeGenerator(openApi, mapping).generate().get(file);
    }

    private static String options(String option) throws IOException {
        Mapping mapping = Mapping.parse(BASE.replace("OPTION", option)
                .replace("TOTAL", "total: true")
                .replace("SEARCH", SEARCH)
                .replace("READ", READ)
                .replace("PARAMS }", "name: \"x\" } }"));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(plain(DESCRIPTION)), mapping));
        return new CodeGenerator(openApi, mapping).generate().get("GHWeighOptions").replaceAll("\\s+", " ");
    }

    /** Fills in what the tests do not care about. */
    private static String plain(String description) {
        return description.replace("PAGING", "").replace("DEFAULT", "all");
    }

    private static Map<String, String> types(String yaml) throws IOException {
        Mapping mapping = Mapping.parse(yaml);
        return new CodeGenerator(new OpenApi(OpenApi.extract(new ObjectMapper().readTree(plain(DESCRIPTION)), mapping)),
                mapping).generate();
    }

    /** GitHub requires some values that it also accepts as null. The library sends those, and the caller need not. */
    @Test
    public void actionWithNulls() throws IOException {
        String weigh = "weigh: { doc: \"x\", operation: boxes/weigh, type: GHWeight, returns: \"x\", nulls: [scale_name] }";
        assertThat(action(weigh, "GHBoxReference"), containsString("new RequestValues().orNull(\"scale_name\")"));
    }

    /** Without a type, an action returns nothing. The answer has to be empty, or the caller would miss it. */
    @Test
    public void actionWithoutAnswer() throws IOException {
        assertThat(action("open: { doc: \"Opens it.\", operation: boxes/open }", "GHBoxReference"),
                containsString("public void open() { endpoint().child(\"open\").post(new RequestValues()); }"));
        checkActionFails("weigh: { doc: \"x\", operation: boxes/weigh }",
                "boxes/weigh returns [weight], so weigh needs a type");
    }

    /** The caller gives some required values and the library sends the others. Null needs an explanation. */
    @Test
    public void actionWithValues() throws IOException {
        String weigh = "weigh: { doc: \"Weighs it.\", operation: boxes/weigh, type: GHWeight, returns: \"the weight\"";
        String params = ", params: { scale_name: \"the scale\" }, sends: { detailed: \"true\" }";
        String code = action(weigh + params + ", options: GHWeighOptions, emptyWhen: \"it has none\" }",
                "GHBoxReference");
        assertThat(code, containsString("public Optional<GHWeight> weigh(String scaleName) {"));
        assertThat(code,
                containsString(
                        "public Optional<GHWeight> weigh(String scaleName, Consumer<GHWeighOptions> options) {"));
        assertThat(code, containsString(".put(\"scale_name\", scaleName).put(\"detailed\", true)"));
        assertThat(code, containsString(".map(value -> new GHWeight(value));"));
        assertThat(code, containsString("@return the weight, or empty if it has none"));
        assertThat(action(weigh + params + " }", "GHBoxReference"),
                containsString("return new GHWeight(endpoint().child(\"weigh\").post(WeightRecord.class, "));

        checkActionFails(weigh + " }", "boxes/weigh requires [scale_name]");
        checkActionFails("lid: { doc: \"x\", operation: lids/put }",
                "lids/put has path /boxes/{id}/lids/{path}, which is not an action of /boxes/{id}");
    }

    /** Each call adds one object to a list. */
    @Test
    public void appendingOption() throws IOException {
        String code = options("marks: { name: mark, doc: \"Adds one.\", append: true, optional: app_id, "
                + "parts: { text: \"t\", \"long app_id\": \"a\" } }");
        assertThat(code, containsString("mark(String text) { return add(\"marks\", Map.of(\"text\", text)); }"));
        assertThat(code,
                containsString("mark(String text, long appId) { return add(\"marks\", Map.of(\"text\", text, "
                        + "\"app_id\", appId)); }"));
    }

    /** Verbs come from operations, and link to GitHub's documentation. */
    @Test
    public void collection() throws IOException {
        String code = generate(READ, "name: \"the name\"", "GHBoxes");
        assertThat(code, containsString("public PagedIterableV2<GHBox> items()"));
        assertThat(code, containsString("public GHBox create(String name)"));
        assertThat(code, containsString("@see <a href=\"https://docs.example.com/list\">"));
    }

    /** With a key, the caller chooses the address of the new object. */
    @Test
    public void createAtAddress() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHLids");
        assertThat(code, containsString("public GHLid create(String path, String color)"));
        assertThat(code, containsString("endpoint.child(path).put(GHLid.class, "));
    }

    /** GitHub answers some questions with a status only. */
    @Test
    public void exists() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHKeeper");
        assertThat(code, containsString("public boolean exists()"));
        assertThat(code, not(containsString(" read()")));
    }

    /** GitHub puts some lists in an object with the total. They need a class for the page. */
    @Test
    public void listInObject() throws IOException {
        String name = "name: \"x\"";
        assertThat(generate(READ, name, "GHLids"),
                containsString("endpoint.listCounted(GHLidPage.class, GHLid.class, "));
        assertThat(generate(READ, name, "GHLidPage"), containsString("@JsonProperty(\"lids\") GHLid[] items"));
    }

    /** Membership has its own verbs. GitHub can have nothing to say about a change. */
    @Test
    public void members() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHKeepers");
        assertThat(code, containsString("Adds one. Sends one request."));
        assertThat(code, containsString("@return the box, or empty if it has one"));
        assertThat(code, containsString("public Optional<GHBox> add(String login) {\nreturn Optional.ofNullable("));
        assertThat(code, containsString("public void remove(String login) {\nendpoint.child(login).delete();"));
    }

    /** A mapping that does not fit GitHub's description stops the generator. */
    @Test
    public void mistakesFail() {
        String name = "name: \"x\"";
        checkFails("read: boxes/delete", name, "boxes/delete is delete, not get");
        checkFails("read: boxes/get, delete: lids/delete",
                name,
                "lids/delete has path /boxes/{id}/lid, not /boxes/{id}");
        checkFails("read: lids/get", name, "lids/get returns [lid], not GHBox");
        checkFails("read: boxes/list", name, "boxes/list returns a list of [box], not GHBox");
        checkFails("read: boxes/gett", name, "GitHub has no operation boxes/gett");
        checkFails(READ + ", update: boxes/create", name, "boxes/create is post, not patch");
        checkFails(READ + ", nouns: { all: { to: GHBoxes, doc: \"x\" } }",
                name,
                "/boxes is not below /boxes, so the noun needs an endpoint");
        checkFails(READ, "size: \"x\"", "boxes/create requires [name]");
        checkFails(READ,
                "size: \"x\" }, options: GHBoxCreateOptions",
                "create has [size], but GHBoxCreateOptions requires [name]");
    }

    /** The address of a noun comes from the two paths. */
    @Test
    public void nounAddress() throws IOException {
        String code = generate(READ + ", nouns: { lid: { to: GHLidReference, doc: \"Gets the lid.\" } }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("return new GHLidReference(root(), endpoint().child(\"lid\"));"));
        assertThat(code, containsString("public void delete()"));
    }

    /** A second noun with the same name differs in the type of its key. */
    @Test
    public void nounWithTwoKeys() throws IOException {
        String noun = ": { to: GHLidReference, doc: \"x\", endpoint: \"e\", ";
        String code = generate(READ + ", nouns: { lid" + noun + "key: \"String color\", value: \"c\" }, lidById" + noun
                + "name: lid, key: \"long id\", value: \"i\" } }", "name: \"x\"", "GHBoxReference");
        assertThat(code, containsString("GHLidReference lid(String color)"));
        assertThat(code, containsString("GHLidReference lid(long id)"));
    }

    /** Some options are objects: with keys that the caller chooses, or with the names that GitHub sets. */
    @Test
    public void objectOptions() throws IOException {
        String map = options(LABELS);
        assertThat(map, containsString("labels(String key, String value) { return putInto(\"labels\", key, value); }"));
        assertThat(options("owner: { doc: \"Sets it.\", parts: { name: \"n\", email: \"e\" } }"),
                containsString("owner(String name, String email) { return put(\"owner\", Map.of(\"name\", name, "
                        + "\"email\", email)); }"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> options("labels: { doc: \"x\", map: true, parts: { key: \"k\" } }")).getMessage(),
                containsString("labels needs texts for key and value"));
    }

    /** An object in the body has options of its own. What GitHub requires in it needs a default. */
    @Test
    public void optionsInOptions() throws IOException {
        String owner = "owner: { doc: \"Sets it.\", options: GHOwnerOptions";
        assertThat(options(owner + ", defaults: { name: \"\\\"me\\\"\" } }"),
                containsString("owner(Consumer<GHOwnerOptions> options) { return put(\"owner\", "
                        + "GHOptions.fill(new GHOwnerOptions(), options).snapshotWith(Map.of(\"name\", \"me\")));"));
        checkOptionFails(owner + " }", "owner requires [name], so it needs a default for each");
        checkOptionFails("owner: { doc: \"x\", options: GHNothing }", "the mapping has no options GHNothing");
        checkOptionFails("labels: { doc: \"x\", options: GHOwnerOptions }",
                "labels has only [], which does not fit GHOwnerOptions");
    }

    /** GitHub splits some lists by a cursor and does not split others. Only a page number gives the caller pages. */
    @Test
    public void paging() throws IOException {
        String paged = generate(READ, "name: \"x\"", "GHBoxes");
        assertThat(paged, containsString("class GHBoxes extends GHCountedCollection<GHBox> {"));
        assertThat(paged, containsString("super(endpoint.listCounted(GHBox[].class, new RequestValues()));"));
        assertThat(paged, containsString("public CountedQuery<GHBox> query(Consumer<GHPageQuery> query)"));
        String whole = generate(READ, "name: \"x\"", "GHKeepers");
        assertThat(whole, containsString("public class GHKeepers {"));
        assertThat(whole, containsString("return endpoint.listAll(GHBox[].class);"));
        assertThat(whole, not(containsString("query(")));

        checkDescriptionFails("PAGING",
                "{\"name\": \"page\", \"in\": \"query\"}",
                "keepers/list needs total: true if GitHub links to the last page, and total: false if not");
        checkDescriptionFails(
                "{\"operationId\": \"boxes/list\", \"parameters\": [{\"name\": \"page\", \"in\": \"query\"},",
                "{\"operationId\": \"boxes/list\", \"parameters\": [",
                "boxes/list takes no page number, so pages(from) cannot work");
        checkDescriptionFails("\"DEFAULT\"",
                "\"big\"",
                "boxes/list hides items unless the query sets size, so the list needs a doc");
    }

    /**
     * The actions of an event have a schema each. The enum needs all of them, and a field can be in some of them only.
     */
    @Test
    public void payloads() throws IOException {
        String yaml = """
                types:
                  GHPayload:
                    { doc: "x", schemas: [webhook-box-closed], record: PayloadRecord, reference: GHWebhookDelivery,
                      address: "null", fields: { action: { name: getActionName, doc: "x", returns: "x", type: String } } }
                  GHBoxPayload:
                    { doc: "x", schemas: [webhook-box-closed, webhook-box-opened], record: BoxPayloadRecord,
                      summary: GHPayload, event: { name: box, actions: { CLOSED: "x", OPENED: "x" } },
                      fields: { key: { doc: "x", returns: "x" } } }
                """;
        Map<String, String> files = types(yaml);
        assertThat(files.get("GHPayload"), containsString("case \"box\" -> GHBoxPayload.class;\ndefault -> GHPayload"));
        String box = files.get("GHBoxPayload");
        assertThat(box, containsString("public enum Action {"));
        assertThat(box, containsString("UNKNOWN"));
        assertThat(box, containsString("public String getKey()"));
        assertThat(box, containsString("return connect(github, GHBoxPayload.class);"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace(", OPENED: \"x\"", "")))
                        .getMessage(),
                containsString("box has the actions [closed, opened]"));
        Mapping mapping = Mapping.parse(yaml);
        assertThat(
                OpenApi.extract(new ObjectMapper().readTree(plain(DESCRIPTION)), mapping)
                        .at("/schemas/webhook-box-closed/box")
                        .toString(),
                is("{\"type\":\"object\"}"));
    }

    /** Some addresses have only bytes, so there is no object to read. */
    @Test
    public void rawOnly() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHPhoto");
        assertThat(code, containsString("public <T> T readRaw(InputStreamFunction<T> reader)"));
        assertThat(code, not(containsString(" read()")));
    }

    /** A search needs its terms, and its pages say whether GitHub found everything. */
    @Test
    public void search() throws IOException {
        String name = "name: \"x\"";
        String code = generate(READ, name, "GHBoxSearch");
        assertThat(code, containsString("public GHSearchResults<GHBox> query(String q)"));
        assertThat(code, containsString("query(String q, Consumer<GHBoxSearchQuery> query)"));
        assertThat(generate(READ, name, "GHBoxPage"), containsString("super(totalCount, incomplete, items)"));
        String plain = generate(READ, name, "GHBoxSearchQuery");
        assertThat(plain.replaceAll("\\s+", " "),
                containsString("sort == Sort.VOTES_PLUS_ONE ? \"votes-+1\" : sort == Sort.VOTES_LONG_NAME "
                        + "? \"votes-long_name\" : sort)"));
        checkSearchFails("schema: found-box", "search/boxes requires [q]");
        checkSearchFails(SEARCH.replace("found-box", "lid"), "search/boxes does not list lid");
        checkSearchFails(SEARCH.replace("schema: found-box, ", ""), "search/boxes returns a list of [found-box]");
    }

    /** Items of one list can have several types, and the values that nobody listed have one too. */
    @Test
    public void subtypes() throws IOException {
        String yaml = """
                types:
                  GHThing:
                    { doc: "x", schemas: [box], record: ThingRecord, reference: GHReference, address: "null",
                      subtypes: { property: kind, other: GHPlain, types: { GHPlain: [plain, simple], GHBoth: [both] } } }
                  GHPlain: { doc: "x", schemas: [box], record: PlainRecord, summary: GHThing }
                  GHBoth:
                    { doc: "x", schemas: [box], record: BothRecord, summary: GHPlain,
                      wraps: { lid: { type: GHThing, doc: "Gets it.", returns: "it" } } }
                """;
        Map<String, String> files = types(yaml);
        String thing = files.get("GHThing").replaceAll("\\s+", " ");
        assertThat(thing, containsString("property = \"kind\", visible = true, defaultImpl = GHPlain.class"));
        assertThat(thing, containsString("@JsonSubTypes.Type(value = GHPlain.class, names = {\"plain\", \"simple\"})"));
        assertThat(files.get("GHBoth"), containsString("class GHBoth extends GHPlain"));
        assertThat(files.get("GHBoth"), containsString("return new GHThing(root(), data.lid());"));
        assertThat(files.get("BothRecord"), containsString("@JsonUnwrapped ThingRecord lid"));

        // The address of a wrapped object can need data from around it
        files = types(yaml.replace("returns: \"it\" }", "returns: \"it\", address: \"at({lid}.id())\" }"));
        assertThat(files.get("GHBoth"), containsString("new GHThing(root(), at(data.lid().id()), data.lid())"));
        assertThat(files.get("GHThing"), containsString("GHThing(GitHub root, GHEndpoint endpoint, ThingRecord data)"));
    }
}
