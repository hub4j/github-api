package org.kohsuke.github.v2;

import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import org.apache.commons.io.IOUtils;
import org.junit.Assert;
import org.junit.Test;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks the 2.x API: which requests each call sends, and what the caller gets back.
 */
public class V2ApiTest extends V2TestBase {

    /** An event type that a user of the library wrote. */
    record StarEvent(
        String action,
        String since,
        GHRepositorySummary repository) {
    }

    private static final String ISSUE = "{'id':50,'number':5,'url':'" + API
            + "/repos/o/r/issues/5','html_url':'https://github.com/o/r/issues/5','state':'open','title':'Broken',"
            + "'user':null,'labels':[" + LABEL + "],'assignees':[" + BOT + "],'comments':2,"
            + "'pull_request':{'url':'x'},'created_at':'2026-01-02T03:04:05Z'}";
    private static final String PULL = "'id':51,'number':5,'url':'" + API
            + "/repos/o/r/pulls/5','html_url':'https://github.com/o/r/pull/5','state':'open','title':'Fix',"
            + "'draft':false,'user':" + BOT + ",'labels':[" + LABEL + "],"
            + "'head':{'ref':'fix','sha':'abc','label':'fork:fix','repo':null},"
            + "'base':{'ref':'main','sha':'def','label':'o:main','repo':{" + REPO + "}},"
            + "'created_at':'2026-01-02T03:04:05Z'";
    private static final String COMMIT = "'sha':'abc','url':'" + API
            + "/repos/o/r/commits/abc','html_url':'https://github.com/o/r/commit/abc','author':null," + "'committer':"
            + BOT + ",'parents':[{'sha':'p1'},{'sha':'p2'}],'commit':{'message':'Fix it',"
            + "'author':{'name':'A','email':'a@example.com','date':'2026-01-02T03:04:05Z'},"
            + "'committer':{'name':'C','email':'c@example.com','date':'2026-02-02T03:04:05Z'}}";

    private static final String COMMENT = "{'id':9,'node_id':'IC_9','url':'" + API
            + "/repos/o/r/issues/comments/9','html_url':'https://github.com/o/r/pull/5#issuecomment-9',"
            + "'body':'Thanks','user':" + BOT + ",'created_at':'2026-01-02T03:04:05Z'}";

    private static final String FILE = "'type':'file','size':5,'name':'a b.txt','path':'src/a b.txt','sha':'old',"
            + "'url':'" + API
            + "/repos/o/r/contents/src/a%20b.txt?ref=main','html_url':'https://github.com/o/r/blob/x'";

    private static final String CHANGE = "{'content':{" + FILE.replace("'old'", "'new'")
            + "},'commit':{'sha':'c1','message':'Fix','html_url':'https://github.com/o/r/commit/c1'}}";

    private static final String RELEASE = "{'id':5,'tag_name':'v1/a','url':'" + API
            + "/repos/o/r/releases/5','assets':[{'id':7,'name':'app.jar','url':'" + API
            + "/repos/o/r/releases/assets/7'}]}";

    private static final String PROTECTION_PATH = "/repos/o/r/branches/release/v2.x/protection";
    private static final String PROTECTION = "{'url':'" + API + PROTECTION_PATH + "','required_status_checks':{'url':'"
            + API + PROTECTION_PATH + "/required_status_checks','strict':true,'contexts':['old'],"
            + "'checks':[{'context':'build','app_id':null},{'context':'site','app_id':15368}]},"
            + "'required_pull_request_reviews':{'url':'" + API + PROTECTION_PATH
            + "/required_pull_request_reviews','dismiss_stale_reviews':true,'require_code_owner_reviews':false,"
            + "'required_approving_review_count':2,'dismissal_restrictions':{'users':[" + BOT
            + "],'teams':[{'slug':'core'}],'apps':[]}},'restrictions':{'users':[],'teams':[{'slug':'core'}],"
            + "'apps':[{'slug':'ci'}]},'enforce_admins':{'enabled':true},'allow_deletions':{'enabled':false},"
            + "'required_signatures':{'enabled':true}}";
    private static void assertNoToList(PagedIterable<?>... lists) {
        for (PagedIterable<?> list : lists) {
            assertThat(assertThrows(UnsupportedOperationException.class, list::toList).getMessage(),
                    containsString("stream().limit(n)"));
        }
    }

    private static String payload(String name) throws IOException {
        return Files.readString(V1_RECORDED.resolve("GHEventPayloadTest").resolve(name + ".json"));
    }

    /** A response that the tests of 1.x recorded. The quotes are escaped, because an answer uses them for JSON. */
    private static String recorded(String file) throws IOException {
        return Files.readString(V1_RECORDED.resolve(file)).replace("'", "\\u0027");
    }

    private static String run(int attempt) {
        return "{'id':8,'run_attempt':" + attempt + ",'status':'completed','conclusion':'startup_failure','url':'" + API
                + "/repos/o/r/actions/runs/8'}";
    }

    /** GitHub accepts some requests without saying what changed. */
    @Test
    public void actionsWithoutAnswer() {
        answers.put("POST /repos/o/r/actions/runs/8/cancel", "{}");
        answers.put("POST /repos/o/r/actions/runs/8/rerun", "{}");
        repository.workflowRun(8).cancel();
        repository.workflowRun(8).rerun(r -> r.debugLogging(true));
        assertThat(requests,
                sent("POST /repos/o/r/actions/runs/8/cancel {}",
                        "POST /repos/o/r/actions/runs/8/rerun {\"enable_debug_logging\":true}"));
        assertThrows(GHNotFoundException.class, () -> repository.workflowRun(9).cancel());
    }

    /** One request is enough to act on something whose address the caller knows. */
    @Test
    public void actsWithoutReading() {
        answers.put("POST /repos/o/r/issues/5/comments", COMMENT);
        answers.put("GET /repos/o/r/issues/5/comments?since=2026-01-02T03%3A04%3A05Z", "[" + COMMENT + "]");
        answers.put("GET /repos/o/r/issues/comments/9", COMMENT);
        answers.put("PATCH /repos/o/r/issues/comments/9", COMMENT);
        answers.put("DELETE /repos/o/r/issues/comments/9", "");
        GHPullRequestReference pull = gitHub.repository("o/r").pullRequest(5);

        GHIssueComment comment = pull.comments().create("Thanks");
        assertThat(comment.getId(), is(9L));
        assertThat(comment.getBody(), is("Thanks"));
        assertThat(comment.getUser().getLogin(), is("dependabot[bot]"));
        assertThat(comment.getHtmlUrl().getFragment(), is("issuecomment-9"));
        assertThat(comment.getCreatedAt(), notNullValue());
        assertThat(comment.getUpdatedAt(), nullValue());
        assertThat(comment.getNodeId(), is("IC_9"));
        assertThat(comment, isAddressEqualTo(pull.comment(9)));
        assertThat(pull.comments().query(q -> q.since(Instant.parse("2026-01-02T03:04:05Z"))).toList(),
                contains(comment));
        comment.read();
        pull.comment(9).update(u -> u.body("Thank you"));
        gitHub.repository("o/r").issue(5).comment(9).delete();

        assertThat(requests,
                sent("POST /repos/o/r/issues/5/comments {\"body\":\"Thanks\"}",
                        "GET /repos/o/r/issues/5/comments?since=2026-01-02T03%3A04%3A05Z",
                        "GET /repos/o/r/issues/comments/9",
                        "PATCH /repos/o/r/issues/comments/9 {\"body\":\"Thank you\"}",
                        "DELETE /repos/o/r/issues/comments/9"));
    }

    /** An attempt has the same fields as its run, but it is another object with another address. */
    @Test
    public void attemptsAreNotRuns() {
        answers.put("GET /repos/o/r/actions/runs/8", run(2));
        answers.put("GET /repos/o/r/actions/runs/8/attempts/1", run(1));
        GHWorkflowRun run = repository.workflowRun(8).read();
        GHWorkflowRunAttempt first = run.attempt(1).read();
        assertThat(run.getConclusion(), is(GHWorkflowConclusion.STARTUP_FAILURE));
        assertThat(first, not((Object) run));
        assertThat(first, isAddressEqualTo(run.attempt(1)));
        assertThat("still the first attempt", first.read().getRunAttempt(), is(1));
        assertThat(run.read().getRunAttempt(), is(2));
    }

    /** GitHub does not escape the brackets in bot names, and {@link URI} rejects them. */
    @Test
    public void botUsersHaveValidAddresses() {
        answers.put("GET /users/dependabot%5Bbot%5D",
                "{'followers':1,'following':2,'public_repos':3,'name':'Dependabot','created_at':'2026-01-02T03:04:05Z',"
                        + BOT.substring(1));
        GHUser bot = gitHub.user("dependabot[bot]").read();

        assertThat(bot.getHtmlUrl(), is(URI.create("https://github.com/users/dependabot%5Bbot%5D")));
        assertThat(bot.getAvatarUrl().getHost(), is("avatars.githubusercontent.com"));
        assertThat(bot.getType(), is(GHUserType.BOT));
        assertThat(bot.isSiteAdmin(), nullValue());
        assertThat(bot.getId(), is(49699333L));
        assertThat(bot.getName(), is("Dependabot"));
        assertThat(bot.getBlog(), nullValue());
        assertThat(bot.getCompany(), nullValue());
        assertThat(bot.getEmail(), nullValue());
        assertThat(bot.getLocation(), nullValue());
        assertThat(bot.getCreatedAt(), notNullValue());
        assertThat(bot.getFollowersCount(), is(1));
        assertThat(bot.getFollowingCount(), is(2));
        assertThat(bot.getPublicReposCount(), is(3));
        assertThat(bot.read(), equalTo(bot));
        assertThat(requests, everyItem(is("GET /users/dependabot%5Bbot%5D")));
    }

    /** GitHub sends no address for a branch, but one for its commit. */
    @Test
    public void branches() {
        String branch = "{'name':'a/b','protected':true,'commit':{'sha':'abc','url':'" + API
                + "/repos/o/r/commits/abc'}}";
        answers.put("GET /repos/o/r/branches?protected=true", "[" + branch + "]");
        answers.put("POST /repos/o/r/branches/a/b/rename", branch.replace("a/b", "c"));
        GHBranch found = repository.branches().query(q -> q.onlyProtected(true)).toList().get(0);
        assertThat(found, isAddressEqualTo(repository.branch("a/b")));
        assertThat(found.rename("c"), isAddressEqualTo(repository.branch("c")));
        assertThat(requests.get(1), sentOne("POST /repos/o/r/branches/a/b/rename {\"new_name\":\"c\"}"));
    }

    /** GitHub removes some values for null and others for an empty text. The caller does not see which. */
    @Test
    public void clearValues() {
        for (String path : List.of("milestones/3", "releases/5", "releases/assets/7")) {
            answers.put("PATCH /repos/o/r/" + path, "{}");
        }
        answers.put("PATCH /repos/o/r", "{}");
        answers.put("PATCH /gists/a", "{}");
        repository.milestone(3).update(m -> m.clearDescription().clearDueOn());
        repository.update(r -> r.clearHomepage());
        repository.release(5).update(r -> r.clearBody().clearName());
        repository.release(5).asset(7).update(a -> a.clearLabel());
        gitHub.gist("a").update(g -> g.clearDescription());
        assertThat(requests,
                sent("PATCH /repos/o/r/milestones/3 {\"description\":null,\"due_on\":null}",
                        "PATCH /repos/o/r {\"homepage\":null}",
                        "PATCH /repos/o/r/releases/5 {\"body\":\"\",\"name\":\"\"}",
                        "PATCH /repos/o/r/releases/assets/7 {\"label\":\"\"}",
                        "PATCH /gists/a {\"description\":\"\"}"));
    }

