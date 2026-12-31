package org.kohsuke.github.v2;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * One application can load the 1.x jar and the finished 2.x jar together. The probes in {@code src/test/probes} are
 * what such an application has. Each test compiles them against only the jars that they may use.
 */
public class CoexistenceIT {

    /** The 1.x jar of the build. */
    private static final Path DEPENDENCY = Path.of(
            URI.create(org.kohsuke.github.GitHub.class.getProtectionDomain().getCodeSource().getLocation().toString()));

    private static final Path V1 = jar("v1.jar", DEPENDENCY.toString());
    private static final Path V2 = jar("v2.jar", "");

    private static final String V1_CALLS = "[GET /repos/o/r token one, GET /repos/o/r/labels token one]";
    private static final String V2_CALLS = "[GET /repos/o/r token two, GET /repos/o/r/labels token two,"
            + " POST /repos/o/r/labels token two, GET /users/nobody none]";

    private static Path jar(String property, String standard) {
        String given = System.getProperty(property, "");
        String path = given.isEmpty() ? standard : given;
        assertTrue(property + " has to be a jar, not '" + path + "'", Files.isRegularFile(Path.of(path)));
        return Path.of(path);
    }

    private static String moduleName(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            return file.getManifest().getMainAttributes().getValue("Automatic-Module-Name");
        }
    }

    /** The names that the class loader sees, without what a jar has for itself. */
    private static Set<String> names(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            return file.stream()
                    .filter(entry -> !entry.isDirectory())
                    .map(JarEntry::getName)
                    .map(name -> name.replaceFirst("^META-INF/versions/\\d+/", ""))
                    .filter(name -> !name.equals("META-INF/MANIFEST.MF") && !name.startsWith("META-INF/maven/"))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    /** The jars that the application has beside the two libraries. */
    private static List<Path> runtime() {
        return Stream.of(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(Path::of)
                .filter(path -> path.toString().endsWith(".jar") && !path.equals(DEPENDENCY))
                .toList();
    }

    private static URL url(Path path) {
        try {
            return path.toUri().toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());

    private HttpServer server;

    /**
     * The 1.x jar is first on the class path.
     *
     * @throws Exception
     *             if a probe does not compile or fails
     */
    @Test
    public void bothWorkWithV1First() throws Exception {
        assertBothWork(List.of(V1, V2));
    }

    /**
     * The 2.x jar is first on the class path.
     *
     * @throws Exception
     *             if a probe does not compile or fails
     */
    @Test
    public void bothWorkWithV2First() throws Exception {
        assertBothWork(List.of(V2, V1));
    }

    /**
     * An application on the module path needs both names.
     *
     * @throws IOException
     *             if a jar cannot be read
     */
    @Test
    public void moduleNamesDiffer() throws IOException {
        assertNotEquals(moduleName(V1), moduleName(V2));
    }

    /**
     * The class loader takes one of two files with the same name.
     *
     * @throws IOException
     *             if a jar cannot be read
     */
    @Test
    public void namesDiffer() throws IOException {
        Set<String> both = names(V1);
        both.retainAll(names(V2));
        assertEquals("names in both jars", Set.of(), both);
    }

    /**
     * Starts a GitHub that knows one repository.
     *
     * @throws IOException
     *             if no port is free
     */
    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::answer);
        server.start();
    }

    /**
     * Stops it.
     */
    @After
    public void stop() {
        server.stop(0);
    }

    /**
     * Two modules cannot have the same package.
     *
     * @throws IOException
     *             if a jar cannot be read
     */
    @Test
    public void v2ClassesAreInItsPackages() throws IOException {
        List<String> others = names(V2).stream()
                .filter(name -> name.endsWith(".class") && !name.startsWith("org/kohsuke/github/v2/"))
                .toList();
        assertEquals("classes of 2.x in packages of 1.x", List.of(), others);
    }

    /**
     * One application calls both libraries, and 2.x uses the connector and the credentials of 1.x.
     *
     * @throws Exception
     *             if a probe does not compile or fails
     */
    @Test
    public void v2SharesTheConnectionOfV1() throws Exception {
        for (List<Path> order : List.of(List.of(V1, V2), List.of(V2, V1))) {
            requests.clear();
            assertEquals("[description, description, 404, 3]", run("SharedProbe", order));
            assertEquals("[GET /repos/o/r token shared, GET /repos/o/r token shared, GET /users/nobody token shared]",
                    requests.toString());
        }
    }

    /**
     * An application that has no 1.x jar.
     *
     * @throws Exception
     *             if a probe does not compile or fails
     */
    @Test
    public void v2WorksWithoutV1() throws Exception {
        assertEquals("[description, one, two, created, 404]", run("V2Probe", List.of(V2)));
        assertEquals(V2_CALLS, requests.toString());
    }

    private void answer(HttpExchange exchange) throws IOException {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        String path = exchange.getRequestURI().getPath();
        requests.add(exchange.getRequestMethod() + " " + path + " " + (authorization == null ? "none" : authorization));
        String label = "{\"id\":1,\"name\":\"%s\",\"url\":\"" + server.getAddress() + "\"}";
        String body = switch (path) {
            case "/repos/o/r" -> "{\"id\":1,\"name\":\"r\",\"full_name\":\"o/r\",\"description\":\"description\"}";
            case "/repos/o/r/labels" -> exchange.getRequestMethod().equals("POST")
                    ? label.formatted("created")
                    : "[" + label.formatted("one") + "," + label.formatted("two") + "]";
            default -> null;
        };
        byte[] bytes = (body == null ? "{\"message\":\"Not Found\"}" : body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(body == null ? 404 : 200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private void assertBothWork(List<Path> order) throws Exception {
        assertEquals("[description, one, two]", run("V1Probe", order));
        assertEquals(V1_CALLS, requests.toString());
        requests.clear();
        assertEquals("[description, one, two, created, 404]", run("V2Probe", order));
        assertEquals(V2_CALLS, requests.toString());
    }

    /** Compiles a probe and runs it, with nothing on its class path but the given jars and the runtime. */
    private String run(String probe, List<Path> libraries) throws Exception {
        List<Path> classpath = Stream.concat(libraries.stream(), runtime().stream()).toList();
        Path classes = Files.createTempDirectory(Path.of("target"), "probe");
        int result = ToolProvider.getSystemJavaCompiler()
                .run(null,
                        null,
                        null,
                        "-proc:none",
                        "-cp",
                        classpath.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator)),
                        "-d",
                        classes.toString(),
                        "src/test/probes/" + probe + ".java");
        assertEquals(probe + " does not compile against " + libraries, 0, result);
        URL[] urls = Stream.concat(classpath.stream(), Stream.of(classes)).map(CoexistenceIT::url).toArray(URL[]::new);
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            String address = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
            return loader.loadClass(probe).getMethod("run", String.class).invoke(null, address).toString();
        }
    }
}
