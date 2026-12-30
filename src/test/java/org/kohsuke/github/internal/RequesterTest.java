package org.kohsuke.github.internal;

import org.junit.Test;
import org.kohsuke.github.GHUser;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.assertThrows;

/**
 * Tests {@link Requester} from outside the package of {@link GitHub}.
 */
public class RequesterTest {

    /**
     * An object read by the request must keep its {@link GitHub}, or it cannot load its own details.
     *
     * @throws Exception
     *             if a request fails
     */
    @Test
    public void ofReadsObjectsThatCanSendRequests() throws Exception {
        List<String> paths = new ArrayList<>();
        GitHub gitHub = new GitHubBuilder().withConnector(request -> {
            String path = request.url().getPath();
            paths.add(path);
            String json = path.equals("/partial")
                    ? "{\"login\":\"octocat\",\"url\":\"https://api.github.com/users/octocat\"}"
                    : "{\"login\":\"octocat\",\"name\":\"Mona\"}";
            return new GitHubConnectorResponse.ByteArrayResponse(request, 200, Map.of()) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
                }
            };
        }).build();

        GHUser user = Requester.of(gitHub).withUrlPath("/partial").fetch(GHUser.class);

        assertThat(user.getName(), equalTo("Mona"));
        assertThat(paths, contains("/partial", "/users/octocat"));
    }

    /**
     * Other code must not be able to set how requests are created, even before {@link GitHub} is loaded. Otherwise it
     * could stop {@link GitHub} from loading.
     */
    @Test
    public void setFactoryRejectsOtherCallers() {
        assertThrows(IllegalCallerException.class, () -> Requester.setFactory(unused -> null));

        assertThat(Requester.of(GitHub.offline()).getClass(), equalTo(Requester.class));
    }
}
