package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests the generator on a small description, and checks that the committed code is up to date.
 */
public class CodeGeneratorTest {

    private static final String DESCRIPTION = """
            {"components": {"schemas": {
              "thing": {"properties": {
                "id": {"type": "integer"},
                "size": {"type": "integer"},
                "total": {"type": "integer", "format": "int64"},
                "private": {"type": "boolean"},
                "made_at": {"type": "string", "format": "date-time"},
                "html_url": {"type": "string", "format": "uri"},
                "state": {"type": "string", "enum": ["open", "not_planned"]},
                "icon_url": {"type": "string"},
                "topics": {"type": "array", "items": {"type": "string"}},
                "owner": {"$ref": "#/components/schemas/nullable-person"},
                "detail": {"$ref": "#/components/schemas/detail"},
                "secret": {"type": "string"}}},
              "detail": {"type": "object", "properties": {"note": {"type": "string"}}},
              "person": {"properties": {"login": {"type": "string", "example": "x"}}}}},
             "paths": {"/things": {
               "get": {"operationId": "things/list", "parameters": [
                 {"name": "sort", "in": "query", "schema": {"type": "string", "enum": ["full_name", "long-running"]}},
                 {"name": "since", "in": "query", "schema": {"type": "string", "format": "date-time"}},
                 {"name": "page", "in": "query", "schema": {"type": "integer"}}]},
               "post": {"operationId": "things/create", "requestBody": {"content": {"application/json": {"schema": {
                 "required": ["name"], "properties": {
                   "name": {"type": "string"},
                   "note": {"type": "string"},
                   "size": {"type": "integer"},
                   "tags": {"type": "array", "items": {"type": "string"}}}}}}}}}}}
            """;

    private static final String PERSON = """
            types:
              GHPerson2:
                doc: "A person."
                schemas: [person]
                record: PersonRecord
                fields:
                  login: { doc: "Gets the login.", returns: "the login" }
            """;

    private static final String DOC = "{ doc: \"Gets it.\", returns: \"it\" }\n";

    private static String flat(String source) {
        return source.replaceAll("[\\s*]+", "");
    }

    private static Map<String, String> generate(String mapping) throws IOException {
        JsonNode description = new ObjectMapper().readTree(DESCRIPTION);
        Mapping parsed = Mapping.parse(mapping);
        return new CodeGenerator(new OpenApi(OpenApi.extract(description, parsed)), parsed).generate();
    }

    private static String options(String body) throws IOException {
        return generate("options:\n  GHThingOptions:\n    doc: \"Options.\"\n" + body).get("GHThingOptions");
    }

    private static String thing(String fields) throws IOException {
        return thing(fields, "ThingRecord") + thing(fields, "GHThing");
    }

    private static String thing(String fields, String file) throws IOException {
        return generate(PERSON + "  GHThing:\n    doc: \"A thing.\"\n    schemas: [thing]\n    record: ThingRecord\n"
                + "    fields:\n" + fields + "enums:\n  GHIssueStateReason: { external: true }\n").get(file);
    }

    /** GitHub leaves out the format of some addresses. The mapping then has to say which type the getter returns. */
    @Test
    public void addressWithoutFormatNeedsType() throws IOException {
        assertThat(assertThrows(IllegalStateException.class, () -> thing("      icon_url: " + DOC)).getMessage(),
                containsString("GHThing: icon_url has no format, so it needs type URI or String"));
        String field = "      icon_url: { doc: \"Gets it.\", returns: \"it\", type: ";
        assertThat(thing(field + "URI }\n"), containsString("public URI getIconUrl()"));
        assertThat(thing(field + "String }\n"), containsString("public String getIconUrl()"));
    }

