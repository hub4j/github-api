package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertThrows;

/**
 * Tests where a connection gets its address and its credentials.
 */
public class GitHubBuilderTest {

    /** Gets the address and the credentials that a request goes with. */
    private static String sent(GitHubBuilder builder) {
        List<String> sent = new ArrayList<>();
        builder.withConnector(request -> {
            if (request.url().getPath().equals("/rate_limit")) {
                return new V2TestBase.Response(request,
                        200,
                        "{\"resources\":{\"core\":{\"limit\":60,\"used\":1,\"remaining\":59,\"reset\":4000000000}}}",
                        Map.of());
            }
            sent.add(request.url() + " " + request.header("Authorization"));
            return new V2TestBase.Response(request, 200, "{}", Map.of());
        }).build().meta().read();
        assertThat(sent.size(), is(1));
        return sent.get(0);
    }

    /** Each method for a token puts another word before it. */
    @Test
    public void credentials() {
        assertThat(sent(new GitHubBuilder()), is("https://api.github.com/meta null"));
        assertThat(sent(new GitHubBuilder().withOAuthToken("a")), is("https://api.github.com/meta token a"));
        assertThat(sent(new GitHubBuilder().withAppInstallationToken("a")), is("https://api.github.com/meta token a"));
        assertThat(sent(new GitHubBuilder().withJwtToken("a")), is("https://api.github.com/meta Bearer a"));
        assertThat(sent(new GitHubBuilder().withAuthorizationProvider(() -> "Basic a")),
                is("https://api.github.com/meta Basic a"));
    }

    /** People write the names of environment variables in both cases. */
    @Test
    public void environment() {
        assertThat(sent(GitHubBuilder.fromEnvironment(Map.of("GITHUB_OAUTH",
                "a",
                "github_endpoint",
                "https://ghe.example.com/api/v3",
                "HOME",
                "/",
                "oauth",
                "b"))), is("https://ghe.example.com/api/v3/meta token a"));
        assertThat(GitHubBuilder.fromEnvironment().build().getApiUrl(), startsWith("http"));
    }

    /** A handler has two jobs: it says what happened, or it waits. */
    @Test
    public void handlers() {
        List<Integer> handled = new ArrayList<>();
        int[] statuses = { 429, 403, 200 };
        int[] next = { 0 };
        new GitHubBuilder().withAbuseLimitHandler(response -> handled.add(response.statusCode()))
                .withRateLimitHandler(response -> handled.add(-response.statusCode()))
                .withConnector(request -> new V2TestBase.Response(request,
                        statuses[next[0]++],
                        "{}",
                        Map.of("X-RateLimit-Remaining", List.of("0"))))
                .build()
                .meta()
                .read();
        assertThat(handled, contains(429, -403));
    }

    /** Nothing works without them, so the builder rejects null at once. */
    @Test
    public void nullIsRejected() {
        GitHubBuilder builder = new GitHubBuilder();
        assertThrows(NullPointerException.class, () -> builder.withAbuseLimitHandler(null));
        assertThrows(NullPointerException.class, () -> builder.withAuthorizationProvider(null));
        assertThrows(NullPointerException.class, () -> builder.withConnector(null));
        assertThrows(NullPointerException.class, () -> builder.withEndpoint(null));
        assertThrows(NullPointerException.class, () -> builder.withRateLimitChecker(null));
        assertThrows(NullPointerException.class, () -> builder.withRateLimitHandler(null));
    }

    /**
     * The file has the same names as the environment, without the prefix.
     *
     * @throws IOException
     *             if the test cannot write the file
     */
    @Test
    public void propertyFile() throws IOException {
        Path home = Files.createTempDirectory("home");
        Path file = home.resolve(".github");
        Files.writeString(file, "jwt=a\nendpoint=https://ghe.example.com/api/v3/\n");
        assertThat(sent(GitHubBuilder.fromPropertyFile(file.toString())),
                is("https://ghe.example.com/api/v3/meta Bearer a"));

        String realHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            assertThat(sent(GitHubBuilder.fromPropertyFile()), is("https://ghe.example.com/api/v3/meta Bearer a"));
        } finally {
            System.setProperty("user.home", realHome);
            Files.delete(file);
            Files.delete(home);
        }
        GHException e = assertThrows(GHException.class, () -> GitHubBuilder.fromPropertyFile(file.toString()));
        assertThat(e.getMessage(), is("Cannot read " + file));
        assertThat(sent(GitHubBuilder.fromProperties(new Properties())), is("https://api.github.com/meta null"));
    }

    /** A checker without a target is for the requests that have no limit of their own. */
    @Test
    public void rateLimitChecker() {
        List<Integer> limits = new ArrayList<>();
        assertThat(sent(new GitHubBuilder().withRateLimitChecker((limit, count) -> {
            limits.add(limit.getLimit());
            return false;
        })), is("https://api.github.com/meta null"));
        assertThat(limits, contains(60));
    }
}
