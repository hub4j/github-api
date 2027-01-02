package org.kohsuke.github.generator;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What GitHub's description does not say. Unknown keys are errors, so that a typing mistake does not go unnoticed.
 * Descriptions name another description of GitHub for the operations and schemas that the first one lacks. The
 * generator cannot check {@code droppedFromExamples}, because GitHub does not describe those keys for the type. The
 * test that replays GitHub's examples does.
 */
record Mapping(
    Map<String, EnumSpec> enums,
    Map<String, Map<String, Field>> groups,
    Map<String, Type> types,
    Map<String, Options> options,
    Map<String, Reference> references,
    Map<String, Collection> collections,
    Map<String, String> omitted,
    Map<String, String> droppedFromExamples,
    Map<String, String> settled,
    Map<String, String> descriptions) {

    /** Puts one file into the others. Two files can add to the same entry, but only one can decide a value. */
    private static void merge(String path, Map<String, Object> all, Map<String, Object> added) {
        added.forEach((key, value) -> {
            Object present = all.get(key);
            if (present instanceof Map<?, ?> && value instanceof Map<?, ?>) {
                merge(path + key + ".", asMap(present), asMap(value));
            } else if (all.containsKey(key)) {
                throw new IllegalArgumentException("Two mapping files decide " + path + key);
            } else {
                all.put(key, value);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    /** Reads one mapping from the text of one or more files. */
    static Mapping parse(String... files) {
        Map<String, Object> all = new LinkedHashMap<>();
        for (String file : files) {
            merge("", all, new Yaml().load(file));
        }
        Mapping mapping = new ObjectMapper().convertValue(all, Mapping.class);
        mapping.check();
        return mapping;
    }

    /** Reads every file of a directory, in the order of their names. */
    static Mapping read(Path directory) throws IOException {
        List<String> texts = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.sorted().toList()) {
                texts.add(Files.readString(file));
            }
        }
        return parse(texts.toArray(String[]::new));
    }

    private static <T> Map<String, T> orEmpty(Map<String, T> map) {
        return map == null ? Map.of() : map;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** Stops if one of the keys, with spaces between, is there, because the generator would ignore it in this form. */
    private static void reject(String form, Record spec, String keys) {
        Map<?, ?> present = new ObjectMapper().convertValue(spec, Map.class);
        for (String key : keys.split(" ")) {
            if (!Set.of("null", "false", "{}", "[]").contains(String.valueOf(present.get(key)))) {
                throw new IllegalStateException(
                        form + " cannot have " + key + ". Remove it, or see the forms in docs/generator.md");
            }
        }
    }

    Mapping {
        enums = orEmpty(enums);
        groups = orEmpty(groups);
        types = orEmpty(types);
        options = orEmpty(options);
        references = orEmpty(references);
        collections = orEmpty(collections);
        omitted = orEmpty(omitted);
        droppedFromExamples = orEmpty(droppedFromExamples);
        settled = orEmpty(settled);
        descriptions = orEmpty(descriptions);
    }

    /** Stops if keys do not fit together. */
    private void check() {
        types.forEach((name, type) -> type.actions().forEach((key, action) -> action.check(name + "." + key + ": ")));
        references.forEach((name, reference) -> {
            reference.nouns().forEach((key, noun) -> noun.check(name + "." + key + ": "));
            reference.actions().forEach((key, action) -> action.check(name + "." + key + ": "));
        });
        collections.forEach((name, collection) -> {
            collection.nouns().forEach((key, noun) -> noun.check(name + "." + key + ": "));
            collection.actions().forEach((key, action) -> action.check(name + "." + key + ": "));
            if (collection.create() != null) {
                collection.create().check(name + "." + collection.create().verb() + ": ");
            }
        });
        options.forEach((name, spec) -> spec.values().forEach((key, value) -> {
            value.check(name + "." + key + ": ");
            value.more().forEach((method, other) -> {
                reject(name + "." + method + ": a value in more", other, "name more");
                other.check(name + "." + method + ": ");
            });
        }));
    }

    /** An enum with a text for each value. */
    record EnumSpec(
        String doc,
        Map<String, String> values) {
    }

    /**
     * One field. Without a doc it is in the record and has no getter. A field with a record of its own has nested
     * fields, and their getters go on the outer type. A wrapped object can need an address from its outer type, and is
     * null without a field that every such object has. A record does not print a secret. Every schema of the type has
     * the field, unless {@code onlyIn} names those that do.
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
        String nullWithout,
        boolean secret,
        List<String> onlyIn,
        Map<String, Field> fields) {
        Field {
            onlyIn = orEmpty(onlyIn);
        }

        String returnText() {
            return returnText("");
        }

        /** Puts more about the value before the text about null. */
        String returnText(String more) {
            return returns + more + nullText();
        }

        String nullText() {
            return ", or null if " + (nullWhen == null ? "GitHub did not send it" : nullWhen);
        }
    }

    /**
     * One data type and its record. It extends a reference or a summary, or it is a part of another object. Its actions
     * are the verbs that need its data, which a reference does not have. It wraps another type if GitHub sends the
     * fields of both in one object. If GitHub gives an answer no schema with a name, the type has the operation as its
     * answer. GitHub sends a row as a list of values, in the order of the fields.
     */
    record Type(
        String doc,
        List<String> schemas,
        String answer,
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
        boolean row,
        Map<String, Action> actions) {
        Type {
            schemas = answer == null ? schemas : List.of("answer of " + answer.replace('/', ':'));
            wraps = orEmpty(wraps);
            actions = orEmpty(actions);
            groups = orEmpty(groups);
            fields = orEmpty(fields);
        }

        boolean isPart() {
            return reference == null && summary == null;
        }
    }

    /** What a webhook payload is for: the name of the event, and a text for each of its actions if it has some. */
    record Event(
        String name,
        Map<String, String> actions) {
        Event {
            actions = orEmpty(actions);
        }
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
     * they are an object inside the body. A value can also name the object that it goes into, as in {@code config.url}.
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

        /** Tells whether the caller or a parameter sets a value, or something inside it. */
        boolean has(String name) {
            return Stream.concat(required.stream(), values.keySet().stream())
                    .anyMatch(key -> key.equals(name) || key.startsWith(name + "."));
        }
    }

    /**
     * One option. An option can have options of its own, with defaults for what GitHub requires in there. What GitHub
     * requires can also be parts, which the caller gives as parameters before the options. An option that appends adds
     * one object to a list, and has a second method without its optional part. A map option takes a key and a value,
     * and collects them in an object. An option with parts takes several values at once, and sends them as an object.
     * An expression says in Java what to send for the value that the caller gives. {@code more} has other methods for
     * the same value, by name. Mistakes are values of an enum that GitHub's description lists and GitHub does not mean.
     * With parts, sends are values that the library adds to the object, as Java expressions, and nulls are values that
     * it sends as null. Clear has the text for a method that removes the value: it sends null, or an empty text for the
     * fields where GitHub does not accept null.
     */
    record Value(
        String name,
        String doc,
        String param,
        String value,
        @JsonProperty("enum") String enumName,
        List<String> mistakes,
        boolean csv,
        boolean owner,
        String type,
        String clear,
        boolean emptyText,
        boolean map,
        Map<String, String> parts,
        boolean append,
        String optional,
        Map<String, String> sends,
        List<String> nulls,
        String options,
        String expression,
        Map<String, String> defaults,
        Map<String, Value> more) {
        Value {
            more = orEmpty(more);
            defaults = orEmpty(defaults);
            mistakes = orEmpty(mistakes);
            parts = orEmpty(parts);
            sends = orEmpty(sends);
            nulls = orEmpty(nulls);
        }

        private void check(String owner) {
            if (map || !parts.isEmpty() || options != null) {
                reject(owner + "an object", this, "value type enum csv owner expression clear emptyText");
            }
            if (map) {
                reject(owner + "map", this, "append optional sends nulls options");
            } else if (!parts.isEmpty() || options != null) {
                reject(owner + "an object without map", this, "param");
            }
            if (parts.isEmpty()) {
                reject(owner + "a value without parts", this, "append optional sends nulls");
            } else {
                reject(owner + "parts", this, "defaults");
            }
            if (options == null) {
                reject(owner + "a value without options", this, "defaults");
            }
            if (enumName == null) {
                reject(owner + "a value without enum", this, "mistakes");
            } else {
                reject(owner + "enum", this, "type");
            }
            if (csv) {
                reject(owner + "csv", this, "type");
            }
            if (clear == null) {
                reject(owner + "a value without clear", this, "emptyText");
            }
            if (emptyText) {
                reject(owner + "emptyText", this, "type enum csv expression");
            }
        }
    }

    /**
     * The address of one object, with the verbs for it. The operation that reads it gives its path. Some objects have
     * none: GitHub only tells whether they exist, or sends them in lists alone. If there is only something below the
     * address, the mapping gives the path. If GitHub reads an object at another address than the one it sends for it,
     * {@code address} names an operation at the latter. Also lists the operations that do the same below another
     * parent, such as for the webhooks of an organization.
     */
    record Reference(
        String doc,
        String noun,
        String path,
        String type,
        String address,
        String read,
        Raw raw,
        String check,
        String update,
        String updateOptions,
        String delete,
        List<String> also,
        Map<String, Noun> nouns,
        Map<String, Action> actions) {
        Reference {
            also = orEmpty(also);
            nouns = orEmpty(nouns);
            actions = orEmpty(actions);
        }

        /** The operations of all verbs. */
        List<String> operations() {
            return Stream
                    .concat(Stream.of(address, read, raw == null ? null : raw.operation(), check, update, delete),
                            actions.values().stream().map(Action::operation))
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        /** The operation that gives the path, or null if there is none. */
        String reader() {
            return Stream.of(address, read, raw == null ? null : raw.operation(), check, update)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
    }

    /**
     * How to read the bytes. Some addresses need a media type for that, and others have nothing else. The bytes can
     * have an address of their own below the object, which ends with the child. Pending says that GitHub can need time
     * to make them, so the caller gets something to wait with.
     */
    record Raw(
        String operation,
        String child,
        String accept,
        String doc,
        boolean pending) {
    }

    /**
     * A way from one object to another. The generator derives the address from both paths, unless the mapping gives the
     * endpoint. A key is a type and a name. The name is for a second noun with the same name and another type of key.
     * Params are for a key with several parts, and then the mapping has to give the endpoint. The operation is for a
     * target that GitHub has at several addresses.
     */
    record Noun(
        String to,
        String doc,
        String key,
        String value,
        String endpoint,
        String name,
        Map<String, String> params,
        String operation) {
        Noun {
            params = orEmpty(params);
        }

        private void check(String owner) {
            if (key != null) {
                reject(owner + "a noun with key", this, "params");
            }
        }
    }

    /**
     * A named action: a fixed update, or an operation of its own. An action without a type returns nothing. One with
     * the type String returns the text that GitHub sends in place of JSON, and one of type boolean asks for a status
     * only. Params are required values of the caller, and sends are values that the library adds, as Java expressions.
     * A status check takes params only as the last segments of its path, which GitHub answers with 204 or 404. Nulls
     * are values that GitHub requires, so the library sends null if the caller leaves them out. Defaults are the same
     * with another value than null, as Java expressions. An action with an expression sends nothing. The endpoint is
     * for an address that is not below the object. An action that needs options does nothing without them, so it has no
     * method without them. A mutation goes to GraphQL, which GitHub's description does not have, so its options are by
     * hand. A pending action answers with status 202 until GitHub has the result, and the caller gets something to wait
     * with.
     */
    record Action(
        String name,
        String doc,
        String set,
        String operation,
        String mutation,
        String options,
        boolean needsOptions,
        String type,
        String returns,
        String emptyWhen,
        boolean pending,
        Map<String, String> params,
        Map<String, String> sends,
        List<String> nulls,
        Map<String, String> defaults,
        String expression,
        String endpoint) {
        Action {
            nulls = orEmpty(nulls);
            defaults = orEmpty(defaults);
            params = orEmpty(params);
            sends = orEmpty(sends);
        }

        /** The name of the method. The key is another one if two actions have the same name. */
        String method(String key) {
            return name == null ? key : name;
        }

        private void check(String owner) {
            if (set != null) {
                reject(owner + "an action with set",
                        this,
                        "operation mutation expression options needsOptions type returns emptyWhen pending params sends nulls defaults endpoint");
            } else if (expression != null) {
                reject(owner + "an action with expression",
                        this,
                        "mutation options needsOptions sends nulls defaults endpoint");
            } else if (mutation != null) {
                reject(owner + "an action with mutation",
                        this,
                        "operation needsOptions type returns emptyWhen pending params nulls defaults endpoint");
            } else if (pending) {
                reject(owner + "an action with pending",
                        this,
                        "options needsOptions emptyWhen params sends nulls defaults endpoint");
            } else if ("boolean".equals(type)) {
                reject(owner + "an action with type boolean",
                        this,
                        "options needsOptions emptyWhen sends nulls defaults");
            }
            if (type == null) {
                reject(owner + "an action without type", this, "emptyWhen");
            }
            if (options == null) {
                reject(owner + "an action without options", this, "needsOptions defaults");
            }
        }
    }

    /**
     * Many objects, with the verbs to list, create and remove, and actions for all of them. Also lists the operations
     * that do the same below another parent. GitHub can create some objects that it lists elsewhere or not at all, and
     * those collections have no list and no item. With actions alone, the first one gives the path.
     */
    record Collection(
        String doc,
        String noun,
        String item,
        ListVerb list,
        Create create,
        Remove remove,
        List<String> also,
        Map<String, Noun> nouns,
        Map<String, Action> actions) {
        Collection {
            also = orEmpty(also);
            actions = orEmpty(actions);
            nouns = orEmpty(nouns);
        }

        /** The operation that gives the path. */
        String operation() {
            return operations().stream().findFirst().orElse(null);
        }

        /** The operations of all verbs. */
        List<String> operations() {
            return Stream.concat(
                    Stream.of(list == null ? null : list.operation(),
                            create == null ? null : create.operation(),
                            remove == null ? null : remove.operation()),
                    actions.values().stream().map(Action::operation)).filter(Objects::nonNull).toList();
        }
    }

    /**
     * How to list. A search has required values, and GitHub gives its items a schema of their own although they are the
     * same objects. {@code total} says whether GitHub links to the last page, which its description does not tell.
     * {@code within} is for a list inside an object that has no {@code total_count}. If the object has no total at all,
     * {@code total} is false. {@code accept} is a media type with which GitHub sends more. {@code tooLong} makes
     * toList() throw, for a list without page numbers that nobody can load as a whole.
     */
    record ListVerb(
        String operation,
        String options,
        String doc,
        Map<String, String> params,
        String schema,
        Boolean total,
        Within within,
        String accept,
        boolean tooLong) {
        ListVerb {
            params = orEmpty(params);
        }
    }

    /** The names of the list and of the total in the object around them. Without pages, there need not be a total. */
    record Within(
        String items,
        String total) {
    }

    /**
     * How to create. With a key, the caller chooses the address of the new object. An upload sends a file in place of
     * JSON. The verb is create, unless the mapping gives another one with its texts. Without a type, it returns
     * nothing. {@code elsewhere} says that GitHub creates the object at another address than it lists them. Sends are
     * Java expressions for values that the library adds, or for params that GitHub needs in another form. If GitHub
     * creates the object after its answer, pending names the class to wait with, which takes what GitHub sent.
     */
    record Create(
        String operation,
        boolean elsewhere,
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
        String pending,
        String keyDoc,
        Map<String, String> sends) {
        Create {
            params = orEmpty(params);
            sends = orEmpty(sends);
            verb = verb == null ? "create" : verb;
        }

        private void check(String owner) {
            if (pending != null) {
                reject(owner + "pending", this, "key upload emptyWhen");
            }
            if (type == null) {
                reject(owner + "a verb without type", this, "returns emptyWhen pending");
            }
            if (key == null) {
                reject(owner + "a verb without key", this, "keyDoc");
            } else {
                reject(owner + "key", this, "upload elsewhere");
            }
        }
    }

    /** How to remove by name, or by a key of the type that the param names. */
    record Remove(
        String operation,
        String doc,
        String param,
        String value) {
    }
}
