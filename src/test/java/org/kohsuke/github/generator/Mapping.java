package org.kohsuke.github.generator;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * What GitHub's description does not say. Unknown keys are errors, so that a typing mistake does not go unnoticed.
 */
record Mapping(
    Map<String, String> temporaryNames,
    Map<String, EnumSpec> enums,
    Map<String, Map<String, Field>> groups,
    Map<String, Type> types,
    Map<String, Options> options,
    Map<String, Reference> references,
    Map<String, Collection> collections,
    Map<String, String> omitted) {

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
        references = orEmpty(references);
        collections = orEmpty(collections);
        omitted = orEmpty(omitted);
    }

    /** An enum. An external one is written by hand, and the generator only checks its values. */
    record EnumSpec(
        String doc,
        boolean external,
        Map<String, String> values) {
    }

    /**
     * One field. Without a doc it is in the record and has no getter. A field with a record of its own has nested
     * fields, and their getters go on the outer type. A wrapped object can need an address from its outer type.
     */
    record Field(
        String name,
        String doc,
        String returns,
        String nullWhen,
        String type,
        @JsonProperty("enum") String enumName,
        String record,
        String recordDoc,
        Field present,
        String component,
        String address,
        Map<String, Field> fields) {

        String returnText() {
            return returns + ", or null if " + (nullWhen == null ? "GitHub did not send it" : nullWhen);
        }
    }

    /**
     * One data type and its record. It extends a reference or a summary, or it is a part of another object. Its actions
     * are the verbs that need its data, which a reference does not have. It wraps another type if GitHub sends the
     * fields of both in one object.
     */
    record Type(
        String doc,
        List<String> schemas,
        String record,
        String recordDoc,
        String reference,
        String summary,
        String address,
        @JsonProperty("implements") String implemented,
        List<String> groups,
        Map<String, Field> fields,
        Map<String, Field> wraps,
        Subtypes subtypes,
        Event event,
        Map<String, Action> actions) {
        Type {
            wraps = orEmpty(wraps);
            actions = orEmpty(actions);
            groups = orEmpty(groups);
            fields = orEmpty(fields);
        }

        boolean isPart() {
            return reference == null && summary == null;
        }
    }

    /** What a webhook payload is for: the name of the event, and a text for each of its actions. */
    record Event(
        String name,
        Map<String, String> actions) {
    }

    /**
     * The types that a list can hold, by the values of the property that tells them apart. The other type is for values
     * that nobody listed, because GitHub adds some without notice.
     */
    record Subtypes(
        String property,
        String other,
        Map<String, List<String>> types) {
    }

    /**
     * The options of one or more operations. Required values are parameters of the method, not options. With a path,
     * they are an object inside the body.
     */
    record Options(
        String doc,
        List<String> operations,
        List<String> required,
        Map<String, EnumSpec> enums,
        Map<String, Value> values,
        List<String> path) {
        Options {
            path = orEmpty(path);
            required = orEmpty(required);
            enums = orEmpty(enums);
            values = orEmpty(values);
        }
    }

    /**
     * One option. An option can have options of its own, with defaults for what GitHub requires in there. An option
     * that appends adds one object to a list, and has a second method without its optional part. A map option takes a
     * key and a value, and collects them in an object. An option with parts takes several values at once, and sends
     * them as an object.
     */
    record Value(
        String name,
        String doc,
        String param,
        String value,
        @JsonProperty("enum") String enumName,
        boolean csv,
        boolean owner,
        String type,
        String clear,
        boolean map,
        Map<String, String> parts,
        boolean append,
        String optional,
        String options,
        Map<String, String> defaults) {
        Value {
            defaults = orEmpty(defaults);
            parts = orEmpty(parts);
        }
    }

    /**
     * The address of one object, with the verbs for it. The operation that reads it gives its path. Some objects have
     * none: GitHub only tells whether they exist, or sends them in lists alone.
     */
    record Reference(
        String doc,
        String noun,
        String type,
        String read,
        Raw raw,
        String exists,
        String update,
        String updateOptions,
        String delete,
        Map<String, Noun> nouns,
        Map<String, Action> actions) {
        Reference {
            nouns = orEmpty(nouns);
            actions = orEmpty(actions);
        }

        /** The operation that gives the path. */
        String reader() {
            return Stream.of(read, raw == null ? null : raw.operation(), exists, update)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElseThrow();
        }
    }

    /** How to read the bytes. Some addresses need a media type for that, and others have nothing else. */
    record Raw(
        String operation,
        String accept,
        String doc) {
    }

    /**
     * A way from one object to another. The generator derives the address from both paths, unless the mapping gives the
     * endpoint. A key is a type and a name. The name is for a second noun with the same name and another type of key.
     */
    record Noun(
        String to,
        String doc,
        String key,
        String value,
        String endpoint,
        String name) {
    }

    /**
     * A named action: a fixed update, or an operation of its own. An action without a type returns nothing. Params are
     * required values of the caller, and sends are values that the library adds, as Java expressions. Nulls are values
     * that GitHub requires, so the library sends null if the caller leaves them out. An action with an expression sends
     * nothing.
     */
    record Action(
        String doc,
        String set,
        String operation,
        String options,
        String type,
        String returns,
        String emptyWhen,
        Map<String, String> params,
        Map<String, String> sends,
        List<String> nulls,
        String expression) {
        Action {
            nulls = orEmpty(nulls);
            params = orEmpty(params);
            sends = orEmpty(sends);
        }
    }

    /** Many objects, with the verbs to list, create, add and remove. */
    record Collection(
        String doc,
        String noun,
        String item,
        ListVerb list,
        Create create,
        Change add,
        Change remove,
        Map<String, Noun> nouns) {
        Collection {
            nouns = orEmpty(nouns);
        }
    }

    /**
     * How to list. A search has required values, and GitHub gives its items a schema of their own although they are the
     * same objects. {@code total} says whether GitHub links to the last page, which its description does not tell.
     */
    record ListVerb(
        String operation,
        String options,
        String doc,
        Map<String, String> params,
        String schema,
        Boolean total) {
        ListVerb {
            params = orEmpty(params);
        }
    }

    /**
     * How to create. With a key, the caller chooses the address of the new object. An upload sends a file in place of
     * JSON. The verb is create, unless the mapping gives another one with its texts.
     */
    record Create(
        String operation,
        String noun,
        String type,
        String options,
        String key,
        boolean upload,
        Map<String, String> params,
        String verb,
        String doc,
        String returns,
        String emptyWhen,
        String keyDoc) {
        Create {
            params = orEmpty(params);
            verb = verb == null ? "create" : verb;
        }
    }

    /** How to add or remove by name. */
    record Change(
        String operation,
        String doc,
        String key,
        String param,
        String value) {
    }
}
