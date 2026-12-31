package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks Git data, comparisons, merges, branch rules, archives, statuses and deployments of the 2.x API.
 */
public class V2GitTest extends V2TestBase {

    private static final String R = "/repos/o/r";

    private static String commit(String sha) {
        return "{'sha':'" + sha + "','url':'" + API + R + "/commits/" + sha + "','commit':{'message':'Fix'}}";
    }

    private static String deployment(String payload) {
        return "{'id':7,'url':'" + API + R + "/deployments/7','ref':'v1','payload':" + payload
                + ",'performed_via_github_app':{'slug':'deployer'}}";
    }

    private static String ref(String name, String type, String sha) {
        return "{'ref':'refs/" + name + "','url':'" + API + R + "/git/refs/" + name + "','object':{'type':'" + type
                + "','sha':'" + sha + "'}}";
    }

    private static String text(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    /** Without a branch, GitHub sends the files of the default branch. */
    @Test
    public void archives() {
        answers.put("GET /repos/o/r/tarball", "main as tar");
        answers.put("GET /repos/o/r/tarball/release/v1", "v1 as tar");
        answers.put("GET /repos/o/r/zipball", "main as zip");
        answers.put("GET /repos/o/r/zipball/v1", "v1 as zip");
        assertThat(repository.tarball().readRaw(V2GitTest::text), is("main as tar"));
        assertThat(repository.tarball("release/v1").readRaw(V2GitTest::text), is("v1 as tar"));
        assertThat(repository.zipball().readRaw(V2GitTest::text), is("main as zip"));
        assertThat(repository.zipball("v1").readRaw(V2GitTest::text), is("v1 as zip"));
        assertThat(repository.zipball(), not((Object) repository.zipball("v1")));
        assertThrows(GHNotFoundException.class, () -> repository.tarball("gone").readRaw(V2GitTest::text));
    }

    /** A blob is bytes, so the library always sends Base64 and nobody has to choose an encoding. */
    @Test
    public void blobs() {
        String address = "'sha':'b1','url':'" + API + R + "/git/blobs/b1'";
        answers.put("POST /repos/o/r/git/blobs", "{" + address + "}");
        answers.put("GET /repos/o/r/git/blobs/b1",
                "{" + address + ",'encoding':'base64','content':'AP8=\\n','size':2}");
        GHBlobSummary created = repository.blobs().create(new byte[]{ 0, -1 });
        assertThat(created.getSha(), is("b1"));
        assertThat(created, isAddressEqualTo(repository.blob("b1")));
        GHBlob blob = created.read();
        assertThat(blob, isAddressEqualTo(created));
        assertThat(blob.getContent(), is(new byte[]{ 0, -1 }));
        assertThat(blob.getSize(), is(2L));
        assertThat(created.readRaw(V2GitTest::text), containsString("base64"));
        assertThat(accepts.get(accepts.size() - 1), is("application/vnd.github.raw+json"));
        assertThat(requests,
                sent("POST /repos/o/r/git/blobs {\"content\":\"AP8=\",\"encoding\":\"base64\"}",
                        "GET /repos/o/r/git/blobs/b1",
                        "GET /repos/o/r/git/blobs/b1"));
    }

    /** Each kind of rule has its own type. A kind without settings, and one that nobody knows, is a plain rule. */
    @Test
    public void branchRules() {
        String source = ",'ruleset_id':5000000000,'ruleset_source_type':'Organization','ruleset_source':'o'}";
        String list = "GET /repos/o/r/rules/branches/release/v1";
        answers.put(list,
                "[{'type':'pull_request','parameters':{'allowed_merge_methods':['squash','new_way'],'dismissal_restriction':{'enabled':true,"
                        + "'allowed_actors':[{'id':1,'type':'IntegrationInstallation'},{'id':2,'type':'New'}]},"
                        + "'required_reviewers':[{'file_patterns':['*.js'],'minimum_approvals':0,'reviewer':{'id':9,'type':'Team'}}],"
                        + "'required_approving_review_count':2}" + source
                        + ",{'type':'required_status_checks','parameters':{'required_status_checks':[{'context':'build'},"
                        + "{'context':'site','integration_id':15368}],'strict_required_status_checks_policy':true}"
                        + source
                        + ",{'type':'tag_name_pattern','parameters':{'operator':'starts_with','pattern':'v','negate':false}"
                        + source + ",{'type':'code_scanning','parameters':{'code_scanning_tools':[{'tool':'CodeQL',"
                        + "'alerts_threshold':'errors_and_warnings','security_alerts_threshold':'high_or_higher'}]}"
                        + source + ",{'type':'merge_queue','parameters':{'merge_method':'REBASE'}" + source
                        + ",{'type':'required_deployments','parameters':{'required_deployment_environments':['qa']}"
                        + source
                        + ",{'type':'workflows','parameters':{'workflows':[{'path':'ci.yml','repository_id':1}]}"
                        + source + ",{'type':'update'" + source + ",{'type':'deletion'" + source
                        + ",{'type':'something_new'" + source + "]");
        List<GHRepositoryRule> rules = repository.branch("release/v1").rules().items().toList();
        assertThat(requests, sent(list));

        GHPullRequestRule pulls = (GHPullRequestRule) rules.get(0);
        assertThat(pulls.getAllowedMergeMethods(), contains(GHMergeMethod.SQUASH, GHMergeMethod.UNKNOWN));
        assertThat(pulls.getRequiredApprovingReviewCount(), is(2));
        assertThat(pulls.isStaleReviewDismissed(), nullValue());
        assertThat(pulls.isDismissalRestricted(), is(true));
        assertThat(pulls.getDismissalActors().get(0).getType(), is(GHRuleActorType.INTEGRATION_INSTALLATION));
        assertThat(pulls.getDismissalActors().get(1).getType(), is(GHRuleActorType.UNKNOWN));
        assertThat(pulls.getRequiredReviewers().get(0).getTeamId(), is(9L));
        assertThat(pulls.getRulesetId(), is(5_000_000_000L));
        assertThat(pulls.getRulesetSourceType(), is(GHRulesetSourceType.ORGANIZATION));

        GHStatusCheckRule checks = (GHStatusCheckRule) rules.get(1);
        assertThat(checks.isStrict(), is(true));
        assertThat(checks.getChecks().get(0).getAppId(), nullValue());
        assertThat(checks.getChecks().get(1).getAppId(), is(15368L));

        GHPatternRule pattern = (GHPatternRule) rules.get(2);
        assertThat(pattern.getType(), is("tag_name_pattern"));
        assertThat(pattern.getOperator(), is(GHPatternOperator.STARTS_WITH));

        GHCodeScanningRuleTool tool = ((GHCodeScanningRule) rules.get(3)).getTools().get(0);
        assertThat(tool.getAlertsThreshold(), is(GHAlertsThreshold.ERRORS_AND_WARNINGS));
        assertThat(tool.getSecurityAlertsThreshold(), is(GHSecurityAlertsThreshold.HIGH_OR_HIGHER));

        assertThat(((GHMergeQueueRule) rules.get(4)).getMergeMethod(), is(GHMergeMethod.REBASE));
        assertThat(((GHDeploymentRule) rules.get(5)).getEnvironments(), contains("qa"));
        assertThat(((GHWorkflowRule) rules.get(6)).getWorkflows().get(0).getRepositoryId(), is(1L));
        assertThat("GitHub can leave out the settings", ((GHUpdateRule) rules.get(7)).canSyncForks(), nullValue());

        for (GHRepositoryRule plain : rules.subList(8, 10)) {
            assertThat(plain.getClass(), is((Object) GHRepositoryRule.class));
            assertThat(plain.getRulesetSource(), is("o"));
        }
        assertThat(rules.get(8).getType(), is("deletion"));
        assertThat("a rule has no address", rules.get(8), not(rules.get(9)));
        assertThat(rules.get(8), equalTo(rules.get(8)));
    }

    /** GitHub can leave out the settings, or some of them. Null says that GitHub did not send a value. */
    @Test
    public void branchRulesWithoutSettings() {
        for (String settings : List.of("", ",'parameters':{}", ",'parameters':{'dismissal_restriction':{}}")) {
            answers.put("GET /repos/o/r/rules/branches/main",
                    "[{'type':'pull_request'S},{'type':'required_status_checks'S},{'type':'code_scanning'S},{'type':'required_deployments'S},{'type':'workflows'S}]"
                            .replace("S", settings));
            List<GHRepositoryRule> rules = repository.branch("main").rules().items().toList();
            GHPullRequestRule pulls = (GHPullRequestRule) rules.get(0);
            assertThat(pulls.getAllowedMergeMethods(), nullValue());
            assertThat(pulls.getDismissalActors(), nullValue());
            assertThat(pulls.getRequiredReviewers(), nullValue());
            assertThat(pulls.getRequiredApprovingReviewCount(), nullValue());
            assertThat(((GHStatusCheckRule) rules.get(1)).getChecks(), nullValue());
            assertThat(((GHCodeScanningRule) rules.get(2)).getTools(), nullValue());
            assertThat(((GHDeploymentRule) rules.get(3)).getEnvironments(), nullValue());
            assertThat(((GHWorkflowRule) rules.get(4)).getWorkflows(), nullValue());
        }
    }

    /** The answer has the errors in an object, without a total and without pages. */
    @Test
    public void codeownersErrors() {
        String errors = "{'errors':[{'line':3,'column':1,'kind':'Invalid pattern','suggestion':null,'path':'CODEOWNERS'}]}";
        answers.put("GET /repos/o/r/codeowners/errors", errors);
        answers.put("GET /repos/o/r/codeowners/errors?ref=dev", "{'errors':[]}");
        GHCodeownersError error = repository.codeownersErrors().items().toList().get(0);
        assertThat(error.getLine(), is(3));
        assertThat(error.getSuggestion(), nullValue());
        assertThat(repository.codeownersErrors().at("dev").items().toList(), empty());
        assertThat("no page size, because GitHub has no pages here",
                urls.subList(urls.size() - 2, urls.size()),
                contains("GET /repos/o/r/codeowners/errors", "GET /repos/o/r/codeowners/errors?ref=dev"));
        assertThrows(GHNotFoundException.class,
                () -> repository.codeownersErrors().at("none").items().iterator().hasNext());
    }

    /** A commit knows its pull requests and the branches that end with it. */
    @Test
    public void commitsLeadToBranchesAndPullRequests() {
        answers.put("GET /repos/o/r/commits/abc/branches-where-head",
                "[{'name':'a/b','protected':false,'commit':{'sha':'abc','url':'" + API + R + "/commits/abc'}}]");
        answers.put("GET /repos/o/r/commits/abc/pulls", "[{'number':5,'url':'" + API + R + "/pulls/5','title':'Fix'}]");
        assertThat(repository.commit("abc").branchesWhereHead().items().toList(),
                contains(isAddressEqualTo(repository.branch("a/b"))));
        GHPullRequestSummary pull = repository.commit("abc").pullRequests().items().toList().get(0);
        assertThat(pull, isAddressEqualTo(repository.pullRequest(5)));
        assertThat(pull.getTitle(), is("Fix"));
    }

    /** What belongs to a commit can start at a branch. GitHub names no list by the same address as it creates. */
    @Test
    public void commitStatuses() {
        String status = "{'id':60000000000,'state':'failure','context':'ci','target_url':'https://ci.example.com/1',"
                + "'created_at':'2026-01-02T03:04:05Z','creator':" + BOT + "}";
        answers.put("GET /repos/o/r/commits/feature/x/statuses", "[" + status + "]");
        answers.put("GET /repos/o/r/commits/feature/x/statuses?per_page=1", "[" + status + "]");
        answers.put("last of GET /repos/o/r/commits/feature/x/statuses?per_page=1", "/x?per_page=1&page=59");
        answers.put("POST /repos/o/r/statuses/abc", status.replace("failure", "success"));
        GHCommitStatuses statuses = repository.commit("feature/x").statuses();
        GHCommitStatus latest = statuses.items().toList().get(0);
        assertThat(latest.getId(), is(60_000_000_000L));
        assertThat(latest.getState(), is(GHCommitState.FAILURE));
        assertThat(latest.getTargetUrl(), is(URI.create("https://ci.example.com/1")));
        assertThat(latest.getCreatedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(latest.getCreator().getLogin(), is("dependabot[bot]"));
        assertThat(latest.getDescription(), nullValue());
        assertThat(statuses.readTotalCount(), is(59L));

        requests.clear();
        GHCommitStatus created = repository.commit("abc")
                .statuses()
                .create(GHCommitState.SUCCESS,
                        s -> s.context("ci").description("Passed").targetUrl("https://ci.example.com/2"));
        assertThat(created.getState(), is(GHCommitState.SUCCESS));
        assertThat(requests,
                sent("POST /repos/o/r/statuses/abc {\"state\":\"success\",\"context\":\"ci\",\"description\":\"Passed\","
                        + "\"target_url\":\"https://ci.example.com/2\"}"));
        assertThrows(IllegalArgumentException.class, () -> statuses.create(GHCommitState.UNKNOWN));
        assertThat("nothing went out", requests, hasSize(1));
    }

    /** The usual way to change several files in one commit: blob, tree, commit, reference. */
    @Test
    public void commitWithSeveralFiles() {
        answers.put("GET /repos/o/r/git/ref/heads/main", ref("heads/main", "commit", "c0"));
        answers.put("POST /repos/o/r/git/trees",
                "{'sha':'t1','url':'" + API + R + "/git/trees/t1','truncated':false,'tree':[]}");
        answers.put("POST /repos/o/r/git/commits",
                "{'sha':'c1','url':'" + API + R + "/git/commits/c1','message':'Move it','tree':{'sha':'t1'},"
                        + "'parents':[{'sha':'c0'}],'author':{'name':'A','email':'a@example.com','date':'2026-01-02T03:04:05Z'},"
                        + "'verification':{'verified':false,'reason':'unsigned'}}");
        answers.put("PATCH /repos/o/r/git/refs/heads/main", ref("heads/main", "commit", "c1"));
        answers.put("GET /repos/o/r/commits/c1", commit("c1"));

        GHRef main = repository.ref("heads/main").read();
        GHTree tree = repository.trees()
                .create(t -> t.baseTree(main.getObjectSha())
                        .file("docs/a.txt", "text")
                        .executable("run.sh", "#!/bin/sh")
                        .blob("logo.png", "b1")
                        .executableBlob("tool", "b2")
                        .directory("lib", "t0")
                        .symbolicLink("latest", "docs")
                        .submodule("other", "c9")
                        .delete("old.txt"));
        GHGitCommit commit = repository.commits()
                .create("Move it",
                        tree.getSha(),
                        c -> c.parents(main.getObjectSha())
                                .author("A", "a@example.com", Instant.parse("2026-01-02T03:04:05.678Z"))
                                .committer("C", "c@example.com"));
        assertThat(commit.getParentShas(), contains("c0"));
        assertThat(commit.getTreeSha(), is("t1"));
        assertThat(commit.getAuthoredAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(commit.getCommitterName(), nullValue());
        assertThat(commit.getVerification().getReason(), is("unsigned"));
        assertThat("the same commit as in the other API of GitHub", commit, isAddressEqualTo(repository.commit("c1")));
        assertThat(commit.read().getMessage(), is("Fix"));

        assertThat(main.update(commit.getSha()).getObjectSha(), is("c1"));
        assertThat("objects never change", main.getObjectSha(), is("c0"));
        repository.ref("heads/main").update("c0", u -> u.force(true));

        assertThat(requests,
                sent("GET /repos/o/r/git/ref/heads/main",
                        "POST /repos/o/r/git/trees {\"base_tree\":\"c0\",\"tree\":["
                                + "{\"content\":\"text\",\"mode\":\"100644\",\"path\":\"docs/a.txt\",\"type\":\"blob\"},"
                                + "{\"content\":\"#!/bin/sh\",\"mode\":\"100755\",\"path\":\"run.sh\",\"type\":\"blob\"},"
                                + "{\"mode\":\"100644\",\"path\":\"logo.png\",\"sha\":\"b1\",\"type\":\"blob\"},"
                                + "{\"mode\":\"100755\",\"path\":\"tool\",\"sha\":\"b2\",\"type\":\"blob\"},"
                                + "{\"mode\":\"040000\",\"path\":\"lib\",\"sha\":\"t0\",\"type\":\"tree\"},"
                                + "{\"content\":\"docs\",\"mode\":\"120000\",\"path\":\"latest\",\"type\":\"blob\"},"
                                + "{\"mode\":\"160000\",\"path\":\"other\",\"sha\":\"c9\",\"type\":\"commit\"},"
                                + "{\"mode\":\"100644\",\"path\":\"old.txt\",\"sha\":null,\"type\":\"blob\"}]}",
                        "POST /repos/o/r/git/commits {\"message\":\"Move it\",\"tree\":\"t1\",\"parents\":[\"c0\"],"
                                + "\"author\":{\"date\":\"2026-01-02T03:04:05Z\",\"email\":\"a@example.com\",\"name\":\"A\"},"
                                + "\"committer\":{\"email\":\"c@example.com\",\"name\":\"C\"}}",
                        "GET /repos/o/r/commits/c1",
                        "PATCH /repos/o/r/git/refs/heads/main {\"sha\":\"c1\"}",
                        "PATCH /repos/o/r/git/refs/heads/main {\"force\":true,\"sha\":\"c0\"}"));
    }

    /** One read has the summary and up to 250 commits. The list has all of them, on pages. */
    @Test
    public void comparison() {
        String path = R + "/compare/o:main...fork:feature/x";
        String start = "{'url':'" + API + path + "','status':'diverged','ahead_by':2,'behind_by':31,'total_commits':2,"
                + "'base_commit':" + commit("b") + ",'merge_base_commit':" + commit("m") + ",'commits':[";
        answers.put("GET " + path,
                start + commit("c1") + "," + commit("c2") + "],'files':[{'filename':'a.txt','status':'renamed'}]}");
        answers.put("GET " + path + "?per_page=1", start + commit("c1") + "]}");
        answers.put("next of GET " + path + "?per_page=1", path + "?per_page=1&page=2");
        answers.put("GET " + path + "?per_page=1&page=2", start + commit("c2") + "]}");

        GHComparisonReference reference = repository.comparison("o:main", "fork:feature/x");
        GHComparison compare = reference.read();
        assertThat(compare, isAddressEqualTo(reference));
        assertThat(compare.getStatus(), is(GHComparisonStatus.DIVERGED));
        assertThat(compare.getAheadCount(), is(2));
        assertThat(compare.getBehindCount(), is(31));
        assertThat(compare.getMergeBaseCommit(), isAddressEqualTo(repository.commit("m")));
        assertThat(compare.getBaseCommit().getMessage(), is("Fix"));
        assertThat(compare.getCommits(),
                contains(isAddressEqualTo(repository.commit("c1")), isAddressEqualTo(repository.commit("c2"))));
        assertThat(compare.getFiles().get(0).getStatus(), is(GHCommitFileStatus.RENAMED));

        requests.clear();
        assertThat(compare.commits().readTotalCount(), is(2L));
        assertThat(compare.commits().query(q -> q.pageSize(1)).toList(), equalTo(compare.getCommits()));
        assertThat(requests,
                sent("GET " + path + "?per_page=1",
                        "GET " + path + "?per_page=1",
                        "GET " + path + "?per_page=1&page=2"));
    }

    /** GitHub can merge the default branch in place of a deployment, and then sends only a message. */
    @Test
    public void deployments() {
        String create = "POST /repos/o/r/deployments";
        answers.put(create, deployment("{'a':{'b':[1,null]}}"));
        GHDeployment created = repository.deployments()
                .create("v1",
                        d -> d.payload(Map.of("a", 1))
                                .environment("qa")
                                .autoMerge(false)
                                .requiredContexts()
                                .productionEnvironment(false)
                                .transientEnvironment(true))
                .orElseThrow();
        assertThat(created, isAddressEqualTo(repository.deployment(7)));
        assertThat(requests,
                sent(create + " {\"ref\":\"v1\",\"payload\":{\"a\":1},\"environment\":\"qa\",\"auto_merge\":false,"
                        + "\"required_contexts\":[],\"production_environment\":false,\"transient_environment\":true}"));

        assertThat(created.getPayloadJson().replaceAll("\\s", ""), is("{\"a\":{\"b\":[1,null]}}"));

        answers.remove(create);
        statuses.put(create, 202);
        assertThat(repository.deployments().create("v1"), is(Optional.empty()));
        statuses.put(create, 409);
        assertThat(assertThrows(HttpException.class, () -> repository.deployments().create("v1")).getStatusCode(),
                is(409));

        answers.put("GET /repos/o/r/deployments?environment=qa&task=deploy", "[" + deployment("'text'") + "]");
        GHDeployment listed = repository.deployments().query(q -> q.environment("qa").task("deploy")).toList().get(0);
        assertThat("a text stays JSON", listed.getPayloadJson(), is("\"text\""));
        assertThat(listed.getDescription(), nullValue());
        assertThat(listed.getApp().getSlug(), is("deployer"));
    }

    /** GitHub spells this state with an underscore, unlike most values with two words. */
    @Test
    public void deploymentStatuses() {
        String status = "{'id':8,'state':'in_progress','environment_url':'','log_url':'https://ci.example.com/8'}";
        answers.put("POST /repos/o/r/deployments/7/statuses", status);
        answers.put("GET /repos/o/r/deployments/7/statuses", "[" + status + "]");
        GHDeploymentStatuses statuses = repository.deployment(7).statuses();
        GHDeploymentStatus created = statuses.create(GHDeploymentState.IN_PROGRESS,
                s -> s.logUrl("https://ci.example.com/8").autoInactive(false));
        assertThat(created.getState(), is(GHDeploymentState.IN_PROGRESS));
        assertThat(created.getLogUrl(), is(URI.create("https://ci.example.com/8")));
        assertThat(created.getEnvironmentUrl(), is(URI.create("")));
        assertThat(created.getCreator(), nullValue());
        assertThat(statuses.items().toList().get(0).getId(), is(8L));
        assertThat(requests.get(0),
                sentOne("POST /repos/o/r/deployments/7/statuses {\"state\":\"in_progress\","
                        + "\"log_url\":\"https://ci.example.com/8\",\"auto_inactive\":false}"));
    }

    /** The event carries any JSON object. */
    @Test
    public void dispatch() {
        answers.put("POST /repos/o/r/dispatches", "");
        repository.dispatch("deploy");
        Map<String, Object> payload = new HashMap<>(Map.of("version", 2));
        GHRepositoryDispatchOptions options = new GHRepositoryDispatchOptions().clientPayload(payload);
        repository.dispatch("deploy", options);
        assertThat(options.matches(o -> o.clientPayload(Map.of("version", 2))), is(true));
        assertThat(requests,
                sent("POST /repos/o/r/dispatches {\"event_type\":\"deploy\"}",
                        "POST /repos/o/r/dispatches {\"event_type\":\"deploy\",\"client_payload\":{\"version\":2}}"));
    }

    /** GitHub has nothing to say if there is nothing to merge, and an error if the branches conflict. */
    @Test
    public void merge() {
        String merge = "POST /repos/o/r/merges";
        answers.put(merge, commit("m"));
        GHCommitSummary commit = repository.merge("main", "dev", m -> m.message("Merge it")).orElseThrow();
        assertThat(commit, isAddressEqualTo(repository.commit("m")));
        assertThat(requests, sent(merge + " {\"base\":\"main\",\"head\":\"dev\",\"commit_message\":\"Merge it\"}"));
        answers.put(merge, "");
        assertThat(repository.merge("main", "dev"), is(Optional.empty()));
        answers.remove(merge);
        statuses.put(merge, 409);
        assertThat(assertThrows(HttpException.class, () -> repository.merge("main", "dev")).getStatusCode(), is(409));
    }

    /** The README is a file, and the file has an address of its own. */
    @Test
    public void readme() {
        String file = "{'type':'file','path':'docs/README.md','encoding':'base64','content':'SGk=','sha':'s','url':'"
                + API + R + "/contents/docs/README.md?ref=main'}";
        answers.put("GET /repos/o/r/readme", file);
        answers.put("GET /repos/o/r/readme?ref=v1", file.replace("main", "v1"));
        GHFile readme = repository.readme().read();
        assertThat(new String(readme.getContent(), StandardCharsets.UTF_8), is("Hi"));
        assertThat(readme, isAddressEqualTo(repository.file("docs/README.md").at("main")));
        assertThat(repository.readme().at("v1").read(), not(readme));
        assertThat(repository.readme().at("v2").readOptional(), is(Optional.empty()));
        assertThat(repository.readme().at("v1").readRaw(V2GitTest::text), containsString("SGk="));
    }

    /** GitHub reads a reference at one address, and lists, creates and changes references at two others. */
    @Test
    public void refs() {
        answers.put("GET /repos/o/r/git/ref/heads/a/b", ref("heads/a/b", "commit", "c0"));
        answers.put("GET /repos/o/r/git/matching-refs/heads/a", "[" + ref("heads/a/b", "commit", "c0") + "]");
        answers.put("GET /repos/o/r/git/matching-refs/", "[" + ref("tags/v1", "tag", "o1") + "]");
        answers.put("POST /repos/o/r/git/refs", ref("heads/new", "commit", "c0"));
        answers.put("DELETE /repos/o/r/git/refs/heads/a/b", "");
        GHRef ref = repository.ref("heads/a/b").read();
        assertThat(ref, isAddressEqualTo(repository.ref("heads/a/b")));
        assertThat(ref.getRef(), is("refs/heads/a/b"));
        assertThat(ref.getObjectType(), is(GHGitObjectType.COMMIT));
        assertThat(repository.matchingRefs("heads/a").items().toList(), contains(ref));
        assertThat(repository.refs().items().toList().get(0).getObjectType(), is(GHGitObjectType.TAG));
        assertThat(repository.refs().create("refs/heads/new", "c0"), isAddressEqualTo(repository.ref("heads/new")));
        assertThat(repository.ref("heads/a").readOptional(), is(Optional.empty()));
        ref.delete();
        assertThat(requests,
                sent("GET /repos/o/r/git/ref/heads/a/b",
                        "GET /repos/o/r/git/matching-refs/heads/a",
                        "GET /repos/o/r/git/matching-refs/",
                        "POST /repos/o/r/git/refs {\"ref\":\"refs/heads/new\",\"sha\":\"c0\"}",
                        "GET /repos/o/r/git/ref/heads/a",
                        "DELETE /repos/o/r/git/refs/heads/a/b"));
    }

    /** GitHub writes the way with a hyphen. */
    @Test
    public void syncFork() {
        answers.put("POST /repos/o/r/merge-upstream",
                "{'message':'Done','merge_type':'fast-forward','base_branch':'up:main'}");
        GHBranchSync sync = repository.syncFork("main");
        assertThat(sync.getMergeType(), is(GHBranchSyncType.FAST_FORWARD));
        assertThat(sync.getBaseBranch(), is("up:main"));
        assertThat(requests, sent("POST /repos/o/r/merge-upstream {\"branch\":\"main\"}"));
    }

    /** An annotated tag needs two requests, and leads from the reference to the object to the commit. */
    @Test
    public void tags() {
        answers.put("POST /repos/o/r/git/tags",
                "{'sha':'o1','tag':'v1','message':'First','url':'" + API + R + "/git/tags/o1',"
                        + "'object':{'type':'commit','sha':'c1'},'tagger':{'name':'A','date':'2026-01-02T03:04:05Z'}}");
        answers.put("POST /repos/o/r/git/refs", ref("tags/v1", "tag", "o1"));
        answers.put("GET /repos/o/r/tags",
                "[{'name':'v1','commit':{'sha':'c1'},'zipball_url':'https://example.com/z'}]");
        GHTagObject object = repository.tagObjects()
                .create("v1",
                        "First",
                        "c1",
                        GHGitObjectType.COMMIT,
                        t -> t.tagger("A", "a@example.com", Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(object, isAddressEqualTo(repository.tagObject("o1")));
        assertThat(object.getTaggedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(object.getTaggerEmail(), nullValue());
        assertThat(object.getObjectSha(), is("c1"));
        GHRef ref = repository.refs().create("refs/tags/v1", object.getSha());
        assertThat(repository.tagObject(ref.getObjectSha()), isAddressEqualTo(object));
        assertThat(requests,
                sent("POST /repos/o/r/git/tags {\"tag\":\"v1\",\"message\":\"First\",\"object\":\"c1\",\"type\":\"commit\","
                        + "\"tagger\":{\"date\":\"2026-01-02T03:04:05Z\",\"email\":\"a@example.com\",\"name\":\"A\"}}",
                        "POST /repos/o/r/git/refs {\"ref\":\"refs/tags/v1\",\"sha\":\"o1\"}"));

        GHTag tag = repository.tags().items().toList().get(0);
        assertThat(tag.getName(), is("v1"));
        assertThat(tag.getCommitSha(), is("c1"));
    }

    /** One request can read everything below a directory, and GitHub says if that was too much. */
    @Test
    public void trees() {
        String start = "{'sha':'t1','url':'" + API + R + "/git/trees/t1','truncated':";
        String file = "{'path':'a.txt','mode':'100644','type':'blob','sha':'b1','size':4}";
        String directory = "{'path':'lib','mode':'040000','type':'tree','sha':'t2'}";
        answers.put("GET /repos/o/r/git/trees/t1", start + "false,'tree':[" + file + "," + directory + "]}");
        answers.put("GET /repos/o/r/git/trees/t1?recursive=1", start + "true,'tree':[" + file + "]}");
        GHTree tree = repository.tree("t1").read();
        assertThat(tree, isAddressEqualTo(repository.tree("t1")));
        assertThat(tree.isTruncated(), is(false));
        GHTreeEntry entry = tree.getEntries().get(0);
        assertThat(entry.getMode(), is("100644"));
        assertThat(entry.getType(), is(GHGitObjectType.BLOB));
        assertThat(entry.getSize(), is(4L));
        assertThat(tree.getEntries().get(1).getSize(), nullValue());
        assertThat(tree.readRecursive().isTruncated(), is(true));
        assertThat("both have the same address", tree.isAddressEqual(tree.readRecursive()), is(true));
        assertThat("the listing has other content", tree.readRecursive(), not(equalTo(tree)));
    }
}
