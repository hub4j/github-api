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
                "icon_url": {"type": "string"}, "made_up_at": {"type": "string"},
                "topics": {"type": "array", "items": {"type": "string"}},
                "owner": {"$ref": "#/components/schemas/nullable-person"},
                "detail": {"$ref": "#/components/schemas/detail"},
                "has_wiki": {"type": "boolean"},
                "is_template": {"type": "boolean"},
                "members_can_fork": {"type": "boolean"},
                "+1": {"type": "integer"},
                "reaction": {"type": "string", "enum": ["+1", "-1", "long-one", "heart"]},
                "level": {"$ref": "#/components/schemas/level"},
                "levels": {"type": "array", "items": {"type": "string", "enum": ["LOW", "HIGH"]}},
                "marks": {"type": "array", "items": {"type": "string", "enum": ["+1", "TeamLead"]}},
                "parts": {"type": "object", "additionalProperties": {"type": "object",
                  "properties": {"note": {"type": "string"}}}},
                "payload": {"oneOf": [{"type": "object"}, {"type": "string"}]},
                "number": {"type": "string"},
                "secret": {"type": "string"}}},
              "level": {"type": "string", "enum": ["LOW", "HIGH"]},
              "week": {"type": "array", "items": {"type": "integer"}},
              "detail": {"type": "object", "properties": {"note": {"type": "string"}, "extra": {"type": "string"}}},
              "nullable-person": {"properties": {"login": {"type": "string"}}},
              "person": {"properties": {"login": {"type": "string", "example": "x"}}}}},
             "paths": {"/things": {
               "get": {"operationId": "things/list", "parameters": [
                 {"name": "sort", "in": "query", "schema": {"type": "string", "enum": ["full_name", "long-running"]}},
                 {"name": "since", "in": "query", "schema": {"type": "string", "format": "date-time"}},
                 {"name": "page", "in": "query", "schema": {"type": "integer"}}]},
               "post": {"operationId": "things/create", "requestBody": {"content": {"application/json": {"schema": {
                 "oneOf": [{"properties": {"policy": {"enum": ["all"]}}}],
                 "required": ["name"], "properties": {
                   "name": {"type": "string"},
                   "note": {"type": "string"},
                   "size": {"type": "integer"},
                   "team_id": {"type": "integer"},
                   "number": {"oneOf": [{"type": "string"}, {"type": "integer"}]},
                   "title": {"type": "string", "enum": ["PR_TITLE", "BLANK"]},
                   "policy": {"type": "string", "enum": ["all", "members_only"]},
                   "side": {"type": "string", "enum": ["LEFT", "RIGHT", "side"]},
                   "ids": {"type": "array", "items": {"type": "integer"}},
                   "level": {"type": "string", "enum": ["all", "2fa_off"]},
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

    /** Adds each key to a form that works, and expects a message with the form and the key. */
    private static void checkMisfits(String mapping, String form, String message, String keys) {
        Mapping.parse(mapping.replace("FORM, KEY", form));
        for (String key : keys.split(", ")) {
            String value = switch (key) {
                case "needsOptions", "pending", "upload", "elsewhere", "csv", "owner", "append", "emptyText" -> "true";
                case "params", "sends", "defaults" -> "{ a: b }";
                case "more" -> "{ a: { parts: { b: c } } }";
                case "nulls", "mistakes" -> "[a]";
                default -> "a";
            };
            assertThat(key,
                    assertThrows(IllegalStateException.class,
                            () -> Mapping.parse(mapping.replace("FORM", form).replace("KEY", key + ": " + value)))
                            .getMessage(),
                    equalTo(message + key + ". Remove it, or see the forms in docs/generator.md"));
        }
    }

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

    private static String problem(String mapping) {
        return assertThrows(mapping, IllegalStateException.class, () -> generate(mapping)).getMessage();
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
                + "    fields:\n" + fields
                + "enums:\n  GHLevel: { doc: \"A level.\", values: { LOW: \"Low.\", NOT_PLANNED: \"No.\" } }\n"
                + "  GHMark: { doc: \"x\", values: { HEART: \"x\", LONG_ONE: \"x\", MINUS_ONE: \"x\", PLUS_ONE: \"x\" } }\n")
                .get(file);
    }

    private static String uncovered(String yaml, List<String> oldApi) throws IOException {
        Mapping mapping = Mapping.parse(yaml);
        return new CodeGenerator(new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping)),
                mapping).uncovered(oldApi);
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

    /** GitHub removes some texts only if it gets an empty one. No number is empty. */
    @Test
    public void clearWithAnEmptyText() throws IOException {
        String start = "    operations: [things/create]\n    required: [name]\n    values:\n      ";
        String clear = ": { doc: \"Sets it.\", value: \"it\", clear: \"Removes it.\", emptyText: true }\n";
        String code = options(start + "note" + clear);
        assertThat(code, containsString("public GHThingOptions clearNote() {\nreturn put(\"note\", \"\");"));
        assertThat(assertThrows(IllegalStateException.class, () -> options(start + "size" + clear)).getMessage(),
                containsString("size is no text, so emptyText cannot remove it"));
    }

    /** The generator says it, so no text in the mapping can forget it. It comes before what null means. */
    @Test
    public void collectionGettersSayThatTheyCannotChange() throws IOException {
        String tail = " that cannot change, or null if GitHub did not send it";
        String code = flat(thing("      topics: " + DOC
                + "      parts: { doc: \"Gets it.\", returns: \"it\", type: map }\n" + "      id: " + DOC));
        assertThat(code, containsString(flat("@return it, in a list" + tail)));
        assertThat(code, containsString(flat("@return it, in a map" + tail)));
        assertThat(code, containsString(flat("@return it, or null if GitHub did not send it")));
        String twice = "      topics: { doc: \"Gets it.\", returns: \"it, in a list that cannot change\" }\n";
        assertThat(assertThrows(IllegalStateException.class, () -> thing(twice)).getMessage(),
                containsString("GHThing: the generator says that it cannot change, so leave that out of: it"));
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
            assertThat(path + " is out of date. Run the generator, see docs/generator.md",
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
        assertThat("uncovered.txt is out of date",
                read(CodeGenerator.UNCOVERED),
                equalTo(CodeGenerator.fromRepository().uncovered(Files.readAllLines(CodeGenerator.OLD_API))));
    }

    /** Some JSON names are not Java names. */
    @Test
    public void componentName() throws IOException {
        String code = thing("      \"+1\": { component: plusOne, doc: \"Gets it.\", returns: \"it\" }\n");
        assertThat(code, containsString("@JsonProperty(\"+1\") Integer plusOne"));
        assertThat(code, containsString("getPlusOne()"));
    }

    /**
     * GitHub describes some objects in two schemas, and one of them can have more. The mapping has to say which, so
     * that nobody takes the difference for a mistake.
     */
    @Test
    public void fieldOfOneSchema() throws IOException {
        String yaml = PERSON + "  GHThing:\n    doc: \"x\"\n    schemas: [person, thing]\n    record: ThingRecord\n"
                + "    fields: { FIELD: { doc: \"Gets it.\", returns: \"it\", onlyIn: [thing] } }\n";
        assertThat("the type comes from the schema that has it",
                generate(yaml.replace("FIELD", "size")).get("ThingRecord"),
                containsString("record ThingRecord(Long size)"));
        assertThat("a type of the mapping",
                generate(yaml.replace("FIELD", "owner")).get("GHThing"),
                containsString("value -> new GHPerson2(value)"));
        assertThat(problem(yaml.replace(", onlyIn: [thing]", "").replace("FIELD", "size")),
                containsString("GHThing: person has no field size"));
        assertThat(problem(yaml.replace("[thing] }", "[person] }").replace("FIELD", "size")),
                containsString("GHThing: person has no field size"));
        assertThat(problem(yaml.replace("[thing] }", "[detail] }").replace("FIELD", "size")),
                containsString("GHThing: size is onlyIn [detail], and the type has the schemas [person, thing]"));
        assertThat("both have it now",
                problem(yaml.replace("[person, thing]", "[nullable-person, person]")
                        .replace("[thing] }", "[person] }")
                        .replace("FIELD", "login")),
                containsString("GHThing: nullable-person has the field login too, so change onlyIn"));
    }

    /** A field without a text is in the record only. */
    @Test
    public void fieldWithoutDocHasNoGetter() throws IOException {
        String code = thing("      size: {}\n");
        assertThat(code, containsString("Long size"));
        assertThat(code, not(containsString("getSize")));
    }

    /** Every topic has its own mapping file. They can add to the same entry, but not decide the same value. */
    @Test
    public void filesFormOneMapping() {
        String issues = "references: { GHThing: { doc: A, nouns: { issues: { to: B } } } }";
        String labels = "references: { GHThing: { nouns: { labels: { to: C } } } }";
        assertThat(Mapping.parse(issues, labels).references().get("GHThing").nouns().keySet(),
                contains("issues", "labels"));
        assertThat(assertThrows(IllegalArgumentException.class, () -> Mapping.parse(issues, issues)).getMessage(),
                is("Two mapping files decide references.GHThing.doc"));
    }

    /** The generator would ignore a key that does not fit the others, so it stops and names both. */
    @Test
    public void keysThatDoNotFit() {
        String action = "references: { GHThing: { actions: { act: { FORM, KEY } } } }";
        String create = "collections: { GHThings: { create: { FORM, KEY } } }";
        String option = "options: { GHThingOptions: { values: { size: { FORM, KEY } } } }";
        String more = "options: { GHThingOptions: { values: { size: { more: { act: { FORM, KEY } } } } } }";
        String noun = "references: { GHThing: { nouns: { act: { FORM, KEY } } } }";
        String act = "GHThing.act: ";
        String object = "GHThingOptions.size: an object cannot have ";
        checkMisfits(action,
                "set: closed()",
                act + "an action with set cannot have ",
                "operation, mutation, expression, options, needsOptions, type, returns, emptyWhen, pending, params, sends, nulls, defaults, endpoint");
        checkMisfits(action,
                "expression: x, type: String",
                act + "an action with expression cannot have ",
                "mutation, options, needsOptions, sends, nulls, defaults, endpoint");
        checkMisfits(action,
                "mutation: x",
                act + "an action with mutation cannot have ",
                "operation, needsOptions, type, returns, emptyWhen, pending, params, nulls, defaults, endpoint");
        checkMisfits(action,
                "operation: x, type: GHX, pending: true",
                act + "an action with pending cannot have ",
                "options, needsOptions, emptyWhen, params, sends, nulls, defaults, endpoint");
        checkMisfits(action,
                "operation: x, type: boolean",
                act + "an action with type boolean cannot have ",
                "options, needsOptions, emptyWhen, sends, nulls, defaults");
        checkMisfits(action, "operation: x", act + "an action without type cannot have ", "emptyWhen");
        checkMisfits(action, "operation: x", act + "an action without options cannot have ", "needsOptions, defaults");

        checkMisfits(create,
                "type: GHX, pending: GHY",
                "GHThings.create: pending cannot have ",
                "key, upload, emptyWhen");
        checkMisfits(create, "key: x, type: GHX", "GHThings.create: key cannot have ", "upload, elsewhere");
        checkMisfits(create, "operation: x", "GHThings.create: a verb without key cannot have ", "keyDoc");
        checkMisfits(create,
                "operation: x",
                "GHThings.create: a verb without type cannot have ",
                "returns, emptyWhen, pending");

        for (String form : List.of("map: true, parts: { key: x }", "parts: { x: y }", "options: GHX")) {
            checkMisfits(option, form, object, "value, type, enum, csv, owner, expression, clear, emptyText");
        }
        checkMisfits(option,
                "map: true, parts: { key: x }",
                "GHThingOptions.size: map cannot have ",
                "append, optional, sends, nulls, options");
        checkMisfits(option, "options: GHX", "GHThingOptions.size: an object without map cannot have ", "param");
        checkMisfits(option, "options: GHX, parts: { x: y }", "GHThingOptions.size: parts cannot have ", "defaults");
        checkMisfits(option,
                "value: x",
                "GHThingOptions.size: a value without parts cannot have ",
                "append, optional, sends, nulls");
        checkMisfits(option, "value: x", "GHThingOptions.size: a value without options cannot have ", "defaults");
        checkMisfits(option, "value: x", "GHThingOptions.size: a value without enum cannot have ", "mistakes");
        checkMisfits(option, "value: x, enum: X", "GHThingOptions.size: enum cannot have ", "type");
        checkMisfits(option, "value: x, csv: true", "GHThingOptions.size: csv cannot have ", "type");
        checkMisfits(option, "value: x", "GHThingOptions.size: a value without clear cannot have ", "emptyText");
        checkMisfits(option,
                "value: x, clear: x, emptyText: true",
                "GHThingOptions.size: emptyText cannot have ",
                "type, enum, csv, expression");
        checkMisfits(more, "parts: { x: y }", "GHThingOptions.act: a value in more cannot have ", "name, more");
        checkMisfits(more, "value: x", "GHThingOptions.act: a value without parts cannot have ", "sends");

        checkMisfits(noun, "to: GHX, key: long id", act + "a noun with key cannot have ", "params");
    }

    /** GitHub does not say which numbers can be larger than an int. */
    @Test
    public void largeNumbers() throws IOException {
        String code = thing("      size: { doc: \"Gets it.\", returns: \"it\", type: Long }\n");
        assertThat(code, containsString("record ThingRecord(Long size)"));
        assertThat(code, containsString("public Long getSize()"));
    }

    /** An enum in a list is converted item by item. */
    @Test
    public void listOfEnums() throws IOException {
        String field = "      levels: { doc: \"Gets them.\", returns: \"them\", enum: GHLevel }\n";
        String code = generate(
                "types:\n  GHThing:\n    doc: \"x\"\n    schemas: [thing]\n    record: ThingRecord\n    fields:\n"
                        + field
                        + "enums:\n  GHLevel: { doc: \"x\", values: { LOW: \"x\", HIGH: \"x\", UNKNOWN: \"x\" } }\n")
                .get("GHThing");
        assertThat(code, containsString("public List<GHLevel> getLevels()"));
        assertThat(code,
                containsString("GHReference.map(data.levels(), value -> EnumText.parse(value, GHLevel.UNKNOWN))"));
        assertThat(code, containsString("public List<String> getLevelsString() {\nreturn data.levels();\n}"));
        String marks = "      marks: { doc: \"Gets them.\", returns: \"them\", enum: GHMark }\n";
        assertThat("some values have another spelling than their constants",
                generate(
                        "types:\n  GHThing:\n    doc: \"x\"\n    schemas: [thing]\n    record: ThingRecord\n    fields:\n"
                                + marks
                                + "enums:\n  GHMark: { doc: \"x\", values: { PLUS_ONE: \"x\", TEAM_LEAD: \"x\", UNKNOWN: \"x\" } }\n")
                        .get("GHThing"),
                containsString("GHReference.map(GHReference.map(data.marks(), value -> Map.of(\"+1\", \"PLUS_ONE\", "
                        + "\"TeamLead\", \"TEAM_LEAD\").getOrDefault(value, value)), value -> EnumText"));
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

    /** Some objects have names that change, such as the permissions of an app. */
    @Test
    public void mapFields() throws IOException {
        String field = "      detail: { doc: \"Gets it.\", returns: \"it\", type: map }\n";
        assertThat(thing(field), containsString("public Map<String, String> getDetail()"));
        assertThat(thing(field, "ThingRecord"),
                allOf(containsString("record ThingRecord(Map<String, String> detail)"),
                        containsString("detail = detail == null ? null : Collections.unmodifiableMap(detail);")));
    }

    /** A value that GitHub added to an enum stops the generator */
    @Test
    public void missingEnumValueFails() {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      state: { doc: \"Gets it.\", returns: \"it\", enum: GHLevel }\n"))
                        .getMessage(),
                containsString("GHLevel has no value for open"));
    }

    /** GitHub defines some enums by name. */
    @Test
    public void namedEnumIsChecked() {
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      level: { doc: \"Gets it.\", returns: \"it\", enum: GHLevel }\n"))
                        .getMessage(),
                containsString("GHLevel has no value for HIGH"));
    }

    /** A getter can reach into a nested object, and a missing object gives null. */
    @Test
    public void nestedFields() throws IOException {
        String code = thing("      detail:\n        record: Detail\n        recordDoc: \"Details.\"\n        fields:\n"
                + "          note: " + DOC);
        assertThat(code, containsString("record Detail(String note)"));
        assertThat(code, containsString("return GHReference.get(data.detail(), ThingRecord.Detail::note);"));
    }

    /** GitHub writes some ids as text. An id is a number everywhere else. */
    @Test
    public void numberAsText() throws IOException {
        assertThat(thing("      number: { doc: \"Gets it.\", returns: \"it\", type: Long }\n"),
                allOf(containsString("record ThingRecord(Long number)"), containsString("public Long getNumber()")));
    }

    /** Some values are no names in Java, and the constants for them have other names. */
    @Test
    public void oddEnumValues() throws IOException {
        String field = "{ doc: \"Gets it.\", returns: \"it\", enum: GHMark }\n";
        String code = thing("      reaction: " + field, "GHThing");
        assertThat(code.replaceAll("\\s+", " "),
                containsString("EnumText.parse(GHReference.get(data.reaction(), "
                        + "value -> Map.of(\"+1\", \"PLUS_ONE\", \"-1\", \"MINUS_ONE\", \"long-one\", \"LONG_ONE\")"
                        + ".getOrDefault(value, value)), GHMark.UNKNOWN)"));
        assertThat("the text is what GitHub sent",
                code,
                containsString("public String getReactionString() {\nreturn data.reaction();\n}"));
        assertThat(code,
                allOf(containsString("Gets it. It is {@code UNKNOWN} for a value that this version does not know, and "
                        + "{@link #getReactionString()} has the text."),
                        containsString("Gets the text that GitHub sent for {@link #getReaction()}.")));
    }

    /** A field that we leave out needs a reason, and a reason needs a field. */
    @Test
    public void omittedFields() throws IOException {
        String mapping = PERSON + "  GHThing:\n    doc: \"x\"\n    schemas: [thing]\n    record: ThingRecord\n"
                + "    fields: { detail: { record: Detail, recordDoc: \"x\", fields: { note: {} } } }\nomitted:\n"
                + "  \"*e*\": \"Has an e.\"\n  GHThing.id: \"Not needed.\"\n";
        assertThat(unmapped(mapping),
                equalTo("GHThing: +1\nGHThing: has_wiki\nGHThing: html_url\nGHThing: icon_url\nGHThing: marks\nGHThing: parts\nGHThing: payload\nGHThing: topics\nGHThing: total\n"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> unmapped(mapping + "  GHThing.idd: \"x\"\n"))
                        .getMessage(),
                containsString("omitted: no field matches GHThing.idd"));
    }

    /** An object can have keys that nobody knows in advance, or a shape that depends on something else. */
    @Test
    public void openObjects() throws IOException {
        String code = thing("      parts: { doc: \"Gets them.\", returns: \"them\", type: GHPerson2 }\n"
                + "      payload: { doc: \"Gets it.\", returns: \"it\", type: JSON }\n");
        assertThat(code, containsString("record ThingRecord(Map<String, PersonRecord> parts, Object payload)"));
        assertThat(code, containsString("parts = parts == null ? null : Collections.unmodifiableMap(parts);"));
        assertThat(code, containsString("public Map<String, GHPerson2> getParts()"));
        assertThat(code, containsString("return GHReference.mapValues(data.parts(), value -> new GHPerson2(value));"));
        assertThat(code, containsString("public String getPayload()"));
        assertThat(code, containsString("return GHReference.toJson(data.payload());"));
        assertThat(
                generate("types:\n  GHPart: { doc: \"x\", schemas: [thing/parts], record: PartRecord, fields: { note: "
                        + DOC.strip() + " } }\n").get("GHPart"),
                containsString("public String getNote()"));
    }

    /**
     * GitHub describes a few things only for another product. The mapping says which, so that nothing comes from there
     * by accident.
     */
    @Test
    public void operationsOfAnotherDescription() throws IOException {
        String mapping = """
                types:
                  GHGroup: { doc: "x", schemas: [group], record: GroupRecord, fields: { name: { doc: "Gets it.", returns: "it" } } }
                  GHStaff: { doc: "x", answer: staff/get, record: StaffRecord, recordDoc: "x",
                    fields: { boss: { record: Boss, recordDoc: "x", fields: { name: { doc: "Gets it.", returns: "it" } } } } }
                references:
                  GHGroupReference: { doc: "x", noun: group, type: GHGroup, read: groups/get }
                """;
        String marks = "descriptions: { group: ghec, groups/get: ghec, staff/get: ghec }\n";
        JsonNode main = new ObjectMapper().readTree(DESCRIPTION);
        Map<String, JsonNode> others = Map.of("ghec", new ObjectMapper().readTree("""
                {"components": {"schemas": {
                  "group": {"properties": {"name": {"$ref": "#/components/schemas/word"}}},
                  "word": {"type": "string"},
                  "boss": {"properties": {"name": {"type": "string"}}}}},
                 "paths": {
                  "/groups/{id}": {"get": {"operationId": "groups/get", "responses": {"200": {"content":
                    {"application/json": {"schema": {"$ref": "#/components/schemas/group"}}}}}}},
                  "/staff": {"get": {"operationId": "staff/get", "responses": {"200": {"content":
                    {"application/json": {"schema": {"properties":
                      {"boss": {"$ref": "#/components/schemas/boss"}}}}}}}}}}}"""));
        Mapping marked = Mapping.parse(mapping + marks);
        Map<String, String> files = new CodeGenerator(new OpenApi(OpenApi.extract(main, others, marked)), marked)
                .generate();
        assertThat(files.get("GroupRecord"), containsString("record GroupRecord(String name)"));
        assertThat(files.get("GHGroupReference"), containsString("public GHGroup read()"));
        assertThat(files.get("StaffRecord"), containsString("record Boss(String name)"));

        Map<String, String> mistakes = Map.of(mapping,
                "GitHub has no schema group",
                mapping + marks.replace("group: ghec", "group: ghes"),
                "group is in the description ghes. Pass its path too",
                mapping + marks.replace("{ ", "{ things/list: ghec, "),
                "descriptions: things/list is in the first description too",
                mapping + marks.replace("{ ", "{ thing: ghec, "),
                "descriptions: thing is in the first description too",
                mapping + marks.replace("{ ", "{ word: ghec, "),
                "descriptions: the mapping does not use word");
        mistakes.forEach(
                (wrong, message) -> assertThat(
                        assertThrows(IllegalStateException.class,
                                () -> OpenApi.extract(main, others, Mapping.parse(wrong))).getMessage(),
                        equalTo(message)));
    }

    /** Setters take their types from the operation. */
    @Test
    public void options() throws IOException {
        String code = options("    operations: [things/create]\n    required: [name]\n    values:\n"
                + "      note: { doc: \"Sets it.\", value: \"it\", clear: \"Removes it.\" }\n"
                + "      size: { doc: \"Sets it.\", value: \"it\" }\n"
                + "      ids: { doc: \"Sets them.\", value: \"them\" }\n"
                + "      tags: { doc: \"Sets them.\", value: \"them\" }\n");
        assertThat(code, containsString("ids(long... ids)"));
        assertThat(code, containsString("return put(\"ids\", LongStream.of(ids).boxed().toList());"));
        assertThat(code, containsString("public GHThingOptions note(String note)"));
        assertThat(code, containsString("return clear(\"note\");"));
        assertThat(code, containsString("public GHThingOptions size(long size)"));
        assertThat(code, containsString("tags(String... tags)"));
        assertThat(code, containsString("return put(\"tags\", List.of(tags));"));
        assertThat("the text can be removed",
                code,
                containsString("notNull(note, \"note\", \"note\", \"clearNote\");"));
        assertThat(code, containsString("notNull(tags, \"tags\", \"tags\");"));
        assertThat("a primitive is never null", code, not(containsString("notNull(size")));
    }

    /**
     * GitHub spells enum values in several ways, and ids are long. A variant of the body can repeat a value with fewer
     * choices, and the body itself has all of them.
     */
    @Test
    public void optionSpellings() throws IOException {
        String code = options("    operations: [things/create]\n    required: [name]\n    enums:\n"
                + "      Level: { doc: \"x\", values: { ALL: \"x\", TWO_FACTOR_OFF: \"x\" } }\n"
                + "      Policy: { doc: \"x\", values: { ALL: \"x\", MEMBERS_ONLY: \"x\" } }\n"
                + "      Title: { doc: \"x\", values: { BLANK: \"x\", PR_TITLE: \"x\" } }\n    values:\n"
                + "      number: { doc: \"x\", value: \"x\", type: int }\n"
                + "      level: { doc: \"x\", value: \"x\", enum: Level }\n"
                + "      policy: { doc: \"x\", value: \"x\", enum: Policy }\n"
                + "      team_id: { doc: \"x\", value: \"x\" }\n"
                + "      title: { doc: \"x\", value: \"x\", enum: Title }\n");
        assertThat(code, containsString("number(int number)"));
        assertThat(code,
                containsString("put(\"level\", level == Level.TWO_FACTOR_OFF ? \"2fa_off\" : toSnakeCase(level))"));
        assertThat(code, containsString("put(\"policy\", toSnakeCase(policy))"));
        assertThat(code, containsString("teamId(long teamId)"));
        assertThat(code, containsString("put(\"title\", toUpperCase(title))"));
    }

    /** GitHub's description lists a value that GitHub does not mean. The mapping has to follow when that is fixed. */
    @Test
    public void optionWithMistake() throws IOException {
        String body = "    operations: [things/create]\n    required: [name]\n    enums:\n"
                + "      Side: { doc: \"x\", values: { LEFT: \"x\", RIGHT: \"x\" } }\n    values:\n"
                + "      side: { doc: \"x\", value: \"x\", enum: Side, mistakes: [side] }\n";
        assertThat(options(body), containsString("put(\"side\", toUpperCase(side))"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> options(body.replace("[side]", "[none]"))).getMessage(),
                containsString("side accepts only [LEFT, RIGHT, side], so remove the mistakes from the mapping"));
        assertThat(
                assertThrows(IllegalStateException.class, () -> options(body.replace(", mistakes: [side]", "")))
                        .getMessage(),
                containsString("Side has no value for side"));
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
                allOf(containsString("package org.kohsuke.github.v2.internal.records;"),
                        containsString("public record ThingRecord("),
                        containsString("public record Detail("),
                        not(containsString("import org.kohsuke"))));
        assertThat(thing(detail + owner, "GHThing"),
                allOf(containsString("package org.kohsuke.github.v2;"),
                        containsString("import org.kohsuke.github.v2.internal.records.ThingRecord;"),
                        not(containsString("import org.kohsuke.github.v2.internal.records.PersonRecord;"))));
    }

    /** GitHub sends some objects as a list of values. The mapping has their names, in order. */
    @Test
    public void rows() throws IOException {
        String yaml = "types:\n  GHWeek:\n    doc: \"x\"\n    schemas: [week]\n    record: WeekRecord\n    row: true\n"
                + "    fields:\n      week: { doc: \"Gets it.\", returns: \"it\", type: Instant }\n      added: " + DOC;
        assertThat(generate(yaml).get("WeekRecord"),
                containsString("@JsonFormat(shape = JsonFormat.Shape.ARRAY)\n"
                        + "@JsonPropertyOrder({\"week\", \"added\"})\npublic record WeekRecord(Instant week, Integer added)"));
        assertThat(generate(yaml).get("GHWeek"), containsString("public Integer getAdded()"));
        assertThat(unmapped(yaml), is(""));
        assertThat(
                assertThrows(IllegalStateException.class, () -> generate(yaml.replace("[week]", "[person]")))
                        .getMessage(),
                containsString("GitHub has no schema person with rows of values"));
    }

    /** GitHub describes some objects in two parts, without a name for the whole. */
    @Test
    public void schemasInTwoParts() throws IOException {
        String yaml = "types:\n  GHThing:\n    doc: \"x\"\n    schemas: [person+detail]\n    record: ThingRecord\n"
                + "    fields: { login: " + DOC.strip() + ", note: " + DOC.strip() + " }\n";
        assertThat(generate(yaml).get("ThingRecord"),
                containsString("/** The fields of GitHub's {@code person} and {@code detail} schemas. */"));
        assertThat(generate(yaml).get("ThingRecord"), containsString("record ThingRecord(String login, String note)"));
        assertThat(unmapped(yaml), equalTo("GHThing: extra\n"));
        assertThat("a nested object in one of them",
                generate("types:\n  GHThing:\n    doc: \"x\"\n    schemas: [person+thing]\n    record: ThingRecord\n"
                        + "    fields: { detail: { record: Detail, recordDoc: \"x\", fields: { note: " + DOC.strip()
                        + " } } }\n").get("ThingRecord"),
                containsString("record Detail(String note)"));
    }

    /** A record prints its values, and a token must not end up in logs. */
    @Test
    public void secretsAreNotPrinted() throws IOException {
        String secret = "      secret: { doc: \"Gets it.\", returns: \"it\", secret: true }\n      size: {}\n";
        assertThat(thing(secret, "ThingRecord").replaceAll("\\s+", " "),
                containsString("public String toString() { return \"ThingRecord(secret)\"; }"));
        assertThat(thing("      size: {}\n", "ThingRecord"), not(containsString("toString")));
        String nested = "      detail: { record: Detail, recordDoc: \"x\", fields: { note: { secret: true } } }\n";
        assertThat(assertThrows(IllegalStateException.class, () -> thing(nested)).getMessage(),
                containsString("GHThing: Detail cannot hold a secret"));
    }

    /**
     * An operation of the old API can need no mapping. That takes a reason, and the reason goes when a mapping comes.
     */
    @Test
    public void settledOperations() throws IOException {
        String mapping = "options: { GHThingOptions: { doc: x, operations: [things/list] } }\n";
        List<String> old = List.of("things/list,a", "things/get,a", "things/old,b");
        assertThat(uncovered(mapping, old), equalTo("a: things/get\nb: things/old\n"));
        assertThat(uncovered(mapping + "settled: { things/old: \"GitHub closed it.\" }", old),
                equalTo("a: things/get\n"));
        for (String wrong : List.of("things/list", "things/other")) {
            assertThat(
                    assertThrows(IllegalStateException.class,
                            () -> uncovered(mapping + "settled: { " + wrong + ": \"x\" }", old)).getMessage(),
                    equalTo("settled: " + wrong + " is no operation that the old API has and the mapping lacks"));
        }
    }

    /** GitHub writes some booleans as the texts 1 and 0. */
    @Test
    public void textAsBoolean() throws IOException {
        String code = thing("      secret: { doc: \"Tells it.\", returns: \"it\", type: Boolean }\n");
        assertThat(code, containsString("String secret"));
        assertThat(code,
                containsString("public Boolean isSecret() {\nreturn GHReference.get(data.secret(), \"1\"::equals);"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      size: { doc: \"x\", returns: \"it\", type: Boolean }\n")).getMessage(),
                containsString("GHThing: size is no text, so it cannot have the type Boolean"));
    }

    /** GitHub leaves out the format of some times, and the generator puts the null case behind the text. */
    @Test
    public void timeWithoutFormatNeedsType() throws IOException {
        assertThat(assertThrows(IllegalStateException.class, () -> thing("      made_up_at: " + DOC)).getMessage(),
                containsString("GHThing: made_up_at has no format, so it needs type Instant or String"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> thing("      icon_url: { doc: \"x\", returns: \"it. Or not\", type: URI }\n"))
                        .getMessage(),
                containsString("the text about null has to fit behind this: it. Or not"));
    }

    /** Types come from the description, and every one can hold null. */
    @Test
    public void typesComeFromTheDescription() throws IOException {
        String code = thing("      id: " + DOC + "      size: " + DOC + "      total: " + DOC + "      private: " + DOC
                + "      made_at: " + DOC + "      html_url: " + DOC + "      topics: " + DOC + "      owner: " + DOC);
        assertThat(code,
                containsString("record ThingRecord(Long id, Long size, Long total, "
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
