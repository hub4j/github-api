"""Extracts GitHub's example bodies for the GET operations that the v2 mapping reads.

Usage: python3 -I docs/v2/extract_examples.py OAS_JSON MAPPING_DIR V2_SOURCE_DIR OUT_DIR

Writes each example to OUT_DIR/<operationId>.json, or OUT_DIR/<operationId>.<name>.json if GitHub has several for the
operation. OUT_DIR/index.json lists for each example the v2 type that the mapping reads it as, and the shape of the
body: an object, an array, or a page, which is an object with a list inside. The examples are GitHub's public
documentation data (github/rest-api-description, MIT).

It uses every example, except for those in SKIPPED, and prints what it leaves out. It stops at an example that fits no
v2 type and has no reason in SKIPPED.

The mapping is YAML. The files use only block mappings, block sequences, and quoted or plain scalars in flow
style, so a small reader for that subset is enough here. It has no third-party dependencies, so it runs with -I.
"""
import json
import os
import re
import shutil
import sys


# Why the replay leaves out an example, by the operation, or by the operation and the name of the example.
SKIPPED = {
    "activity/list-stargazers-for-repo.default-response":
        "The answer without the media type that the library asks for. The other example has that one.",
    "repos/list-languages":
        "An object with the languages as keys, which the library reads without a record. V2RepositoriesTest covers it.",
    "search/issues-and-pull-requests.lexical-fallback":
        'A sketch: its only item is the text "...".',
}


def strip_comment(text):
    """Removes a trailing comment that is not inside quotes."""
    quote = None
    for index, char in enumerate(text):
        if quote:
            if char == quote:
                quote = None
        elif char in "\"'":
            quote = char
        elif char == "#" and (index == 0 or text[index - 1] in " \t"):
            return text[:index].rstrip()
    return text.rstrip()


def balanced(text):
    """Tells whether every brace and bracket of a flow value is closed."""
    depth = 0
    quote = None
    for char in text:
        if quote:
            if char == quote:
                quote = None
        elif char in "\"'":
            quote = char
        elif char in "{[":
            depth += 1
        elif char in "}]":
            depth -= 1
    return depth == 0 and quote is None


class Flow:
    """Reads a flow value: {...}, [...], a quoted string, or a plain scalar."""

    def __init__(self, text):
        self.text = text
        self.pos = 0

    def skip(self):
        while self.pos < len(self.text) and self.text[self.pos] in " \t":
            self.pos += 1

    def value(self):
        self.skip()
        char = self.text[self.pos]
        if char == "{":
            return self.mapping()
        if char == "[":
            return self.sequence()
        if char in "\"'":
            return self.quoted()
        return self.plain(",}]")

    def quoted(self):
        quote = self.text[self.pos]
        self.pos += 1
        out = []
        while True:
            char = self.text[self.pos]
            self.pos += 1
            if quote == "'" and char == "'":
                if self.text[self.pos : self.pos + 1] == "'":
                    out.append("'")
                    self.pos += 1
                    continue
                return "".join(out)
            if quote == '"' and char == "\\":
                out.append(self.text[self.pos])
                self.pos += 1
                continue
            if quote == '"' and char == '"':
                return "".join(out)
            out.append(char)

    def plain(self, stops):
        start = self.pos
        while self.pos < len(self.text) and self.text[self.pos] not in stops:
            if self.text[self.pos] == ":" and self.text[self.pos + 1 : self.pos + 2] in (" ", ""):
                break
            self.pos += 1
        return self.text[start : self.pos].strip()

    def key(self):
        self.skip()
        if self.text[self.pos] in "\"'":
            return self.quoted()
        return self.plain(":")

    def mapping(self):
        self.pos += 1
        result = {}
        while True:
            self.skip()
            if self.text[self.pos] == "}":
                self.pos += 1
                return result
            key = self.key()
            self.skip()
            self.pos += 1  # the colon
            self.skip()
            result[key] = self.value()
            self.skip()
            if self.text[self.pos] == ",":
                self.pos += 1

    def sequence(self):
        self.pos += 1
        result = []
        while True:
            self.skip()
            if self.text[self.pos] == "]":
                self.pos += 1
                return result
            result.append(self.value())
            self.skip()
            if self.text[self.pos] == ",":
                self.pos += 1


