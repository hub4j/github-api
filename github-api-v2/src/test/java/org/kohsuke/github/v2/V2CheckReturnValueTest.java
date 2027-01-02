package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Keeps {@code @CheckReturnValue} on the methods that send nothing. A caller who ignores their result, as in
 * {@code repo.labels().query(q -> q.pageSize(5));}, expects a request that never goes out.
 */
public class V2CheckReturnValueTest {

    /** A Javadoc comment, the annotations and the start of a method. */
    private static final Pattern METHOD = Pattern
            .compile("/\\*\\*((?:(?!\\*/).)*)\\*/\\R((?:\\s*@[^\\r\\n]*\\R)*)([^;{=]*\\([^;{=]*)[;{]", Pattern.DOTALL);

    /**
     * What the Javadoc of such a method says. {@link GHPending#poll()} says "Sends no request if", and can send one.
     */
    private static final Pattern SENDS_NOTHING = Pattern.compile("Sends\\s+no\\s+request[.:]");

    /**
     * Creates the test.
     */
    public V2CheckReturnValueTest() {
    }

    /**
     * The Javadoc of a method says that it sends nothing if, and only if, the method has the annotation.
     *
     * @throws IOException
     *             if a source file cannot be read
     */
    @Test
    public void annotationFitsJavadoc() throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.list(Path.of("src/main/java/org/kohsuke/github/v2"))) {
            files = all.filter(Files::isRegularFile).sorted().toList();
        }
        int annotated = 0;
        List<String> problems = new ArrayList<>();
        for (Path file : files) {
            for (Matcher method = METHOD.matcher(Files.readString(file)); method.find();) {
                String javadoc = method.group(1).replaceAll("\\R\\s*\\*", " ");
                boolean annotation = method.group(2).contains("@CheckReturnValue");
                annotated += annotation ? 1 : 0;
                if (annotation != SENDS_NOTHING.matcher(javadoc).find()) {
                    problems.add(file.getFileName() + ": " + method.group(3).strip().replaceAll("\\s+", " "));
                }
            }
        }
        assertThat(String.join("\n", problems), problems, empty());
        assertThat("the pattern finds the methods", annotated, greaterThan(300));
    }
}