    /** GitHub invites most users, and says nothing if a user has access already. */
    @Test
    public void collaborators() {
        String list = "GET /repos/o/r/collaborators?affiliation=outside&permission=push";
        answers.put(list,
                "[{'login':'a','id':3,'url':'" + API
                        + "/users/a','role_name':'write','permissions':{'push':true,'admin':false}}]");
        GHCollaborator user = repository.collaborators()
                .query(q -> q.affiliation(GHCollaboratorQuery.Affiliation.OUTSIDE)
                        .permission(GHCollaboratorQuery.Permission.PUSH))
                .toList()
                .get(0);
        assertThat(user.getUser().getLogin(), is("a"));
        assertThat(user.getRoleName(), is("write"));
        assertThat(user.getPermissions().canPush(), is(true));

        String invitation = "{'id':7,'permissions':'write','repository':{'full_name':'o/r'},'url':'" + API
                + "/repositories/1/invitations/7'}";
        answers.put("PUT /repos/o/r/collaborators/a", invitation);
        answers.put("PATCH /repos/o/r/invitations/7", invitation.replace("write", "triage"));
        answers.put("DELETE /repos/o/r/invitations/7", "");
        answers.put("PUT /repos/o/r/collaborators/b", "");
        answers.put("DELETE /repos/o/r/collaborators/a", "");
        requests.clear();
        GHRepositoryInvitation invited = repository.collaborators().add("a", c -> c.permission("push")).orElseThrow();
        assertThat(invited.getPermission(), is(GHInvitationPermission.WRITE));
        assertThat(invited.update(i -> i.permission(GHInvitationPermission.TRIAGE)).getPermission(),
                is(GHInvitationPermission.TRIAGE));
        invited.delete();
        assertThat(repository.collaborators().add("b"), is(Optional.empty()));
        repository.collaborators().remove("a");
        assertThat(requests,
                sent("PUT /repos/o/r/collaborators/a {\"permission\":\"push\"}",
                        "PATCH /repos/o/r/invitations/7 {\"permissions\":\"triage\"}",
                        "DELETE /repos/o/r/invitations/7",
                        "PUT /repos/o/r/collaborators/b {}",
                        "DELETE /repos/o/r/collaborators/a"));
    }

    /** GitHub says with a status only whether a user is a collaborator. Other errors are still errors. */
    @Test
    public void collaboratorsExist() {
        answers.put("GET /repos/o/r/collaborators/a", "");
        answers.put("GET /repos/o/r/collaborators/a/permission",
                "{'permission':'write','role_name':'maintain','user':{'login':'a','url':'" + API + "/users/a'}}");
        statuses.put("GET /repos/o/r/collaborators/c", 403);
        assertThat(repository.collaborator("a").check(), is(true));
        assertThat(repository.collaborator("b").check(), is(false));
        assertThrows(GHException.class, () -> repository.collaborator("c").check());
        GHCollaboratorPermission permission = repository.collaborator("a").readPermission();
        assertThat(permission.getPermission(), is(GHPermissionType.WRITE));
        assertThat(permission.getRoleName(), is("maintain"));
        assertThat(permission.getCollaborator().getUser().getLogin(), is("a"));
    }

    /**
     * A single read of a branch has the commit, but not its line counts and files. A list has only its SHA and address.
     *
     * @throws IOException
     *             if a recording is missing
     */
    @Test
    public void commitOfABranch() throws IOException {
        String recordings = "GHOrganizationTest/wiremock/testCreateRepositoryWithTemplateAndIncludeAllBranches/__files/";
        answers.put("GET /repos/o/r/branches/test/timeout",
                recorded(
                        "RequesterRetryTest/wiremock/testSocketConnectionAndRetry/__files/4-r_h_g_branches_test_timeout.json"));
        GHBranch branch = gitHub.repository("o/r").branch("test/timeout").read();
        GHCommitSummary commit = branch.getCommit();
        assertThat(commit.getSha(), is(branch.getCommitSha()));
        assertThat(commit.getMessage(), not(emptyOrNullString()));
        assertThat(commit.getParentShas(), not(empty()));
        assertThat(commit, not(instanceOf(GHCommit.class)));

        answers.put("GET /repos/o/r/branches", recorded(recordings + "6-r_h_g_branches.json"));
        GHBranch listed = gitHub.repository("o/r").branches().items().iterator().next();
        assertThat(listed.getCommitSha(), notNullValue());
        assertThat(listed.getCommit().getSha(), is(listed.getCommitSha()));
        assertThat(listed.getCommit().getMessage(), nullValue());
    }

    /** Commits: the summary leaves out what lists leave out. */
    @Test
    public void commits() {
        String list = "GET /repos/o/r/commits?sha=dev&path=src&author=me&since=2026-01-02T03%3A04%3A05Z"
                + "&until=2026-02-02T03%3A04%3A05Z";
        answers.put(list, "[{" + COMMIT + "}]");
        answers.put("GET /repos/o/r/commits/abc",
                "{" + COMMIT + ",'stats':{'additions':3,'deletions':1,'total':4},"
                        + "'files':[{'filename':'a.txt','status':'modified','additions':3,'deletions':1}]}");
        GHCommitSummary summary = repository.commits()
                .query(q -> q.from("dev")
                        .path("src")
                        .author("me")
                        .since(Instant.parse("2026-01-02T03:04:05Z"))
                        .until(Instant.parse("2026-02-02T03:04:05Z")))
                .toList()
                .get(0);
        GHCommit full = summary.read();

        assertThat(summary.getMessage(), is("Fix it"));
        assertThat(summary.getAuthor(), nullValue());
        assertThat(summary.getCommitter().getLogin(), is("dependabot[bot]"));
        assertThat(summary.getAuthorName(), is("A"));
        assertThat(summary.getAuthorEmail(), is("a@example.com"));
        assertThat(summary.getAuthoredAt(), lessThan(summary.getCommittedAt()));
        assertThat(summary.getParentShas(), contains("p1", "p2"));
        assertThat(summary.getHtmlUrl().getHost(), is("github.com"));
        assertThat(full.getAdditions(), is(3));
        assertThat(full.getDeletions(), is(1));
        assertThat(full.getFiles().get(0).getFilename(), is("a.txt"));
        assertThat(repository.commit("abc").read(), not(equalTo(summary)));
        assertThat(repository.commit("abc").read(), isAddressEqualTo(summary));
    }

    /** Required values are parameters. The caller's options stay as they were and can serve another call. */
    @Test
    public void createTakesRequiredValuesAsParameters() {
        answers.put("POST /repos/o/r/labels", LABEL);
        answers.put("POST /repos/o/r/pulls", "{" + PULL + "}");
        answers.put("POST /user/repos", "{" + REPO + "}");
        GHLabelCreateOptions red = new GHLabelCreateOptions().color("ff0000").description("d");

        repository.labels().create("a");
        repository.labels().create("b", red);
        repository.pullRequests()
                .create("Fix", "fix", "main", c -> c.draft(true).body("Why").maintainerCanModify(false));
        gitHub.myself().repositories().create("r", c -> c.autoInit(true).description("d").privateRepository(true));

        assertThat(red, equalTo(new GHLabelCreateOptions().color("ff0000").description("d")));
        assertThat(red.toString(), containsString("color"));
        assertThat(requests,
                sent("POST /repos/o/r/labels {\"name\":\"a\"}",
                        "POST /repos/o/r/labels {\"color\":\"ff0000\",\"description\":\"d\",\"name\":\"b\"}",
                        "POST /repos/o/r/pulls {\"draft\":true,\"body\":\"Why\",\"maintainer_can_modify\":false,"
                                + "\"title\":\"Fix\",\"head\":\"fix\",\"base\":\"main\"}",
                        "POST /user/repos {\"auto_init\":true,\"description\":\"d\",\"private\":true,\"name\":\"r\"}"));
    }

    /** The caller chooses the names of the inputs. Adding one does not change options that were copied before. */
    @Test
    public void dispatches() {
        String line = "POST /repos/o/r/actions/workflows/ci.yml/dispatches";
        answers.put(line, "{'workflow_run_id':8,'html_url':'https://github.com/o/r/actions/runs/8'}");
        GHWorkflowDispatchOptions base = new GHWorkflowDispatchOptions().input("level", "debug");
        GHWorkflowDispatchOptions copy = new GHWorkflowDispatchOptions();
        base.accept(copy);
        copy.input("size", "2");
        GHWorkflowDispatch dispatch = repository.workflow("ci.yml").dispatch("main", copy).orElseThrow();
        assertThat(dispatch.getRunId(), is(8L));
        repository.workflow("ci.yml").dispatch("main", base);
        assertThat(requests,
                sent(line
                        + " {\"ref\":\"main\",\"return_run_details\":true,\"inputs\":{\"level\":\"debug\",\"size\":\"2\"}}",
                        line + " {\"ref\":\"main\",\"return_run_details\":true,\"inputs\":{\"level\":\"debug\"}}"));

        answers.put(line, "");
        assertThat("old servers", repository.workflow("ci.yml").dispatch("main"), is(Optional.empty()));
        assertThat(repository.workflow("ci.yml"), not(repository.workflow(3)));
    }

    /** An update with nothing to change is a mistake. A replacement is not: it removes what the options leave out. */
    @Test
    public void emptyUpdateSendsNothing() {
        for (Runnable update : List.<Runnable>of(() -> repository.label("kind/bug").update(u -> {
        }), () -> repository.update(new GHRepositoryUpdateOptions()), () -> repository.issue(5).update(u -> {
        }))) {
            assertThat(assertThrows(IllegalArgumentException.class, update::run).getMessage(),
                    is("Nothing to update, because the options are empty. Set at least one value."));
        }
        assertThat(requests, empty());

        answers.put("PUT /repos/o/r/branches/main/protection", "{}");
        repository.branch("main").protection().replace(p -> {
        });
        assertThat(requests, hasSize(1));
    }

    /**
     * Objects are equal when their address is, which includes the server.
     *
     * @throws IOException
     *             never
     */
    @Test
    public void equalityComparesAddresses() throws IOException {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        answers.put("PATCH /repos/o/r/labels/kind/bug", LABEL.replace("ff0000", "00ff00"));
        GHLabel before = repository.label("kind/bug").read();
        GHLabel after = before.update(u -> u.color("00ff00"));
        assertThat(after, not(equalTo(before)));
        assertThat(after.isAddressEqual(before), is(true));
        assertThat(after.isAddressEqual(repository.label("kind/bug")), is(true));
        assertThat(after, not(equalTo(repository.label("kind/bug"))));
        assertThat(after, equalTo(after));
        assertThat(before.read(), equalTo(before));

        assertThat(gitHub.repository("O/R"), isAddressEqualTo(repository));
        assertThat(gitHub.user("O"), isAddressEqualTo(repository.getOwner()));
        assertThat(gitHub.repository("o/r").commit("abc"), not(equalTo(gitHub.repository("fork/r").commit("abc"))));
        assertThat(repository.issue(5), not(equalTo(repository.pullRequest(5))));
        assertThat(repository.pullRequest(5).issue(), isAddressEqualTo(repository.issue(5)));
        assertThat(repository.issue(5).pullRequest(), isAddressEqualTo(repository.pullRequest(5)));
        assertThat(repository.issue(5).issue(), isAddressEqualTo(repository.issue(5)));
        GitHub enterprise = new GitHubBuilder().withEndpoint("https://github.example.com/api/v3").build();
        assertThat(enterprise.user("o"), not(equalTo(gitHub.user("o"))));
        assertThat(repository, not(equalTo("o/r")));
    }

