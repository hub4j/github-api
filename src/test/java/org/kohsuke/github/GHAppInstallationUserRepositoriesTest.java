package org.kohsuke.github;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

// TODO: Auto-generated Javadoc
/**
 * The Class GHAppInstallationUserRepositoriesTest.
 */
public class GHAppInstallationUserRepositoriesTest {

    private static void json(HttpExchange exchange, String body, String link) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (link != null) {
            exchange.getResponseHeaders().add("Link", link);
        }
        send(exchange, 200, body);
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private final List<String> requests = new ArrayList<>();

    private HttpServer server;

    private String base;

    private boolean paginated;

    /**
     * Create default GHAppInstallationUserRepositoriesTest instance
     */
    public GHAppInstallationUserRepositoriesTest() {
    }

    /**
     * Listing the repositories of a user installation asks the user installation endpoint.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listRepositoriesForUserAsksForTheUserInstallationList() throws IOException {
        GHAppInstallation installation = userInstallation();

        PagedSearchIterable<GHRepository> repositories = installation.listRepositoriesForUser();
        List<String> names = new ArrayList<>();
        for (GHRepository repository : repositories) {
            names.add(repository.getName());
        }

        assertThat(requests, hasItem("/user/installations/42/repositories"));
        assertThat(requests, not(hasItem("/installation/repositories")));
        assertThat(names, contains("repo-one", "repo-two"));
        assertThat(repositories.getTotalCount(), equalTo(2));
    }

    /**
     * Listing the repositories of a user installation follows pagination links.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listRepositoriesForUserFollowsPagination() throws IOException {
        paginated = true;
        GHAppInstallation installation = userInstallation();

        List<String> names = new ArrayList<>();
        for (GHRepository repository : installation.listRepositoriesForUser()) {
            names.add(repository.getName());
        }

        assertThat(requests,
                contains("/user",
                        "/user/installations",
                        "/user/installations/42/repositories",
                        "/user/installations/42/repositories?page=2"));
        assertThat(names, contains("repo-one", "repo-two", "repo-three"));
    }

    /**
     * Listing the repositories through the deprecated method keeps asking the installation token endpoint.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    @SuppressWarnings("deprecation")
    public void listRepositoriesKeepsAskingForTheTokensOwnList() throws IOException {
        GHAppInstallation installation = userInstallation();

        installation.listRepositories().toList();

        assertThat(requests, hasItem("/installation/repositories"));
        assertThat(requests, not(hasItem("/user/installations/42/repositories")));
    }

    /**
     * Start a local fake GitHub server.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Before
    public void startFakeGitHub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        base = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/", this::handle);
        server.start();
    }

    /**
     * Stop the local fake GitHub server.
     */
    @After
    public void stopFakeGitHub() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getQuery();
        requests.add(query == null ? path : path + "?" + query);
        switch (path) {
            case "/user" :
                json(exchange, "{\"login\":\"someone\",\"id\":1}", null);
                break;
            case "/user/installations" :
                json(exchange, "{\"total_count\":1,\"installations\":[{\"id\":42}]}", null);
                break;
            case "/user/installations/42/repositories" :
                if (!paginated) {
                    json(exchange,
                            "{\"total_count\":2,\"repositories\":[{\"id\":1,\"name\":\"repo-one\"},"
                                    + "{\"id\":2,\"name\":\"repo-two\"}]}",
                            null);
                } else if ("page=2".equals(query)) {
                    json(exchange, "{\"total_count\":3,\"repositories\":[{\"id\":3,\"name\":\"repo-three\"}]}", null);
                } else {
                    String link = "<" + base + "/user/installations/42/repositories?page=2>; rel=\"next\"";
                    json(exchange,
                            "{\"total_count\":3,\"repositories\":[{\"id\":1,\"name\":\"repo-one\"},"
                                    + "{\"id\":2,\"name\":\"repo-two\"}]}",
                            link);
                }
                break;
            case "/installation/repositories" :
                json(exchange, "{\"total_count\":0,\"repositories\":[]}", null);
                break;
            default :
                send(exchange, 404, "{}");
        }
    }

    private GHAppInstallation userInstallation() throws IOException {
        GitHub asUser = new GitHubBuilder().withEndpoint(base).withOAuthToken("user-access-token").build();
        return asUser.getMyself().getAppInstallations().toList().get(0);
    }
}
