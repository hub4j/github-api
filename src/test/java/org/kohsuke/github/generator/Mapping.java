package org.kohsuke.github.generator;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

/**
 * What GitHub's description does not say. Unknown keys are errors, so that a typing mistake does not go unnoticed.
 */
record Mapping(Map<String, String> temporaryNames, Map<String, EnumSpec> enums, Map<String, Map<String, Field>> groups,
        Map<String, Type> types, Map<String, Options> options, Map<String, String> omitted) {

    static Mapping parse(String yaml) {
        return new ObjectMapper().convertValue(new Yaml().load(yaml), Mapping.class);
    }

    private static <T> Map<String, T> orEmpty(Map<String, T> map) {
        return map == null ? Map.of() : map;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    Mapping {
        temporaryNames = orEmpty(temporaryNames);
        enums = orEmpty(enums);
        groups = orEmpty(groups);
        types = orEmpty(types);
        options = orEmpty(options);
        omitted = orEmpty(omitted);
    }

    /** An enum. An external one is written by hand, and the generator only checks its values. */
    record EnumSpec(String doc, boolean external, Map<String, String> values) {
    }

    /**
     * One field. Without a doc it is in the record and has no getter. A field with a record of its own has nested
     * fields, and their getters go on the outer type.
     */
    record Field(String name, String doc, String returns, String nullWhen, String type,
            @JsonProperty("enum") String enumName, String record, String recordDoc, Field present, String component,
            Map<String, Field> fields) {

        String returnText() {
            return returns + ", or null if " + (nullWhen == null ? "GitHub did not send it" : nullWhen);
        }
    }

    /** One data type and its record. It extends a reference or a summary, or it is a part of another object. */
    record Type(String doc, List<String> schemas, String record, String recordDoc, String reference, String summary,
            String address, @JsonProperty("implements") String implemented, List<String> groups,
            Map<String, Field> fields) {
        Type {
            groups = orEmpty(groups);
            fields = orEmpty(fields);
        }

        boolean isPart() {
            return reference == null && summary == null;
        }
    }

    /** The options of one or more operations. Required values are parameters of the method, not options. */
    record Options(String doc, List<String> operations, List<String> required, Map<String, EnumSpec> enums,
            Map<String, Value> values) {
        Options {
            required = orEmpty(required);
            enums = orEmpty(enums);
            values = orEmpty(values);
        }
    }

    /** One option. */
    record Value(String name, String doc, String param, String value, @JsonProperty("enum") String enumName,
            boolean csv, String type, String clear) {
    }
}
