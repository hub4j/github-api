package org.kohsuke.github.v2;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.domain.properties.HasReturnType;
import com.tngtech.archunit.core.domain.properties.HasType;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;

/**
 * Keeps the list of what the 2.x API uses of the 1.x classes, and of what the engine offers. The list is in
 * {@code v2-engine-contract.txt}, and this test compares it with the compiled classes. A difference in either direction
 * fails, so nobody adds, removes or starts to use a member without a change in that file.
 * <ul>
 * <li>{@code USED}: a member of a 1.x class that 2.x code uses</li>
 * <li>{@code ENGINE}: a public or protected member of a public class in {@code org.kohsuke.github.internal}</li>
 * </ul>
 */
public class V2EngineContractTest {

    private static final Path FILE = Path.of("src/test/resources/v2-engine-contract.txt");

    private static final String LIBRARY = "org.kohsuke.github";

    private static final String WRITE = "v2.contract.write";

    private static final String HOW_TO_WRITE = "mvn test -Dtest=V2EngineContractTest -D" + WRITE + "=true";

    private static final String HEADER = """
            # What the 2.x API uses of the 1.x classes, and what the engine offers. V2EngineContractTest compares this file
            # with the compiled classes. Do not edit. To write it again: %s
            # USED: a member of a 1.x class that 2.x code uses.
            # ENGINE: a public or protected member of a public class in org.kohsuke.github.internal.
            """
            .formatted(HOW_TO_WRITE);

    private static List<String> contract() {
        JavaClasses library = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages(LIBRARY);
        Set<String> used = new TreeSet<>();
        Set<String> engine = new TreeSet<>();
        for (JavaClass type : library) {
            if (isV2(type)) {
                type.getAccessesFromSelf()
                        .stream()
                        .map(access -> access.getTarget())
                        .filter(target -> isV1(target.getOwner()))
                        .forEach(target -> used.add("USED " + describe(target)));
            } else if (type.getPackageName().equals(LIBRARY + ".internal") && isVisible(type.getModifiers())) {
                type.getMembers()
                        .stream()
                        .filter(member -> isVisible(member.getModifiers()))
                        .forEach(member -> engine.add("ENGINE " + describe(member)));
            }
        }
        return Stream.concat(used.stream(), engine.stream()).toList();
    }

    /** Writes a method with its parameters and its result, or a field with its type. */
    private static String describe(HasName.AndFullName member) {
        JavaClass type = member instanceof HasReturnType method
                ? method.getRawReturnType()
                : ((HasType) member).getRawType();
        return member.getFullName() + " : " + type.getName();
    }

    private static boolean isIn(JavaClass type, String parent) {
        return (type.getPackageName() + ".").startsWith(parent + ".");
    }

    private static boolean isV1(JavaClass type) {
        return isIn(type, LIBRARY) && !isV2(type);
    }

    private static boolean isV2(JavaClass type) {
        return isIn(type, LIBRARY + ".v2");
    }

    private static boolean isVisible(Set<JavaModifier> modifiers) {
        return !modifiers.contains(JavaModifier.SYNTHETIC)
                && (modifiers.contains(JavaModifier.PUBLIC) || modifiers.contains(JavaModifier.PROTECTED));
    }

    private static List<String> minus(List<String> some, List<String> others) {
        List<String> rest = new ArrayList<>(some);
        others.forEach(rest::remove);
        return rest;
    }

    /**
     * Compares the file with the compiled classes, or writes it if the system property asks for that.
     *
     * @throws IOException
     *             if the file cannot be read or written
     */
    @Test
    public void contractIsUpToDate() throws IOException {
        List<String> compiled = contract();
        assertThat(compiled, hasItem("USED org.kohsuke.github.internal.Requester.send() : void"));
        if (Boolean.getBoolean(WRITE)) {
            Files.writeString(FILE, HEADER + String.join("\n", compiled) + "\n");
        }
        List<String> listed = Files.readAllLines(FILE).stream().filter(line -> !line.startsWith("#")).toList();
        String help = " If that is intended, write the file again and commit it: " + HOW_TO_WRITE + "\n";
        assertThat("The code has members that " + FILE + " does not list." + help, minus(compiled, listed), empty());
        assertThat(FILE + " lists members that the code does not have or use." + help,
                minus(listed, compiled),
                empty());
    }
}
