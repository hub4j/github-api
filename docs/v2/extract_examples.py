"""Extracts GitHub's example bodies for the GET operations that the v2 mapping reads.

Usage: python3 -I docs/v2/extract_examples.py OAS_JSON MAPPING_DIR V2_SOURCE_DIR OUT_DIR

Writes OUT_DIR/<operationId>.json for each kept operation, and OUT_DIR/index.json, which lists for each
operation the v2 type that the mapping reads it as, whether the body is an array, and the keys that the mapping
says are omitted on purpose. The examples are GitHub's public documentation data (github/rest-api-description, MIT).

The mapping is YAML. The files use only block mappings, block sequences, and quoted or plain scalars in flow
style, so a small reader for that subset is enough here. It has no third-party dependencies, so it runs with -I.
"""
import json
import os
import re
import shutil
import sys


# The operations whose examples the replay covers. An operation the mapping reads but that is not here gets no example.
REPLAY_OPERATIONS = frozenset(
    (
        "actions/get-job-for-workflow-run", "actions/get-workflow", "actions/get-workflow-run",
        "actions/get-workflow-run-attempt", "activity/get-repo-subscription", "activity/get-thread",
        "activity/get-thread-subscription-for-authenticated-user", "activity/list-notifications-for-authenticated-user",
        "apps/get-authenticated", "apps/get-by-slug", "apps/get-installation", "apps/get-org-installation",
        "apps/get-repo-installation", "apps/get-subscription-plan-for-account", "dependency-graph/generate-sbom-report",
        "gists/get", "git/get-blob", "git/get-ref", "git/get-tag", "git/get-tree", "issues/get", "issues/get-comment",
        "issues/get-event", "issues/get-label", "issues/get-milestone", "licenses/get", "licenses/get-for-repo",
        "meta/get", "orgs/get", "orgs/get-membership-for-authenticated-user", "orgs/get-membership-for-user",
        "pulls/get", "pulls/get-review", "pulls/get-review-comment", "rate-limit/get", "repos/compare-commits",
        "repos/get", "repos/get-autolink", "repos/get-branch", "repos/get-branch-protection", "repos/get-clones",
        "repos/get-code-frequency-stats", "repos/get-collaborator-permission-level", "repos/get-commit",
        "repos/get-commit-activity-stats", "repos/get-commit-comment", "repos/get-commit-signature-protection",
        "repos/get-content", "repos/get-contributors-stats", "repos/get-deploy-key", "repos/get-deployment",
        "repos/get-participation-stats", "repos/get-pull-request-review-protection", "repos/get-punch-card-stats",
        "repos/get-readme", "repos/get-release", "repos/get-release-asset", "repos/get-release-by-tag",
        "repos/get-status-checks-protection", "repos/get-top-paths", "repos/get-top-referrers", "repos/get-views",
        "repos/get-webhook", "teams/get-by-name", "teams/get-membership-for-user-in-org", "users/get-authenticated",
        "users/get-by-username", "users/get-public-ssh-key-for-authenticated-user"
    )
)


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


def record_types(node, found):
    """Maps each record class of the mapping to the v2 type that wraps it."""
    if isinstance(node, dict):
        for key, child in node.items():
            if isinstance(child, dict) and isinstance(child.get("record"), str):
                found[child["record"]] = key
            record_types(child, found)
    elif isinstance(node, list):
        for child in node:
            record_types(child, found)
    return found


def omitted_notes(node, notes):
    """Collects the keys of every omitted: section of the mapping."""
    if isinstance(node, dict):
        for key, child in node.items():
            if key == "omitted" and isinstance(child, dict):
                notes.update(child)
            else:
                omitted_notes(child, notes)
    return notes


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