class Yaml:
    """Reads one YAML file of the subset that the mapping uses."""

    def __init__(self, text):
        self.lines = []
        for raw in text.split("\n"):
            content = strip_comment(raw.strip("\r"))
            if content.strip():
                self.lines.append((len(raw) - len(raw.lstrip(" ")), content.strip()))
        self.i = 0

    def document(self):
        if not self.lines:
            return {}
        value, _ = self.block(self.lines[0][0])
        return value

    def block(self, indent):
        if self.lines[self.i][1].startswith("- "):
            return self.sequence(indent)
        return self.mapping(indent)

    def sequence(self, indent):
        result = []
        while self.i < len(self.lines) and self.lines[self.i][0] == indent and self.lines[self.i][1].startswith("- "):
            result.append(Flow(self.lines[self.i][1][2:].strip()).value())
            self.i += 1
        return result, self.i

    def mapping(self, indent):
        result = {}
        while self.i < len(self.lines) and self.lines[self.i][0] == indent:
            content = self.lines[self.i][1]
            flow = Flow(content)
            key = flow.key()
            flow.skip()
            if flow.text[flow.pos] != ":":
                raise ValueError("no colon in: " + content)
            rest = flow.text[flow.pos + 1 :].strip()
            self.i += 1
            if not rest:
                if self.i < len(self.lines) and self.lines[self.i][0] > indent:
                    result[key] = self.block(self.lines[self.i][0])[0]
                else:
                    result[key] = None
                continue
            while (rest[0] in "{[") and not balanced(rest) and self.i < len(self.lines):
                rest += " " + self.lines[self.i][1]
                self.i += 1
            result[key] = Flow(rest).value()
        return result, self.i


def mapping_files(directory):
    for name in sorted(os.listdir(directory)):
        if name.endswith(".yaml"):
            with open(os.path.join(directory, name), encoding="utf-8") as handle:
                yield name, Yaml(handle.read()).document()


def walk(node, parent=None, found=None):
    """Yields (operation, type, is_array, key) for each place the mapping names an operation with a type."""
    if found is None:
        found = []
    if isinstance(node, dict):
        if "read" in node and "type" in node and isinstance(node["read"], str):
            found.append((node["read"], node["type"], False, "read"))
        if "operation" in node and isinstance(node["operation"], str) and "type" in node:
            found.append((node["operation"], node["type"], False, "action"))
        for key, child in node.items():
            if key == "list" and isinstance(child, dict) and "operation" in child and "item" in node:
                found.append((child["operation"], node["item"], True, "list"))
            walk(child, node, found)
    elif isinstance(node, list):
        for child in node:
            walk(child, parent, found)
    return found


def resolve(node, root):
    """Follows local references such as #/components/examples/issue."""
    while isinstance(node, dict) and "$ref" in node:
        target = root
        for part in node["$ref"][2:].split("/"):
            target = target[part]
        node = target
    return node


EXAMPLE_FIELDS = {"summary", "description", "value", "externalValue"}


def body_of(node, root):
    """Gets the body of an example: an Example Object in the components, or a value that is the body itself."""
    node = resolve(node, root)
    if isinstance(node, dict) and "value" in node and all(k in EXAMPLE_FIELDS or k.startswith("x-") for k in node):
        return body_of(node["value"], root)
    return node


def examples_of(operation, root):
    """Lists the names and the bodies of the examples of the first response that has some."""
    for response in (operation.get("responses") or {}).values():
        media = (resolve(response, root).get("content") or {}).get("application/json")
        if media is None:
            continue
        if "example" in media:
            return [("default", body_of(media["example"], root))]
        named = [(name, resolve(example, root)) for name, example in (media.get("examples") or {}).items()]
        found = [(name, body_of(example["value"], root)) for name, example in named if "value" in example]
        if found:
            return found
    return []


