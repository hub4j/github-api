package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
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
              "shelf": {"properties": {"count": {"type": "integer"},
                "boxes": {"type": "array", "items": {"$ref": "#/components/schemas/box"}},
                "tags": {"type": "array", "items": {"properties": {"id": {"type": "integer"}}}}}},
              "webhook-box-closed": {"properties": {"action": {"type": "string", "enum": ["closed"]},
                "box": {"type": "object", "properties": {"id": {"type": "integer"}}}}},
              "webhook-box-opened": {"properties": {"action": {"type": "string", "enum": ["opened"]},
                "key": {"type": "string"}}},
              "color": {"type": "object", "additionalProperties": {"type": "integer"}},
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
              "/notes": {
                "get": {"operationId": "notes/list", "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/lid"}}}}}}},
                "post": {"operationId": "notes/create", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["text"], "properties": {"text": {"type": "string"}, "size": {"type": "integer"}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/empty-object"}}}}}}},
              "/notes/{id}": {
                "get": {"operationId": "notes/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}},
                "patch": {"operationId": "notes/update", "requestBody": {"content": {"application/json": {"schema": {
                    "properties": {"text": {"type": "string"}, "size": {"type": "integer"}}}}}}, "responses": {"204": {}}}},
              "/boxes/{id}/lid": {
                "get": {"operationId": "lids/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}},
                "delete": {"operationId": "lids/delete", "responses": {"204": {}}}},
              "/boxes/{id}/photo": {
                "get": {"operationId": "boxes/photo", "responses": {"302": {}}}},
              "/boxes/{id}/{format}": {
                "get": {"operationId": "boxes/convert", "responses": {"302": {}}}},
              "/boxes/{id}/describe": {
                "post": {"operationId": "boxes/describe", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["style"], "properties": {"style": {"type": "string"}}}}}},
                  "responses": {"200": {"content": {"text/html": {"schema": {"type": "string"}}}}}}},
              "/boxes/{id}/seal": {
                "post": {"operationId": "boxes/seal", "responses": {"201": {"content": {"application/json": {"schema": {
                    "allOf": [{"$ref": "#/components/schemas/box"}, {"properties": {"code": {"type": "string"}}}]}}}}}}},
              "/boxes/{id}/open": {
                "post": {"operationId": "boxes/open", "responses": {"202": {}}}},
              "/boxes/{id}/hide": {
                "put": {"operationId": "boxes/hide", "responses": {"204": {}}}},
              "/boxes/{id}/copy": {
                "post": {"operationId": "boxes/copy", "responses": {"202": {"content": {"application/json": {"schema":
                  {"$ref": "#/components/schemas/box"}}}}}}},
              "/bags/{id}": {
                "get": {"operationId": "bags/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/bags/{id}/lid": {
                "get": {"operationId": "bags/get-lid",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}},
                "delete": {"operationId": "bags/delete-lid", "responses": {"204": {}}}},
              "/copies": {
                "get": {"operationId": "copies/list", "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/box"}}}}}}},
                "post": {"operationId": "copies/create", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["kind"], "properties": {"kind": {"type": "string"}, "size": {"type": "integer"}}}}}},
                  "responses": {"202": {}}}},
              "/boxes/{id}/log/weights": {
                "get": {"operationId": "weights/list", "parameters": [PAGING], "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/weight"}}}}}}}},
              "/boxes/{id}/log/lids": {
                "get": {"operationId": "log/lids", "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/lid"}}}}}}}},
              "/boxes/{id}/log/colors": {
                "get": {"operationId": "log/colors", "responses": {"200": {"content": {"application/json": {"schema":
                  {"$ref": "#/components/schemas/color"}}}}}}},
              "/boxes/{id}/log/old": {
                "delete": {"operationId": "log/clear", "responses": {"204": {}}}},
              "/boxes/{id}/mark": {
                "get": {"operationId": "boxes/is-marked", "responses": {"204": {}}}},
              "/marked/{id}": {
                "put": {"operationId": "boxes/mark", "responses": {"204": {}}}},
              "/shelves/{id}/boxes": {
                "get": {"operationId": "shelves/list", "parameters": [{"name": "page", "in": "query"}],
                  "responses": {"200": {"content": {"application/json": {"schema": {"anyOf": [
                    {"type": "array", "items": {"$ref": "#/components/schemas/lid"}},
                    {"type": "array", "items": {"$ref": "#/components/schemas/box"}}]}}}}}}},
              "/boxes/{id}/weigh": {
                "post": {"operationId": "boxes/weigh", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["scale_name"], "properties": {"scale_name": {"type": "string"},
                      "detailed": {"type": "boolean"},
                      "mark": {"type": "string", "enum": ["+1", "-1", "too heavy", "plain"]},
                      "grade": {"type": "string", "enum": ["GOOD", "BAD"]}, "labels": {"type": "object"},
                      "owner": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"},
                        "email": {"type": "string"}}},
                      "marks": {"type": "array", "items": {"type": "object", "required": ["name"], "properties": {
                        "name": {"type": "string"}, "email": {"type": "string"}, "app_id": {"type": "integer"},
                        "kind": {"type": "string", "enum": ["very_big", "small"]}, "note": {"type": "string"}}}}}}}}},
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/weight"}}}}}}},
              "/boxes/{id}/keepers": {
                "get": {"operationId": "keepers/list", "parameters": [PAGING], "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/box"}}}}}}}},
              "/boxes/{id}/keepers/{login}": {
                "get": {"operationId": "keepers/check", "responses": {"204": {}}},
                "put": {"operationId": "keepers/add",
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}},
                "delete": {"operationId": "keepers/remove", "responses": {"204": {}}}},
              "/follows/{login}": {
                "get": {"operationId": "follows/check", "responses": {"204": {}}},
                "put": {"operationId": "follows/add", "responses": {"204": {}}}},
              "/repos/{owner}/{repo}/git/mark/{mark}": {
                "get": {"operationId": "marks/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/repos/{owner}/{repo}/git/marks/{mark}": {
                "delete": {"operationId": "marks/delete", "responses": {"204": {}}}},
              "/repos/{owner}/{repo}/git/marks": {
                "post": {"operationId": "marks/create", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["parts"], "properties": {"parts": {"type": "array", "items": {"type": "string"}},
                      "code": {"type": "string"}, "state": {"type": "string", "enum": ["in_progress", "done"]}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/repos/{owner}/{repo}/marks/{mark}/notes": {
                "get": {"operationId": "memos/list", "responses": {"200": {"content": {"application/json": {"schema":
                  {"type": "array", "items": {"$ref": "#/components/schemas/box"}}}}}}}},
              "/repos/{owner}/{repo}/notes/{sha}": {
                "post": {"operationId": "memos/create",
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/shelf": {
                "get": {"operationId": "shelf/get", "parameters": [PAGED], "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/shelf"}}}}}}},
              "/boxes/{id}/keepers/{owner}/{name}": {
                "put": {"operationId": "shared-keepers/add", "requestBody": {"content": {"application/json": {"schema": {
                    "properties": {"role": {"type": "string"}}}}}}, "responses": {"204": {}}},
                "delete": {"operationId": "shared-keepers/remove", "responses": {"204": {}}}},
              "/boxes/{id}/keeperships/{login}": {
                "put": {"operationId": "keeperships/set",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}},
                "delete": {"operationId": "keeperships/remove", "responses": {"204": {}}}},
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
            enums:
              GHKind: { doc: "x", values: { SMALL: "x", UNKNOWN: "x", VERY_BIG: "x" } }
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
              GHMarkOptions:
                doc: "x"
                operations: [boxes/weigh]
                path: [marks]
                required: [name, kind]
                values: { note: { doc: "x", value: "x" } }
              GHBoxSearchQuery:
                doc: "x"
                operations: [search/boxes]
                required: [q]
                enums: { Sort: { doc: "x", values: { BEST_MATCH: "x", VOTES_PLUS_ONE: "x", VOTES_LONG_NAME: "x" } } }
                values: { sort: { doc: "x", value: "x", enum: Sort } }
              GHCopyOptions: { doc: "x", operations: [copies/create], required: [kind], values: { size: { doc: "x", value: "x" } } }
              GHBoxCreateOptions: { doc: "x", operations: [boxes/create], required: [name] }
              GHNoteOptions: { doc: "x", operations: [notes/create, notes/update], required: [text], values: { size: { doc: "x", value: "x" } } }
            collections:
              GHBoxes:
                doc: "Boxes."
                noun: boxes
                item: GHBox
                list: { operation: boxes/list, TOTAL }
                create: { operation: boxes/create, noun: a box, type: GHBox, params: { PARAMS }
              GHCopies:
                doc: "Copies."
                noun: copies
                item: GHBox
                list: { operation: copies/list }
                create: { operation: copies/create, noun: a copy, options: GHCopyOptions, sends: { kind: "\\"web\\"" } }
              GHKeepers:
                doc: "Keepers."
                noun: keepers
                item: GHBox
                list: { operation: keepers/list }
                create: { verb: add, operation: keepers/add, noun: a keeper, type: GHBox, key: login, keyDoc: "the login", doc: "Adds one.", returns: "the box", emptyWhen: "it has one" }
                remove: { operation: keepers/remove, param: login, value: "the login", doc: "Removes one." }
              GHNotes:
                doc: "Notes."
                noun: notes
                item: GHLid
                list: { operation: notes/list }
                create: { operation: notes/create, noun: a note, options: GHNoteOptions, params: { text: "the text" } }
              GHNewNotes: { doc: "New notes.", noun: notes, create: { operation: notes/create, noun: a note, params: { text: "the text" } } }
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
              GHKeeper: { doc: "x", noun: a keeper, check: keepers/check }
              GHLog: { doc: "x", noun: log, path: "/boxes/{id}/log", actions: { clear: { doc: "x", operation: log/clear } } }
              GHShelf: { doc: "x", noun: shelf, path: "/boxes/{id}/shelves/{shelf_id}", nouns: { lids: { to: GHLids, doc: "x", endpoint: 'endpoint().child("lids")' } } }
              GHPhoto: { doc: "x", noun: photo, raw: { operation: boxes/photo, doc: "Reads the photo." } }
              GHLidReference: { doc: "x", noun: lid, type: GHLid, read: lids/get }
              GHNoteReference: { doc: "x", noun: note, type: GHLid, read: notes/get, update: notes/update, updateOptions: GHNoteOptions }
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
        checkDescriptionFails(READ, old, replacement, message);
    }

    private static void checkDescriptionFails(String read, String old, String replacement, String message) {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> generate(read, "name: \"x\"", SEARCH, "GHBoxes", DESCRIPTION.replace(old, replacement)))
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

    /** Generates a list of keepers with other verbs. */
    private static String keepers(String options, String verbs) throws IOException {
        return types(
                """
                        types: { GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHReference, address: "null" } }
                        options: { OPTIONS }
                        collections:
                          GHKeepers: { doc: "x", noun: keepers, item: GHBox, list: { operation: keepers/list }, VERBS }
                        """
                        .replace("OPTIONS", options)
                        .replace("VERBS", verbs))
                .get("GHKeepers")
                .replaceAll("\\s+", " ");
    }

    /** Generates options, without the checks for null: GeneratedCodeTest calls each setter with null. */
    private static String options(String option) throws IOException {
        Mapping mapping = Mapping.parse(BASE.replace("OPTION", option)
                .replace("TOTAL", "total: true")
                .replace("SEARCH", SEARCH)
                .replace("READ", READ)
                .replace("PARAMS }", "name: \"x\" } }"));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(plain(DESCRIPTION)), mapping));
        return new CodeGenerator(openApi, mapping).generate()
                .get("GHWeighOptions")
                .replaceAll("\\s+", " ")
                .replaceAll("notNull\\([^;]*\\); ", "");
    }

    /** Fills in what the tests do not care about. */
    private static String plain(String description) {
        return description.replace("PAGING", "").replace("PAGED", "").replace("DEFAULT", "all");
    }

    private static Map<String, String> types(String yaml) throws IOException {
        return types(yaml, DESCRIPTION);
    }

    private static Map<String, String> types(String yaml, String description) throws IOException {
        Mapping mapping = Mapping.parse(yaml);
        return new CodeGenerator(new OpenApi(OpenApi.extract(new ObjectMapper().readTree(plain(description)), mapping)),
                mapping).generate();
    }

    /** Code by hand can use an operation. The caller gets the link to what GitHub says about it. */
    @Test
    public void actionByHandWithOperation() throws IOException {
        assertThat(action(
                "weigh: { doc: \"x\", operation: boxes/weigh, expression: \"y()\", type: String, returns: \"x\" }",
                "GHBoxReference"),
                containsString(
                        "GitHub's documentation</a> */ @CheckReturnValue public String weigh() { return y(); }"));
        assertThat(action(
                "all: { doc: \"x\", operation: boxes/weigh, expression: \"y()\", type: PagedIterable<String>, returns: \"x\" }",
                "GHBoxReference"), containsString("the only request goes out when you reach the first item."));
    }

    /** A status check can take a parameter that is in the address, on a reference and on a collection. */
    @Test
    public void actionCheckWithPathParam() throws IOException {
        String check = "checkFollow: { doc: \"x\", operation: follows/check, type: boolean, returns: \"x\", "
                + "params: { \"String login\": \"the login\" }, endpoint: \"ENDPOINT.child(login)\" }";
        assertThat(action(check.replace("ENDPOINT", "endpoint()"), "GHBoxReference"),
                containsString(
                        "public boolean checkFollow(String login) { return endpoint().child(login).exists(); }"));
        String collection = generate(READ,
                "name: \"x\" } }\n    actions: { " + check.replace("ENDPOINT", "endpoint"),
                "GHBoxes");
        assertThat(collection.replaceAll("\\s+", " "),
                containsString("public boolean checkFollow(String login) { return endpoint.child(login).exists(); }"));
    }

    /** Some actions have an address of their own, and some only ask for a status. */
    @Test
    public void actionElsewhere() throws IOException {
        String mark = "mark: { doc: \"Marks it.\", operation: boxes/mark";
        assertThat(action(mark + ", endpoint: endpoint().marked() }", "GHBoxReference"),
                containsString("public void mark() { endpoint().marked().put(new RequestValues()); }"));
        checkActionFails(mark + " }", "boxes/mark has path /marked/{id}, which is not an action of /boxes/{id}");
        assertThat(action(
                "checkMarked: { doc: \"x\", operation: boxes/is-marked, type: boolean, returns: \"true if it is\" }",
                "GHBoxReference"),
                containsString("public boolean checkMarked() { return endpoint().child(\"mark\").exists(); }"));
        checkActionFails("hide: { doc: \"x\", operation: boxes/hide, type: boolean, returns: \"x\" }",
                "boxes/hide is put, not get");
    }

    /** A verb whose path parameter is in the address sends no body, so the parameter is not in the body. */
    @Test
    public void actionPathParamNotInBody() throws IOException {
        String code = action(
                "follow: { doc: \"x\", operation: follows/add, params: { \"String login\": \"the login\" }, "
                        + "endpoint: \"endpoint().child(login)\" }",
                "GHBoxReference");
        assertThat(code,
                containsString(
                        "public void follow(String login) { endpoint().child(login).put(new RequestValues()); }"));
    }

    /** GitHub cannot read some objects at all, so the mapping gives the address. */
    @Test
    public void actionsOnly() throws IOException {
        String yaml = """
                references:
                  GHKeeper: { doc: "x", noun: a keeper, path: "/boxes/{id}/keepers/{owner}/{name}", actions: {
                    share: { doc: "x", operation: shared-keepers/add }, drop: { doc: "x", operation: shared-keepers/remove } } }
                """;
        String code = types(yaml).get("GHKeeper").replaceAll("\\s+", " ");
        assertThat(code, containsString("public void share() { endpoint().put(new RequestValues()); }"));
        assertThat(code, containsString("public void drop() { endpoint().delete(); }"));
        assertThat(code, not(containsString(" read()")));
    }

    /** Some actions do nothing without options. */
    @Test
    public void actionThatNeedsOptions() throws IOException {
        String code = action(
                "weigh: { doc: \"x\", operation: boxes/weigh, type: GHWeight, returns: \"x\", "
                        + "sends: { scale_name: \"null\" }, options: GHWeighOptions, needsOptions: true }",
                "GHBoxReference");
        assertThat(code, containsString("public GHWeight weigh(Consumer<GHWeighOptions> options) {"));
        assertThat(code, containsString("the values, as a lambda or as {@link GHWeighOptions}"));
        assertThat(code, not(containsString("weigh()")));
    }

    /** A method that sends nothing can take values, and its result can be missing. */
    @Test
    public void actionWithExpression() throws IOException {
        String code = action(
                "lid: { doc: \"Gets it.\", expression: \"find(color)\", type: GHLid, returns: \"it\", "
                        + "emptyWhen: \"it has none\", params: { color: \"the color\" } }",
                "GHBoxReference");
        assertThat(code, containsString("@param color * the color * @return it, or empty if it has none"));
        assertThat(code, containsString("public Optional<GHLid> lid(String color) { return find(color); }"));
        code = action(
                "open: { doc: \"x\", expression: \"open(type)\", type: \"<T> T\", returns: \"it\", "
                        + "params: { \"Class<T> type\": \"the type\" } }",
                "GHBoxReference");
        assertThat(code, containsString("@param <T> * the type of the result * @param type * the type"));
        assertThat(code, containsString("public <T> T open(Class<T> type) { return open(type); }"));
        assertThat(code, not(containsString("@CheckForNull")));
        code = action(
                "tint: { doc: \"x\", expression: \"tint()\", type: String, returns: \"it, or null if it has none\" }",
                "GHBoxReference");
        assertThat("the annotation says what the text says",
                code,
                containsString("*/ @CheckForNull @CheckReturnValue public String tint() { return tint(); }"));
    }

    /** GitHub does not split some lists into pages, and has no list at all for a time. */
    @Test
    public void actionWithList() throws IOException {
        String weights = "weights: { doc: \"x\", operation: weights/list, type: GHWeight, returns: \"them\"";
        String lids = "lids: { doc: \"x\", operation: log/lids, type: GHLid, returns: \"them\"";
        String code = action(weights + " }, " + lids + " }", "GHBoxReference");
        assertThat(code,
                containsString("public List<GHWeight> weights() { return map(List.of(endpoint().child(\"log\", "
                        + "\"weights\").read(WeightRecord[].class, new RequestValues())), value -> new GHWeight(value));"));
        assertThat(code,
                containsString("public List<GHLid> lids() { return List.of(endpoint().child(\"log\", \"lids\")"
                        + ".read(GHLid[].class, new RequestValues()));"));

        String pending = ", pending: true }";
        code = action(weights + pending + ", " + lids + pending, "GHBoxReference");
        assertThat(code, containsString("@return them. See {@link GHPending} for how to wait."));
        assertThat(code,
                containsString("public GHPending<List<GHWeight>> weights() { return endpoint().child(\"log\", "
                        + "\"weights\").readPending(WeightRecord[].class, "
                        + "answer -> map(List.of(answer), value -> new GHWeight(value)));"));
        assertThat(code, containsString(".readPending(GHLid[].class, answer -> List.of(answer));"));

        checkDescriptionFails(READ + ", actions: { " + weights + " } }",
                "PAGING",
                "{\"name\": \"page\", \"in\": \"query\"}",
                "weights/list has pages, so it needs a collection and not an action");
        checkActionFails(lids + ", emptyWhen: \"x\" }",
                "lids returns a list, which is never missing. Remove emptyWhen");
    }

    /** GitHub requires some values that it also accepts as null. The library sends those, and the caller need not. */
    @Test
    public void actionWithNulls() throws IOException {
        String weigh = "weigh: { doc: \"x\", operation: boxes/weigh, type: GHWeight, returns: \"x\", nulls: [scale_name] }";
        assertThat(action(weigh, "GHBoxReference"), containsString("new RequestValues().orNull(\"scale_name\")"));
    }

    /** Some objects have keys that GitHub does not list. The mapping needs an expression for them. */
    @Test
    public void actionWithNumbers() {
        checkActionFails("colors: { doc: \"x\", operation: log/colors }",
                "log/colors returns [color], so colors needs a type");
    }

    /** Without a type, an action returns nothing. The answer has to be empty, or the caller would miss it. */
    @Test
    public void actionWithoutAnswer() throws IOException {
        assertThat(action("open: { doc: \"Opens it.\", operation: boxes/open }", "GHBoxReference"),
                containsString("public void open() { endpoint().child(\"open\").post(new RequestValues()); }"));
        String code = action("hide: { doc: \"x\", operation: boxes/hide }", "GHBoxReference");
        assertThat(code, containsString("public void hide() { endpoint().child(\"hide\").put(new RequestValues()); }"));
        checkActionFails("weigh: { doc: \"x\", operation: boxes/weigh }",
                "boxes/weigh returns [weight], so weigh needs a type");
        String copy = "copy: { doc: \"x\", operation: boxes/copy";
        assertThat("the library cannot read an answer with status 202",
                action(copy + " }", "GHBoxReference"),
                containsString("public void copy()"));
        checkActionFails(copy + ", type: GHBox, returns: \"x\" }", "boxes/copy returns [], not GHBox");
    }

    /** GitHub answers some requests with text in place of JSON. */
    @Test
    public void actionWithText() throws IOException {
        String describe = "describe: { doc: \"x\", operation: boxes/describe, params: { style: \"x\" }, returns: \"x\"";
        assertThat(action(describe + ", type: String }", "GHBoxReference"),
                containsString("public String describe(String style) { return endpoint().child(\"describe\")"
                        + ".postText(new RequestValues().put(\"style\", style)); }"));
        checkActionFails(describe + " }", "boxes/describe answers with text, so describe needs the type String");
        checkActionFails("open: { doc: \"x\", operation: boxes/open, returns: \"x\", type: String }",
                "boxes/open does not answer with text, so open cannot have the type String");
    }

    /** One verb can take names alone or options. GitHub can require a value that the options leave out. */
    @Test
    public void actionWithTwoForms() throws IOException {
        String weigh = "operation: boxes/weigh, type: GHWeight, returns: \"x\", ";
        String code = action("weigh: { doc: \"x\", " + weigh + "params: { scale_name: \"x\" } }, "
                + "weighAll: { name: weigh, doc: \"x\", " + weigh + "options: GHWeighOptions, needsOptions: true, "
                + "defaults: { scale_name: \"\\\"kitchen\\\"\" } }", "GHBoxReference");
        assertThat(code, containsString("GHWeight weigh(String scaleName)"));
        assertThat(code, containsString("GHWeight weigh(Consumer<GHWeighOptions> options)"));
        assertThat(code, containsString(".orDefault(\"scale_name\", \"kitchen\")"));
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

        assertThat(action(weigh + ", params: { \"String... scale_name\": \"the scales\" } }", "GHBoxReference"),
                allOf(containsString("weigh(String... scaleName)"),
                        containsString(".put(\"scale_name\", List.of(scaleName))")));
        assertThat("the caller sees another name than GitHub",
                action(weigh + ", params: { \"String... scale_name as names\": \"the scales\" } }", "GHBoxReference"),
                allOf(containsString("@param names * the scales"),
                        containsString("weigh(String... names)"),
                        containsString(".put(\"scale_name\", List.of(names))")));

        checkActionFails(weigh + " }", "boxes/weigh requires [scale_name]");
        checkActionFails("lid: { doc: \"x\", operation: lids/put }",
                "lids/put has path /boxes/{id}/lids/{path}, which is not an action of /boxes/{id}");
    }

    /** A class that only reads its own address serves addresses of any form, if GitHub sends the same object. */
    @Test
    public void alsoAtAnotherForm() throws IOException {
        String read = READ + ", nouns: { byName: { to: GHSeal, doc: \"x\" } } }"
                + "\n  GHSeal: { doc: \"x\", noun: seal, type: GHLid, read: lids/get, also: [OTHER]";
        assertThat(generate(read.replace("OTHER", "bags/get-lid"), "name: \"x\"", "GHSeal"),
                containsString("return endpoint().read(GHLid.class);"));
        checkFails(read.replace("OTHER", "bags/get"), "name: \"x\"", "there is [get [box] object]");
    }

    /** Two kinds of object can have the same thing at the same place below them. One class serves both. */
    @Test
    public void alsoBelowAnotherParent() throws IOException {
        String noun = ", nouns: { seal: { to: GHSeal, doc: \"x\" } }";
        String other = noun.replace("doc", "operation: bags/get-lid, doc");
        String seal = READ + noun + " }\n  GHBag: { doc: \"x\", noun: bag, type: GHBox, read: bags/get" + other
                + " }\n  GHSeal: { doc: \"x\", noun: seal, type: GHLid, read: lids/get, delete: lids/delete, also: ";
        String both = seal + "[bags/get-lid, bags/delete-lid]";
        for (String parent : new String[]{ "GHBag", "GHBoxReference" }) {
            assertThat(generate(both, "name: \"x\"", parent),
                    containsString("return new GHSeal(root(), endpoint().child(\"lid\"));"));
        }
        checkFails(seal + "[bags/get-lid]",
                "name: \"x\"",
                "the verbs do [delete /lid, get /lid object], but below /bags/{id} there is [get /lid object]");
    }

    /** An issue and a comment on it are in one repository, and both have reactions. */
    @Test
    public void alsoInsideOneRepository() {
        String reactions = "/repos/{owner}/{repo}/issues/comments/{comment_id}/reactions";
        OpenApi.Operation delete = new OpenApi.Operation("delete",
                reactions + "/{reaction_id}",
                "",
                false,
                false,
                false,
                false,
                null,
                false,
                null,
                List.of(),
                List.of());
        assertThat(delete.thing(), is("reactions"));
        assertThat(delete.task("reactions"), is("delete /reactions/{reaction_id}"));
        assertThat(delete.parent("reactions"), is("/repos/{owner}/{repo}/issues/comments/{comment_id}"));
    }

    /** GitHub gives some answers no name. The operation then stands for the schema. */
    @Test
    public void answerWithoutName() throws IOException {
        String yaml = """
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHBoxReference, address: "a", fields: { id: {} } }
                  GHSeal: { doc: "x", answer: ANSWER, record: SealRecord, recordDoc: "x", summary: GHBox, fields: { code: { doc: "Gets it.", returns: "it" } } }
                references:
                  GHBoxReference:
                    { doc: "x", noun: box, type: GHBox, read: boxes/get,
                      actions: { seal: { doc: "x", operation: boxes/seal, type: GHSeal, returns: "x" } } }
                """;
        Map<String, String> files = types(yaml.replace("ANSWER", "boxes/seal"));
        assertThat(files.get("SealRecord"), containsString("@JsonUnwrapped BoxRecord summary, String code"));
        assertThat(files.get("GHBoxReference"), containsString("child(\"seal\").post(GHSeal.class, "));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace("ANSWER", "boxes/open")))
                        .getMessage(),
                containsString("answer of boxes:open has no field"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace("ANSWER", "boxes/shut")))
                        .getMessage(),
                containsString("GitHub has no operation boxes/shut"));
    }

    /** The objects of one list can have several forms, and each has a method. */
    @Test
    public void appendingForms() throws IOException {
        String code = options("marks: { name: ink, append: true, doc: \"Adds ink.\", parts: { text: \"t\" }, "
                + "sends: { mode: \"\\\"1\\\"\" }, more: { "
                + "erase: { append: true, doc: \"Erases one.\", parts: { text: \"t\" }, nulls: [sha] } } }");
        assertThat(code,
                containsString("/** * Adds ink. * * @param text * t * @return these options */ "
                        + "public GHWeighOptions ink(String text) { return add(\"marks\", Map.of(\"text\", text, "
                        + "\"mode\", \"1\")); }"));
        assertThat(code,
                containsString("erase(String text) { return add(\"marks\", new RequestValues().put(\"text\", text)"
                        + ".orNull(\"sha\").snapshot()); }"));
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
        assertThat(options("marks: { name: mark, doc: \"x\", append: true, parts: { text: \"t\" } }"),
                containsString("mark(String text) { return add(\"marks\", Map.of(\"text\", text)); }"));
    }

    /** The objects of a list can have options of their own, besides the values that each needs. */
    @Test
    public void appendingOptionWithOptions() throws IOException {
        String marks = "marks: { name: mark, doc: \"Adds one.\", append: true, options: GHOwnerOptions, parts: { ";
        String code = options(marks + "name: \"n\", \"int app_id\": \"a\" } }");
        assertThat(code, containsString("mark(String name, int appId) { return add(\"marks\", Map.of("));
        assertThat(code,
                containsString("mark(String name, int appId, Consumer<GHOwnerOptions> options) { return add(\"marks\", "
                        + "RequestValues.copyOf(GHOptions.fill(new GHOwnerOptions(), options))"
                        + ".put(\"name\", name).put(\"app_id\", appId).snapshot()); }"));
        checkOptionFails(marks + "email: \"e\" } }", "requires [name], which does not fit [email]");
        checkOptionFails(marks + "name: \"n\", nam: \"n\" } }", "which does not fit [nam");
    }

    /** GitHub says nothing about some changes, so the caller gets nothing. */
    @Test
    public void changesWithoutAnswer() throws IOException {
        String note = generate(READ, "name: \"x\"", "GHNoteReference").replaceAll("\\s+", " ");
        assertThat(note,
                containsString("public void update(Consumer<GHNoteOptions> options) { "
                        + "endpoint().patch(GHOptions.fillSome(new GHNoteOptions(), options)); }"));
        assertThat(note, not(containsString("@return the note after")));

        String notes = generate(READ, "name: \"x\"", "GHNotes").replaceAll("\\s+", " ");
        assertThat(notes, containsString("public void create(String text) { create(text, options -> { }); }"));
        assertThat(notes, containsString("options) { endpoint.post(RequestValues.copyOf("));
        assertThat(notes, not(containsString("@return the new note")));
        checkDescriptionFails("empty-object", "box", "notes/create returns [box], so create needs a type");
    }

    /** GitHub answers some questions with a status only. */
    @Test
    public void check() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHKeeper");
        assertThat(code, containsString("public boolean check()"));
        assertThat(code, not(containsString(" read()")));
    }

    /** Verbs come from operations, and link to GitHub's documentation. */
    @Test
    public void collection() throws IOException {
        String code = generate(READ, "name: \"the name\"", "GHBoxes");
        assertThat(code, containsString("public PagedIterable<GHBox> items()"));
        assertThat(code, containsString("public GHBox create(String name)"));
        assertThat("who ignores the result of create has a box",
                code,
                not(containsString("@CheckReturnValue\npublic GHBox")));
        assertThat("who ignores the items sent nothing",
                code,
                containsString("@CheckReturnValue\n@Override\npublic PagedIterable<GHBox> items()"));
        assertThat(code, containsString("@see <a href=\"https://docs.example.com/list\">"));
    }

    /** An action can be for everything in a collection. */
    @Test
    public void collectionActions() throws IOException {
        String create = "name: \"x\" } }\n    actions: { ";
        assertThat(
                generate(READ,
                        create + "open: { doc: \"x\", operation: boxes/create, type: GHBox, returns: \"x\", "
                                + "sends: { name: n } }",
                        "GHBoxes"),
                containsString(
                        "public GHBox open() {\nreturn endpoint.post(GHBox.class, new RequestValues().put(\"name\", n));"));
        // a weight holds no other object, so the collection needs no client
        String weigh = create + "weigh: { doc: \"x\", expression: \"e\", type: GHWeight, returns: \"x\" }";
        assertThat(generate(READ, weigh, "GHBoxes"), not(containsString("root")));
    }

    /** GitHub can change who belongs to something without a list of them. The actions then give the path. */
    @Test
    public void collectionWithActionsAlone() throws IOException {
        String yaml = """
                types:
                  GHWeight: { doc: "x", schemas: [weight], record: WeightRecord, fields: { grams: {} } }
                references:
                  GHBoxReference: { doc: "x", noun: box, path: "/boxes/{id}", nouns: { scales: { to: GHScales, doc: "x" } } }
                collections:
                  GHScales: { doc: "x", noun: scales, actions: { add: { doc: "x", operation: boxes/weigh, type: GHWeight,
                    returns: "x", params: { scale_name: "x" } } } }
                """;
        Map<String, String> files = types(yaml);
        // the weight has only a number, so nobody needs the client
        assertThat(files.get("GHBoxReference"), containsString("new GHScales(endpoint().child(\"weigh\"))"));
        assertThat(files.get("GHScales"), containsString("endpoint.post("));
        assertThat(files.get("GHScales"), not(containsString("root")));
        // a part that holds another object needs the client, so the collection has it
        String holding = yaml.replace("grams: {}", "grams: { type: GHBox }")
                .replace("types:\n",
                        "types:\n  GHBox: { doc: x, schemas: [box], record: BoxRecord, reference: GHBoxReference, address: a }\n");
        assertThat(types(holding).get("GHScales"), containsString("GHScales(GitHub root, GHEndpoint endpoint)"));
    }

    /** With a key, the caller chooses the address of the new object. */
    @Test
    public void createAtAddress() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHLids");
        assertThat(code, containsString("public GHLid create(String path, String color)"));
        assertThat(code, containsString("endpoint.child(path).put(GHLid.class, "));
    }

    /** A value that GitHub requires can be an option. Then nobody can leave out the options. */
    @Test
    public void createNeedsOptions() throws IOException {
        String yaml = """
                enums:
                  GHState: { doc: "x", values: { DONE: "x", IN_PROGRESS: "x" } }
                types:
                  GHMark: { doc: "x", schemas: [box], record: MarkRecord, reference: GHReference, address: "a" }
                options:
                  GHMarkOptions: { doc: "x", operations: [marks/create], required: [REQUIRED], values: { parts: { doc: "x", value: "x" } } }
                collections:
                  GHMarks:
                    { doc: "Marks.", create: { operation: marks/create, noun: a mark, type: GHMark, options: GHMarkOptions,
                      PARAMS sends: { code: "\\"x\\"" } } }
                """;
        String code = types(yaml.replace("REQUIRED", "code").replace("PARAMS", "")).get("GHMarks")
                .replaceAll("\\s+", " ");
        assertThat(code, containsString("public class GHMarks { private final GHEndpoint endpoint;"));
        assertThat(code, not(containsString("items()")));
        assertThat("a call without options cannot work", code, not(containsString("create()")));
        assertThat(code,
                containsString(
                        "public GHMark create(Consumer<GHMarkOptions> options) { return endpoint.post(GHMark.class, "
                                + "RequestValues.copyOf(GHOptions.fill(new GHMarkOptions(), options)).put(\"code\", \"x\")); }"));

        String withState = yaml.replace("REQUIRED", "code, state")
                .replace("PARAMS", "params: { GHState state: \"x\" },");
        assertThat(types(withState).get("GHMarks"),
                allOf(containsString("create(GHState state, Consumer<GHMarkOptions> options)"),
                        containsString(".put(\"state\", GHOptions.toSnakeCase(state))")));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(withState.replace("DONE: \"x\", ", "")))
                        .getMessage(),
                containsString("GHState has no value for done"));
    }

    /** GitHub cannot list everything that it can create. */
    @Test
    public void createOnly() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHNewNotes");
        assertThat(code, containsString("public class GHNewNotes {"));
        assertThat(code, containsString("public void create(String text)"));
        assertThat(code, not(containsString("items()")));
    }

    /** The caller can give a value in a form that is easier than the one GitHub needs. */
    @Test
    public void createWithConversion() throws IOException {
        String code = generate(READ,
                "\"Map<String, String> name\": \"x\" }, sends: { name: convert(name) }",
                "GHBoxes");
        assertThat(code, containsString("public GHBox create(Map<String, String> name)"));
        assertThat(code, containsString("new RequestValues().put(\"name\", convert(name)));"));
    }

    /** GitHub creates some objects later, and then it says nothing about them. The other values are optional. */
    @Test
    public void createWithoutAnswer() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHCopies").replaceAll("\\s+", " ");
        assertThat(code, containsString("public void create() { create(options -> { }); }"));
        assertThat(code,
                containsString("public void create(Consumer<GHCopyOptions> options) { "
                        + "endpoint.post(RequestValues.copyOf(GHOptions.fill(new GHCopyOptions(), options))"
                        + ".put(\"kind\", \"web\")); }"));
        assertThat(code, not(containsString("@return the new")));
        checkDescriptionFails("\"responses\": {\"202\": {}}}},",
                "\"responses\": {\"201\": {\"content\": {\"application/json\": {\"schema\": "
                        + "{\"$ref\": \"#/components/schemas/box\"}}}}}}},",
                "copies/create returns [box], so create needs a type");
    }

    /** GitHub has a second address for some objects and lists. The generator derives one from the other. */
    @Test
    public void elsewhere() throws IOException {
        String yaml = """
                types:
                  GHMark: { doc: "x", schemas: [box], record: MarkRecord, reference: GHMarkReference, address: "a" }
                references:
                  GHMarkReference: { doc: "x", noun: mark, type: GHMark, address: marks/delete, read: marks/get, delete: marks/delete }
                collections:
                  GHMarks: { doc: "x", noun: marks, item: GHMark, list: { operation: memos/list }, create: { operation: marks/create, WHERE noun: a mark, type: GHMark, params: { parts: "x" } } }
                  GHNotes: { doc: "x", noun: notes, item: GHMark, list: { operation: memos/list }, create: { operation: memos/create, elsewhere: true, noun: a note, type: GHMark } }
                """;
        Map<String, String> files = types(yaml.replace("WHERE", "elsewhere: true,"));
        assertThat(files.get("GHMarkReference"),
                allOf(containsString("return endpoint().moved(\"git/marks/{}\", \"git/mark/{}\").read(GHMark.class);"),
                        containsString(
                                "endpoint().moved(\"git/marks/{}\", \"git/mark/{}\").readOptional(GHMark.class);"),
                        containsString("endpoint().delete();")));
        assertThat(files.get("GHMarks"),
                containsString("return endpoint.repository().child(\"git\", \"marks\").post(GHMark.class, "));
        assertThat(files.get("GHNotes"),
                containsString("return endpoint.moved(\"marks/{}/notes\", \"notes/{}\").post(GHMark.class, "));

        assertThat(assertThrows(IllegalStateException.class, () -> types(yaml.replace("WHERE", ""))).getMessage(),
                containsString("marks/create has path /repos/{owner}/{repo}/git/marks, not /repos/"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> types(yaml.replace("WHERE", "elsewhere: true,").replace("marks/create", "boxes/create")))
                        .getMessage(),
                containsString("/boxes is not in a repository, so the library cannot derive it"));
    }

    /** A required value can be an enum. The operation decides how to spell it. */
    @Test
    public void enumParameter() throws IOException {
        String yaml = """
                enums:
                  GHGrade: { doc: "x", values: { BAD: "x", GOOD: "x" } }
                  GHMark: { doc: "x", values: { MINUS_ONE: "x", PLAIN: "x", PLUS_ONE: "x", TOO_HEAVY: "x" } }
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHBoxReference, address: "a" }
                  GHWeight: { doc: "x", schemas: [weight], record: WeightRecord }
                references:
                  GHBoxReference:
                    { doc: "x", noun: box, type: GHBox, read: boxes/get, actions: { weigh: { doc: "x",
                      operation: boxes/weigh, type: GHWeight, returns: "x", sends: { scale_name: "null" },
                      params: { GHMark mark: "the mark", GHGrade grade: "the grade" } } } }
                """;
        String code = types(yaml).get("GHBoxReference").replaceAll("\\s+", " ");
        assertThat(code, containsString("weigh(GHMark mark, GHGrade grade)"));
        assertThat(code,
                containsString(".put(\"mark\", mark == GHMark.PLUS_ONE ? \"+1\" : mark == GHMark.MINUS_ONE ? \"-1\" "
                        + ": mark == GHMark.TOO_HEAVY ? \"too heavy\" : mark)"));
        assertThat(code, containsString(".put(\"grade\", GHOptions.toUpperCase(grade))"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace("GHMark mark", "GHMark detailed")))
                        .getMessage(),
                containsString("GitHub lists no values for detailed, so it cannot be a GHMark"));
    }

    /** GitHub puts some lists in an object with the total. They need a class for the page. */
    @Test
    public void listInObject() throws IOException {
        String name = "name: \"x\"";
        assertThat(generate(READ, name, "GHLids"),
                containsString("endpoint.listCounted(GHLidPage.class, GHLid.class, "));
        assertThat(generate(READ, name, "GHLidPage"), containsString("@JsonProperty(\"lids\") GHLid[] items"));
    }

    /** Some objects have a list in them, under any name, and GitHub splits a few of those into pages. */
    @Test
    public void listInOtherObject() throws IOException {
        String yaml = """
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHReference, address: "a" }
                  GHShelf: { doc: "x", schemas: [shelf], record: ShelfRecord }
                  GHTag: { doc: "x", schemas: [shelf/tags], record: TagRecord, reference: GHReference, address: "null" }
                collections:
                  GHTags: { doc: "x", noun: tags, item: GHTag, list: { operation: shelf/get, within: { items: tags } } }
                """;
        Map<String, String> files = types(yaml);
        assertThat(files.get("GHTags"), containsString("return endpoint.listAll(GHTagsPage.class, GHTag.class);"));
        assertThat(files.get("GHTagsPage").replaceAll("\\s+", " "),
                containsString("GHTagsPage(@JsonProperty(\"tags\") GHTag[] items) { super(0, items); }"));

        String paged = DESCRIPTION.replace("PAGED", "{\"name\": \"page\", \"in\": \"query\"}");
        String boxes = yaml.replace("item: GHTag", "item: GHBox").replace("items: tags", "items: boxes, total: count");
        files = types(boxes, paged);
        assertThat(files.get("GHTags"),
                allOf(containsString("class GHTags extends GHCountedCollection<GHBox> {"),
                        containsString(
                                "super(endpoint.listCounted(GHTagsPage.class, GHBox.class, new RequestValues()));")));
        assertThat(files.get("GHTagsPage"),
                containsString("(@JsonProperty(\"count\") long totalCount, @JsonProperty(\"boxes\") GHBox[] items)"));

        String untold = boxes.replace(", total: count } }", " }, total: false }");
        files = types(untold, paged);
        assertThat(files.get("GHTags"),
                allOf(containsString("class GHTags extends GHNumberedCollection<GHBox> {"),
                        containsString("public NumberedQuery<GHBox> query("),
                        containsString(
                                "super(endpoint.listNumbered(GHTagsPage.class, GHBox.class, new RequestValues()));")));
        assertThat(files.get("GHTagsPage"), containsString("(@JsonProperty(\"boxes\") GHBox[] items)"));
        for (String wrong : List.of(yaml, untold.replace("total: false", "total: true"))) {
            assertThat(assertThrows(IllegalStateException.class, () -> types(wrong, paged)).getMessage(),
                    containsString("shelf/get has pages, so within needs the total, or the list needs total: false"));
        }
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(boxes.replace("} }", "}, total: false }"), paged))
                        .getMessage(),
                containsString("shelf/get sends the total, so total is not needed"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace("item: GHTag", "item: GHBox")))
                        .getMessage(),
                containsString("shelf/get has no list of GHBox in tags"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> types(yaml.replace("items: tags", "items: lids")))
                        .getMessage(),
                containsString("shelf/get has no list of GHTag in lids"));
    }

    /** Jackson cannot create a part, because only the object around it can. */
    @Test
    public void listOfPartsFails() {
        String yaml = """
                types: { GHBox: { doc: "x", schemas: [box], record: BoxRecord } }
                collections:
                  GHBoxes: { doc: "x", noun: boxes, item: GHBox, list: { operation: boxes/list, total: true } }
                """;
        assertThat(assertThrows(IllegalStateException.class, () -> types(yaml)).getMessage(),
                containsString("GHBox is a part of another object, so it cannot be an item without a reference"));
    }

    /** GitHub sends more with some media types, and then the answer has two forms. */
    @Test
    public void listWithMediaType() throws IOException {
        Map<String, String> files = types("""
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHReference, address: "null" }
                collections:
                  GHShelf:
                    doc: "x"
                    noun: boxes
                    item: GHBox
                    list: { operation: shelves/list, total: false, accept: application/x }
                """);
        String code = files.get("GHShelf");
        assertThat(code, containsString("super(endpoint.accepting(\"application/x\").listNumbered(GHBox[].class, "));
        assertThat(code, containsString("return endpoint.accepting(\"application/x\").listNumbered(GHBox[].class, "));
    }

    /** Membership has its own verbs. GitHub can have nothing to say about a change. */
    @Test
    public void members() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHKeepers");
        assertThat(code, containsString("Adds one. Sends one request."));
        assertThat(code, containsString("@return the box, or empty if it has one"));
        assertThat(code, containsString("public Optional<GHBox> add(String login) {\nreturn Optional.ofNullable("));
        assertThat(code, containsString("public void remove(String login) {\nendpoint.child(login).delete();"));
        String byId = types("""
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHReference, address: "null" }
                collections:
                  GHKeepers:
                    { doc: "x", noun: keepers, item: GHBox, list: { operation: keepers/list },
                      remove: { operation: keepers/remove, param: long box_id, value: "the id", doc: "x" } }
                """).get("GHKeepers");
        assertThat(byId, containsString("public void remove(long boxId) {\nendpoint.child(boxId).delete();"));
    }

    /** GitHub lists some members at one address and changes them at another. */
    @Test
    public void membersAtTwoAddresses() throws IOException {
        String add = "create: { verb: add, operation: OPERATION, noun: a keeper, type: GHBox, key: login, keyDoc: x, doc: x }";
        String code = keepers("",
                add.replace("OPERATION", "keeperships/set")
                        + ", remove: { operation: keeperships/remove, param: login, value: x, doc: x }");
        assertThat(code, containsString("return endpoint.sibling(\"keeperships\", login).put(GHBox.class, "));
        assertThat(code, containsString("endpoint.sibling(\"keeperships\", login).delete();"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> keepers("", add.replace("OPERATION", "lids/put")))
                        .getMessage(),
                containsString("lids/put returns [lid], not GHBox"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> keepers("", "remove: { operation: boxes/delete, param: id, value: x, doc: x }"))
                        .getMessage(),
                containsString(
                        "boxes/delete has path /boxes/{id}, which is not an item of /boxes/{id}/keepers or beside it"));
    }

    /** GitHub can say nothing about a new member, and two values can name one member. */
    @Test
    public void membersWithoutAnswer() throws IOException {
        String code = keepers(
                "GHAddOptions: { doc: \"x\", operations: [shared-keepers/add], values: { role: { doc: \"x\", value: \"x\" } } }",
                "create: { verb: add, operation: shared-keepers/add, noun: a keeper, options: GHAddOptions, "
                        + "key: fullName, keyDoc: \"the name\", doc: \"Adds one.\" }, "
                        + "remove: { operation: shared-keepers/remove, param: fullName, value: \"x\", doc: \"x\" }");
        assertThat(code, containsString("public void add(String fullName) { add(fullName, options -> { }); }"));
        assertThat(code,
                containsString(
                        "public void add(String fullName, Consumer<GHAddOptions> options) { endpoint.child(fullName)"
                                + ".put(RequestValues.copyOf(GHOptions.fill(new GHAddOptions(), options))); }"));
        assertThat(code, containsString("public void remove(String fullName) { endpoint.child(fullName).delete(); }"));
        assertThat(code, containsString("Adds one. Sends one request. * * @param fullName * the name * @see"));
        assertThat(code, not(containsString("root")));
        assertThat(assertThrows(IllegalStateException.class,
                () -> keepers("",
                        "create: { verb: add, operation: keepers/add, noun: a keeper, key: login, keyDoc: x, doc: x }"))
                .getMessage(), containsString("keepers/add returns [box], so add needs a type"));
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

    /** GraphQL needs the id that only an object has, so the verb is on the type. */
    @Test
    public void mutations() throws IOException {
        String yaml = """
                types:
                  GHBox:
                    doc: "x"
                    schemas: [box]
                    record: BoxRecord
                    reference: GHBoxReference
                    address: "a"
                    actions:
                      seal: { doc: "Seals it.", mutation: sealBox, sends: { boxId: getNodeId() } }
                      wrap: { doc: "Wraps it.", mutation: wrapBox, sends: { boxId: getNodeId() }, options: GHWrapOptions }
                references:
                  GHBoxReference: { doc: "x", noun: box, type: GHBox, read: boxes/get }
                """;
        String code = types(yaml).get("GHBox").replaceAll("\\s+", " ");
        assertThat(code,
                containsString("Seals it. Sends one request. * * @see <a href=\""
                        + "https://docs.github.com/graphql/reference/mutations#sealbox\">GitHub's documentation</a>"));
        assertThat(code,
                containsString("public void seal() { endpoint().mutate(\"sealBox\", "
                        + "new RequestValues().put(\"boxId\", getNodeId())); }"));
        assertThat(code, containsString("public void wrap() { wrap(options -> { }); }"));
        assertThat(code,
                containsString("public void wrap(Consumer<GHWrapOptions> options) { endpoint().mutate(\"wrapBox\", "
                        + "RequestValues.copyOf(GHOptions.fill(new GHWrapOptions(), options))"
                        + ".put(\"boxId\", getNodeId())); }"));
    }

    /** The address of a noun comes from the two paths. */
    @Test
    public void nounAddress() throws IOException {
        String code = generate(READ + ", nouns: { lid: { to: GHLidReference, doc: \"Gets the lid.\" } }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("return new GHLidReference(root(), endpoint().child(\"lid\"));"));
        assertThat(code, containsString("public void delete()"));
        String otherKey = generate(READ + ", nouns: { lid: { to: GHLidReference, doc: \"x\" } }",
                "name: \"x\"",
                SEARCH,
                "GHBoxReference",
                DESCRIPTION.replace("/boxes/{id}/lid\"", "/boxes/{box_id}/lid\""));
        assertThat("another name for the key", otherKey, containsString("endpoint().child(\"lid\"));"));
    }

    /** One collection can be at several addresses. The noun names the operation, which has to list the same items. */
    @Test
    public void nounOfOperation() throws IOException {
        String noun = "nouns: { keepers: { to: GHBoxes, doc: \"x\", operation: ";
        String code = generate(READ + ", " + noun + "keepers/list } }", "name: \"x\"", "GHBoxReference");
        assertThat(code, containsString("return new GHBoxes(endpoint().child(\"keepers\"));"));
        checkFails(READ + ", " + noun + "lids/list } }", "name: \"x\"", "lids/list returns a list of [lid], not GHBox");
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

    /** The key of some addresses has two parts. */
    @Test
    public void nounWithTwoParts() throws IOException {
        String code = generate(READ
                + ", nouns: { lid: { to: GHLidReference, doc: \"x\", params: { base: \"b\", \"int size\": \"s\" }, endpoint: \"e\" } }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("public GHLidReference lid(String base, int size) {"));
        assertThat(code, containsString("@param size\n *            s"));
    }

    /** Some options are objects: with keys that the caller chooses, or with the names that GitHub sets. */
    @Test
    public void objectOptions() throws IOException {
        String map = options(LABELS);
        assertThat(map, containsString("labels(String key, String value) { return putInto(\"labels\", key, value); }"));
        assertThat(options("owner: { doc: \"Sets it.\", parts: { name: \"n\", email: \"e\" } }"),
                containsString("owner(String name, String email) { return put(\"owner\", Map.of(\"name\", name, "
                        + "\"email\", email)); }"));
        String withDate = options(
                "owner: { doc: \"x\", optional: date, parts: { name: \"n\", \"Instant date\": \"d\" } }");
        assertThat(withDate, containsString("owner(String name) { return put(\"owner\", Map.of(\"name\", name)); }"));
        assertThat(withDate,
                containsString("owner(String name, Instant date) { return put(\"owner\", Map.of(\"name\", name, "
                        + "\"date\", GitHubClient.printInstant(date))); }"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> options("labels: { doc: \"x\", map: true, parts: { value: \"k\" } }")).getMessage(),
                containsString("labels needs a text for key"));

        // GitHub changes, renames and deletes files with one value, and each change needs a method
        String files = options(
                "labels: { name: label, doc: \"x\", map: true, param: name, parts: { key: \"k\", color: \"c\" }, "
                        + "more: { deleteLabel: { doc: \"x\", map: true, param: name, parts: { key: \"k\" } } } }");
        assertThat(files,
                containsString(
                        "label(String name, String color) { return putInto(\"labels\", name, Map.of(\"color\", color)); }"));
        assertThat(files, containsString("deleteLabel(String name) { return clearIn(\"labels\", name); }"));
        assertThat(files, containsString("@param name * k"));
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

    /** What GitHub requires in an object are parameters, and the options have the rest. */
    @Test
    public void optionsWithParts() throws IOException {
        String mark = "marks: { name: mark, doc: \"x\", append: true, options: GHMarkOptions, parts: { name: \"n\"";
        String code = options(mark + ", \"GHKind kind\": \"k\" } }");
        assertThat(code,
                containsString("mark(String name, GHKind kind) { return add(\"marks\", new RequestValues()"
                        + ".put(\"name\", name).put(\"kind\", GHOptions.toSnakeCase(kind)).snapshot()); }"));
        assertThat(code,
                containsString(
                        "mark(String name, GHKind kind, Consumer<GHMarkOptions> options) { return add(\"marks\", "
                                + "RequestValues.copyOf(GHOptions.fill(new GHMarkOptions(), options))"
                                + ".put(\"name\", name).put(\"kind\", GHOptions.toSnakeCase(kind)).snapshot()); }"));
        assertThat(options("owner: { doc: \"x\", options: GHOwnerOptions, parts: { name: \"n\" } }"),
                containsString("owner(String name) { return put(\"owner\", Map.of(\"name\", name)); }"));

        checkOptionFails(mark.replace("name: \"n\"", "note: \"n\"") + " } }",
                "requires [name], which does not fit [note]");
        checkOptionFails(mark + ", \"GHKind note\": \"k\" } }", "GitHub lists no values for note");
    }

    /** GitHub splits some lists into pages with numbers and does not split others. */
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
        checkDescriptionFails("\"DEFAULT\"",
                "\"big\"",
                "boxes/list hides items unless the query sets size, so the list needs a doc");
    }

    /**
     * GitHub does not count the pages of some lists. It names the next page by a cursor, by the last id, or by a token
     * in place of the number. Then nobody can ask for a page by its number, and there is no last page with the total.
     *
     * @throws IOException
     *             never
     */
    @Test
    public void pagingWithCursor() throws IOException {
        String page = "\"boxes/list\", \"parameters\": [{\"name\": \"page\", \"in\": \"query\"}, "
                + "{\"name\": \"per_page\", \"in\": \"query\"}";
        String since = "{\"name\": \"since\", \"in\": \"query\", \"schema\": {\"type\": \"integer\"}}";
        String description = DESCRIPTION.replaceAll("\\s+", " ");
        String size = ", {\"name\": \"per_page\", \"in\": \"query\"}";
        String start = "\"boxes/list\", \"parameters\": [";
        String yaml = """
                types:
                  GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHReference, address: "a" }
                collections:
                  GHBoxes: { doc: "x", noun: boxes, item: GHBox, list: { operation: boxes/list, doc: "x" } }
                """;
        for (String parameters : List.of("{\"name\": \"after\", \"in\": \"query\"}" + size,
                since + size,
                "{\"name\": \"page\", \"in\": \"query\", \"description\": \"Page token\"}" + size)) {
            String code = types(yaml, description.replace(page, start + parameters)).get("GHBoxes");
            assertThat(code, containsString("class GHBoxes extends GHCollection<GHBox> {"));
            assertThat(code, containsString("super(endpoint.list(GHBox[].class, new RequestValues()));"));
            assertThat(code, containsString("public PagedQuery<GHBox> query(Consumer<GHPageQuery> query)"));
        }
        assertThat(description, containsString(page));
        String cursor = description.replace(page, start + since + size);
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> types(yaml.replace("doc: \"x\" } }", "doc: \"x\", total: true } }"), cursor))
                        .getMessage(),
                containsString("boxes/list has no number of the last page, so total is not needed"));

        // GitHub decides the size of a page of some lists, and ignores the one that a caller asks for
        String fixed = description.replace(page, start + since);
        String options = yaml.replace("list: {", "list: { options: GHBoxQuery,") + """
                options:
                  GHBoxQuery: { doc: "x", operations: [boxes/list], values: { since: { doc: "x", value: "x" } } }
                """;
        Map<String, String> files = types(options, fixed);
        assertThat(files.get("GHBoxes"),
                containsString("super(endpoint.listFixedSize(GHBox[].class, new RequestValues()));"));
        assertThat(files.get("GHBoxes"), containsString("the filters, as a lambda or as"));
        assertThat(files.get("GHBoxQuery"), containsString("class GHBoxQuery extends GHOptions<GHBoxQuery> {"));
        assertThat(types(options, cursor).get("GHBoxQuery"), containsString("extends GHQuery<GHBoxQuery> {"));
        assertThat(assertThrows(IllegalStateException.class, () -> types(yaml, fixed)).getMessage(),
                containsString("boxes/list takes no page size, so its query needs options"));

        String filter = since.replace("integer", "string"); // a time only filters
        assertThat(types(yaml, description.replace(page, start + filter)).get("GHBoxes"),
                containsString("return endpoint.listAll(GHBox[].class);"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> types(
                                yaml.replace("item: GHBox", "item: GHLid")
                                        .replace("boxes/list", "lids/list")
                                        .replace("GHBox:", "GHLid:")
                                        .replace("[box]", "[lid]"),
                                description.replace("\"lids/list\", \"parameters\": [{\"name\": \"page\"",
                                        "\"lids/list\", \"parameters\": [{\"name\": \"after\"")))
                        .getMessage(),
                containsString("lids/list sends the total, but no collection has a total without page numbers"));
    }

    /** Some addresses have nothing but nouns and actions, so no operation gives their path. */
    @Test
    public void pathOnly() throws IOException {
        String keeper = "nouns: { shelf: { to: GHShelf, doc: \"Gets it.\", key: \"long id\", value: \"x\" } }";
        assertThat(generate(READ + ", " + keeper, "name: \"x\"", "GHBoxReference"),
                containsString("return new GHShelf(root(), endpoint().child(\"shelves\", id));"));
        assertThat(generate(READ, "name: \"x\"", "GHShelf"),
                containsString("return new GHLids(endpoint().child(\"lids\"));"));
        checkFails(READ + ", path: \"/boxes/{id}\"", "name: \"x\"", "boxes/get gives the path, so path is not needed");
        checkFails("nouns: {}", "name: \"x\"", "no operation gives the path, so it needs path");
    }

    /**
     * The actions of an event have a schema each. The enum needs all of them, and a field can be in some of them only.
     */
    @Test
    public void payloads() throws IOException {
        String yaml = """
                types:
                  GHEventPayload:
                    { doc: "x", schemas: [webhook-box-closed], record: PayloadRecord, reference: GHWebhookDelivery,
                      address: "null", fields: { action: { name: getActionName, doc: "x", returns: "x", type: String } } }
                  GHBoxEventPayload:
                    { doc: "x", schemas: [webhook-box-closed, webhook-box-opened], record: BoxPayloadRecord,
                      summary: GHEventPayload, event: { name: box, actions: { CLOSED: "x", OPENED: "x" } },
                      fields: { key: { doc: "x", returns: "x" } } }
                """;
        Map<String, String> files = types(yaml);
        assertThat(files.get("GHEventPayload"),
                containsString("case \"box\" -> GHBoxEventPayload.class;\ndefault -> GHEventPayload"));
        String box = files.get("GHBoxEventPayload");
        assertThat(box, containsString("public enum Action {"));
        assertThat(box, containsString("UNKNOWN"));
        assertThat(box, containsString("public String getKey()"));
        assertThat(box, containsString("return bind(github, GHBoxEventPayload.class);"));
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

    /**
     * Each action of an event can send other old values, and the type has all of them. Some events have only one thing
     * that can happen, and no action.
     */
    @Test
    public void payloadsWithChanges() throws IOException {
        String description = """
                {"info": {"version": "x"}, "components": {"schemas": {
                  "webhook-box-edited": {"properties": {
                    "action": {"type": "string", "enum": ["edited"]},
                    "owner": {"type": "string"},
                    "state": {"type": "string", "enum": ["open", null]},
                    "changes": {"properties": {"name": {"properties": {"from": {"type": "string"}}}}}}},
                  "webhook-box-moved": {"properties": {
                    "action": {"type": "string", "enum": ["moved"]},
                    "owner": {"nullable": true},
                    "changes": {"oneOf": [
                      {"properties": {"place": {"$ref": "#/components/schemas/place"}}},
                      {"properties": {"old_box": {"properties": {"id": {"type": "integer"}}}}}]}}},
                  "webhook-ping": {"properties": {"zen": {"type": "string"},
                    "parts": {"type": "array", "items": {"properties": {"size": {"type": "integer"}}}},
                    "all": {"allOf": [{"properties": {"id": {"type": "integer"}}}]}}},
                  "place": {"properties": {"from": {"type": "integer"}}}}}}
                """;
        String yaml = """
                enums:
                  GHState: { doc: "x", values: { OPEN: "x" } }
                types:
                  GHEventPayload:
                    { doc: "x", schemas: [webhook-box-edited], record: PayloadRecord, reference: GHWebhookDelivery,
                      address: "null", fields: { action: { name: getActionName, doc: "x", returns: "x", type: String } } }
                  GHBoxEventPayload:
                    doc: "x"
                    schemas: [webhook-box-edited, webhook-box-moved]
                    record: BoxPayloadRecord
                    summary: GHEventPayload
                    event: { name: box, actions: { EDITED: "x", MOVED: "x" } }
                    fields:
                      owner: { doc: "x", returns: "x" }
                      state: { doc: "x", returns: "x", enum: GHState }
                      changes:
                        record: Changes
                        recordDoc: "x"
                        fields:
                          name: { record: Name, recordDoc: "x", fields: { from: { name: getOldName, doc: "x", returns: "x" } } }
                          place: { record: Place, recordDoc: "x", fields: { from: { name: getOldPlace, doc: "x", returns: "x" } } }
                  GHPingEventPayload:
                    { doc: "x", schemas: [webhook-ping], record: PingPayloadRecord, summary: GHEventPayload,
                      event: { name: ping }, fields: { zen: { doc: "x", returns: "x" } } }
                  GHPart:
                    { doc: "x", schemas: [webhook-ping/parts], record: PartRecord,
                      fields: { size: { doc: "x", returns: "x" } } }
                """;
        Mapping mapping = Mapping.parse(yaml);
        JsonNode extract = OpenApi.extract(new ObjectMapper().readTree(description), mapping);
        CodeGenerator generator = new CodeGenerator(new OpenApi(extract), mapping);
        String box = generator.generate().get("GHBoxEventPayload");
        assertThat(box, containsString("public String getOldName()"));
        assertThat(box, containsString("public Integer getOldPlace()"));
        assertThat("one variant says nothing about the owner", box, containsString("public String getOwner()"));
        assertThat(generator.unmapped(), containsString("GHBoxEventPayload: changes.old_box\n"));
        String place = "/schemas/webhook-box-moved/changes/properties/old_box";
        assertThat("only what the mapping reaches into", extract.at(place).toString(), is("{\"type\":\"object\"}"));
        assertThat(extract.at("/schemas/webhook-ping/all").toString(), is("{\"type\":\"object\"}"));

        assertThat(generator.generate().get("GHPart"), containsString("public Long getSize()"));
        String ping = generator.generate().get("GHPingEventPayload");
        assertThat(ping, containsString("return \"ping\";"));
        assertThat(ping, not(containsString("Action")));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> types(yaml.replace("name: ping", "name: ping, actions: { SENT: \"x\" }"), description))
                        .getMessage(),
                containsString("ping has the actions []"));
    }

    /** The bytes can have an address below the object. */
    @Test
    public void rawBelow() throws IOException {
        String raw = READ + ", raw: { child: zip, doc: \"Reads it.\", operation: ";
        assertThat(generate(raw + "boxes/convert }", "name: \"x\"", "GHBoxReference"),
                containsString("return endpoint().child(\"zip\").readRaw(null, reader);"));
        checkFails(raw + "boxes/photo }",
                "name: \"x\"",
                "boxes/photo has path /boxes/{id}/photo, which does not end with a value for zip");
    }

    /** Some addresses have only bytes, so there is no object to read. */
    @Test
    public void rawOnly() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHPhoto");
        assertThat(code, containsString("public <T> T readRaw(InputStreamFunction<T> reader)"));
        assertThat(code, not(containsString(" read()")));
    }

    /** GitHub makes some files on request, and has nothing to send until they are ready. */
    @Test
    public void rawThatIsNotReady() throws IOException {
        String code = generate(READ + ", raw: { operation: boxes/get, doc: \"Reads it.\", pending: true }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("public <T> GHPending<T> readRaw(InputStreamFunction<T> reader)"));
        assertThat(code, containsString("endpoint().readRawPending(null, reader);"));
        assertThat(code, containsString("@return the result of the function. See {@link GHPending} for how to wait."));
    }

    /** Some addresses only group others, and GitHub has nothing there. */
    @Test
    public void referenceWithPath() throws IOException {
        String code = generate(READ + ", nouns: { log: { to: GHLog, doc: \"Gets the log.\" } }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("return new GHLog(root(), endpoint().child(\"log\"));"));
        assertThat(generate(READ, "name: \"x\"", "GHLog"), containsString("endpoint().child(\"old\").delete();"));
    }

    /** A search needs its terms, and its pages say whether GitHub found everything. */
    @Test
    public void search() throws IOException {
        String name = "name: \"x\"";
        String code = generate(READ, name, "GHBoxSearch");
        assertThat(code, containsString("public GHSearchResults<GHBox> query(String q)"));
        assertThat(code, containsString("query(String q, Consumer<GHBoxSearchQuery> query)"));
        assertThat(generate(READ, name, "GHBoxSearchPage"), containsString("super(totalCount, incomplete, items)"));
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

        // Not every object has the other one
        files = types(
                yaml.replace("returns: \"it\" }", "returns: \"it\", nullWhen: \"it has none\", nullWithout: id }"));
        assertThat(files.get("GHBoth"),
                allOf(containsString("@return it, or null if it has none"),
                        containsString("return data.lid().id() == null ? null : new GHThing(root(), data.lid());")));

        // The address of a wrapped object can need data from around it
        files = types(yaml.replace("returns: \"it\" }", "returns: \"it\", address: \"at({lid}.id())\" }"));
        assertThat(files.get("GHBoth"), containsString("new GHThing(root(), at(data.lid().id()), data.lid())"));
        assertThat(files.get("GHThing"), containsString("GHThing(GitHub root, GHEndpoint endpoint, ThingRecord data)"));
    }

    /** Some values go into an object, and the caller need not know. */
    @Test
    public void valueInObject() throws IOException {
        String code = options(
                "owner.name: { name: ownerName, doc: \"x\", value: \"x\", expression: \"trim(ownerName)\" }");
        assertThat(code,
                containsString(
                        "ownerName(String ownerName) { return putInto(\"owner\", \"name\", trim(ownerName)); }"));
        checkOptionFails("owner.age: { doc: \"x\", value: \"x\" }", "boxes/weigh has no value owner.age");
        checkOptionFails("owner.name: { doc: \"x\", value: \"x\", clear: \"x\" }",
                "owner.name is inside an object, so clear cannot remove it");
        String weigh = "weigh: { doc: \"x\", operation: boxes/weigh, type: GHWeight, returns: \"x\", "
                + "params: { scale_name: \"x\", owner.name: \"the owner\" } }";
        code = action(weigh, "GHBoxReference");
        assertThat(code, containsString("weigh(String scaleName, String name)"));
        assertThat(code, containsString(".put(\"scale_name\", scaleName).putInto(\"owner\", \"name\", name)"));
    }
}
