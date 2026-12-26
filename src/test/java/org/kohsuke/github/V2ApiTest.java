package org.kohsuke.github;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import org.apache.commons.io.IOUtils;
import org.hamcrest.Matcher;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Checks the 2.x API: which requests each call sends, and what the caller gets back.
 */
public class V2ApiTest {

    private static final class Response extends GitHubConnectorResponse {
        private final String body;

        Response(GitHubConnectorRequest request, int status, String body, Map<String, List<String>> headers) {
            super(request, status, headers);
            this.body = body;
        }

        @Override
        protected InputStream rawBodyStream() {
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final String API = "https://api.github.com";
    private static final String BOT = "{'id':49699333,'login':'dependabot[bot]','type':'Bot',"
            + "'avatar_url':'https://avatars.githubusercontent.com/in/29110',"
            + "'html_url':'https://github.com/users/dependabot[bot]'}";
    private static final String LABEL = "{'id':7,'url':'" + API
            + "/repos/o/r/labels/kind/bug','name':'kind/bug','color':'ff0000','description':null,'default':false}";
    private static final String REPO = "'id':1,'name':'r','full_name':'o/r','private':false,'fork':true,"
            + "'default_branch':'main','url':'" + API + "/repos/o/r','html_url':'https://github.com/o/r',"
            + "'owner':{'id':2,'login':'o','type':'Organization'}";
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

    private static Matcher<Iterable<? extends String>> sent(String... expected) {
        return contains(Stream.of(expected).map(V2ApiTest::sortKeys).toArray(String[]::new));
    }

    private static Matcher<String> sentOne(String expected) {
        return is(sortKeys(expected));
    }

    /** The order of keys in a request body means nothing. */
    private static String sortKeys(String request) {
        int body = request.indexOf(" {");
        if (body < 0) {
            return request;
        }
        try {
            ObjectMapper mapper = new ObjectMapper();
            return request.substring(0, body + 1)
                    + mapper.writeValueAsString(mapper.readValue(request.substring(body), TreeMap.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final Map<String, String> answers = new HashMap<>();
    private final Map<String, Integer> statuses = new HashMap<>();
    private final List<String> requests = new ArrayList<>();
    private GitHub gitHub;
    private GHRepositoryV2 repository;

    /** One request is enough to act on something whose address the caller knows. */
    @Test
    public void actsWithoutReading() {
        answers.put("POST /repos/o/r/issues/5/comments", COMMENT);
        answers.put("GET /repos/o/r/issues/5/comments?since=2026-01-02T03%3A04%3A05Z", "[" + COMMENT + "]");
        answers.put("GET /repos/o/r/issues/comments/9", COMMENT);
        answers.put("PATCH /repos/o/r/issues/comments/9", COMMENT);
        answers.put("DELETE /repos/o/r/issues/comments/9", "");
        GHPullRequestReference pull = gitHub.repository("o/r").pullRequest(5);

        GHIssueCommentV2 comment = pull.comments().create("Thanks");
        assertThat(comment.getId(), is(9L));
        assertThat(comment.getBody(), is("Thanks"));
        assertThat(comment.getUser().getLogin(), is("dependabot[bot]"));
        assertThat(comment.getHtmlUrl().getFragment(), is("issuecomment-9"));
        assertThat(comment.getCreatedAt(), notNullValue());
        assertThat(comment.getUpdatedAt(), nullValue());
        assertThat(comment.getNodeId(), is("IC_9"));
        assertThat(comment, equalTo(pull.comment(9)));
        assertThat(pull.comments().list(q -> q.since(Instant.parse("2026-01-02T03:04:05Z"))).toList(),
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

    /** GitHub does not escape the brackets in bot names, and {@link URI} rejects them. */
    @Test
    public void botUsersHaveValidAddresses() {
        answers.put("GET /users/dependabot%5Bbot%5D",
                "{'followers':1,'following':2,'public_repos':3,'name':'Dependabot','created_at':'2026-01-02T03:04:05Z',"
                        + BOT.substring(1));
        GHUserV2 bot = gitHub.user("dependabot[bot]").read();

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
                .list(q -> q.from("dev")
                        .path("src")
                        .author("me")
                        .since(Instant.parse("2026-01-02T03:04:05Z"))
                        .until(Instant.parse("2026-02-02T03:04:05Z")))
                .toList()
                .get(0);
        GHCommitV2 full = summary.read();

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
        assertThat(repository.commit("abc").read(), equalTo(summary));
    }

    /**
     * Connects to a GitHub that answers from {@link #answers} and with 404 for everything else.
     *
     * @throws IOException
     *             never
     */
    @Before
    public void connect() throws IOException {
        gitHub = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            String line = request.method() + " " + request.url().toString().substring(API.length());
            String body = request.hasBody() ? IOUtils.toString(request.body(), StandardCharsets.UTF_8) : "";
            requests.add(sortKeys((line + " " + body).trim()));
            String answer = answers.get(line);
            Map<String, List<String>> headers = new HashMap<>();
            if (answers.containsKey("next of " + line)) {
                headers.put("Link", List.of("<" + API + answers.get("next of " + line) + ">; rel=\"next\""));
            }
            int status = answer == null ? statuses.getOrDefault(line, 404) : answer.isEmpty() ? 204 : 200;
            return new Response(request,
                    status,
                    answer == null ? "{\"message\":\"Not Found\"}" : answer.replace('\'', '"'),
                    headers);
        }).build();
        answers.put("GET /repos/o/r", "{" + REPO + ",'subscribers_count':9,'network_count':4,'parent':{" + REPO + "}}");
        repository = gitHub.repository("o/r").read();
        requests.clear();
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
        GHLabelV2 before = repository.label("kind/bug").read();
        GHLabelV2 after = before.update(u -> u.color("00ff00"));
        assertThat(after, equalTo(before));
        assertThat(after.hashCode(), is(before.hashCode()));
        assertThat(after, equalTo(repository.label("kind/bug")));
        assertThat(after.sameContent(before), is(false));
        assertThat(after.sameContent(after), is(true));
        assertThat(before.read().sameContent(before), is(true));

        assertThat(gitHub.repository("O/R"), equalTo(repository));
        assertThat(gitHub.user("O"), equalTo(repository.getOwner()));
        assertThat(gitHub.repository("o/r").commit("abc"), not(equalTo(gitHub.repository("fork/r").commit("abc"))));
        assertThat(repository.issue(5), not(equalTo(repository.pullRequest(5))));
        assertThat(repository.pullRequest(5).issue(), equalTo(repository.issue(5)));
        assertThat(repository.issue(5).pullRequest(), equalTo(repository.pullRequest(5)));
        assertThat(repository.issue(5).issue(), equalTo(repository.issue(5)));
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
        assertThat(missing.getCause(), instanceOf(IOException.class));

        Iterator<GHLabelV2> labels = repository.labels().list().iterator();
        Assert.assertThrows(GHNotFoundException.class, labels::hasNext);
        Assert.assertThrows(GHNotFoundException.class, labels::next);
        assertThat(GHEndpoint.convert(new HttpException(409, "Conflict", "x", null)).getClass(),
                is((Object) HttpExceptionV2.class));
        assertThat(GHEndpoint.convert(new IOException("dropped")).getClass(), is((Object) GHException.class));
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

    /** Page sizes that GitHub would ignore fail at the call. */
    @Test
    public void invalidOptionsFailAtOnce() {
        Assert.assertThrows(IllegalArgumentException.class, () -> repository.labels().list().pageSize(0));
        Assert.assertThrows(IllegalArgumentException.class, () -> repository.labels().list().pageSize(101));
        Assert.assertThrows(NullPointerException.class, () -> new GHLabelUpdateOptions().color(null));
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
        GHIssueV2 issue = repository.issues()
                .list(q -> q.labels("a", "b")
                        .state(GHIssueQuery.State.ALL)
                        .assignee("none")
                        .creator("me")
                        .since(Instant.parse("2026-01-02T03:04:05Z"))
                        .sort(GHIssueQuery.Sort.COMMENTS)
                        .direction(GHDirection.ASC))
                .toList()
                .get(0);
        repository.issues().create("Broken", c -> c.body("b").labels("a").assignees("me"));
        issue.update(u -> u.state(GHIssueStateV2.CLOSED).stateReason(GHIssueStateReason.NOT_PLANNED).labels());
        repository.issue(5).update(u -> u.title("t").clearBody().assignees("me"));
        issue.close();

        assertThat(issue.getTitle(), is("Broken"));
        assertThat(issue.getBody(), nullValue());
        assertThat(issue.getUser(), nullValue());
        assertThat(issue.getCommentsCount(), is(2));
        assertThat(issue.getAssignees().get(0).getLogin(), is("dependabot[bot]"));
        assertThat(issue.getLabels().get(0).getName(), is("kind/bug"));
        assertThat(issue.getState(), is(GHIssueStateV2.OPEN));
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
        for (GHIssueOrPullRequest item : List.of(repository.pullRequests().list().toList().get(0),
                repository.issues().list().toList().get(0))) {
            assertThat(item.getNumber(), is(5));
            assertThat(item.getState(), is(GHIssueStateV2.OPEN));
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
        GHRepositoryV2 copy = reader.forType(GHRepositoryV2.class).readValue(writer.writeValueAsString(repository));

        assertThat(copy.sameContent(repository), is(true));
        // Parsed without a connection, so it belongs to no server
        assertThat(copy, not(equalTo(repository)));
        assertThat(copy.getSubscribersCount(), is(9));
        assertThat(copy.getParent().getName(), is("r"));
        IllegalArgumentException e = Assert.assertThrows(IllegalArgumentException.class,
                () -> GitHub.getMappingObjectReader(String.class));
        assertThat(e.getMessage(), containsString("com.fasterxml.jackson.databind.ObjectReader"));
    }

    /** Changing a query later does not affect a list that already exists. */
    @Test
    public void listCopiesTheQuery() {
        answers.put("GET /repos/o/r/pulls?base=main", "[]");
        GHPullRequestQuery query = new GHPullRequestQuery().base("main");
        PagedIterableV2<GHPullRequestSummary> pulls = repository.pullRequests().list(query);
        query.base("dev");
        pulls.toList();
        pulls.pageSize(100);
        assertThat(requests, contains("GET /repos/o/r/pulls?base=main"));
    }

    /** The lambda, the options instance and the plain form reach the same endpoint. */
    @Test
    public void listsWithLambdaOrInstance() {
        answers.put("GET /repos/o/r/pulls", "[]");
        String filtered = "GET /repos/o/r/pulls?state=closed&base=main&sort=long-running&per_page=50";
        answers.put(filtered, "[{" + PULL + "}]");

        assertThat(repository.pullRequests().list().toList(), empty());
        List<GHPullRequestSummary> byLambda = repository.pullRequests()
                .list(q -> q.state(GHPullRequestQuery.State.CLOSED)
                        .base("main")
                        .sort(GHPullRequestQuery.Sort.LONG_RUNNING))
                .pageSize(50)
                .toList();
        GHPullRequestQuery query = new GHPullRequestQuery().state(GHPullRequestQuery.State.CLOSED)
                .base("main")
                .sort(GHPullRequestQuery.Sort.LONG_RUNNING);
        List<GHPullRequestSummary> byInstance = repository.pullRequests().list(query).pageSize(50).toList();

        assertThat(byLambda, equalTo(byInstance));
        assertThat(byLambda.get(0).getNumber(), is(5));
        assertThat(requests, sent("GET /repos/o/r/pulls", filtered, filtered));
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
        GHPullRequestV2 missing = reader.forType(GHPullRequestV2.class).readValue("{}");
        assertThat(missing.getLabels(), nullValue());
        assertThat(missing.isMerged(), nullValue());
        assertThat(missing.isDraft(), nullValue());
        assertThat(missing.getAdditions(), nullValue());
        assertThat(missing.getNumber(), nullValue());
        assertThat(missing.getState(), nullValue());
        assertThat(missing.getMergeableState(), nullValue());
        assertThat(missing.getHead(), nullValue());
        assertThat(missing.getHtmlUrl(), nullValue());
        assertThat(missing.toString(), is("GHPullRequestV2(no address)"));
        assertThat(missing, equalTo(missing));
        assertThat(missing, not(equalTo(reader.forType(GHPullRequestV2.class).readValue("{}"))));
        Assert.assertThrows(GHException.class, missing::read);
        Assert.assertThrows(NullPointerException.class, () -> {
            if (missing.isMerged()) {
                Assert.fail("a missing value must not read as false or true");
            }
        });

        GHPullRequestV2 empty = reader.forType(GHPullRequestV2.class).readValue("{\"labels\":[]}");
        assertThat(empty.getLabels(), empty());

        GHIssueV2 issue = reader.forType(GHIssueV2.class).readValue("{\"assignees\":[],\"state\":\"paused\"}");
        assertThat(issue.getAssignees(), empty());
        assertThat(issue.getLabels(), nullValue());
        assertThat(issue.getState(), is(GHIssueStateV2.UNKNOWN));
        assertThat(issue.isPullRequest(), is(false));

        GHCommitV2 commit = reader.forType(GHCommitV2.class).readValue("{}");
        assertThat(commit.getAdditions(), nullValue());
        assertThat(commit.getAuthorName(), nullValue());
        assertThat(commit.getMessage(), nullValue());
        assertThat(commit.getFiles(), nullValue());
        assertThat(commit.getParentShas(), nullValue());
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
        GHOrganizationV2 organization = gitHub.organization("o").read();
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
        assertThat(repository.getOwner().organization(), equalTo(organization));
        assertThat(gitHub.organization("O"), equalTo(organization));
        assertThat(
                organization.repositories()
                        .list(q -> q.type(GHOrganizationRepositoryQuery.Type.PRIVATE)
                                .sort(GHOrganizationRepositoryQuery.Sort.UPDATED)
                                .direction(GHDirection.ASC))
                        .toList(),
                contains(repository));
        organization.repositories().create("r");
        assertThat(requests,
                sent("GET /orgs/o",
                        "GET /orgs/o/repos?type=private&sort=updated&direction=asc",
                        "POST /orgs/o/repos {\"name\":\"r\"}"));
    }

    /** The page size belongs to the result, and setting it leaves the original as it is. */
    @Test
    public void pageSizeReturnsNewIterable() {
        answers.put("GET /repos/o/r/labels", "[" + LABEL + "]");
        answers.put("GET /repos/o/r/labels?per_page=2", "[" + LABEL + "]");
        PagedIterableV2<GHLabelV2> labels = repository.labels().list();
        assertThat(labels.pageSize(2).toList(), hasSize(1));
        assertThat(labels.toList(), hasSize(1));
        assertThat(PagedIterableV2.of(List.of(1, 2, 3)).pageSize(2).toList(), contains(1, 2, 3));
        assertThat(requests, contains("GET /repos/o/r/labels?per_page=2", "GET /repos/o/r/labels"));
    }

    /** Pages load only when something reads them. */
    @Test
    public void pagesLoadOnDemand() {
        answers.put("GET /repos/o/r/labels", "[" + LABEL + "]");
        answers.put("next of GET /repos/o/r/labels", "/repos/o/r/labels?page=2");
        answers.put("GET /repos/o/r/labels?page=2", "[" + LABEL + "]");
        PagedIterableV2<GHLabelV2> labels = repository.labels().list();
        assertThat(requests, empty());

        assertThat(labels.stream().findFirst().get().getName(), is("kind/bug"));
        assertThat(requests, sent("GET /repos/o/r/labels"));
        assertThat(labels.toList(), hasSize(2));
        assertThat(requests, hasSize(3));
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
        GHPullRequestSummary pull = repository.pullRequests().list().toList().get(0);
        requests.clear();

        assertThat(pull.close().getState(), is(GHIssueStateV2.CLOSED));
        assertThat(pull.getState(), is(GHIssueStateV2.OPEN));
        GHPullRequestMergeResult result = pull
                .merge(m -> m.method(GHMergeMethod.SQUASH).expectedHeadSha("abc").title("t").message("m"));
        assertThat(result.getSha(), is("m1"));
        assertThat(result.getMessage(), is("Done"));
        assertThat(result.isMerged(), is(true));
        pull.merge();
        assertThat(pull.labels().list().toList(), hasSize(1));
        assertThat(pull.labels().add("kind/bug", "x"), hasSize(1));
        assertThat(pull.labels().remove("kind/bug"), empty());
        Assert.assertThrows(GHNotFoundException.class, () -> pull.labels().remove("missing"));
        assertThat(pull.commits().list().toList().get(0).getSha(), is("abc"));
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

        repository.pullRequests().list(query).toList();
        repository.pullRequests().list(query.andThen(q -> q.base("main"))).toList();
        repository.pullRequests().list(q -> q.head("fork:fix")).toList();

        assertThat(query, equalTo(new GHPullRequestQuery().head("fix")));
        assertThat(requests, contains(fix, fix + "&base=main", "GET /repos/o/r/pulls?head=fork%3Afix"));
    }

    /** A listed pull request has no line counts. Reading the full one is a visible request. */
    @Test
    public void readLoadsTheRest() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        answers.put("GET /repos/o/r/pulls/5",
                "{" + PULL + ",'additions':3,'deletions':1,'changed_files':2,'commits':1,'merged':false,"
                        + "'mergeable':null,'mergeable_state':'unknown'}");
        GHPullRequestSummary summary = repository.pullRequests().list().iterator().next();
        GHPullRequestV2 full = summary.read();

        assertThat(full.getAdditions(), is(3));
        assertThat(full.getDeletions(), is(1));
        assertThat(full.getChangedFilesCount(), is(2));
        assertThat(full.getCommitsCount(), is(1));
        assertThat(full.isMergeable(), nullValue());
        assertThat(full.getMergeableState(), is(GHMergeableState.UNKNOWN));
        assertThat(full.getMergedBy(), nullValue());
        assertThat(full.isMerged(), is(false));
        assertThat(full.toString(), is("GHPullRequestV2(/repos/o/r/pulls/5)"));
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
            HttpExceptionV2 e = Assert.assertThrows(HttpExceptionV2.class,
                    () -> repository.issue(number).readOptional());
            assertThat(e, not(instanceOf(GHNotFoundException.class)));
        }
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
                .list(q -> q.type(GHRepositoryQuery.Type.OWNER)
                        .sort(GHRepositoryQuery.Sort.PUSHED)
                        .direction(GHDirection.DESC))
                .toList()
                .get(0);
        gitHub.myself()
                .repositories()
                .list(q -> q.visibility(GHMyRepositoryQuery.Visibility.PRIVATE)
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

    /** Every getter of a summary reads what GitHub sent. */
    @Test
    public void summaryGetters() {
        answers.put("GET /repos/o/r/pulls", "[{" + PULL + "}]");
        GHPullRequestSummary pull = repository.pullRequests().list().toList().get(0);

        assertThat(pull.getTitle(), is("Fix"));
        assertThat(pull.getBody(), nullValue());
        assertThat(pull.getState(), is(GHIssueStateV2.OPEN));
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
        assertThat(PagedIterableV2.of(List.of("a", "b")).toList(), contains("a", "b"));
        assertThat(PagedIterableV2.of(List.of("a", "b")).stream().count(), is(2L));
        assertThat(new GHNotFoundException("gone").getStatusCode(), is(404));
        assertThat(new HttpExceptionV2("busy", 503).getStatusCode(), is(503));
    }

    /** A value that the library does not know can be read but not sent. */
    @Test
    public void unknownStatesAreNotSent() {
        Assert.assertThrows(IllegalArgumentException.class,
                () -> repository.issue(5).update(u -> u.state(GHIssueStateV2.UNKNOWN)));
        assertThat(requests, empty());
    }

    /** An update sends only what the caller set, in one request, and returns a new instance. */
    @Test
    public void updateReturnsNewInstance() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        answers.put("PATCH /repos/o/r/labels/kind/bug", LABEL.replace("ff0000", "00ff00"));
        GHLabelV2 before = repository.label("kind/bug").read();
        GHLabelV2 after = before.update(u -> u.color("00ff00").clearDescription());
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
}
