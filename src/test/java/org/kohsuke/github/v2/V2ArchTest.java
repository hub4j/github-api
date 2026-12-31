package org.kohsuke.github.v2;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.Test;

import java.util.stream.Stream;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Keeps the 2.x API apart from the 1.x classes, because it gets a jar of its own that works without the 1.x one.
 */
public class V2ArchTest {

    private static final String COMPAT = "org.kohsuke.github.v2.compat..";

    private static final String INTERNAL = "org.kohsuke.github.v2.internal..";

    private static final JavaClasses LIBRARY = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("org.kohsuke.github");

    private static final String V2 = "org.kohsuke.github.v2..";

    private static final DescribedPredicate<JavaClass> V1_TYPES = resideInAPackage("org.kohsuke.github..")
            .and(resideOutsideOfPackage(V2))
            .as("are 1.x types");

    /** Only one class converts between enums and the values that GitHub uses. */
    @Test
    public void caseConversionStaysInOnePlace() {
        noClasses().that()
                .resideInAPackage(V2)
                .and()
                .doNotHaveFullyQualifiedName(EnumText.class.getName())
                .and()
                // reads the names of environment variables, not enums
                .doNotHaveFullyQualifiedName(GitHubBuilder.class.getName())
                .and()
                // compares the names of owners and repositories, not enums
                .doNotHaveFullyQualifiedName(GHEndpoint.class.getName())
                .should()
                .callMethodWhere(DescribedPredicate.describe("the target converts the case of a String",
                        (JavaAccess<?> call) -> call.getTargetOwner().isEquivalentTo(String.class)
                                && call.getName().matches("to(Upper|Lower)Case")))
                .check(LIBRARY);
    }

    /** The old API stays as it is on its own branch. */
    @Test
    public void oldApiDoesNotKnowTheNewOne() {
        noClasses().that(V1_TYPES).should().dependOnClassesThat().resideInAPackage(V2).check(LIBRARY);
    }

    /** The adapters are for applications that have both jars. Everything else has to work without 1.x. */
    @Test
    public void onlyAdaptersKnowTheOldApi() {
        noClasses().that()
                .resideInAPackage(V2)
                .and()
                .resideOutsideOfPackage(COMPAT)
                .should()
                .dependOnClassesThat(V1_TYPES.or(resideInAPackage(COMPAT)))
                .because("the 2.x jar must work without the 1.x jar")
                .check(LIBRARY);
    }

    /** A change to an internal class or a record cannot break callers, because they see none of them. */
    @Test
    public void showsOnlyPublicTypes() {
        ArchCondition<JavaMember> showNoInternalType = new ArchCondition<>("show no internal type") {
            @Override
            public void check(JavaMember member, ConditionEvents events) {
                Stream<JavaType> types = member instanceof JavaCodeUnit unit
                        ? Stream.concat(Stream.of(unit.getReturnType()), unit.getParameterTypes().stream())
                        : Stream.of(((JavaField) member).getType());
                types.flatMap(type -> type.getAllInvolvedRawTypes().stream())
                        .filter(resideInAPackage(INTERNAL).or(V1_TYPES))
                        .forEach(type -> events.add(SimpleConditionEvent.violated(member,
                                member.getFullName() + " shows " + type.getName())));
            }
        };
        members().that()
                .areDeclaredInClassesThat(
                        resideInAPackage(V2).and(resideOutsideOfPackage(INTERNAL)).and(resideOutsideOfPackage(COMPAT)))
                .and(DescribedPredicate.describe("are public or protected",
                        (JavaMember member) -> member.getOwner().getModifiers().contains(JavaModifier.PUBLIC)
                                && (member.getModifiers().contains(JavaModifier.PUBLIC)
                                        || member.getModifiers().contains(JavaModifier.PROTECTED))))
                .should(showNoInternalType)
                .check(LIBRARY);
    }
}
