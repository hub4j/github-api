package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;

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
              "lid": {"properties": {"id": {"type": "integer"}}}}},
             "paths": {
              "/boxes": {
                "get": {"operationId": "boxes/list", "externalDocs": {"url": "https://docs.example.com/list"},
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
                "delete": {"operationId": "lids/delete", "responses": {"204": {}}}}}}
            """;

    private static final String BASE = """
            types:
              GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHBoxReference, address: "a" }
              GHLid: { doc: "x", schemas: [lid], record: LidRecord, reference: GHLidReference, address: "a" }
            options:
              GHBoxCreateOptions: { doc: "x", operations: [boxes/create], required: [name] }
            collections:
              GHBoxes:
                doc: "Boxes."
                noun: boxes
                item: GHBox
                list: { operation: boxes/list }
                create: { operation: boxes/create, noun: a box, type: GHBox, params: { PARAMS }
            references:
              GHLidReference: { doc: "x", noun: lid, type: GHLid, read: lids/get }
              GHBoxReference: { doc: "A box.", noun: box, type: GHBox, READ }
            """;

    private static final String READ = "read: boxes/get, delete: boxes/delete";

    private static void checkFails(String read, String params, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> generate(read, params, "GHBoxes")).getMessage(),
                containsString(message));
    }

    private static String generate(String read, String params, String file) throws IOException {
        Mapping mapping = Mapping
                .parse(BASE.replace("READ", read).replace("PARAMS }", params + (params.contains("}") ? " }" : " } }")));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping));
        return new CodeGenerator(openApi, mapping).generate().get(file);
    }

    /** Verbs come from operations, and link to GitHub's documentation. */
    @Test
    public void collection() throws IOException {
        String code = generate(READ, "name: \"the name\"", "GHBoxes");
        assertThat(code, containsString("public PagedIterableV2<GHBox> list()"));
        assertThat(code, containsString("public GHBox create(String name)"));
        assertThat(code, containsString("@see <a href=\"https://docs.example.com/list\">"));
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
}