    /** Errors are unchecked and carry the status, both for single requests and inside a list. */
    @Test
    public void errorsAreUnchecked() {
        GHNotFoundException missing = Assert.assertThrows(GHNotFoundException.class,
                () -> repository.label("missing").read());
        assertThat(missing.getStatusCode(), is(404));

        Iterator<GHLabel> labels = repository.labels().items().iterator();
        Assert.assertThrows(GHNotFoundException.class, labels::hasNext);
        Assert.assertThrows(GHNotFoundException.class, labels::next);
    }

    /** GitHub answers for a file and for a directory at the same address. */
    @Test
    public void filesAndDirectories() {
        answers.put("GET /repos/o/r/contents",
                "[{" + FILE + "},{'type':'dir','path':'src','url':'" + API + "/repos/o/r/contents/src?ref=main'}]");
        answers.put("GET /repos/o/r/contents/src?ref=main", "[{" + FILE + "}]");
        answers.put("GET /repos/o/r/contents/a.txt", "{" + FILE + ",'encoding':'none','content':''}");
        List<GHFileSummary> files = repository.files().items().toList();
        GHFileSummary directory = files.get(1);
        assertThat(directory.getType(), is(GHFileType.DIR));
        assertThat(directory.directory().items().toList(), contains(files.get(0)));
        assertThat("too large", repository.file("a.txt").read().getContent(), nullValue());

        String object = "/contents/src?ref=main holds a list, not one object";
        assertThat(assertThrows(GHException.class, directory::read).getMessage(), containsString(object));
        assertThat(assertThrows(GHException.class, directory::readOptional).getMessage(), containsString(object));
        assertThat(assertThrows(GHException.class, () -> repository.directory("a.txt").items().toList()).getMessage(),
                containsString("/contents/a.txt holds one object, not a list"));
        contentTypes.put("GET /repos/o/r/contents/src?ref=main", "application/json; charset=utf-8");
        assertThat("GitHub sends the list as JSON, which no caller wants as the bytes of a file",
                assertThrows(GHException.class, () -> directory.readRaw(InputStream::readAllBytes)).getMessage(),
                is("/repos/o/r/contents/src?ref=main is not a file"));
    }

    /** A new file has an address below its directory. Without a branch, GitHub uses the default one. */
    @Test
    public void filesAreCreated() {
        answers.put("PUT /repos/o/r/contents/b.txt", CHANGE);
        answers.put("PUT /repos/o/r/contents/src/x/b.txt", CHANGE);
        repository.files().create("b.txt", "Add", new byte[0]);
        repository.directory("src").at("dev").create("x/b.txt", "Add", new byte[]{ 1 });
        assertThat(requests,
                sent("PUT /repos/o/r/contents/b.txt {\"message\":\"Add\",\"content\":\"\"}",
                        "PUT /repos/o/r/contents/src/x/b.txt {\"branch\":\"dev\",\"message\":\"Add\",\"content\":\"AQ==\"}"));
    }

    /** A file has a branch, and GitHub needs the SHA of the old content to change it. */
    @Test
    public void filesChange() {
        String path = "/repos/o/r/contents/src/a%20b.txt";
        answers.put("GET " + path + "?ref=main", "{" + FILE + ",'encoding':'base64','content':'aGVs\\nbG8='}");
        answers.put("PUT " + path, CHANGE);
        answers.put("DELETE " + path, "{'content':null,'commit':{'sha':'c2'}}");
        GHFile file = repository.file("src/a b.txt").at("main").read();
        assertThat(file.getContent(), is("hello".getBytes(StandardCharsets.UTF_8)));
        assertThat(file.getType(), is(GHFileType.FILE));
        assertThat(file, isAddressEqualTo(repository.file("src/a b.txt").at("main")));
        assertThat("no branch is not the same as its name today", file, not(repository.file("src/a b.txt")));
        requests.clear();

        GHFileChange change = file.update("Fix", "bye".getBytes(StandardCharsets.UTF_8), u -> u.author("A", "a@b.c"));
        assertThat(change.getCommitSha(), is("c1"));
        assertThat(change.getFile(), isAddressEqualTo(file));
        assertThat(file.getSha(), is("old"));
        assertThat(change.getFile().delete("Remove").getFile(), nullValue());
        assertThat(requests,
                sent("PUT " + path + " {\"branch\":\"main\",\"message\":\"Fix\",\"content\":\"Ynll\",\"sha\":\"old\","
                        + "\"author\":{\"email\":\"a@b.c\",\"name\":\"A\"}}",
                        "DELETE " + path + " {\"branch\":\"main\",\"message\":\"Remove\",\"sha\":\"new\"}"));
    }

    /** The author is optional, as in every verb with options. */
    @Test
    public void filesChangeWithoutOptions() {
        answers.put("GET /repos/o/r/contents/a.txt", "{" + FILE + "}");
        answers.put("PUT /repos/o/r/contents/src/a%20b.txt", CHANGE);
        GHFileChange change = repository.file("a.txt").read().update("Fix", new byte[0]);
        assertThat(change.getFile().getSha(), is("new"));
        assertThat(requests.get(1), not(containsString("author")));
    }

    /** GitHub encodes most characters in the addresses that it sends, but not brackets. */
    @Test
    public void filesWithSpecialCharacters() {
        String url = "/repos/o/r/contents/a[1]%20%23%C3%BC.txt?ref=x/y%23z";
        String encoded = url.replace("[1]", "%5B1%5D");
        answers.put("GET /repos/o/r/contents?ref=x%2Fy%23z",
                "[{'type':'file','path':'a[1] #ü.txt','url':'" + API + url + "'}]");
        GHFileSummary file = repository.files().at("x/y#z").items().toList().get(0);
        assertThat(file, isAddressEqualTo(repository.file("a[1] #\u00fc.txt").at("x/y#z")));
        answers.put(encoded.replaceFirst("^", "GET "),
                "{'type':'file','path':'a[1] #ü.txt','url':'" + API + url + "'}");
        answers.put(encoded.replaceFirst("^", "GET ").replace("x/y", "x%2Fy"),
                "{'type':'file','path':'a[1] #ü.txt','url':'" + API + url + "'}");
        assertThat(file.read(), isAddressEqualTo(file));
    }

    /** A name that GitHub cannot have fails before any request. */
    @Test
    public void invalidNamesFail() {
        for (String name : List.of("..", ".", "a/.", "")) {
            Assert.assertThrows(name, IllegalArgumentException.class, () -> repository.label(name));
        }
        Assert.assertThrows(IllegalArgumentException.class, () -> gitHub.repository("o/.."));
        Assert.assertThrows(IllegalArgumentException.class, () -> gitHub.repository("r"));
        Assert.assertThrows(IllegalArgumentException.class, () -> gitHub.user(".."));
        answers.put("DELETE /repos/o/r/labels/v1..2/.x", "");
        repository.label("v1..2/.x").delete();
        assertThat(requests, contains("DELETE /repos/o/r/labels/v1..2/.x"));
    }

    /** Page sizes and page numbers that GitHub would ignore fail at the call. */
    @Test
    public void invalidOptionsFailAtOnce() {
        GHLabels labels = repository.labels();
        for (int size : new int[]{ 0, 101 }) {
            Assert.assertThrows(IllegalArgumentException.class, () -> labels.query(q -> q.pageSize(size)));
        }
        Assert.assertThrows(IllegalArgumentException.class, () -> labels.pages(0));
        Assert.assertThrows(IllegalArgumentException.class, () -> labels.pages(0, 1));
        Assert.assertThrows(IllegalArgumentException.class, () -> labels.readPage(0));
        Assert.assertThrows(IllegalArgumentException.class, () -> labels.pages(3, 2));
        assertThat(requests, empty());
    }

    /** Issues: filters, required title, replacement of labels, and getters. */
    @Test
    public void issues() {
        String list = "GET /repos/o/r/issues?labels=a%2Cb&state=all&assignee=none&creator=me"
                + "&since=2026-01-02T03%3A04%3A05Z&sort=comments&direction=asc";
        answers.put(list, "[" + ISSUE + "]");
        answers.put("POST /repos/o/r/issues", ISSUE);
        answers.put("PATCH /repos/o/r/issues/5", ISSUE);
        GHIssue issue = repository.issues()
                .query(q -> q.labels("a", "b")
                        .state(GHIssueQuery.State.ALL)
                        .assignee("none")
                        .creator("me")
                        .since(Instant.parse("2026-01-02T03:04:05Z"))
                        .sort(GHIssueQuery.Sort.COMMENTS)
                        .direction(GHDirection.ASC))
                .toList()
                .get(0);
        repository.issues().create("Broken", c -> c.body("b").labels("a").assignees("me"));
        issue.update(u -> u.state(GHIssueState.CLOSED).stateReason(GHIssueStateReason.NOT_PLANNED).labels());
        repository.issue(5).update(u -> u.title("t").clearBody().assignees("me"));
        issue.close();

        assertThat(issue.getTitle(), is("Broken"));
        assertThat(issue.getBody(), nullValue());
        assertThat(issue.getUser(), nullValue());
        assertThat(issue.getCommentsCount(), is(2));
        assertThat(issue.getAssignees().get(0).getLogin(), is("dependabot[bot]"));
        assertThat(issue.getLabels().get(0).getName(), is("kind/bug"));
        assertThat(issue.getState(), is(GHIssueState.OPEN));
        assertThat(issue.getId(), is(50L));
        assertThat(issue.getNumber(), is(5));
        assertThat(issue.getHtmlUrl().getPath(), is("/o/r/issues/5"));
        assertThat(issue.getClosedAt(), nullValue());
        assertThat(issue.getUpdatedAt(), nullValue());
        assertThat(issue.getCreatedAt(), notNullValue());
        assertThat(requests,
                sent(list,
                        "POST /repos/o/r/issues {\"body\":\"b\",\"labels\":[\"a\"],\"assignees\":[\"me\"],"
                                + "\"title\":\"Broken\"}",
                        "PATCH /repos/o/r/issues/5 {\"state\":\"closed\",\"state_reason\":\"not_planned\","
                                + "\"labels\":[]}",
                        "PATCH /repos/o/r/issues/5 {\"title\":\"t\",\"body\":null,\"assignees\":[\"me\"]}",
                        "PATCH /repos/o/r/issues/5 {\"state\":\"closed\"}"));
    }

