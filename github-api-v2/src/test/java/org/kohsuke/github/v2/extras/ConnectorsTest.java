package org.kohsuke.github.v2.extras;

import com.sun.net.httpserver.HttpServer;
import okhttp3.Cache;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;
import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.extras.okhttp3.OkHttpGitHubConnector;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

/**
 * Sends requests to a server on this computer, with each HTTP client.
 */
public class ConnectorsTest {

    /** A directory for a cache. */
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final List<String> requests = new CopyOnWriteArrayList<>();

    private HttpServer server;

    /** The default needs nothing beside Java. */
    @Test
    public void httpClient() {
        check(GitHubConnector.DEFAULT);
    }

    /** Somebody who stops the program does not want to wait for the server. */
    @Test
    public void httpClientStopsOnInterrupt() {
        GitHub github = github(new HttpClientGitHubConnector());
        Thread.currentThread().interrupt();
        GHException e = assertThrows(GHException.class, () -> github.user("octocat").read());
        assertThat(e.getCause(), instanceOf(InterruptedIOException.class));
    }

    /** OkHttp is optional. */
    @Test
    public void okHttp() {
        check(new OkHttpGitHubConnector(new OkHttpClient()));
    }

    /**
     * With a cache, OkHttp asks the server each time whether the data changed, unless the caller allows it to be older.
     *
     * @throws IOException
     *             if there is no cache
     */
    @Test
    public void okHttpCache() throws IOException {
        OkHttpClient client = new OkHttpClient.Builder().cache(new Cache(folder.getRoot(), 1_000_000)).build();
        for (int i = 0; i < 2; i++) {
            assertThat(github(new OkHttpGitHubConnector(client)).user("octocat").read().getLogin(), is("octocat"));
        }
        assertThat(requests,
                contains("GET /users/octocat token me max-age=0 ", "GET /users/octocat token me max-age=0 "));
        requests.clear();
        GitHub relaxed = github(new OkHttpGitHubConnector(client, 60));
        assertThat(relaxed.user("octocat").read().getLogin(), is("octocat"));
        assertThat(requests.size(), is(0));
    }

    /**
     * Starts the server.
     *
     * @throws IOException
     *             if it does not start
     */
    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requests.add(exchange.getRequestMethod() + " " + path + " "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " "
                    + exchange.getRequestHeaders().getFirst("Cache-Control") + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean cached = "\"1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"));
            int status = cached ? 304 : path.equals("/users/nobody") ? 404 : 200;
            byte[] body = "{\"login\":\"octocat\",\"name\":\"o/r\"}".getBytes(StandardCharsets.UTF_8);
            if (status == 200) {
                exchange.getResponseHeaders().add("ETag", "\"1\"");
                exchange.getResponseHeaders().add("Cache-Control", "max-age=60");
            }
            exchange.sendResponseHeaders(status, cached ? -1 : body.length);
            if (!cached) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
    }

    /** Stops the server. */
    @After
    public void stop() {
        server.stop(0);
    }

    private void check(GitHubConnector connector) {
        GitHub github = github(connector);
        assertThat(github.user("octocat").read().getLogin(), is("octocat"));
        github.repository("o/r").labels().create("bug", o -> o.color("ff0000"));
        github.repository("o/r").label("bug").delete();
        assertThat(assertThrows(HttpException.class, () -> github.user("nobody").read()).getStatusCode(), is(404));
        assertThat(requests,
                contains("GET /users/octocat token me null ",
                        "POST /repos/o/r/labels token me null {\"color\":\"ff0000\",\"name\":\"bug\"}",
                        "DELETE /repos/o/r/labels/bug token me null ",
                        "GET /users/nobody token me null "));
    }

    private GitHub github(GitHubConnector connector) {
        return new GitHubBuilder().withEndpoint("http://localhost:" + server.getAddress().getPort())
                .withOAuthToken("me")
                .withConnector(connector)
                .build();
    }
}