    /**
     * Fails when someone edits a generated file, or changes the mapping without running the generator.
     *
     * @throws IOException
     *             if a file is missing
     */
    @Test
    public void committedCodeIsUpToDate() throws IOException {
        Map<String, String> files = CodeGenerator.fromRepository().generate();
        assertThat(files.keySet(), hasItems("GHPullRequestSummary", "PullRequestRecord", "GHPullRequestQuery"));
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = CodeGenerator.SOURCES.resolve(file.getKey() + ".java");
            assertThat(path + " is out of date. Run the generator, see docs/v2/generator.md",
                    flat(Files.readString(path)),
                    equalTo(flat(file.getValue())));
        }
        assertThat("unmapped.txt is out of date",
                Files.readString(CodeGenerator.UNMAPPED),
                equalTo(CodeGenerator.fromRepository().unmapped()));
    }

    /** A field without a text is in the record only. */
    @Test
    public void fieldWithoutDocHasNoGetter() throws IOException {
        String code = thing("      size: {}\n");
        assertThat(code, containsString("Integer size"));
        assertThat(code, not(containsString("getSize")));
    }

    /** A value that GitHub added to an enum stops the generator, also for an enum written by hand. */
    @Test
    public void missingEnumValueFails() {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      state: { doc: \"Gets it.\", returns: \"it\", enum: GHIssueStateReason }\n"))
                        .getMessage(),
                containsString("GHIssueStateReason has no value for open"));
    }

    /** A getter can reach into a nested object, and a missing object gives null. */
    @Test
    public void nestedFields() throws IOException {
        String code = thing("      detail:\n        record: Detail\n        recordDoc: \"Details.\"\n        fields:\n"
                + "          note: " + DOC);
        assertThat(code, containsString("record Detail(String note)"));
        assertThat(code, containsString("return GHReference.get(data.detail(), ThingRecord.Detail::note);"));
    }

    /** Setters take their types from the operation. */
    @Test
    public void options() throws IOException {
        String code = options("    operations: [things/create]\n    required: [name]\n    values:\n"
                + "      note: { doc: \"Sets it.\", value: \"it\", clear: \"Removes it.\" }\n"
                + "      size: { doc: \"Sets it.\", value: \"it\" }\n"
                + "      tags: { doc: \"Sets them.\", value: \"them\" }\n");
        assertThat(code, containsString("public GHThingOptions note(String note)"));
        assertThat(code, containsString("return clear(\"note\");"));
        assertThat(code, containsString("public GHThingOptions size(int size)"));
        assertThat(code, containsString("tags(String... tags)"));
        assertThat(code, containsString("return put(\"tags\", List.of(tags));"));
    }

    /** A query sends times as text. */
    @Test
    public void query() throws IOException {
        String code = options("    operations: [things/list]\n    enums:\n      Sort:\n        doc: \"Orders.\"\n"
                + "        values: { FULL_NAME: \"By name.\", LONG_RUNNING: \"By age.\" }\n    values:\n"
                + "      since: { doc: \"Selects.\", value: \"the time\", param: time }\n"
                + "      sort: { doc: \"Sorts.\", value: \"the order\", enum: Sort }\n");
        assertThat(code, containsString("return put(\"since\", GitHubClient.printInstant(time));"));
        assertThat(code, containsString("public enum Sort"));
    }

    /** Types come from the description, and every one can hold null. */
    @Test
    public void typesComeFromTheDescription() throws IOException {
        String code = thing("      id: " + DOC + "      size: " + DOC + "      total: " + DOC + "      private: " + DOC
                + "      made_at: " + DOC + "      html_url: " + DOC + "      topics: " + DOC + "      owner: " + DOC);
        assertThat(code,
                containsString("record ThingRecord(Long id, Integer size, Long total, "
                        + "@JsonProperty(\"private\") Boolean isPrivate, Instant madeAt, String htmlUrl, "
                        + "List<String> topics, PersonRecord owner)"));
        assertThat(code, containsString("public Boolean isPrivate()"));
        assertThat(code, containsString("public Instant getMadeAt()"));
        assertThat(code, containsString("public URI getHtmlUrl()"));
        assertThat(code, containsString("public GHPerson2 getOwner()"));
        assertThat(code, containsString("@return it, or null if GitHub did not send it"));
    }

    /** A misspelled or removed field stops the generator. */
    @Test
    public void unknownFieldFails() {
        assertThat(assertThrows(IllegalStateException.class, () -> thing("      sizes: {}\n")).getMessage(),
                containsString("GHThing: thing has no field sizes"));
    }

    /** What GitHub has and the mapping lacks is listed, so that an update shows new fields. */
    @Test
    public void unmappedFieldsAreListed() throws IOException {
        JsonNode description = new ObjectMapper().readTree(DESCRIPTION);
        Mapping mapping = Mapping.parse(PERSON + "options:\n  GHThingOptions:\n    doc: \"x\"\n"
                + "    operations: [things/list]\n    values: { since: { doc: \"x\", value: \"x\" } }\n");
        assertThat(new CodeGenerator(new OpenApi(OpenApi.extract(description, mapping)), mapping).unmapped(),
                equalTo("GHThingOptions: sort\n"));
    }

    /** The compiler must see required values, so options that hide one stop the generator. */
    @Test
    public void unmappedRequiredValueFails() {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> options("    operations: [things/create]\n    values: {}\n")).getMessage(),
                containsString("things/create requires name"));
    }
}
