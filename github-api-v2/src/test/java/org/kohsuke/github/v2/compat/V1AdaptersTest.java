package org.kohsuke.github.v2.compat;

import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GHNotFoundException;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertThrows;

/**
 * Tests that a connector and credentials for 1.x work in 2.x too.
 */
public class V1AdaptersTest {

    /** Answers with a packed body, as GitHub does. */
    private static final class Response extends GitHubConnectorResponse.ByteArrayResponse {

        private boolean closed;

        Response(GitHubConnectorRequest request, int status) {
            super(request, status, Map.of("Content-Encoding", List.of("gzip")));
        }

        @Override
        public void close() throws IOException {
            super.close();
            closed = true;
        }

        @Override
        protected InputStream rawBodyStream() throws IOException {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            try (GZIPOutputStream out = new GZIPOutputStream(packed)) {
                out.write("{\"login\":\"octocat\",\"name\":\"bug\"}".getBytes(StandardCharsets.UTF_8));
            }
            return new ByteArrayInputStream(packed.toByteArray());
        }
    }

    /** The provider of 1.x gives the same value to both clients. Its errors look like those of 2.x. */
    @Test
    public void authorization() {
        List<String> sent = new ArrayList<>();
        GitHubBuilder builder = new GitHubBuilder().withConnector(V1Adapters.connector(request -> {
            sent.add(request.header("Authorization"));
            return new Response(request, 200);
        }));
        builder.withAuthorizationProvider(V1Adapters.authorization(() -> "token old")).build().user("octocat").read();
        assertThat(sent, contains("token old"));

        RuntimeException old = new org.kohsuke.github.GHException("no installation");
        GitHub failing = builder.withAuthorizationProvider(V1Adapters.authorization(() -> {
            throw old;
        })).build();
        GHException e = assertThrows(GHException.class, () -> failing.user("octocat").read());
        assertThat(e.getCause().getCause(), sameInstance(old));
        assertThat(sent.size(), is(1));
    }

    /** The connector of 1.x gets the whole request, and unpacks the body by itself. */
    @Test
    public void connector() {
        List<String> sent = new ArrayList<>();
        List<Response> responses = new ArrayList<>();
        GitHub github = new GitHubBuilder().withConnector(V1Adapters.connector(request -> {
            String body = request.hasBody()
                    ? new String(request.body().readAllBytes(), StandardCharsets.UTF_8) + " " + request.contentType()
                    : "";
            sent.add(request.method() + " " + request.url().getPath() + " " + body);
            assertThat(request.allHeaders().get("Accept"), contains(request.header("Accept")));
            responses.add(new Response(request, request.url().getPath().endsWith("/nobody") ? 404 : 200));
            return responses.get(responses.size() - 1);
        })).build();

        assertThat(github.user("octocat").read().getLogin(), is("octocat"));
        assertThat(github.repository("o/r").labels().create("bug", o -> o.color("ff0000")).getName(), is("bug"));
        assertThat(assertThrows(GHNotFoundException.class, () -> github.user("nobody").read()).getMessage(),
                is("https://api.github.com/users/nobody {\"login\":\"octocat\",\"name\":\"bug\"}"));

        assertThat(sent,
                contains("GET /users/octocat ",
                        "POST /repos/o/r/labels {\"color\":\"ff0000\",\"name\":\"bug\"} application/json",
                        "GET /users/nobody "));
        assertThat(responses.stream().allMatch(response -> response.closed), is(true));
    }

    /** A missing part is a mistake that shows at once. */
    @Test
    public void nullIsRejected() {
        assertThrows(NullPointerException.class, () -> V1Adapters.authorization(null));
        assertThrows(NullPointerException.class, () -> V1Adapters.connector(null));
    }
}
