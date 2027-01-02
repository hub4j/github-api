package org.kohsuke.github.v2;

import org.junit.Test;
import org.kohsuke.github.v2.GHMyRepositoryQuery.Affiliation;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests what callers of 1.x do in ways that differ from the usual pattern.
 */
public class V2GapsTest extends V2TestBase {

    /** GitHub sends the files of a large commit in pages of the same commit. */
    @Test
    public void allFilesOfACommit() {
        String first = "GET /repos/o/r/commits/abc";
        answers.put(first, "{'sha':'abc','files':[{'filename':'a'}]}");
        answers.put("next of " + first, "/repos/o/r/commits/abc?page=2");
        answers.put(first + "?page=2", "{'sha':'abc','files':[{'filename':'b'}]}");
        assertThat(repository.commit("abc").files().items().toList().stream().map(GHCommitFile::getFilename).toList(),
                contains("a", "b"));
    }

    /** Everything in a repository leads back to it without a request. */
    @Test
    public void backToTheParent() {
        assertThat(repository.issue(5).repository(), isAddressEqualTo(gitHub.repository("o/r")));
        assertThat(repository.label("bug").repository(), isAddressEqualTo(gitHub.repository("o/r")));
        answers.put("GET /repos/o/r/issues/comments/9",
                "{'id':9,'url':'" + API + "/repos/o/r/issues/comments/9','issue_url':'" + API
                        + "/repos/o/r/issues/5'}");
        GHIssueComment comment = repository.issue(5).comment(9).read();
        requests.clear();
        assertThat(comment.issue(), isAddressEqualTo(repository.issue(5)));
        assertThat(comment.repository(), isAddressEqualTo(gitHub.repository("o/r")));
        assertThat(repository.pullRequest(5).reviewComment(3),
                isAddressEqualTo(repository.pullRequestReviewComment(3)));
        assertThat(requests, empty());
    }

    /** The support of GitHub asks for the id of the request. */
    @Test
    public void headersOfAnError() {
        statuses.put("GET /repos/o/r/issues/5", 422);
        retryAfter.put("GET /repos/o/r/issues/5", "3");
        HttpException refused = assertThrows(HttpException.class, () -> repository.issue(5).read());
        assertThat(refused.getResponseHeaders().get("retry-after"), contains("3"));
        assertThrows(UnsupportedOperationException.class, () -> refused.getResponseHeaders().clear());
        retryAfter.put("GET /repos/o/r/issues/6", "4");
        HttpException missing = assertThrows(GHNotFoundException.class, () -> repository.issue(6).read());
        assertThat(missing.getResponseHeaders(), hasEntry("Retry-After", List.of("4")));
        assertThat(new GHNotFoundException("x").getResponseHeaders(), is(Map.of()));
    }

    /**
     * GitHub does not say where some objects are. The library knows it from the request.
     *
     * @throws IOException
     *             if the JSON is not readable
     */
    @Test
    public void objectsKnowTheirParent() throws IOException {
        answers.put("GET /repos/o/r/autolinks", "[{'id':7,'key_prefix':'T-'}]");
        answers.put("DELETE /repos/o/r/autolinks/7", "");
        GHAutolink link = repository.autolinks().items().iterator().next();
        assertThat(link, isAddressEqualTo(repository.autolink(7)));
        link.delete();
        answers.put("POST /repos/o/r/autolinks", "{'id':7}");
        assertThat(repository.autolinks().create("T-", "https://example.com/<num>"),
                isAddressEqualTo(repository.autolink(7)));

        answers.put("GET /repos/o/r/collaborators", "[{'login':'octocat'}]");
        assertThat(repository.collaborators().items().toList(),
                contains(isAddressEqualTo(repository.collaborator("octocat"))));
        answers.put("GET /repos/o/r/actions/variables", "{'total_count':1,'variables':[{'name':'A'}]}");
        assertThat(repository.variables().items().toList(), contains(isAddressEqualTo(repository.variable("A"))));
        answers.put("GET /repos/o/r/actions/secrets/B", "{'name':'B'}");
        assertThat(repository.secret("B").read(), isAddressEqualTo(repository.secret("B")));

        GHAutolink stored = GitHub.getMappingObjectReader(com.fasterxml.jackson.databind.ObjectReader.class)
                .forType(GHAutolink.class)
                .readValue("{\"id\":7}");
        assertThat("no request, no parent",
                assertThrows(GHException.class, stored::delete).getMessage(),
                containsString("no address"));
    }

    /** Requests that 1.x could make in one step. */
    @Test
    public void options() {
        answers.put("POST /orgs/o/repos", "{" + REPO + "}");
        gitHub.organization("o").repositories().create("r", r -> r.visibility(GHVisibility.INTERNAL));
        answers.put("GET /user/repos?affiliation=owner%2Corganization_member", "[]");
        gitHub.myself()
                .repositories()
                .query(q -> q.affiliation(Affiliation.OWNER, Affiliation.ORGANIZATION_MEMBER))
                .toList();
        assertThat(new GHFileCreateOptions().author("a", "b", Instant.EPOCH).toString(),
                containsString("1970-01-01T00:00:00Z"));
        assertThat(requests,
                sent("POST /orgs/o/repos {\"name\":\"r\",\"visibility\":\"internal\"}",
                        "GET /user/repos?affiliation=owner%2Corganization_member"));
    }

    /** A program can store the id, because it survives a new name. */
    @Test
    public void repositoryById() {
        answers.put("GET /repositories/1", "{" + REPO + "}");
        assertThat(gitHub.repository(1).read(), isAddressEqualTo(repository));
        assertThat(gitHub.repository(1).readOptional().orElseThrow(), isAddressEqualTo(repository));
        assertThat(gitHub.repository(2).readOptional(), is(Optional.empty()));
        assertThrows(GHNotFoundException.class, () -> gitHub.repository(2).read());
    }
}
