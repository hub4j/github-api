#!/usr/bin/env python3
"""Generate src/test/resources/v2-engine-contract.txt from compiled classes.

Run from the repository root after compiling the main sources:

    mvn -q -B compile
    python3 -I docs/v2/extract_engine_contract.py [classes_dir] [output]

Defaults: target/classes and src/test/resources/v2-engine-contract.txt.

Reads class files directly (constant pool and member tables), so it needs only
the Python standard library and no javap.

Output lines:
  REF owner name descriptor       a member of org/kohsuke/github/internal/* that a
                                  compiled org/kohsuke/github/v2/* class references
  SURFACE owner name descriptor   every public or protected member of a public class
                                  in org/kohsuke/github/internal/

Owner is the JVM class name (slashes). A constructor has name <init>. Fields have
a descriptor without parentheses. Synthetic members are skipped, as the test does.
"""

import os
import struct
import sys

ENGINE_PREFIX = "org/kohsuke/github/internal/"
V2_DIR = "org/kohsuke/github/v2"
DEFAULT_CLASSES = "target/classes"
DEFAULT_OUTPUT = "src/test/resources/v2-engine-contract.txt"

ACC_PUBLIC = 0x0001
ACC_PROTECTED = 0x0004
ACC_SYNTHETIC = 0x1000


class ClassFile:
    """The parts of one class file this script needs."""

    def __init__(self, data):
        self.pool = [None]
        pos = 8  # skip magic and version
        count = struct.unpack_from(">H", data, pos)[0]
        pos += 2
        index = 1
        while index < count:
            tag = data[pos]
            pos += 1
            if tag == 1:  # Utf8
                length = struct.unpack_from(">H", data, pos)[0]
                pos += 2
                self.pool.append(("utf8", data[pos:pos + length].decode("utf-8", "replace")))
                pos += length
            elif tag in (3, 4):  # Integer, Float
                self.pool.append(("num", None))
                pos += 4
            elif tag in (5, 6):  # Long, Double: take two slots
                self.pool.append(("num", None))
                self.pool.append(("num", None))
                pos += 8
                index += 1
            elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
                self.pool.append(("ref1", tag, struct.unpack_from(">H", data, pos)[0]))
                pos += 2
            elif tag in (9, 10, 11, 12, 17, 18):  # member refs, NameAndType, Dynamic, InvokeDynamic
                a, b = struct.unpack_from(">HH", data, pos)
                self.pool.append(("ref2", tag, a, b))
                pos += 4
            elif tag == 15:  # MethodHandle
                self.pool.append(("ref2", tag, data[pos], struct.unpack_from(">H", data, pos + 1)[0]))
                pos += 3
            else:
                raise ValueError("unknown constant pool tag %d at index %d" % (tag, index))
            index += 1

        self.access, this_index, _super = struct.unpack_from(">HHH", data, pos)
        pos += 6
        self.name = self.class_name(this_index)
        interfaces = struct.unpack_from(">H", data, pos)[0]
        pos += 2 + 2 * interfaces
        self.fields, pos = self.read_members(data, pos)
        self.methods, pos = self.read_members(data, pos)

    def utf8(self, index):
        return self.pool[index][1]

    def class_name(self, index):
        return self.utf8(self.pool[index][2])

    def read_members(self, data, pos):
        count = struct.unpack_from(">H", data, pos)[0]
        pos += 2
        members = []
        for _ in range(count):
            access, name_index, desc_index, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            for _ in range(attr_count):
                length = struct.unpack_from(">I", data, pos + 2)[0]
                pos += 6 + length
            members.append((access, self.utf8(name_index), self.utf8(desc_index)))
        return members, pos

    def references(self):
        """(owner, name, descriptor) for each field or method reference in the constant pool."""
        refs = set()
        for entry in self.pool:
            if entry is None or entry[0] != "ref2" or entry[1] not in (9, 10, 11):
                continue
            owner = self.class_name(entry[2])
            name_and_type = self.pool[entry[3]]
            name = self.utf8(name_and_type[2])
            desc = self.utf8(name_and_type[3])
            refs.add((owner, name, desc))
        return refs


def load(path):
    with open(path, "rb") as f:
        return ClassFile(f.read())


def class_files(directory):
    for file_name in sorted(os.listdir(directory)):
        if file_name.endswith(".class") and file_name != "package-info.class":
            yield os.path.join(directory, file_name)


def generate(classes_dir):
    engine_dir = os.path.join(classes_dir, ENGINE_PREFIX)
    v2_dir = os.path.join(classes_dir, V2_DIR)

    refs = set()
    for path in class_files(v2_dir):
        for owner, name, desc in load(path).references():
            if owner.startswith(ENGINE_PREFIX):
                refs.add(("REF", owner, name, desc))

    surface = set()
    for path in class_files(engine_dir):
        cls = load(path)
        if not cls.access & ACC_PUBLIC:
            continue
        for access, name, desc in cls.methods + cls.fields:
            if access & ACC_SYNTHETIC or not access & (ACC_PUBLIC | ACC_PROTECTED):
                continue
            surface.add(("SURFACE", cls.name, name, desc))

    return sorted(refs) + sorted(surface)


HEADER = """# Generated by docs/v2/extract_engine_contract.py. Do not edit by hand.
# REF: engine members that v2 code references (must stay present).
# SURFACE: public and protected engine members (additions must be listed deliberately).
# Regenerate: mvn -q -B compile && python3 -I docs/v2/extract_engine_contract.py
"""


def main(argv):
    classes_dir = argv[1] if len(argv) > 1 else DEFAULT_CLASSES
    output = argv[2] if len(argv) > 2 else DEFAULT_OUTPUT
    lines = generate(classes_dir)
    with open(output, "w", encoding="utf-8") as f:
        f.write(HEADER)
        for kind, owner, name, desc in lines:
            f.write("%s %s %s %s\n" % (kind, owner, name, desc))
    print("wrote %d entries to %s" % (len(lines), output))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
