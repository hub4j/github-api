package org.kohsuke.github.v2;

import org.junit.Test;
import org.kohsuke.github.internal.Requester;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;

/**
 * Checks the contract between the 2.x API and the 1.x engine in {@code org.kohsuke.github.internal}.
 * <p>
 * The golden file {@code v2-engine-contract.txt} has two kinds of lines:
 * <ul>
 * <li>{@code REF owner name descriptor}: an engine member that compiled v2 code references. Must stay present.</li>
 * <li>{@code SURFACE owner name descriptor}: every public or protected member of a public engine class. Adding one
 * without listing it fails the build, so additions are deliberate.</li>
 * </ul>
 * Regenerate with {@code python3 -I docs/v2/extract_engine_contract.py} after compiling.
 */
public class V2EngineContractTest {

    private static final String GOLDEN = "/v2-engine-contract.txt";
    private static final String INTERNAL = "org/kohsuke/github/internal/";
    private static final String REGEN = "Regenerate src/test/resources/v2-engine-contract.txt with: "
            + "mvn -q -B compile && python3 -I docs/v2/extract_engine_contract.py";

    private static final Map<Class<?>, String> PRIMITIVES = Map.of(boolean.class,
            "Z",
            byte.class,
            "B",
            char.class,
            "C",
            short.class,
            "S",
            int.class,
            "I",
            long.class,
            "J",
            float.class,
            "F",
            double.class,
            "D",
            void.class,
            "V");

    private static void addIfUnlisted(List<String> unlisted,
            Set<String> listed,
            boolean synthetic,
            int modifiers,
            String owner,
            String name,
            String desc) {
        if (synthetic || !isPublicOrProtected(modifiers)) {
            return;
        }
        String key = owner + " " + name + " " + desc;
        if (!listed.contains(key)) {
            unlisted.add("SURFACE " + key);
        }
    }

    /** JVM field descriptor, so names match the class file constant pool. */
    private static String desc(Class<?> t) {
        if (t.isArray()) {
            return "[" + desc(t.getComponentType());
        }
        if (t.isPrimitive()) {
            return PRIMITIVES.get(t);
        }
        return "L" + t.getName().replace('.', '/') + ";";
    }

    /** Every top-level class file in the engine package of the compiled main classes. */
    private static List<Class<?>> engineClasses() throws Exception {
        Path codeSource = Paths.get(Requester.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path dir = codeSource.resolve(INTERNAL);
        List<Class<?>> classes = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> listing = Files.list(dir)) {
            files = listing.sorted().collect(Collectors.toList());
        }
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            if (!fileName.endsWith(".class") || fileName.equals("package-info.class")) {
                continue;
            }
            String className = "org.kohsuke.github.internal."
                    + fileName.substring(0, fileName.length() - ".class".length());
            classes.add(Class.forName(className, false, V2EngineContractTest.class.getClassLoader()));
        }
        return classes;
    }

    private static List<String[]> golden(String section) throws IOException {
        List<String[]> entries = new ArrayList<>();
        try (InputStream in = V2EngineContractTest.class.getResourceAsStream(GOLDEN)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + GOLDEN + ". " + REGEN);
            }
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isBlank() || line.startsWith("#")) {
                        continue;
                    }
                    String[] parts = line.trim().split(" ");
                    if (parts.length == 4 && parts[0].equals(section)) {
                        entries.add(new String[]{ parts[1], parts[2], parts[3] });
                    }
                }
            }
        }
        return entries;
    }

    /** Looks for a field or method in the class and its supertypes. Constructors are only checked on the class. */
    private static boolean hasMember(Class<?> owner, String name, String desc) {
        if ("<init>".equals(name)) {
            for (Constructor<?> k : owner.getDeclaredConstructors()) {
                if (methodDesc(k.getParameterTypes(), void.class).equals(desc)) {
                    return true;
                }
            }
            return false;
        }
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name) && desc(f.getType()).equals(desc)) {
                    return true;
                }
            }
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && methodDesc(m).equals(desc)) {
                    return true;
                }
            }
        }
        // Members can be declared on an interface the owner inherits from
        for (Class<?> i : owner.getInterfaces()) {
            if (hasMember(i, name, desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPublicOrProtected(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static String methodDesc(Class<?>[] params, Class<?> ret) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : params) {
            sb.append(desc(p));
        }
        return sb.append(')').append(desc(ret)).toString();
    }

    private static String methodDesc(Method m) {
        return methodDesc(m.getParameterTypes(), m.getReturnType());
    }

    @Test
    public void engineSurfaceHasNoUnlistedMembers() throws Exception {
        Set<String> listed = new TreeSet<>();
        for (String[] entry : golden("SURFACE")) {
            listed.add(String.join(" ", entry));
        }
        List<String> unlisted = new ArrayList<>();
        for (Class<?> c : engineClasses()) {
            if (!isPublicOrProtected(c.getModifiers())) {
                continue;
            }
            String owner = c.getName().replace('.', '/');
            for (Method m : c.getDeclaredMethods()) {
                addIfUnlisted(unlisted, listed, m.isSynthetic(), m.getModifiers(), owner, m.getName(), methodDesc(m));
            }
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                addIfUnlisted(unlisted,
                        listed,
                        k.isSynthetic(),
                        k.getModifiers(),
                        owner,
                        "<init>",
                        methodDesc(k.getParameterTypes(), void.class));
            }
            for (Field f : c.getDeclaredFields()) {
                addIfUnlisted(unlisted,
                        listed,
                        f.isSynthetic(),
                        f.getModifiers(),
                        owner,
                        f.getName(),
                        desc(f.getType()));
            }
        }
        assertThat(
                "Engine public/protected surface gained members that are not in the golden list. " + REGEN
                        + "\nIf the addition is intended, that regeneration lists it. Unlisted: " + unlisted,
                unlisted,
                empty());
    }

    @Test
    public void everyEngineMemberReferencedByV2Exists() throws Exception {
        List<String> missing = new ArrayList<>();
        for (String[] entry : golden("REF")) {
            Class<?> owner = Class.forName(entry[0].replace('/', '.'));
            if (!hasMember(owner, entry[1], entry[2])) {
                missing.add(String.join(" ", entry));
            }
        }
        assertThat("Engine members that v2 calls are missing. " + REGEN + "\n" + missing, missing, empty());
    }
}
