package org.kohsuke.github;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.junit.Assert.fail;

/**
 * AOT test to check if the required classes are registered for reflections / serialization. WARNING: This test needs to
 * be run with maven as a plugin is required to generate the AOT information first.
 */
@SpringBootTest
public class AotIntegrationTest {

    private static final Predicate<Class<?>> recordsOnly = Class::isRecord;

    private static final Predicate<Class<?>> creatorsOnly = type -> Arrays.stream(type.getDeclaredConstructors())
            .anyMatch(constructor -> constructor.isAnnotationPresent(JsonCreator.class));

    /** The names of the classes of the 2.x API in one directory, or of the GitHub types of the 2.x API if none. */
    private static List<String> v2ClassNames(String directory, Predicate<Class<?>> wanted) throws IOException {
        String prefix = "org.kohsuke.github.v2" + (directory.isEmpty() ? "" : "." + directory.replace('/', '.'));
        Path folder = Path.of("./target/classes/" + prefix.replace('.', '/'));
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String simple = file.getFileName().toString();
                if (!simple.endsWith(".class") || (directory.isEmpty() && !simple.startsWith("GH"))) {
                    continue;
                }
                String name = prefix + "." + simple.substring(0, simple.length() - ".class".length());
                try {
                    if (wanted.test(Class.forName(name, false, AotIntegrationTest.class.getClassLoader()))) {
                        names.add(name);
                    }
                } catch (ClassNotFoundException | LinkageError e) {
                    throw new IOException("cannot load " + name, e);
                }
            }
        }
        return names;
    }

    /**
     * Create default AotIntegrationTest instance
     */
    public AotIntegrationTest() {
    }

    /**
     * Test to check if all required classes are registered for AOT.
     *
     * @throws IOException
     *             if the files to test can not be read
     */
    @Test
    public void testIfAllRequiredClassesAreRegisteredForAot() throws IOException {
        String artifactId = System.getProperty("test.projectArtifactId", "default");

        Stream<String> providedReflectionConfigStreamOfNames = readAotConfigToStreamOfClassNames(
                "./target/classes/META-INF/native-image/org.kohsuke/" + artifactId + "/reflect-config.json");
        Stream<String> providedNoReflectStreamOfNames = Files
                .lines(Path.of("./target/test-classes/no-reflect-and-serialization-list"));
        Stream<String> providedSerializationStreamOfNames = readAotConfigToStreamOfClassNames(
                "./target/classes/META-INF/native-image/org.kohsuke/" + artifactId + "/serialization-config.json");
        Stream<String> providedAotConfigClassNamesPart = Stream
                .concat(providedSerializationStreamOfNames,
                        Stream.concat(providedReflectionConfigStreamOfNames, providedNoReflectStreamOfNames))
                .distinct();
        List<String> providedReflectionAndNoReflectionConfigNames = providedAotConfigClassNamesPart
                .collect(Collectors.toList());

        Stream<String> generatedReflectConfigStreamOfClassNames = readAotConfigToStreamOfClassNames(
                "./target/spring-aot/test/resources/META-INF/native-image/org.kohsuke/" + artifactId
                        + "/reflect-config.json");
        Stream<String> generatedSerializationStreamOfNames = readAotConfigToStreamOfClassNames(
                "./target/spring-aot/test/resources/META-INF/native-image/org.kohsuke/" + artifactId
                        + "/serialization-config.json");
        Stream<String> generatedAotConfigClassNames = Stream.concat(generatedReflectConfigStreamOfClassNames,
                generatedSerializationStreamOfNames);

        List<String> missingClasses = generatedAotConfigClassNames
                .filter(name -> !providedReflectionAndNoReflectionConfigNames.contains(name))
                .collect(Collectors.toList());

        if (!missingClasses.isEmpty()) {
            try {
                String errorTemplate = Files
                        .readString(Path.of("./target/test-classes/reflection-and-serialization-test-error-message"));
                String classList = missingClasses.stream().map(name -> "  - " + name).collect(Collectors.joining("\n"));
                fail(String.format(errorTemplate, classList));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

    }

    /**
     * Test that every record type of the 2.x API, and every type that Jackson creates from GitHub's data, is registered
     * for reflection, and that each record is registered with all of its record components. Without the components, a
     * native image cannot read the record's fields.
     *
     * @throws IOException
     *             if the files to test can not be read
     */
    @Test
    public void testV2RecordAndResponseTypesAreRegisteredWithRecordComponents() throws IOException {
        String artifactId = System.getProperty("test.projectArtifactId", "default");
        Path reflectConfig = Path
                .of("./target/classes/META-INF/native-image/org.kohsuke/" + artifactId + "/reflect-config.json");
        ArrayNode entries = (ArrayNode) JsonMapper.builder().build().readTree(Files.readAllBytes(reflectConfig));
        Map<String, JsonNode> registered = new HashMap<>();
        entries.forEach(entry -> registered.put(entry.get("name").asText(), entry));

        List<String> problems = new ArrayList<>();
        for (String name : v2ClassNames("internal/records", recordsOnly)) {
            JsonNode entry = registered.get(name);
            if (entry == null) {
                problems.add(name + " is not registered for reflection");
            } else if (!entry.path("allRecordComponents").asBoolean(false)) {
                problems.add(name + " is registered without allRecordComponents");
            }
        }
        for (String name : v2ClassNames("", creatorsOnly)) {
            if (!registered.containsKey(name)) {
                problems.add(name + " is not registered for reflection");
            }
        }
        assertThat("v2 types that a native image cannot read:\n" + String.join("\n", problems), problems, empty());
    }

    private Stream<String> readAotConfigToStreamOfClassNames(String reflectionConfig) throws IOException {
        byte[] reflectionConfigFileAsBytes = Files.readAllBytes(Path.of(reflectionConfig));
        // Test methods are allowed to directly use whatever jackson is available.
        ArrayNode reflectConfigJsonArray = (ArrayNode) JsonMapper.builder()
                .build()
                .readTree(reflectionConfigFileAsBytes);
        return StreamSupport
                .stream(Spliterators.spliteratorUnknownSize(reflectConfigJsonArray.iterator(), Spliterator.ORDERED),
                        false)
                .map(jsonNode -> jsonNode.get("name"))
                .map(JsonNode::toString)
                .map(reflectConfigEntryClassName -> reflectConfigEntryClassName.replace("\"", ""))
                .filter(x -> x.contains("org.kohsuke.github"))
                .filter(x -> !x.contains("org.kohsuke.github.AotTest"));
    }
}