    /** One helper serves issues and pull requests. */
    @Test
    public void issuesAndPullRequestsShareAType() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        answers.put("GET /repos/o/r/issues", "[" + ISSUE + "]");
        answers.put("PATCH /repos/o/r/issues/5", ISSUE);
        for (GHIssueOrPullRequest item : List.of(repository.pullRequests().items().toList().get(0),
                repository.issues().items().toList().get(0))) {
            assertThat(item.getNumber(), is(5));
            assertThat(item.getState(), is(GHIssueState.OPEN));
            assertThat(item.getLabels(), hasSize(1));
            item.issue().update(u -> u.title("[1.x] " + item.getTitle()));
        }
        assertThat(requests.subList(2, 4),
                sent("PATCH /repos/o/r/issues/5 {\"title\":\"[1.x] Fix\"}",
                        "PATCH /repos/o/r/issues/5 {\"title\":\"[1.x] Broken\"}"));
    }

    /**
     * New types survive a round trip through JSON, and the mapping methods name no Jackson type.
     *
     * @throws IOException
     *             if the JSON is wrong
     */
    @Test
    public void jsonRoundTrip() throws IOException {
        ObjectWriter writer = GitHub.getMappingObjectWriter(ObjectWriter.class);
        ObjectReader reader = GitHub.getMappingObjectReader(ObjectReader.class);
        GHRepository copy = reader.forType(GHRepository.class).readValue(writer.writeValueAsString(repository));

        assertThat(copy.record(), equalTo(repository.record()));
        // Parsed without a connection, so it belongs to no server
        assertThat(copy.isAddressEqual(repository), is(false));
        assertThat(copy.getSubscribersCount(), is(9));
        assertThat(copy.getParent().getName(), is("r"));
        IllegalArgumentException e = Assert.assertThrows(IllegalArgumentException.class,
                () -> GitHub.getMappingObjectReader(String.class));
        assertThat(e.getMessage(), containsString("com.fasterxml.jackson.databind.ObjectReader"));
    }

    /** GitHub does not say how large its integers get, and a size or a number of downloads can exceed an int. */
    @Test
    public void largeSizes() {
        answers.put("GET /repos/o/r/releases/assets/7",
                "{'id':7,'name':'app.jar','url':'" + API
                        + "/repos/o/r/releases/assets/7','size':3000000000,'download_count':4000000000}");
        GHReleaseAsset asset = repository.release(5).asset(7).read();

        assertThat(asset.getSize(), is(3_000_000_000L));
        assertThat(asset.getDownloadCount(), is(4_000_000_000L));
    }

    /** A setter and its clear method decide the same value, so the last call counts. */
    @Test
    public void lastOfSetAndClear() {
        assertThat(new GHReleaseUpdateOptions().body("a").clearBody(),
                equalTo(new GHReleaseUpdateOptions().clearBody()));
        assertThat(new GHReleaseUpdateOptions().clearBody().body("a"), equalTo(new GHReleaseUpdateOptions().body("a")));
        assertThat(new GHMilestoneUpdateOptions().description("a").clearDescription(),
                equalTo(new GHMilestoneUpdateOptions().clearDescription()));
        assertThat(new GHMilestoneUpdateOptions().clearDescription().description("a"),
                equalTo(new GHMilestoneUpdateOptions().description("a")));
    }

    /** Changing a query later does not affect a list that already exists. */
    @Test
    public void listCopiesTheQuery() {
        answers.put("GET /repos/o/r/pulls?base=main", "[]");
        GHPullRequestQuery query = new GHPullRequestQuery().base("main");
        PagedQuery<GHPullRequestSummary> pulls = repository.pullRequests().query(query);
        query.base("dev");
        pulls.toList();
        assertThat(requests, contains("GET /repos/o/r/pulls?base=main"));
    }

    /** Nobody wants all of GitHub in memory. No request goes out, and a stream with a limit still works. */
    @Test
    public void listsOfAllOfGitHubHaveNoToList() {
        answers.put("GET /repositories", "[{" + REPO + "}]");
        answers.put("next of GET /repositories", "/repositories?since=1");
        for (GHCollection<?> all : List.of(gitHub.publicRepositories(), gitHub.users(), gitHub.organizations())) {
            assertNoToList(all.items(), all.pages(), all.pages().items());
        }
        for (PagedQuery<?> later : List.of(gitHub.publicRepositories().query(q -> q.since(1)),
                gitHub.users().query(q -> q.since(1)),
                gitHub.organizations().query(q -> q.since(1)))) {
            assertNoToList(later, later.pages(), later.pages().items());
        }
        assertThat(requests, empty());

        assertThat(gitHub.publicRepositories().items().stream().limit(1).toList(),
                contains(isAddressEqualTo(repository)));
        assertThat(requests, sent("GET /repositories"));
    }

    /** The lambda, the options instance and the plain form reach the same endpoint. */
    @Test
    public void listsWithLambdaOrInstance() {
        answers.put("GET /repos/o/r/pulls", "[]");
        String filtered = "GET /repos/o/r/pulls?state=closed&base=main&sort=long-running&per_page=50";
        answers.put(filtered, "[{" + PULL + "}]");

        assertThat(repository.pullRequests().items().toList(), empty());
        List<GHPullRequestSummary> byLambda = repository.pullRequests()
                .query(q -> q.state(GHPullRequestQuery.State.CLOSED)
                        .base("main")
                        .sort(GHPullRequestQuery.Sort.LONG_RUNNING)
                        .pageSize(50))
                .toList();
        GHPullRequestQuery query = new GHPullRequestQuery().state(GHPullRequestQuery.State.CLOSED)
                .base("main")
                .sort(GHPullRequestQuery.Sort.LONG_RUNNING)
                .pageSize(50);
        List<GHPullRequestSummary> byInstance = repository.pullRequests().query(query).toList();

        assertThat(byLambda, equalTo(byInstance));
        assertThat(byLambda.get(0).getNumber(), is(5));
        assertThat(requests, sent("GET /repos/o/r/pulls", filtered, filtered));
    }

    /** Some lists are inside an object with the total. The library reads it with a request of its own. */
    @Test
    public void listsWithTotal() {
        String runs = "GET /repos/o/r/actions/runs?branch=main";
        answers.put(runs, "{'total_count':2,'workflow_runs':[" + run(1) + "]}");
        answers.put("next of " + runs, "/repos/o/r/actions/runs?branch=main&page=2");
        answers.put(runs + "&page=2", "{'total_count':2,'workflow_runs':[" + run(1) + "]}");
        answers.put(runs + "&per_page=1", "{'total_count':1234,'workflow_runs':[" + run(1) + "]}");
        CountedQuery<GHWorkflowRun> main = repository.workflowRuns().query(q -> q.branch("main"));
        assertThat(requests, empty());
        assertThat(main.toList(), hasSize(2));
        assertThat(main.pages().toList(), hasSize(2));
        assertThat(main.readTotalCount(), is(1234L));
        assertThat(requests, hasSize(5));
        assertThrows(GHNotFoundException.class, () -> repository.workflow("none.yml").runs().readTotalCount());
    }

    /**
     * Null means that GitHub did not send the field. An empty list is a value that GitHub sent.
     *
     * @throws IOException
     *             if the JSON is wrong
     */
    @Test
    public void missingFieldsAreNull() throws IOException {
        ObjectReader reader = GitHub.getMappingObjectReader(ObjectReader.class);
        GHPullRequest missing = reader.forType(GHPullRequest.class).readValue("{}");
        assertThat(missing.getLabels(), nullValue());
        assertThat(missing.isMerged(), nullValue());
        assertThat(missing.isDraft(), nullValue());
        assertThat(missing.getAdditions(), nullValue());
        assertThat(missing.getNumber(), nullValue());
        assertThat(missing.getState(), nullValue());
        assertThat(missing.getMergeableState(), nullValue());
        assertThat(missing.getHead(), nullValue());
        assertThat(missing.getHtmlUrl(), nullValue());
        assertThat(missing.toString(), is("GHPullRequest(no address)"));
        assertThat(missing, equalTo(missing));
        GHPullRequest parsed = reader.forType(GHPullRequest.class).readValue("{}");
        assertThat("the same empty record", missing.record(), equalTo(parsed.record()));
        Assert.assertThrows(GHException.class, missing::read);
        Assert.assertThrows(NullPointerException.class, () -> {
            if (missing.isMerged()) {
                Assert.fail("a missing value must not read as false or true");
            }
        });

        GHPullRequest empty = reader.forType(GHPullRequest.class).readValue("{\"labels\":[]}");
        assertThat(empty.getLabels(), empty());

        GHIssue issue = reader.forType(GHIssue.class).readValue("{\"assignees\":[],\"state\":\"paused\"}");
        assertThat(issue.getAssignees(), empty());
        assertThat(issue.getLabels(), nullValue());
        assertThat(issue.getState(), is(GHIssueState.UNKNOWN));
        assertThat(issue.isPullRequest(), is(false));

        GHCommit commit = reader.forType(GHCommit.class).readValue("{}");
        assertThat(commit.getAdditions(), nullValue());
        assertThat(commit.getAuthorName(), nullValue());
        assertThat(commit.getMessage(), nullValue());
        assertThat(commit.getFiles(), nullValue());
        assertThat(commit.getParentShas(), nullValue());
    }

    /** The message names the method that the caller wrote, not the field that GitHub has, and says what to do. */
    @Test
    public void nullInOptionsSaysWhatToDo() {
        GHLabelReference label = repository.label("kind/bug");
        assertThat(assertThrows(NullPointerException.class, () -> label.update(u -> u.name(null))).getMessage(),
                is("name() does not accept null as name. Leave out the call to send nothing."));
        assertThat(assertThrows(NullPointerException.class, () -> label.update(u -> u.description(null))).getMessage(),
                is("description() does not accept null as description. Leave out the call to send nothing, "
                        + "or call clearDescription() to remove the value."));
        assertThat(assertThrows(NullPointerException.class, () -> label.update(null)).getMessage(),
                is("The options are null. Give a lambda that sets the values, or an instance."));
        assertThat(requests, empty());
    }

    /** Nouns and getters stay local. */
    @Test
    public void onlyVerbsSendRequests() {
        GHRepositoryReference reference = gitHub.repository("o/r");
        reference.pullRequest(5).comments();
        reference.pullRequest(5).comment(1);
        reference.pullRequest(5).labels();
        reference.pullRequest(5).commits();
        reference.issue(5).pullRequest();
        reference.issue(5).comment(1);
        reference.label("a");
        reference.commit("main");
        reference.commits();
        gitHub.myself().repositories();
        repository.getOwner().repositories();
        assertThat(repository.getOwner().getLogin(), is("o"));
        assertThat(repository.getOwner().getType(), is(GHUserType.ORGANIZATION));
        assertThat(repository.getParent().getFullName(), is("o/r"));
        assertThat(repository.getSource(), nullValue());
        assertThat(repository.getSubscribersCount(), is(9));
        assertThat(repository.getNetworkCount(), is(4));
        assertThat(requests, empty());
    }

    /** Organizations list the private repositories that the user address leaves out. */
    @Test
    public void organizations() {
        answers.put("GET /orgs/o",
                "{'id':2,'node_id':'O_2','login':'o','name':'Org','description':'d','company':'c','blog':'b',"
                        + "'location':'l','email':'e','public_repos':4,'created_at':'2026-01-02T03:04:05Z',"
                        + "'avatar_url':'https://a.example.com/2','html_url':'https://github.com/o'}");
        answers.put("GET /orgs/o/repos?type=private&sort=updated&direction=asc", "[{" + REPO + "}]");
        answers.put("POST /orgs/o/repos", "{" + REPO + "}");
        GHOrganization organization = gitHub.organization("o").read();
        assertThat(organization.getId(), is(2L));
        assertThat(organization.getNodeId(), is("O_2"));
        assertThat(organization.getLogin(), is("o"));
        assertThat(organization.getName(), is("Org"));
        assertThat(organization.getDescription(), is("d"));
        assertThat(organization.getCompany(), is("c"));
        assertThat(organization.getBlog(), is("b"));
        assertThat(organization.getLocation(), is("l"));
        assertThat(organization.getEmail(), is("e"));
        assertThat(organization.getPublicReposCount(), is(4));
        assertThat(organization.getCreatedAt(), notNullValue());
        assertThat(organization.getAvatarUrl().getPath(), is("/2"));
        assertThat(organization.getHtmlUrl().getPath(), is("/o"));
        assertThat(repository.getOwner().organization(), isAddressEqualTo(organization));
        assertThat(gitHub.organization("O"), isAddressEqualTo(organization));
        assertThat(
                organization.repositories()
                        .query(q -> q.type(GHOrganizationRepositoryQuery.Type.PRIVATE)
                                .sort(GHOrganizationRepositoryQuery.Sort.UPDATED)
                                .direction(GHDirection.ASC))
                        .toList(),
                contains(isAddressEqualTo(repository)));
        organization.repositories().create("r");
        assertThat(requests,
                sent("GET /orgs/o",
                        "GET /orgs/o/repos?type=private&sort=updated&direction=asc",
                        "POST /orgs/o/repos {\"name\":\"r\"}"));
    }

    /**
     * GitHub names the next page of some lists itself. Those start at an id, follow the links, and have no methods with
     * a page number: they would not compile.
     */
    @Test
    public void pagesByCursor() {
        String octocat = "[{'id':46,'login':'octocat','type':'User','url':'" + API + "/users/octocat'}]";
        answers.put("GET /users", octocat);
        answers.put("next of GET /users", "/users?per_page=100&since=46");
        answers.put("GET /users?per_page=100&since=46", "[]");
        GHUsers users = gitHub.users();
        GHPages<GHUserSummary> pages = users.pages();
        assertThat(requests, empty());
        assertThat(pages.stream().toList(), hasSize(2));
        assertThat(users.items().stream().toList(), contains(isAddressEqualTo(gitHub.user("octocat"))));
        assertThat(urls.subList(1, 3), contains("GET /users?per_page=100", "GET /users?per_page=100&since=46"));

        requests.clear();
        long large = 5_000_000_000L;
        answers.put("GET /users?since=" + large + "&per_page=1", octocat);
        answers.put("GET /organizations?since=9", "[{'id':10,'login':'o','url':'" + API + "/orgs/o'}]");
        PagedQuery<GHUserSummary> late = gitHub.users().query(q -> q.since(large).pageSize(1));
        assertThat(late.pages().stream().toList(), hasSize(1));
        assertThat(gitHub.organizations().query(q -> q.since(9)).stream().toList(),
                contains(isAddressEqualTo(gitHub.organization("o"))));
        assertThat(requests, contains("GET /users?since=" + large + "&per_page=1", "GET /organizations?since=9"));

        for (Class<?> type : List.of(GHUsers.class,
                GHOrganizations.class,
                GHPublicRepositories.class,
                GHExternalGroups.class,
                PagedQuery.class)) {
            assertThat(type.getSimpleName() + " has no page numbers",
                    Stream.of(type.getMethods())
                            .filter(method -> List.of("pages", "readPage", "readTotalCount").contains(method.getName()))
                            .map(method -> method.getName() + method.getParameterCount())
                            .toList(),
                    contains("pages0"));
        }
        assertThat("no connection is needed before the loop", GitHub.offline().users().items(), notNullValue());
    }

    /** A caller can start at a page and stop at one. No request goes beyond the last page that the caller asked for. */
    @Test
    public void pagesByNumber() {
        String issues = "/repos/o/r/issues?state=all";
        for (int page = 2; page < 6; page++) {
            answers.put("GET " + issues + "&page=" + page, "[" + ISSUE + "]");
            answers.put("next of GET " + issues + "&page=" + page, issues + "&page=" + (page + 1));
        }
        answers.put("GET " + issues + "&page=6", "[]");
        NumberedQuery<GHIssue> all = repository.issues().query(q -> q.state(GHIssueQuery.State.ALL));
        GHPages<GHIssue> some = all.pages(3, 4);
        assertThat(requests, empty());
        List<GHPage<GHIssue>> pages = some.toList();
        assertThat(pages, hasSize(2));
        assertThat(pages.get(0).getItems().get(0).getNumber(), is(5));
        assertThat(requests, contains("GET " + issues + "&page=3", "GET " + issues + "&page=4"));

        requests.clear();
        assertThat(some.items().toList(), hasSize(2));
        assertThat(requests, hasSize(2));
        requests.clear();
        assertThat(all.readPage(3).getItems(), hasSize(1));
        assertThat("one request, at once", requests, contains("GET " + issues + "&page=3"));
        assertThat("GitHub never tells how many issues there are", all, not(instanceOf(GHCounted.class)));

        requests.clear();
        assertThat("the empty page is there too", all.pages(5).toList(), hasSize(2));
        assertThat(requests, contains("GET " + issues + "&page=5", "GET " + issues + "&page=6"));
        assertThat(all.pages(2, 2).toList(), hasSize(1));
        Iterator<GHPage<GHIssue>> one = all.pages(2, 2).iterator();
        one.next();
        assertThrows(NoSuchElementException.class, one::next);

        answers.put("GET /repos/o/r/labels", "[" + LABEL + "]");
        answers.put("GET /repos/o/r/labels?page=2", "[]");
        assertThat(repository.labels().pages().toList(), hasSize(1));
        assertThat(repository.labels().readPage(2).getItems(), empty());
        assertThat(repository.labels().pages(1, 9).toList(), hasSize(1));
        assertThat("page 2 is empty", repository.labels().pages(2).items().toList(), empty());
        Iterator<GHLabel> none = repository.labels().pages(2).items().iterator();
        assertThrows(NoSuchElementException.class, none::next);
    }

    /** Tests can make the results that the library returns. */
    @Test
    public void pagesForTests() {
        CountedQuery<Integer> query = CountedQuery.of(List.of(1, 2));
        assertThat(query.toList(), contains(1, 2));
        assertThat(query.pages().toList().get(0).getItems(), contains(1, 2));
        assertThat(query.readPage(2).getItems(), empty());
        assertThat(query.readTotalCount(), is(2L));
        assertThat(PagedIterable.of(List.of(1, 2, 3)).toList(), contains(1, 2, 3));
        assertThat(new GHPageQuery().pageSize(5).matches(q -> q.pageSize(5)), is(true));
        assertThat(NumberedQuery.of(List.of("a")).readPage(1).getItems(), contains("a"));
        assertThat(PagedQuery.of(List.of("a")).pages().toList().get(0).getItems(), contains("a"));
        assertThat(new GHPage<>(List.of("a")).getItems(), contains("a"));
    }

    /** Requests load as many items as GitHub allows, unless the query says otherwise. */
    @Test
    public void pageSizeBelongsToTheQuery() {
        answers.put("GET /repos/o/r/labels", "[" + LABEL + "]");
        answers.put("GET /repos/o/r/labels?per_page=2", "[" + LABEL + "]");
        answers.put("GET /repos/o/r/contents", "[]");
        urls.clear();
        assertThat(repository.labels().items().toList(), hasSize(1));
        assertThat(repository.labels().query(q -> q.pageSize(2)).toList(), hasSize(1));
        assertThat(repository.files().items().toList(), empty());
        assertThat("GitHub does not split the files of a directory into pages",
                urls,
                contains("GET /repos/o/r/labels?per_page=100",
                        "GET /repos/o/r/labels?per_page=2",
                        "GET /repos/o/r/contents"));
    }

    /**
     * The connection decides how many items a request loads when the query does not.
     */
    @Test
    public void pageSizeOfTheConnection() {
        List<String> sent = new ArrayList<>();
        GitHub usual = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            sent.add(request.url().getQuery());
            return new Response(request, 200, "[]", Map.of());
        }).build();
        GitHub small = usual.withDefaultPageSize(20);
        GitHub none = small.withoutDefaultPageSize();
        assertThat(usual.getDefaultPageSize(), is(Optional.of(100)));
        assertThat(small.getDefaultPageSize(), is(Optional.of(20)));
        assertThat(none.getDefaultPageSize(), is(Optional.empty()));
        for (GitHub connection : List.of(usual, small, none)) {
            GHLabels labels = connection.repository("o/r").labels();
            labels.items().toList();
            labels.query(q -> q.pageSize(5)).toList();
        }
        assertThat(sent, contains("per_page=100", "per_page=5", "per_page=20", "per_page=5", null, "per_page=5"));
        for (int size : new int[]{ 0, 101 }) {
            assertThrows(IllegalArgumentException.class, () -> usual.withDefaultPageSize(size));
        }
    }

    /** Pages load only when something reads them. */
    @Test
    public void pagesLoadOnDemand() {
        answers.put("GET /repos/o/r/labels", "[" + LABEL + "]");
        answers.put("next of GET /repos/o/r/labels", "/repos/o/r/labels?page=2");
        answers.put("GET /repos/o/r/labels?page=2", "[" + LABEL + "]");
        PagedIterable<GHLabel> labels = repository.labels().items();
        assertThat(requests, empty());

        assertThat(labels.stream().findFirst().get().getName(), is("kind/bug"));
        assertThat(requests, sent("GET /repos/o/r/labels"));
        assertThat(labels.toList(), hasSize(2));
        assertThat(requests, hasSize(3));
    }

    /** GitHub always sends 100 public repositories. So the library sends no size, and the query cannot have one. */
    @Test
    public void pagesOfFixedSize() {
        answers.put("GET /repositories", "[{" + REPO + "}]");
        answers.put("next of GET /repositories", "/repositories?since=1");
        answers.put("GET /repositories?since=1", "[]");
        assertThat(gitHub.publicRepositories().items().stream().toList(), contains(isAddressEqualTo(repository)));
        assertThat(gitHub.publicRepositories().pages().stream().toList(), hasSize(2));
        assertThat(gitHub.publicRepositories().query(q -> q.since(1)).pages().iterator().next().getItems(), empty());
        assertThat(urls.subList(1, 6),
                contains("GET /repositories",
                        "GET /repositories?since=1",
                        "GET /repositories",
                        "GET /repositories?since=1",
                        "GET /repositories?since=1"));
        assertThat(new GHPublicRepositoryQuery(), not(instanceOf(GHQuery.class)));
    }
    /** The parts have an update of their own, which keeps what the caller leaves out. */
    @Test
    public void partsOfProtection() {
        String path = "/repos/o/r/branches/main/protection";
        answers.put("PATCH " + path + "/required_status_checks", "{'strict':true}");
        answers.put("POST " + path + "/required_signatures", "{'enabled':true}");
        answers.put("DELETE " + path + "/required_signatures", "");
        GHBranchProtectionReference protection = repository.branch("main").protection();
        GHStatusCheckProtectionOptions build = new GHStatusCheckProtectionOptions().check("build");
        protection.requiredStatusChecks().update(build.andThen(c -> c.check("site")));
        assertThat("a copy has its own list", build.toString(), not(containsString("site")));
        assertThat(protection.requiredSignatures().enable().isEnabled(), is(true));
        protection.requiredSignatures().disable();
        assertThat(requests,
                sent("PATCH " + path
                        + "/required_status_checks {\"checks\":[{\"context\":\"build\"},{\"context\":\"site\"}]}",
                        "POST " + path + "/required_signatures {}",
                        "DELETE " + path + "/required_signatures"));
    }
    /**
     * An app reads the id of the installation first, then creates a client, then acts.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void payloads() throws IOException {
        String json = payload("pull_request_review_comment");
        GHEventPayload payload = GHEventPayload.parse("pull_request_review_comment", json);
        assertThat(payload, instanceOf(GHPullRequestReviewCommentEventPayload.class));
        GHPullRequestReviewCommentEventPayload offline = (GHPullRequestReviewCommentEventPayload) payload;
        assertThat(offline.getAction(), is(GHPullRequestReviewCommentEventPayload.Action.CREATED));
        assertThat(offline.getEventName(), is("pull_request_review_comment"));
        assertThat(offline.getJson(), is(json));
        assertThat(assertThrows(GHException.class, () -> offline.getComment().read()).getMessage(),
                containsString("bind(github)"));

        GHPullRequestReviewCommentEventPayload online = offline.bind(gitHub);
        String name = online.getRepository().getFullName();
        long id = online.getComment().getId();
        assertThat(online.getComment(), isAddressEqualTo(gitHub.repository(name).pullRequestReviewComment(id)));
        assertThat(online.getPullRequest(),
                isAddressEqualTo(gitHub.repository(name).pullRequest(online.getPullRequest().getNumber())));
        assertThat(online.getComment().record(), equalTo(offline.getComment().record()));
        assertThat(online.getSender().getLogin(), is(offline.getSender().getLogin()));
        assertThat(requests, empty());

        String address = " /repos/" + name + "/pulls/comments/" + id;
        answers.put("PATCH" + address, "{'id':" + id + ",'body':'b','url':'" + API + address.trim() + "'}");
        answers.put("DELETE" + address, "");
        assertThat(online.getComment().update(c -> c.body("b")).getBody(), is("b"));
        online.getComment().delete();
        assertThat(requests, sent("PATCH" + address + " {\"body\":\"b\"}", "DELETE" + address));
    }

    /** The example is from GitHub's documentation. */
    @Test
    public void payloadSignature() {
        String secret = "It's a Secret to Everybody";
        String signature = "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";
        byte[] body = "Hello, World!".getBytes(StandardCharsets.UTF_8);
        assertThat(GHEventPayload.isSignatureValid(secret, signature, body), is(true));
        assertThat(GHEventPayload.isSignatureValid("other", signature, body), is(false));
        assertThat(GHEventPayload.isSignatureValid(secret, signature.replace("sha256", "sha1"), body), is(false));
        assertThat(GHEventPayload.isSignatureValid(secret, null, body), is(false));
        assertThrows(IllegalArgumentException.class, () -> GHEventPayload.isSignatureValid("", signature, body));
    }

    /**
     * An installation has no repository of its own, but a list of them. The repositories have only their names.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void payloadsOfInstallations() throws IOException {
        GHInstallationEventPayload created = gitHub.parse(payload("installation_created"),
                GHInstallationEventPayload.class);
        assertThat(created.getAction(), is(GHInstallationEventPayload.Action.CREATED));
        assertThat(created.getInstallation().getId(), notNullValue());
        assertThat(created.getInstallation().getAccount().getLogin(), notNullValue());
        assertThat(created.getRepository(), nullValue());
        assertThat(created.getRequester(), nullValue());
        GHRepositorySummary listed = created.getRepositories().get(0);
        assertThat(listed, isAddressEqualTo(gitHub.repository(listed.getFullName())));
        assertThat(listed.getStargazersCount(), nullValue());
        GHInstallationEventPayload offline = GitHub.offline()
                .parse(created.getJson(), GHInstallationEventPayload.class);
        assertThat(offline.getEventName(), is("installation"));
        assertThat("no address", offline.getRepositories().get(0).isAddressEqual(listed), is(false));
        assertThat(offline.bind(gitHub).getRepositories().get(0), isAddressEqualTo(listed));
        GHInstallationEventPayload deleted = gitHub.parse(payload("installation_deleted"),
                GHInstallationEventPayload.class);
        assertThat(deleted.getAction(), is(GHInstallationEventPayload.Action.DELETED));
    }

    /** A new event or action does not break an app, and an app can bring a type of its own. */
    @Test
    public void payloadsOfUnknownEvents() {
        String json = "{\"action\":\"exploded\",\"repository\":{\"full_name\":\"o/r\"},\"since\":\"now\"}";
        GHEventPayload payload = GHEventPayload.parse("explosion", json).bind(gitHub);
        assertThat(payload.getClass(), is((Object) GHEventPayload.class));
        assertThat(payload.getEventName(), is("explosion"));
        assertThat(payload.getActionName(), is("exploded"));
        assertThat(payload.getRepository(), isAddressEqualTo(repository));
        assertThat(((GHInstallationEventPayload) GHEventPayload.parse("installation", json)).getAction(),
                is(GHInstallationEventPayload.Action.UNKNOWN));

        StarEvent own = gitHub.parse(json, StarEvent.class);
        assertThat(own.since(), is("now"));
        assertThat(own.repository(), isAddressEqualTo(repository));

        assertThrows(GHException.class, () -> gitHub.parse("{", GHEventPayload.class));
        assertThrows(GHException.class, () -> gitHub.parse("null", GHEventPayload.class));
    }

    /** One setting can change without losing the others, although GitHub sends and accepts different forms. */
    @Test
    public void protectionCanBeCopied() {
        answers.put("GET " + PROTECTION_PATH, PROTECTION);
        answers.put("PUT " + PROTECTION_PATH, PROTECTION);
        GHBranchProtection now = repository.branch("release/v2.x").protection().read();
        GHBranchProtectionOptions options = now.toOptions();
        assertThat(requests, hasSize(1));
        now.replace(options.allowDeletions(true));
        String actors = "{\"users\":[\"dependabot[bot]\"],\"teams\":[\"core\"],\"apps\":[]}";
        assertThat(requests.get(1),
                sentOne("PUT " + PROTECTION_PATH + " {\"allow_deletions\":true,\"allow_force_pushes\":false,"
                        + "\"allow_fork_syncing\":false,\"block_creations\":false,\"enforce_admins\":true,"
                        + "\"lock_branch\":false,\"required_conversation_resolution\":false,"
                        + "\"required_linear_history\":false,\"required_status_checks\":{\"strict\":true,\"checks\":["
                        + "{\"context\":\"build\",\"app_id\":-1},{\"context\":\"site\",\"app_id\":15368}]},"
                        + "\"required_pull_request_reviews\":{\"dismiss_stale_reviews\":true,"
                        + "\"require_code_owner_reviews\":false,\"require_last_push_approval\":false,"
                        + "\"required_approving_review_count\":2,\"dismissal_restrictions\":" + actors
                        + "},\"restrictions\":{\"users\":[],\"teams\":[\"core\"],\"apps\":[\"ci\"]}}"));

        answers.put("GET /repos/o/r/branches/bare/protection",
                "{'url':'x','required_pull_request_reviews':{'bypass_pull_request_allowances':{'users':[]}},"
                        + "'required_status_checks':{}}");
        GHBranchProtectionOptions bare = repository.branch("bare").protection().read().toOptions();
        assertThat(bare.matches(b -> b.allowDeletions(false)), is(false));
        assertThat(bare.toString(), not(containsString("restrictions={")));
    }

    /** GitHub sends no name in a protection, only its own address. The branch can have a slash. */
    @Test
    public void protectionHasAddressOfItsBranch() {
        answers.put("GET " + PROTECTION_PATH, PROTECTION);
        GHBranchProtectionReference reference = repository.branch("release/v2.x").protection();
        GHBranchProtection protection = reference.read();
        assertThat(protection, isAddressEqualTo(reference));
        assertThat(protection.getRequiredReviews(), isAddressEqualTo(reference.requiredReviews()));
        assertThat(protection.getRequiredStatusChecks(), isAddressEqualTo(reference.requiredStatusChecks()));
        assertThat(protection.getRestrictions().getTeams().get(0).getSlug(), is("core"));
        assertThat(protection.isSignatureRequired(), is(true));
        assertThat(repository.branch("dev").protection().readOptional().isPresent(), is(false));

        assertThat(GHEndpoint.ofRepositoryPath(gitHub, API + "/repos/o/r/branches/a%2Fb+%5Bc%5D?x#y"),
                equalTo(GHEndpoint.ofRepository(gitHub, "o/r").child("branches", "a/b+[c]")));
        assertThat(GHEndpoint.ofRepositoryPath(gitHub, null), nullValue());
        assertThat(GHEndpoint.ofRepositoryPath(gitHub, API + "/users/o"), nullValue());
        assertThat(GHEndpoint.ofRepositoryPath(gitHub, API + "/repos/o/r"), nullValue());
    }

    /** Pull request actions work on a summary, and labels go through the issue. */
    @Test
    public void pullRequestActions() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        answers.put("PATCH /repos/o/r/pulls/5", "{" + PULL.replace("'open'", "'closed'") + "}");
        answers.put("PUT /repos/o/r/pulls/5/merge", "{'sha':'m1','merged':true,'message':'Done'}");
        answers.put("GET /repos/o/r/issues/5/labels", "[" + LABEL + "]");
        answers.put("POST /repos/o/r/issues/5/labels", "[" + LABEL + "]");
        answers.put("DELETE /repos/o/r/issues/5/labels/kind/bug", "[]");
        answers.put("GET /repos/o/r/pulls/5/commits", "[{" + COMMIT + "}]");
        GHPullRequestSummary pull = repository.pullRequests().items().toList().get(0);
        requests.clear();

        assertThat(pull.close().getState(), is(GHIssueState.CLOSED));
        assertThat(pull.getState(), is(GHIssueState.OPEN));
        GHPullRequestMergeResult result = pull
                .merge(m -> m.method(GHMergeMethod.SQUASH).expectedHeadSha("abc").title("t").message("m"));
        assertThat(result.getSha(), is("m1"));
        assertThat(result.getMessage(), is("Done"));
        assertThat(result.isMerged(), is(true));
        pull.merge();
        assertThat(pull.labels().items().toList(), hasSize(1));
        assertThat(pull.labels().add("kind/bug", "x"), hasSize(1));
        assertThat(pull.labels().remove("kind/bug"), empty());
        Assert.assertThrows(GHNotFoundException.class, () -> pull.labels().remove("missing"));
        assertThat(pull.commits().items().toList().get(0).getSha(), is("abc"));
        repository.pullRequest(5).update(u -> u.title("T").body("B").clearBody().base("dev"));

        assertThat(requests,
                sent("PATCH /repos/o/r/pulls/5 {\"state\":\"closed\"}",
                        "PUT /repos/o/r/pulls/5/merge {\"merge_method\":\"squash\",\"sha\":\"abc\","
                                + "\"commit_title\":\"t\",\"commit_message\":\"m\"}",
                        "PUT /repos/o/r/pulls/5/merge {}",
                        "GET /repos/o/r/issues/5/labels",
                        "POST /repos/o/r/issues/5/labels {\"labels\":[\"kind/bug\",\"x\"]}",
                        "DELETE /repos/o/r/issues/5/labels/kind/bug",
                        "DELETE /repos/o/r/issues/5/labels/missing",
                        "GET /repos/o/r/pulls/5/commits",
                        "PATCH /repos/o/r/pulls/5 {\"title\":\"T\",\"body\":null,\"base\":\"dev\"}"));
    }

    /** One query serves many repositories, and can grow without changing the original. */
    @Test
    public void queriesCombine() {
        String fix = "GET /repos/o/r/pulls?head=o%3Afix";
        answers.put(fix, "[]");
        answers.put(fix + "&base=main", "[]");
        answers.put("GET /repos/o/r/pulls?head=fork%3Afix", "[]");
        GHPullRequestQuery query = new GHPullRequestQuery().head("fix");

        repository.pullRequests().query(query).toList();
        repository.pullRequests().query(query.andThen(q -> q.base("main"))).toList();
        repository.pullRequests().query(q -> q.head("fork:fix")).toList();

        assertThat(query, equalTo(new GHPullRequestQuery().head("fix")));
        assertThat(requests, contains(fix, fix + "&base=main", "GET /repos/o/r/pulls?head=fork%3Afix"));
    }

    /** The same address gives the object or its bytes. Errors have a status, and the reader does not run. */
    @Test
    public void rawReads() {
        answers.put("GET /repos/o/r/contents/a.txt?ref=v1", "raw file");
        answers.put("GET /repos/o/r/releases/assets/7", "raw asset");
        answers.put("GET /repos/o/r/actions/runs/8/logs", "zip");
        answers.put("GET /repos/o/r/actions/jobs/9/logs", "log");
        InputStreamFunction<String> text = in -> IOUtils.toString(in, StandardCharsets.UTF_8);
        accepts.clear();
        assertThat(repository.file("a.txt").at("v1").readRaw(text), is("raw file"));
        assertThat(repository.release(5).asset(7).readRaw(text), is("raw asset"));
        assertThat(repository.workflowRun(8).logs().readRaw(text), is("zip"));
        assertThat(repository.workflowJob(9).logs().readRaw(text), is("log"));
        assertThat(accepts.subList(0, 2), contains("application/vnd.github.raw+json", "application/octet-stream"));

        InputStreamFunction<String> never = in -> {
            throw new AssertionError("no bytes to read");
        };
        assertThrows(GHNotFoundException.class, () -> repository.file("none").readRaw(never));
        assertThat(assertThrows(GHException.class, () -> repository.release(5).asset(7).readRaw(in -> {
            throw new IOException("disk full");
        })).getMessage(), containsString("disk full"));
    }

    /** A listed pull request has no line counts. Reading the full one is a visible request. */
    @Test
    public void readLoadsTheRest() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        answers.put("GET /repos/o/r/pulls/5",
                "{" + PULL + ",'additions':3,'deletions':1,'changed_files':2,'commits':1,'merged':false,"
                        + "'mergeable':null,'mergeable_state':'unknown'}");
        GHPullRequestSummary summary = repository.pullRequests().items().iterator().next();
        GHPullRequest full = summary.read();

        assertThat(full.getAdditions(), is(3));
        assertThat(full.getDeletions(), is(1));
        assertThat(full.getChangedFilesCount(), is(2));
        assertThat(full.getCommitsCount(), is(1));
        assertThat(full.isMergeable(), nullValue());
        assertThat(full.getMergeableState(), is(GHMergeableState.UNKNOWN));
        assertThat(full.getMergedBy(), nullValue());
        assertThat(full.isMerged(), is(false));
        assertThat(full.toString(), is("GHPullRequest(/repos/o/r/pulls/5)"));
        assertThat(requests, contains("GET /repos/o/r/pulls", "GET /repos/o/r/pulls/5"));
    }

    /** A missing object is an exception or an empty result, as the caller chooses. Other errors always throw. */
    @Test
    public void readOptionalIsEmptyOnlyWhenNotFound() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        statuses.put("GET /repos/o/r/issues/6", 410);
        statuses.put("GET /repos/o/r/issues/7", 403);
        statuses.put("GET /repos/o/r/issues/8", 401);

        assertThat(repository.label("kind/bug").readOptional().get().getName(), is("kind/bug"));
        assertThat(repository.label("missing").readOptional().isPresent(), is(false));
        assertThat(repository.issue(6).readOptional().isPresent(), is(false));
        assertThat(Assert.assertThrows(GHNotFoundException.class, () -> repository.issue(6).read()).getStatusCode(),
                is(410));
        for (int number : List.of(7, 8)) {
            HttpException e = Assert.assertThrows(HttpException.class, () -> repository.issue(number).readOptional());
            assertThat(e, not(instanceOf(GHNotFoundException.class)));
        }
    }

    /**
     * A reference has no data, so it writes null.
     *
     * @throws IOException
     *             if the reference cannot be written
     */
    @Test
    public void referenceWritesNull() throws IOException {
        ObjectWriter writer = GitHub.getMappingObjectWriter(ObjectWriter.class);
        assertThat(writer.writeValueAsString(repository.issue(5)), is("null"));
    }

    /** GitHub finds one release in three ways, and sends the address by id for all of them. */
    @Test
    public void releaseAddresses() {
        answers.put("GET /repos/o/r/releases/latest", RELEASE);
        answers.put("GET /repos/o/r/releases/tags/v1/a", RELEASE);
        answers.put("DELETE /repos/o/r/releases/5", "");
        GHRelease latest = repository.latestRelease().read();
        assertThat(latest, isAddressEqualTo(repository.release(5)));
        assertThat(repository.releaseByTag("v1/a").read(), equalTo(latest));
        assertThat(repository.latestRelease(), not(equalTo(repository.releaseByTag("v1/a"))));
        assertThat(repository.latestRelease().repository(), isAddressEqualTo(repository));
        assertThat(repository.releaseByTag("none").readOptional().isPresent(), is(false));
        assertThat(latest.getAssets(), contains(isAddressEqualTo(latest.asset(7))));
        latest.delete();
        assertThat(requests.get(requests.size() - 1), is("DELETE /repos/o/r/releases/5"));
    }

    /** GitHub turns off what the request leaves out, so the verb is not update. It wants null for four of them. */
    @Test
    public void replaceSendsEverything() {
        String path = "/repos/o/r/branches/main/protection";
        answers.put("PUT " + path, PROTECTION);
        GHBranchProtectionReference protection = repository.branch("main").protection();
        protection.replace();
        protection.replace(p -> p.requiredStatusChecks(c -> c.check("build").check("site", 7))
                .requiredReviews(r -> r.requiredApprovals(1).bypassAllowances(a -> a.users("x")))
                .restrictions(a -> a.apps("ci"))
                .enforceAdmins(true));
        assertThat(requests,
                sent("PUT " + path + " {\"enforce_admins\":null,\"required_pull_request_reviews\":null,"
                        + "\"required_status_checks\":null,\"restrictions\":null}",
                        "PUT " + path + " {\"enforce_admins\":true,\"required_pull_request_reviews\":{"
                                + "\"required_approving_review_count\":1,\"bypass_pull_request_allowances\":{"
                                + "\"users\":[\"x\"]}},\"required_status_checks\":{\"strict\":false,\"checks\":["
                                + "{\"context\":\"build\"},{\"context\":\"site\",\"app_id\":7}]},"
                                + "\"restrictions\":{\"users\":[],\"teams\":[],\"apps\":[\"ci\"]}}"));
    }

    /** Repositories of a user and of the authenticated user, and changes to one repository. */
    @Test
    public void repositories() {
        String list = "GET /users/o/repos?type=owner&sort=pushed&direction=desc";
        String mine = "GET /user/repos?visibility=private&sort=full_name&direction=asc";
        answers.put(list, "[{" + REPO + "}]");
        answers.put(mine, "[]");
        answers.put("GET /user", BOT);
        answers.put("PATCH /repos/o/r", "{" + REPO + "}");
        answers.put("DELETE /repos/o/r", "");
        GHRepositorySummary summary = gitHub.user("o")
                .repositories()
                .query(q -> q.type(GHRepositoryQuery.Type.OWNER)
                        .sort(GHRepositoryQuery.Sort.PUSHED)
                        .direction(GHDirection.DESC))
                .toList()
                .get(0);
        gitHub.myself()
                .repositories()
                .query(q -> q.visibility(GHMyRepositoryQuery.Visibility.PRIVATE)
                        .sort(GHMyRepositoryQuery.Sort.FULL_NAME)
                        .direction(GHDirection.ASC))
                .toList();
        assertThat(gitHub.myself().read().getLogin(), is("dependabot[bot]"));
        summary.update(u -> u.name("n")
                .description("d")
                .clearDescription()
                .archived(true)
                .defaultBranch("dev")
                .privateRepository(true));
        gitHub.repository("o/r").delete();

        assertThat(summary.getName(), is("r"));
        assertThat(summary.getDescription(), nullValue());
        assertThat(summary.isPrivate(), is(false));
        assertThat(summary.isFork(), is(true));
        assertThat(summary.isArchived(), nullValue());
        assertThat(summary.getId(), is(1L));
        assertThat(summary.getHtmlUrl(), is(URI.create("https://github.com/o/r")));
        assertThat(requests,
                sent(list,
                        mine,
                        "GET /user",
                        "PATCH /repos/o/r {\"name\":\"n\",\"description\":null,\"archived\":true,"
                                + "\"default_branch\":\"dev\",\"private\":true}",
                        "DELETE /repos/o/r"));
    }

    /**
     * GitHub sends no {@code parent} and no {@code subscribers_count} for the repository of a branch or the parent of a
     * fork. As a full repository, the fork would say through {@code getParent()} that it is no fork.
     *
     * @throws IOException
     *             if a recording is missing
     */
    @Test
    public void repositoriesInsideAnotherObjectAreSummaries() throws IOException {
        answers.put("GET /repos/o/r/pulls/486",
                recorded("GHPullRequestTest/wiremock/markReadyForReview/__files/6-r_h_g_pulls_486.json"));
        GHPullRequest pull = gitHub.repository("o/r").pullRequest(486).read();
        assertThat(pull.getHead().getRepository().isFork(), is(true));
        assertThat(pull.getHead().getRepository(), not(instanceOf(GHRepository.class)));
        assertThat(pull.getBase().getRepository(), not(instanceOf(GHRepository.class)));

        answers.put("GET /repos/o/fork",
                recorded("GHContentIntegrationTest/wiremock/testGetRepository/__files/3-repositories_40763577.json"));
        GHRepository fork = gitHub.repository("o/fork").read();
        assertThat(fork.getParent().isFork(), is(true));
        assertThat(fork.getParent(), not(instanceOf(GHRepository.class)));
        assertThat(fork.getSource(), not(instanceOf(GHRepository.class)));
    }

    /**
     * Webhook payloads can hold a web address where the REST API has an API address.
     *
     * @throws IOException
     *             if the sample is not JSON
     */
    @Test
    public void repositoryAddressComesFromItsName() throws IOException {
        ObjectReader reader = GitHub.getMappingObjectReader(ObjectReader.class).forType(GHRepositorySummary.class);
        GHRepositorySummary pushed = reader.readValue("{\"full_name\":\"o/r\",\"url\":\"https://github.com/o/r\"}");
        GHRepositorySummary unnamed = reader.readValue("{\"url\":\"https://github.com/o/r\"}");
        assertThat(pushed.toString(), is("GHRepositorySummary(/repos/o/r)"));
        assertThat(unnamed.toString(), is("GHRepositorySummary(no address)"));
        assertThat(unnamed.getOwner(), nullValue());
    }

    /** GitHub can require a value that the caller left out. */
    @Test
    public void requestValuesHaveDefaults() {
        RequestValues values = new RequestValues().put("a", 1).orDefault("a", 2).orDefault("b", 3);
        assertThat(values.toString(), is("RequestValues{a=1, b=3}"));
    }

    /** A value that a caller clears stays cleared beside the values that the library adds. */
    @Test
    public void requestValuesKeepNull() {
        RequestValues values = RequestValues.copyOf(new GHIssueUpdateOptions().clearBody()).orNull("body", "x");
        assertThat(values.toString(), is("RequestValues{body=null, x=null}"));
        assertThat(values.matches(v -> v.clear("body").clear("x")), is(true));
    }

    /**
     * A search asks for the search rate limit, and not for the core one.
     */
    @Test
    public void searchAsksForItsRateLimit() {
        List<Integer> asked = new ArrayList<>();
        RateLimitChecker recording = (limit, count) -> {
            asked.add(limit.getLimit());
            return false;
        };
        String core = "{\"limit\":60,\"used\":1,\"remaining\":59,\"reset\":4000000000}";
        String search = "{\"limit\":30,\"used\":1,\"remaining\":29,\"reset\":4000000000}";
        GitHub counting = new GitHubBuilder().withConnector(request -> {
            String body = request.url().getPath().endsWith("/rate_limit")
                    ? "{\"rate\":" + core + ",\"resources\":{\"core\":" + core + ",\"search\":" + search
                            + ",\"graphql\":" + core + ",\"integration_manifest\":" + core + "}}"
                    : "{\"total_count\":0,\"incomplete_results\":false,\"items\":[]}";
            return new Response(request, 200, body, Map.of());
        })
                .withRateLimitChecker(recording, RateLimitTarget.CORE)
                .withRateLimitChecker(recording, RateLimitTarget.SEARCH)
                .build();
        counting.search().issues().query("is:open").toList();
        assertThat("the search limit", asked, hasItem(30));
        assertThat("not the core limit", asked, not(hasItem(60)));
    }

    /** A result for code is a file in a repository. The file has an address, and the result has none. */
    @Test
    public void searchForCode() {
        answers.put("GET /search/code?q=x+repo%3Ao%2Fr",
                "{'total_count':1,'incomplete_results':false,'items':[{'path':'a.txt','sha':'1','score':1.0,'url':'"
                        + API + "/repositories/1/contents/a.txt?ref=abc','repository':{" + REPO + "}}]}");
        GHCodeSearchResult result = gitHub.search().code().query("x repo:o/r").toList().get(0);
        assertThat(result.getFile().getPath(), is("a.txt"));
        assertThat(result.getFile(), isAddressEqualTo(repository.file("a.txt").at("abc")));
        assertThat(result.getRepository().getFullName(), is("o/r"));
    }

    /** A search sends its terms. Each page says whether GitHub found everything, because the next one can differ. */
    @Test
    public void searchForIssues() {
        String search = "GET /search/issues?sort=reactions-%2B1&order=desc&q=is%3Aopen";
        String page = "{'total_count':2000,'incomplete_results':true,'items':[{'number':5,'score':1.0,'url':'" + API
                + "/repos/o/r/issues/5'}]}";
        answers.put(search, page);
        answers.put(search + "&page=2", page.replace("true", "false"));
        answers.put(search + "&per_page=1", page);
        GHSearchResults<GHIssue> results = gitHub.search()
                .issues()
                .query("is:open", q -> q.sort(GHIssueSearchQuery.Sort.REACTIONS_PLUS_ONE).direction(GHDirection.DESC));
        assertThat(requests, empty());
        assertThat(results.toList().get(0).getNumber(), is(5));
        assertThat(results.readTotalCount(), is(2000L));
        assertThat(results.pages().toList().get(0).isIncomplete(), is(true));
        GHSearchPage<GHIssue> second = results.readPage(2);
        assertThat(second.isIncomplete(), is(false));
        assertThat(second.getItems(), hasSize(1));
        assertThat(second.getTotalCount(), is(2000L));
        assertThat(results.pages(2, 2).items().toList(), contains(second.getItems().get(0)));
        assertThat(results.pages(2).toList(), hasSize(1));
        assertThrows(IllegalArgumentException.class, () -> results.pages(0));

        GHSearchResults<String> fake = GHSearchResults.of(List.of("a", "b"));
        assertThat(fake.toList(), contains("a", "b"));
        assertThat(fake.readTotalCount(), is(2L));
        assertThat(fake.pages().toList().get(0).getItems(), contains("a", "b"));
        assertThat(fake.pages(2).toList().get(0).getItems(), empty());
        assertThat(new GHSearchPage<>(9, true, List.of("a")).isIncomplete(), is(true));
    }

    /** Every getter of a summary reads what GitHub sent. */
    @Test
    public void summaryGetters() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        GHPullRequestSummary pull = repository.pullRequests().items().toList().get(0);

        assertThat(pull.getTitle(), is("Fix"));
        assertThat(pull.getBody(), nullValue());
        assertThat(pull.getState(), is(GHIssueState.OPEN));
        assertThat(pull.isDraft(), is(false));
        assertThat(pull.getCreatedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(pull.getUpdatedAt(), nullValue());
        assertThat(pull.getClosedAt(), nullValue());
        assertThat(pull.getMergedAt(), nullValue());
        assertThat(pull.getId(), is(51L));
        assertThat(pull.getHtmlUrl(), is(URI.create("https://github.com/o/r/pull/5")));
        assertThat(pull.getLabels().get(0).getColor(), is("ff0000"));
        assertThat(pull.getHead().getRef(), is("fix"));
        assertThat(pull.getHead().getSha(), is("abc"));
        assertThat(pull.getHead().getLabel(), is("fork:fix"));
        assertThat(pull.getHead().getRepository(), nullValue());
        assertThat(pull.getBase().getRepository().getDefaultBranch(), is("main"));
    }

    /** What users need in their own tests: matching options, fake lists and exceptions. */
    @Test
    public void supportsTestsOfCallers() {
        GHPullRequestQuery expected = new GHPullRequestQuery().base("main");
        assertThat(expected.matches(q -> q.base("main")), is(true));
        assertThat(expected.matches(new GHPullRequestQuery().base("main")), is(true));
        assertThat(expected.matches(q -> q.base("dev")), is(false));
        assertThat(expected.matches(null), is(false));
        assertThat(new GHPullRequestQuery().base("main").hashCode(), is(expected.hashCode()));
        assertThat(PagedIterable.of(List.of("a", "b")).toList(), contains("a", "b"));
        assertThat(PagedIterable.of(List.of("a", "b")).stream().count(), is(2L));
        assertThat(new GHNotFoundException("gone").getStatusCode(), is(404));
        assertThat(new HttpException("busy", 503).getStatusCode(), is(503));
    }

    /** A timeline has many types of item. What GitHub adds later arrives as a plain event. */
    @Test
    public void timelineItemsHaveTypes() {
        String event = "'id':1,'actor':" + BOT + ",'created_at':'2026-01-02T03:04:05Z','event':";
        answers.put("GET /repos/o/r/issues/5/timeline",
                "[{" + event + "'labeled','label':{'name':'bug','color':'ff0000'}},"
                        + COMMENT.replace("{'id':9", "{'event':'commented','id':9")
                        + ",{'event':'committed','sha':'abc','author':{'name':'A'}},{" + event
                        + "'invented'},{'event':'line-commented','comments':[]},{'event':'cross-referenced',"
                        + "'source':{'type':'issue','issue':" + ISSUE + "}},{" + event
                        + "'closed','state_reason':'not_planned'},{" + event + "null}]");
        List<GHTimelineItem> items = repository.pullRequest(5).timeline().items().toList();

        assertThat(items.stream().<Object>map(Object::getClass).toList(),
                is(List.of(GHTimelineLabelChange.class,
                        GHTimelineComment.class,
                        GHTimelineCommit.class,
                        GHTimelineEvent.class,
                        GHTimelineItem.class,
                        GHTimelineCrossReference.class,
                        GHTimelineStateChange.class,
                        GHTimelineEvent.class)));
        assertThat(items.get(3).getEvent(), is("invented"));
        assertThat(((GHTimelineEvent) items.get(3)).getActor().getLogin(), is("dependabot[bot]"));
        assertThat(((GHTimelineLabelChange) items.get(0)).getLabelName(), is("bug"));
        assertThat("fields of the parent", ((GHTimelineLabelChange) items.get(0)).getId(), is(1L));
        assertThat(((GHTimelineStateChange) items.get(6)).getStateReason(), is(GHIssueStateReason.NOT_PLANNED));
        assertThat(((GHTimelineCrossReference) items.get(5)).getSource(), isAddressEqualTo(repository.issue(5)));

        answers.put("DELETE /repos/o/r/issues/comments/9", "");
        GHIssueComment comment = ((GHTimelineComment) items.get(1)).getComment();
        assertThat(comment.getBody(), is("Thanks"));
        comment.delete();
        assertThat(requests.get(1), is("DELETE /repos/o/r/issues/comments/9"));
        assertThat(items.get(0), not(equalTo(repository.issue(5).timeline().items().iterator().next())));
        assertThat("no address",
                items.get(0).isAddressEqual(repository.issue(5).timeline().items().iterator().next()),
                is(false));
    }

    /** Code for issues and pull requests can read the timeline of either. GitHub keeps both at the issue. */
    @Test
    public void timelineOfEither() {
        answers.put("GET /repos/o/r/issues/5/timeline", "[{'event':'locked'}]");
        answers.put("GET /repos/o/r/issues/5", "{'number':5,'url':'" + API + "/repos/o/r/issues/5'}");
        answers.put("GET /repos/o/r/pulls/5", "{'number':5,'url':'" + API + "/repos/o/r/pulls/5'}");
        for (GHIssueOrPullRequest item : List.of(repository.issue(5).read(), repository.pullRequest(5).read())) {
            assertThat(item.timeline().items().iterator().next().getEvent(), is("locked"));
        }
    }

    /** The number of the last page is the total when each page has one item. Without that number nobody knows it. */
    @Test
    public void totalsFromTheLastPage() {
        String labels = "GET /repos/o/r/labels?per_page=1";
        answers.put(labels, "[" + LABEL + "]");
        assertThat("one page", repository.labels().readTotalCount(), is(1L));
        answers.put("next of " + labels, "/repos/o/r/labels?per_page=1&page=2");
        assertThat(assertThrows(GHException.class, () -> repository.labels().readTotalCount()).getMessage(),
                is("GitHub did not say how many items there are"));
        answers.put("last of " + labels, "/repos/o/r/labels?per_page=1&page=321");
        assertThat(repository.labels().readTotalCount(), is(321L));
        answers.put(labels, "[]");
        answers.remove("next of " + labels);
        answers.remove("last of " + labels);
        assertThat("no page", repository.labels().readTotalCount(), is(0L));
        assertThat("the page size of the query does not matter",
                repository.labels().query(q -> q.pageSize(50)).readTotalCount(),
                is(0L));
        assertThat(requests, hasSize(5));
        assertThrows(GHNotFoundException.class, () -> repository.branches().readTotalCount());
        assertThrows(GHNotFoundException.class, () -> repository.branches().readPage(1));
    }

    /** GitHub can accept a request and send no data yet. A total needs data. */
    @Test
    public void totalWithoutData() {
        statuses.put("GET /repos/o/r/labels?per_page=1", 202);
        GHException e = assertThrows(GHException.class, () -> repository.labels().readTotalCount());
        assertThat(e.getMessage(), is("GitHub answered with status 202 and no data"));
    }

    /** A value that the library does not know can be read but not sent. */
    @Test
    public void unknownStatesAreNotSent() {
        Assert.assertThrows(IllegalArgumentException.class,
                () -> repository.issue(5).update(u -> u.state(GHIssueState.UNKNOWN)));
        assertThat(requests, empty());
    }

    /** An update sends only what the caller set, in one request, and returns a new instance. */
    @Test
    public void updateReturnsNewInstance() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        answers.put("PATCH /repos/o/r/labels/kind/bug", LABEL.replace("ff0000", "00ff00"));
        GHLabel before = repository.label("kind/bug").read();
        GHLabel after = before.update(u -> u.color("00ff00").clearDescription());
        repository.label("kind/bug").update(u -> u.name("bug").description("A bug"));

        assertThat(before.getColor(), is("ff0000"));
        assertThat(after.getColor(), is("00ff00"));
        assertThat(after.getDescription(), nullValue());
        assertThat(after.isDefault(), is(false));
        assertThat(after.getId(), is(7L));
        assertThat(after.read(), equalTo(before));
        assertThat(requests.get(1),
                sentOne("PATCH /repos/o/r/labels/kind/bug {\"color\":\"00ff00\",\"description\":null}"));
        assertThat(requests.get(2),
                sentOne("PATCH /repos/o/r/labels/kind/bug {\"new_name\":\"bug\",\"description\":\"A bug\"}"));
    }

    /** Uploads go to another host, which depends on the server. */
    @Test
    public void uploads() {
        String line = "POST https://uploads.github.com/repos/o/r/releases/5/assets?name=a+b%26c.jar&label=App";
        answers.put(line.replace("name=a+b%26c.jar&label=App", "label=App&name=a+b%26c.jar"),
                "{'id':7,'name':'a b&c.jar','url':'" + API + "/repos/o/r/releases/assets/7'}");
        GHReleaseAsset asset = repository.release(5)
                .assets()
                .create("a b&c.jar",
                        "application/java-archive",
                        new ByteArrayInputStream("jar".getBytes(StandardCharsets.UTF_8)),
                        c -> c.label("App"));
        assertThat(asset, isAddressEqualTo(repository.release(5).asset(7)));
        assertThat(requests.get(0), endsWith("name=a+b%26c.jar jar"));
        assertThat(GHEndpoint.uploadUrl("https://api.github.com"), is("https://uploads.github.com"));
        assertThat(GHEndpoint.uploadUrl("https://api.octo.ghe.com"), is("https://uploads.octo.ghe.com"));
        assertThat(GHEndpoint.uploadUrl("https://git.example.com/api/v3"), is("https://git.example.com/api/uploads"));
        assertThat(GHEndpoint.uploadUrl("http://localhost:8080"), is("http://localhost:8080"));
    }
}