def example_of(operation, root):
    for response in (operation.get("responses") or {}).values():
        content = resolve(response, root).get("content") or {}
        media = content.get("application/json")
        if media is None:
            continue
        if "example" in media:
            return body_of(media["example"], root), True
        for named in (media.get("examples") or {}).values():
            named = resolve(named, root)
            if isinstance(named, dict) and "value" in named:
                return body_of(named["value"], root), True
    return None, False


def main(argv):
    oas_path, mapping_dir, source_dir, out_dir = argv[1:5]
    with open(oas_path, encoding="utf-8") as handle:
        oas = json.load(handle)
    get_operations = {}
    for path, methods in oas["paths"].items():
        get = methods.get("get")
        if isinstance(get, dict) and "operationId" in get:
            get_operations[get["operationId"]] = get

    reads = {}
    notes = {}
    records = {}
    for name, document in mapping_files(mapping_dir):
        omitted_notes(document, notes)
        record_types(document, records)
        for operation, type_name, is_array, origin in walk(document):
            if type_name.startswith("PagedIterable<") and type_name.endswith(">"):
                type_name = type_name[len("PagedIterable<") : -1]
                is_array = True
            if not re.fullmatch(r"GH[A-Za-z]+", type_name):
                continue
            if not os.path.exists(os.path.join(source_dir, type_name + ".java")):
                continue
            reads.setdefault(operation, set()).add((type_name, is_array))

    if os.path.isdir(out_dir):
        shutil.rmtree(out_dir)
    os.makedirs(out_dir)
    index = []
    skipped = {"not a GET in the description": 0, "no example": 0, "no candidate of the example's shape": 0}
    total = 0
    conflicts = []
    for operation in sorted(reads):
        candidates = sorted(reads[operation])
        if operation not in REPLAY_OPERATIONS:
            continue
        get = get_operations.get(operation)
        if get is None:
            skipped["not a GET in the description"] += 1
            continue
        example, found = example_of(get, oas)
        if not found:
            skipped["no example"] += 1
            continue
        # The example's shape picks the candidate. An array example takes the array candidates. Without one, the
        # candidates that are not arrays are the item type, since GitHub sends a list for them. Any other candidate
        # disagrees with the example, so it is skipped with a line.
        is_list = isinstance(example, list)
        array_candidates = [c for c in candidates if c[1]]
        if is_list and array_candidates:
            matching = array_candidates
        elif is_list:
            matching = [(t, True) for t, _ in candidates]
        else:
            matching = [c for c in candidates if not c[1]]
        shape = "an array" if is_list else "an object"
        for type_name, is_array in candidates:
            if (type_name, is_array) not in matching and (type_name, True) not in matching:
                print("skipped candidate: %s %s, the example is %s" % (operation, type_name, shape))
        if not matching:
            skipped["no candidate of the example's shape"] += 1
            continue
        if len(matching) > 1:
            conflicts.append((operation, matching))
        type_name, is_array = matching[0]
        target = os.path.join(out_dir, operation + ".json")
        os.makedirs(os.path.dirname(target), exist_ok=True)
        text = json.dumps(example, ensure_ascii=False, separators=(",", ":"))
        with open(target, "w", encoding="utf-8") as handle:
            handle.write(text)
        total += len(text.encode("utf-8"))
        index.append({"operationId": operation, "type": type_name, "array": is_array,
                      "file": operation + ".json"})

    with open(os.path.join(out_dir, "index.json"), "w", encoding="utf-8") as handle:
        json.dump({"omitted": dict(sorted(notes.items())), "recordTypes": dict(sorted(records.items())), "reads": index}, handle, indent=1, ensure_ascii=False)
        handle.write("\n")
    print("operations the mapping reads: %d" % len(reads))
    print("examples written: %d, bytes: %d" % (len(index), total))
    for reason, count in skipped.items():
        print("skipped (%s): %d" % (reason, count))
    for operation, candidates in conflicts:
        print("more than one type: %s %s (first one used)" % (operation, candidates))


if __name__ == "__main__":
    main(sys.argv)
