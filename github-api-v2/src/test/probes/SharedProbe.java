import org.kohsuke.github.authorization.AuthorizationProvider;
import org.kohsuke.github.authorization.ImmutableAuthorizationProvider;
import org.kohsuke.github.connector.GitHubConnector;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;
import org.kohsuke.github.v2.HttpException;
import org.kohsuke.github.v2.compat.V1Adapters;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** An application that has a connector and credentials for 1.x, and gives them to 2.x too. */
public class SharedProbe {
    public static List<String> run(String address) throws Exception {
        AtomicInteger sent = new AtomicInteger();
        GitHubConnector connector = request -> {
            sent.incrementAndGet();
            return GitHubConnector.DEFAULT.send(request);
        };
        AuthorizationProvider credentials = ImmutableAuthorizationProvider.fromOauthToken("shared", "octocat");

        List<String> seen = new ArrayList<>();
        org.kohsuke.github.GitHub old = new org.kohsuke.github.GitHubBuilder().withEndpoint(address)
                .withConnector(connector)
                .withAuthorizationProvider(credentials)
                .build();
        seen.add(old.getRepository("o/r").getDescription());

        GitHub github = new GitHubBuilder().withEndpoint(address)
                .withConnector(V1Adapters.connector(connector))
                .withAuthorizationProvider(V1Adapters.authorization(credentials))
                .build();
        seen.add(github.repository("o/r").read().getDescription());
        try {
            github.user("nobody").read();
        } catch (HttpException e) {
            seen.add("" + e.getStatusCode());
        }
        seen.add("" + sent.get());
        return seen;
    }
}
