package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;

/**
 * Checks what a GraalVM native image can create from JSON. It knows only the classes of the configuration, and an
 * application finds out about a missing one only when it runs.
 */
public class V2NativeImageTest {

    private static final Path CLASSES = Path.of("target/classes");

    private static final Path CONFIGURATION = Path
            .of("src/main/resources/META-INF/native-image/org.kohsuke/github-api-v2/reflect-config.json");

    private static final Path WITHOUT_REFLECTION = Path.of("src/test/resources/v2-no-reflection-list");

    private static List<String> classNames() throws IOException {
        try (Stream<Path> files = Files.walk(CLASSES.resolve("org/kohsuke/github/v2"))) {
            return files.map(file -> CLASSES.relativize(file).toString())
                    .filter(name -> name.endsWith(".class"))
                    .map(name -> name.replace(".class", "").replace('/', '.').replace('\\', '.'))
                    .sorted()
                    .toList();
        }
    }

    private static boolean comesFromJson(Class<?> type) {
        return type.isRecord() && type.getName().contains(".internal.records.")
                || Arrays.stream(type.getDeclaredConstructors())
                        .anyMatch(constructor -> constructor.isAnnotationPresent(JsonCreator.class));
    }

    private static Map<String, JsonNode> configuration() throws IOException {
        Map<String, JsonNode> entries = new TreeMap<>();
        new ObjectMapper().readTree(CONFIGURATION.toFile())
                .forEach(entry -> entries.put(entry.get("name").asText(), entry));
        return entries;
    }

    /**
     * Jackson reads a record through its components, so the configuration has to name them too.
     *
     * @throws Exception
     *             if a class is missing
     */
    @Test
    public void everyClassFromJsonIsConfigured() throws Exception {
        Map<String, JsonNode> configuration = configuration();
        List<String> problems = new ArrayList<>();
        for (String name : classNames()) {
            Class<?> type = Class.forName(name, false, V2NativeImageTest.class.getClassLoader());
            JsonNode entry = configuration.get(name);
            if (entry == null) {
                if (comesFromJson(type)) {
                    problems.add(name + " is missing");
                }
            } else if (type.isRecord() && !entry.path("allRecordComponents").asBoolean(false)) {
                problems.add(name + " has no allRecordComponents");
            }
        }
        assertThat(String.join("\n", problems), problems, empty());
    }

    /**
     * Somebody decided for each class, and nobody left an entry for a class that is gone.
     *
     * @throws IOException
     *             if a file is missing
     */
    @Test
    public void everyClassIsInOneList() throws IOException {
        List<String> listed = new ArrayList<>(Files.readAllLines(WITHOUT_REFLECTION));
        listed.addAll(configuration().keySet());
        List<String> problems = new ArrayList<>();
        new TreeSet<>(listed).stream()
                .filter(name -> listed.indexOf(name) != listed.lastIndexOf(name))
                .forEach(name -> problems.add(name + " is there twice"));
        List<String> classes = classNames();
        classes.stream().filter(name -> !listed.contains(name)).forEach(name -> problems.add(name + " is missing"));
        listed.stream().filter(name -> !classes.contains(name)).forEach(name -> problems.add(name + " does not exist"));
        assertThat(CONFIGURATION + " lists the classes that Jackson creates, and " + WITHOUT_REFLECTION
                + " the others:\n" + String.join("\n", problems), problems, empty());
    }
}