def page_types(source_dir):
    """Maps each item type, with the key of the list that holds the items, to the class of the page."""
    pages = {}
    for name in sorted(os.listdir(source_dir)):
        if name.endswith("Page.java"):
            with open(os.path.join(source_dir, name), encoding="utf-8") as handle:
                found = re.search(r'@JsonProperty\("(\w+)"\)\s+(\w+)\[\] items', handle.read())
            if found:
                pages[found.group(2), found.group(1)] = name[: -len(".java")]
    return pages


def matches(example, candidates, pages):
    """Gives the type and the shape for each candidate that fits the example.

    GitHub sends an array for some operations that the mapping reads as one object, such as the statistics. Then the
    candidates are the types of the items.
    """
    if isinstance(example, list):
        types = [t for t, is_array in candidates if is_array] or [t for t, _ in candidates]
        return [(t, "array") for t in types]
    found = [(t, "object") for t, is_array in candidates if not is_array]
    for type_name, is_array in candidates:
        for key, value in example.items():
            if is_array and isinstance(value, list) and (type_name, key) in pages:
                found.append((pages[type_name, key], "page"))
    return found


def reads_of(mapping_dir, source_dir):
    """Maps each operation of the mapping to the v2 types that read it, and whether as a list. Also lists the
    operations that no v2 type reads, such as those that answer with a text or only with a status."""
    reads = {}
    others = set()
    for _, document in mapping_files(mapping_dir):
        for operation, type_name, is_array, _ in walk(document):
            if type_name.startswith("PagedIterable<") and type_name.endswith(">"):
                type_name = type_name[len("PagedIterable<") : -1]
                is_array = True
            if re.fullmatch(r"GH[A-Za-z]+", type_name) and os.path.exists(
                os.path.join(source_dir, type_name + ".java")
            ):
                reads.setdefault(operation, set()).add((type_name, is_array))
            else:
                others.add(operation)
    return reads, others - set(reads)


def main(argv):
    oas_path, mapping_dir, source_dir, out_dir = argv[1:5]
    with open(oas_path, encoding="utf-8") as handle:
        oas = json.load(handle)
    get_operations = {}
    for methods in oas["paths"].values():
        get = methods.get("get")
        if isinstance(get, dict) and "operationId" in get:
            get_operations[get["operationId"]] = get
    pages = page_types(source_dir)
    reads, others = reads_of(mapping_dir, source_dir)

    if os.path.isdir(out_dir):
        shutil.rmtree(out_dir)
    os.makedirs(out_dir)
    index = []
    unused = set(SKIPPED)
    unmatched = []
    left_out = {"not a GET in the description": [], "no example in the description": [], "read as no v2 type": []}
    for operation in sorted(others):
        if operation in get_operations:
            left_out["read as no v2 type"].append(operation)
    for operation in sorted(reads):
        get = get_operations.get(operation)
        if get is None:
            left_out["not a GET in the description"].append(operation)
            continue
        examples = examples_of(get, oas)
        if not examples:
            left_out["no example in the description"].append(operation)
        for name, example in examples:
            label = operation if len(examples) == 1 else operation + "." + name
            reasons = [key for key in (operation, label) if key in SKIPPED]
            if reasons:
                unused.difference_update(reasons)
                print("skipped %s: %s" % (label, SKIPPED[reasons[0]]))
                continue
            found = matches(example, sorted(reads[operation]), pages)
            if not found:
                unmatched.append("%s %s" % (label, sorted(reads[operation])))
                continue
            target = os.path.join(out_dir, label + ".json")
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "w", encoding="utf-8") as handle:
                json.dump(example, handle, ensure_ascii=False, separators=(",", ":"))
            for type_name, shape in found:
                index.append({"name": label, "type": type_name, "shape": shape})

    with open(os.path.join(out_dir, "index.json"), "w", encoding="utf-8") as handle:
        json.dump(index, handle, indent=1, ensure_ascii=False)
        handle.write("\n")
    for reason, operations in left_out.items():
        print("%s: %d\n  %s" % (reason, len(operations), " ".join(operations)))
    print("examples written: %d, reads: %d" % (len({entry["name"] for entry in index}), len(index)))
    for label in unmatched:
        print("no v2 type fits, so give a reason in SKIPPED: " + label)
    for label in sorted(unused):
        print("a reason in SKIPPED matches no example: " + label)
    return 1 if unmatched or unused else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
