package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
                "has_wiki": {"type": "boolean"},
                "is_template": {"type": "boolean"},
                "members_can_fork": {"type": "boolean"},
                "+1": {"type": "integer"},
                "level": {"$ref": "#/components/schemas/level"},
                "secret": {"type": "string"}}},
              "level": {"type": "string", "enum": ["LOW", "HIGH"]},
              "detail": {"type": "object", "properties": {"note": {"type": "string"}, "extra": {"type": "string"}}},
              "nullable-person": {"properties": {"login": {"type": "string"}}},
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
                   "team_id": {"type": "integer"},
                   "number": {"oneOf": [{"type": "string"}, {"type": "integer"}]},
                   "title": {"type": "string", "enum": ["PR_TITLE", "BLANK"]},
                   "policy": {"type": "string", "enum": ["all", "members_only"]},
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

    /** Git on Windows can check files out with other line ends. */
    private static String read(Path path) throws IOException {
        return Files.readString(path).replace("\r\n", "\n");
    }

    private static String thing(String fields) throws IOException {
        return thing(fields, "ThingRecord") + thing(fields, "GHThing");
    }

    private static String thing(String fields, String file) throws IOException {
        return generate(PERSON + "  GHThing:\n    doc: \"A thing.\"\n    schemas: [thing]\n    record: ThingRecord\n"
                + "    fields:\n" + fields + "enums:\n  GHIssueStateReason: { external: true }\n").get(file);
    }

    private static String unmapped(String yaml) throws IOException {
        Mapping mapping = Mapping.parse(yaml);
        return new CodeGenerator(new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping)),
                mapping).unmapped();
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

    /** Yes-or-no fields read like questions. */
    @Test
    public void booleanNames() throws IOException {
        String code = thing("      has_wiki: " + DOC + "      is_template: " + DOC + "      members_can_fork: " + DOC);
        assertThat(code, containsString("public Boolean hasWiki()"));
        assertThat(code, containsString("public Boolean isTemplate()"));
        assertThat(code, containsString("public Boolean canMembersFork()"));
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
            Path path = CodeGenerator.path(file);
            assertThat(path + " is out of date. Run the generator, see docs/v2/generator.md",
                    flat(Files.readString(path)),
                    equalTo(flat(file.getValue())));
        }
        for (Path path : List.of(CodeGenerator.REFLECTION, CodeGenerator.NO_REFLECTION)) {
            String current = read(path);
            CodeGenerator generator = CodeGenerator.fromRepository();
            assertThat(path + " is out of date",
                    current,
                    equalTo(path == CodeGenerator.REFLECTION
                            ? generator.reflectionConfig(current)
                            : generator.noReflectionList(current)));
        }
        assertThat("unmapped.txt is out of date",
                read(CodeGenerator.UNMAPPED),
                equalTo(CodeGenerator.fromRepository().unmapped()));
    }

    /** Some JSON names are not Java names. */
    @Test
    public void componentName() throws IOException {
        String code = thing("      \"+1\": { component: plusOne, doc: \"Gets it.\", returns: \"it\" }\n");
        assertThat(code, containsString("@JsonProperty(\"+1\") Integer plusOne"));
        assertThat(code, containsString("getPlusOne()"));
    }

    /** A field without a text is in the record only. */
    @Test
    public void fieldWithoutDocHasNoGetter() throws IOException {
        String code = thing("      size: {}\n");
        assertThat(code, containsString("Integer size"));
        assertThat(code, not(containsString("getSize")));
    }

    /** Nobody can change the lists in a record. */
    @Test
    public void listsAreReadOnly() throws IOException {
        assertThat(thing("      topics: " + DOC, "ThingRecord"),
                allOf(containsString("import java.util.Collections;"),
                        containsString("public ThingRecord {\ntopics = topics == null ? null : "
                                + "Collections.unmodifiableList(topics);\n}")));
        assertThat(thing("      size: " + DOC, "ThingRecord"), not(containsString("public ThingRecord {")));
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

    /** GitHub defines some enums by name. */
    @Test
    public void namedEnumIsChecked() {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      level: { doc: \"Gets it.\", returns: \"it\", enum: GHIssueStateReason }\n"))
                        .getMessage(),
                containsString("GHIssueStateReason has no value for HIGH"));
    }

    /** A getter can reach into a nested object, and a missing object gives null. */
    @Test
    public void nestedFields() throws IOException {
        String code = thing("      detail:\n        record: Detail\n        recordDoc: \"Details.\"\n        fields:\n"
                + "          note: " + DOC);
        assertThat(code, containsString("record Detail(String note)"));
        assertThat(code, containsString("return GHReference.get(data.detail(), ThingRecord.Detail::note);"));
    }

    /** A field that we leave out needs a reason, and a reason needs a field. */
    @Test
    public void omittedFields() throws IOException {
        String mapping = PERSON + "  GHThing:\n    doc: \"x\"\n    schemas: [thing]\n    record: ThingRecord\n"
                + "    fields: { detail: { record: Detail, recordDoc: \"x\", fields: { note: {} } } }\nomitted:\n"
                + "  \"*e*\": \"Has an e.\"\n  GHThing.id: \"Not needed.\"\n";
        assertThat(unmapped(mapping),
                equalTo("GHThing: +1\nGHThing: has_wiki\nGHThing: html_url\nGHThing: icon_url\nGHThing: topics\nGHThing: total\n"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> unmapped(mapping + "  GHThing.idd: \"x\"\n"))
                        .getMessage(),
                containsString("omitted: no field matches GHThing.idd"));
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

    /** GitHub spells enum values in several ways, and ids are long. */
    @Test
    public void optionSpellings() throws IOException {
        String code = options("    operations: [things/create]\n    required: [name]\n    enums:\n"
                + "      Policy: { doc: \"x\", values: { ALL: \"x\", MEMBERS_ONLY: \"x\" } }\n"
                + "      Title: { doc: \"x\", values: { BLANK: \"x\", PR_TITLE: \"x\" } }\n    values:\n"
                + "      number: { doc: \"x\", value: \"x\", type: int }\n"
                + "      policy: { doc: \"x\", value: \"x\", enum: Policy }\n"
                + "      team_id: { doc: \"x\", value: \"x\" }\n"
                + "      title: { doc: \"x\", value: \"x\", enum: Title }\n");
        assertThat(code, containsString("number(int number)"));
        assertThat(code, containsString("put(\"policy\", toSnakeCase(policy))"));
        assertThat(code, containsString("teamId(long teamId)"));
        assertThat(code, containsString("put(\"title\", toUpperCase(title))"));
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

    /** Records are internal, and the public classes import them. */
    @Test
    public void recordsAreInternal() throws IOException {
        String detail = "      detail: { record: Detail, recordDoc: \"x\", fields: { note: " + DOC.strip() + " } }\n";
        String owner = "      owner: " + DOC;
        assertThat(thing(detail + owner, "ThingRecord"),
                allOf(containsString("package org.kohsuke.github.internal.records;"),
                        containsString("public record ThingRecord("),
                        containsString("public record Detail("),
                        not(containsString("import org.kohsuke"))));
        assertThat(thing(detail + owner, "GHThing"),
                allOf(containsString("package org.kohsuke.github;"),
                        containsString("import org.kohsuke.github.internal.records.ThingRecord;"),
                        not(containsString("import org.kohsuke.github.internal.records.PersonRecord;"))));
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
        assertThat(
                unmapped(PERSON + "options:\n  GHThingOptions:\n    doc: \"x\"\n"
                        + "    operations: [things/list]\n    values: { since: { doc: \"x\", value: \"x\" } }\n"),
                equalTo("GHThingOptions: sort\n"));
        assertThat("nested fields too",
                unmapped("types:\n  GHThing:\n    doc: \"x\"\n    schemas: [thing]\n    record: ThingRecord\n"
                        + "    fields: { detail: { record: Detail, recordDoc: \"x\", fields: { note: {} } } }\n"),
                containsString("GHThing: detail.extra\n"));
    }
}
