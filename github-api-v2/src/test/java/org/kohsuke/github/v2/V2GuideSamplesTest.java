package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Compiles the Java samples of the user guide, so that a change of the API cannot leave them behind. It does not run
 * them.
 */
public class V2GuideSamplesTest {

    /** One sample as a class. Line 1 holds everything before the sample, so the sample starts on line 2. */
    private static final class Sample extends SimpleJavaFileObject {
        private final String code;
        private final int lineInGuide;
        private final Path guide;

        Sample(Path guide, int lineInGuide, String code) {
            super(URI.create("string:///Sample.java"), Kind.SOURCE);
            this.guide = guide;
            this.lineInGuide = lineInGuide;
            this.code = BEFORE + "\n" + code + "\n} }";
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return code;
        }

        List<String> errors() {
            DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
            List<String> options = List
                    .of("-proc:none", "-cp", System.getProperty("java.class.path"), "-d", "target/guide-samples");
            COMPILER.getTask(null, null, problems, options, null, List.of(this)).call();
            return problems.getDiagnostics()
                    .stream()
                    .filter(problem -> problem.getKind() == Diagnostic.Kind.ERROR)
                    .map(problem -> guide + ":" + (lineInGuide + problem.getLineNumber() - 2) + ": "
                            + problem.getMessage(Locale.ENGLISH))
                    .toList();
        }
    }

    /** What the samples use without declaring it. */
    private static final String BEFORE = """
            import com.fasterxml.jackson.databind.*;
            import java.io.*;
            import java.net.*;
            import java.nio.charset.*;
            import java.nio.file.*;
            import java.time.*;
            import java.util.*;
            import org.kohsuke.github.v2.*;
            import org.kohsuke.github.v2.authorization.*;
            class Sample {
            static GitHub github;
            static GHRepositoryReference repo;
            static GHIssue issue;
            static GHPullRequest pull;
            static GHPullRequestSummary summary;
            static GHReleaseReference release;
            static GHEventPayload payload;
            static boolean onlyMine;
            static Path target;
            static byte[] body, content;
            static String eventName, secret, signatureHeader;
            static void run() throws Exception {
            """.replace('\n', ' ');

    private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();

    private static final Pattern SAMPLE = Pattern.compile("^```java\\R(.*?)^```", Pattern.DOTALL | Pattern.MULTILINE);

    private static List<Path> guides() throws IOException {
        try (Stream<Path> parts = Files.list(Path.of("docs/guide"))) {
            return Stream.concat(Stream.of(Path.of("docs/user-guide.md")), parts.sorted()).toList();
        }
    }

    private static List<Sample> samples(Path guide, String text) {
        List<Sample> samples = new ArrayList<>();
        for (Matcher sample = SAMPLE.matcher(text); sample.find();) {
            int line = (int) text.substring(0, sample.start(1)).lines().count() + 1;
            samples.add(new Sample(guide, line, sample.group(1)));
        }
        return samples;
    }

    /**
     * Create default V2GuideSamplesTest instance
     */
    public V2GuideSamplesTest() {
    }

    /**
     * Each sample compiles against the library.
     *
     * @throws IOException
     *             if a guide cannot be read
     */
    @Test
    public void compile() throws IOException {
        Files.createDirectories(Path.of("target/guide-samples"));
        List<String> errors = new ArrayList<>();
        for (Path guide : guides()) {
            List<Sample> samples = samples(guide, Files.readString(guide));
            assertThat("samples in " + guide, samples, not(empty()));
            samples.forEach(sample -> errors.addAll(sample.errors()));
        }
        assertThat(String.join("\n", errors), errors, empty());
    }

    /** A sample that does not compile is reported with its line in the guide, also with the line ends of Windows. */
    @Test
    public void reportsTheLine() {
        String text = "# Title\n\n```java\nrepo.read();\nrepo.nothing();\n```\n\n```text\nno code\n```\n";
        for (String guide : List.of(text, text.replace("\n", "\r\n"))) {
            List<Sample> samples = samples(Path.of("guide.md"), guide);
            assertThat(samples, hasSize(1));
            assertThat(samples.get(0).errors(), contains(startsWith("guide.md:5: cannot find symbol")));
        }
    }
}
