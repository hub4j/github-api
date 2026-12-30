import org.kohsuke.github.GHLabel;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;

import java.util.ArrayList;
import java.util.List;

/** What an application does with 1.x. */
public class V1Probe {
    public static List<String> run(String address) throws Exception {
        GitHub github = new GitHubBuilder().withEndpoint(address).withOAuthToken("one", "octocat").build();
        List<String> seen = new ArrayList<>();
        GHRepository repository = github.getRepository("o/r");
        seen.add(repository.getDescription());
        for (GHLabel label : repository.listLabels()) {
            seen.add(label.getName());
        }
        return seen;
    }
}
