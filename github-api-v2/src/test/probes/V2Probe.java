import org.kohsuke.github.v2.GHLabel;
import org.kohsuke.github.v2.GHRepository;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;
import org.kohsuke.github.v2.HttpException;

import java.util.ArrayList;
import java.util.List;

/** What an application does with 2.x. It compiles without 1.x. */
public class V2Probe {
    public static List<String> run(String address) {
        GitHub github = new GitHubBuilder().withEndpoint(address).withOAuthToken("two").build();
        List<String> seen = new ArrayList<>();
        GHRepository repository = github.repository("o/r").read();
        seen.add(repository.getDescription());
        for (GHLabel label : repository.labels().items()) {
            seen.add(label.getName());
        }
        seen.add(repository.labels().create("created").getName());
        try {
            new GitHubBuilder().withEndpoint(address).build().user("nobody").read();
        } catch (HttpException e) {
            seen.add("" + e.getStatusCode());
        }
        return seen;
    }
}
