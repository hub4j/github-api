package org.kohsuke.github;

import org.junit.Before;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks that a name from the caller stays below the address that the library puts it in.
 */
public class GitHubRequestPathTest {

    private static final class Response extends GitHubConnectorResponse {
        private final String body;

        Response(GitHubConnectorRequest request, String body) {
            super(request, 200, Collections.emptyMap());
            this.body = body;
        }

        @Override
        public InputStream bodyStream() {
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() {
            // nothing to close
        }
    }

    private static final String API = "https://api.github.com";

    private String branchName;
    private GitHub gitHub;
    private GHIssue issue;
    private String labelUrl = API + "/repos/o/r/labels/bug";
    private GHRepository repository;
    private final List<String> requests = new ArrayList<>();

    /**
     * Answers with an issue, a label, or a repository.
     *
     * @throws IOException
     *             if a request fails
     */
    @Before
    public void connect() throws IOException {
        gitHub = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            String path = request.url().toString().substring(API.length());
            requests.add(request.method() + " " + path);
            String body = "{\"name\":\"r\",\"full_name\":\"o/r\",\"owner\":{\"login\":\"o\"}}";
            if (path.endsWith("/required_signatures")) {
                body = "{\"enabled\":true}";
            } else if (path.endsWith("/protection")) {
                body = "{\"url\":\"" + API + "/repos/o/r/branches/" + branchName + "/protection\"}";
            } else if (path.contains("/branches/")) {
                body = "{\"name\":\"" + branchName + "\",\"protection_url\":\"" + API + "/repos/o/r/branches/"
                        + branchName + "/protection\"}";
            } else if (request.method().equals("PUT") && path.contains("/contents/")) {
                body = "{\"content\":{\"path\":\"f\"},\"commit\":{\"sha\":\"abc\"}}";
            } else if (path.endsWith("/issues/1")) {
                body = "{\"number\":1,\"url\":\"" + API + path + "\"}";
            } else if (path.contains("/labels/") && request.method().equals("GET")) {
                body = "{\"name\":\"x\",\"url\":\"" + labelUrl + "\"}";
            } else if (path.contains("/contents/") || path.contains("/labels")) {
                body = "[]";
            }
            return new Response(request, body);
        }).build();
        repository = gitHub.getRepository("o/r");
        issue = repository.getIssue(1);
        requests.clear();
    }

    /**
     * A name cannot lead to another address.
     */
    @Test
    public void namesStayInPlace() {
        for (String name : new String[]{ "..", "../..", "../../..", "a/../../b", "bug/..", ".", "", "a/." }) {
            checkRejected(() -> issue.removeLabel(name));
            checkRejected(() -> repository.getLabel(name));
        }
        checkRejected(() -> repository.getFileContent("../../other/contents/secret"));
        checkRejected(() -> repository.getDirectoryContent("."));
        checkRejected(() -> repository.getDirectoryContent("./src"));
        checkRejected(() -> repository.getBranch("../.."));
        checkRejected(() -> gitHub.getUser("../repos/o/r"));
        checkRejected(() -> gitHub.getRepository("o/.."));
    }

    /**
     * GitHub does not escape the branch name in the addresses of its protection, so the library builds them.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void branchProtection() throws IOException {
        for (String[] name : new String[][]{ { "fix/#1", "fix/%231" }, { "%6dain", "%256dain" } }) {
            branchName = name[0];
            GHBranch branch = repository.getBranch(branchName);
            requests.clear();
            GHBranchProtection protection = branch.getProtection();
            protection.enabledSignedCommits();
            protection.disableSignedCommits();
            protection.getRequiredSignatures();
            branch.enableProtection().enable().getRequiredSignatures();
            branch.disableProtection();
            String path = " /repos/o/r/branches/" + name[1] + "/protection";
            assertThat(requests,
                    contains("GET" + path,
                            "POST" + path + "/required_signatures",
                            "DELETE" + path + "/required_signatures",
                            "GET" + path + "/required_signatures",
                            "PUT" + path,
                            "GET" + path + "/required_signatures",
                            "DELETE" + path));
            requests.clear();
        }
    }

    /**
     * A file path cannot lead to another repository when the library writes a file.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void contentWritesStayInPlace() throws IOException {
        for (String path : new String[]{ "../../x/contents/f", "docs/../f", "./f", ".." }) {
            GHContentBuilder content = repository.createContent().path(path).content("text").message("message");
            checkRejected(content::commit);
        }
        repository.createContent().path("docs/f").content("text").message("message").commit();
        assertThat(requests, contains("PUT /repos/o/r/contents/docs/f"));
    }

    /**
     * An address from GitHub gets the same check, because a label can have any name.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void rawAddressesStayInPlace() throws IOException {
        for (String name : new String[]{ ".", "%2e", "..", "%2e%2E", ".%2e", "..#x", "..\\\\.." }) {
            labelUrl = API + "/repos/o/r/labels/" + name;
            GHLabel label = repository.getLabel("x");
            requests.clear();
            checkRejected(label::delete);
        }
    }

    /**
     * Names with dots and other special characters still work.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void validNames() throws IOException {
        issue.removeLabel("kind/bug");
        issue.removeLabel("...");
        issue.removeLabel("..a");
        issue.removeLabel("v1..2");
        issue.removeLabel("%2e%2e");
        issue.removeLabel("a?../b");
        issue.removeLabel("..\\..");
        repository.getDirectoryContent("");
        repository.getDirectoryContent(".github");
        String labels = "DELETE /repos/o/r/issues/1/labels/";
        assertThat(requests,
                contains(labels + "kind/bug",
                        labels + "...",
                        labels + "..a",
                        labels + "v1..2",
                        labels + "%252e%252e",
                        labels + "a%3F../b",
                        labels + "..%5C..",
                        "GET /repos/o/r/contents/",
                        "GET /repos/o/r/contents/.github"));
    }

    private void checkRejected(ThrowingRunnable call) {
        GHException e = assertThrows(GHException.class, call);
        assertThat(e.getMessage(), startsWith("Invalid path"));
        assertThat(requests, empty());
    }
}
