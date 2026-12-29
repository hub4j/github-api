package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.stream.StreamSupport;

import static java.net.HttpURLConnection.HTTP_GONE;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Whole use cases of GitHub Actions and checks. {@code GeneratedCodeTest} checks each getter, setter and verb.
 */
public class V2ActionsTest extends V2TestBase {

    private static final String ARTIFACT = "{'id':5,'name':'logs','size_in_bytes':5000000000,'expired':false,'url':'"
            + API + "/repos/o/r/actions/artifacts/5','digest':null,"
            + "'workflow_run':{'id':42,'repository_id':1,'head_repository_id':8,'head_branch':'fix','head_sha':'abc'}}";

    private static final String CHECK_RUN = "{'id':4,'name':'lint','head_sha':'abc','status':'completed',"
            + "'conclusion':'failure','url':'" + API + "/repos/o/r/check-runs/4','check_suite':{'id':3},"
            + "'app':{'id':11,'slug':'helper'},"
            + "'output':{'title':'Two problems','summary':null,'annotations_count':2}}";

    private static final String VARIABLE = "{'name':'COLOR','value':'red','updated_at':'2026-01-02T03:04:05Z'}";

    private static <T> List<T> list(Iterable<T> items) {
        return StreamSupport.stream(items.spliterator(), false).toList();
    }

    /** An artifact is an object and a zip file, at two addresses. */
    @Test
    public void artifacts() {
        answers.put("GET /repos/o/r/actions/runs/42/artifacts", "{'total_count':1,'artifacts':[" + ARTIFACT + "]}");
        answers.put("GET /repos/o/r/actions/artifacts?name=logs", "{'total_count':1,'artifacts':[" + ARTIFACT + "]}");
        answers.put("GET /repos/o/r/actions/artifacts/5/zip", "PK");
        answers.put("DELETE /repos/o/r/actions/artifacts/5", "");

        GHArtifact artifact = list(repository.workflowRun(42).artifacts().items()).get(0);
        assertThat(artifact.getSizeInBytes(), is(5_000_000_000L));
        assertThat(artifact.getDigest(), nullValue());
        assertThat(repository.workflowRun(artifact.getWorkflowRunId()), isAddressEqualTo(repository.workflowRun(42)));
        assertThat("a fork made it", artifact.getHeadRepositoryId(), not(artifact.getRepositoryId()));
        assertThat(artifact, isAddressEqualTo(repository.artifact(5)));
        assertThat(list(repository.artifacts().query(q -> q.name("logs"))), contains(artifact));

        byte[] zip = artifact.readRaw(InputStream::readAllBytes);
        assertThat(new String(zip, StandardCharsets.UTF_8), is("PK"));
        artifact.delete();
        assertThat(requests,
                sent("GET /repos/o/r/actions/runs/42/artifacts",
                        "GET /repos/o/r/actions/artifacts?name=logs",
                        "GET /repos/o/r/actions/artifacts/5/zip",
                        "DELETE /repos/o/r/actions/artifacts/5"));
    }

    /** GitHub deletes the content of old artifacts and keeps the object. */
    @Test
    public void artifactsExpire() {
        statuses.put("GET /repos/o/r/actions/artifacts/5/zip", HTTP_GONE);
        GHNotFoundException gone = assertThrows(GHNotFoundException.class,
                () -> repository.artifact(5).readRaw(InputStream::readAllBytes));
        assertThat(gone.getStatusCode(), is(HTTP_GONE));
    }

    /** GitHub leaves out the run of some artifacts. */
    @Test
    public void artifactsWithoutRun() {
        answers.put("GET /repos/o/r/actions/artifacts/5", "{'id':5,'workflow_run':null}");
        GHArtifact artifact = repository.artifact(5).read();
        assertThat(artifact.getWorkflowRunId(), nullValue());
        assertThat(artifact.getHeadSha(), nullValue());
    }

    /** A repository creates check runs, and a commit lists them. */
    @Test
    public void checkRuns() {
        answers.put("POST /repos/o/r/check-runs", CHECK_RUN);
        answers.put("PATCH /repos/o/r/check-runs/4", CHECK_RUN);
        answers.put("GET /repos/o/r/commits/abc/check-runs", "{'total_count':1,'check_runs':[" + CHECK_RUN + "]}");
        answers.put("GET /repos/o/r/commits/abc/check-runs?check_name=lint&filter=all",
                "{'total_count':1,'check_runs':[" + CHECK_RUN + "]}");

        GHCheckRun run = repository.checkRuns()
                .create("lint",
                        "abc",
                        c -> c.status(GHRunStatus.IN_PROGRESS).startedAt(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(run, isAddressEqualTo(repository.checkRun(4)));
        run.update(c -> c.conclusion(GHCheckRunConclusion.TIMED_OUT));

        GHCheckRun listed = list(repository.commit("abc").checkRuns().items()).get(0);
        assertThat(listed.getConclusion(), is(GHCheckRunConclusion.FAILURE));
        assertThat(listed.getOutputTitle(), is("Two problems"));
        assertThat(listed.getOutputSummary(), nullValue());
        assertThat(listed.getAnnotationsCount(), is(2));
        assertThat(listed.getCheckSuiteId(), is(3L));
        assertThat(listed.getApp(), isAddressEqualTo(gitHub.app("helper")));
        assertThat(list(
                repository.commit("abc").checkRuns().query(q -> q.name("lint").filter(GHCheckRunQuery.Filter.ALL))),
                contains(run));
        assertThat(requests,
                sent("POST /repos/o/r/check-runs {'name':'lint','head_sha':'abc','status':'in_progress','started_at':'2026-01-02T03:04:05Z'}"
                        .replace('\'', '"'),
                        "PATCH /repos/o/r/check-runs/4 {\"conclusion\":\"timed_out\"}",
                        "GET /repos/o/r/commits/abc/check-runs",
                        "GET /repos/o/r/commits/abc/check-runs?check_name=lint&filter=all"));
    }

    /** The output has lists of objects. Options can come in several steps, and the steps do not affect each other. */
    @Test
    public void checkRunsWithOutput() {
        answers.put("POST /repos/o/r/check-runs", CHECK_RUN);
        GHCheckRunOutputOptions first = new GHCheckRunOutputOptions()
                .annotation("a.txt", 1, 2, GHCheckRunAnnotationLevel.WARNING, "Too long");
        repository.checkRuns()
                .create("lint",
                        "abc",
                        c -> c.conclusion(GHCheckRunConclusion.FAILURE)
                                .output("Two problems",
                                        "See below",
                                        first.andThen(o -> o.text("Details")
                                                .annotation("b.txt",
                                                        3,
                                                        3,
                                                        GHCheckRunAnnotationLevel.FAILURE,
                                                        "Missing",
                                                        a -> a.title("Name").startColumn(4).endColumn(5))
                                                .image("a chart", "https://example.com/c.png")))
                                .action("Fix", "Fixes both", "fix")
                                .action("Skip", "Ignores both", "skip"));
        assertThat(requests.get(0), sentOne("""
                POST /repos/o/r/check-runs {"name":"lint","head_sha":"abc","conclusion":"failure",
                "output":{"title":"Two problems","summary":"See below","text":"Details",
                "annotations":[
                {"path":"a.txt","start_line":1,"end_line":2,"annotation_level":"warning","message":"Too long"},
                {"path":"b.txt","start_line":3,"end_line":3,"annotation_level":"failure","message":"Missing",
                "title":"Name","start_column":4,"end_column":5}],
                "images":[{"alt":"a chart","image_url":"https://example.com/c.png"}]},
                "actions":[{"label":"Fix","description":"Fixes both","identifier":"fix"},
                {"label":"Skip","description":"Ignores both","identifier":"skip"}]}"""));
        assertThat(first,
                is(new GHCheckRunOutputOptions()
                        .annotation("a.txt", 1, 2, GHCheckRunAnnotationLevel.WARNING, "Too long")));
        assertThrows(IllegalArgumentException.class,
                () -> first.annotation("a.txt", 1, 2, GHCheckRunAnnotationLevel.UNKNOWN, "x"));
    }

    /** Only GraphQL can do this. The values go beside the document, so no text of the caller changes what it does. */
    @Test
    public void mutations() {
        answers.put("GET /repos/o/r/pulls/5", "{'number':5,'node_id':'PR_1','url':'" + API + "/repos/o/r/pulls/5'}");
        answers.put("POST /graphql", "{'data':{'x':{'clientMutationId':null}}}");
        GHPullRequest pull = repository.pullRequest(5).read();
        requests.clear();

        pull.convertToDraft();
        pull.markReadyForReview();
        pull.enableAutoMerge();
        GHPullRequestAutoMergeOptions options = new GHPullRequestAutoMergeOptions().authorEmail("octocat@example.com")
                .expectedHeadSha("abc")
                .message("a \"quote\"")
                .method(GHMergeMethod.SQUASH)
                .title("Fix");
        pull.enableAutoMerge(options);

        String start = "POST /graphql {\"query\":\"mutation($input: ";
        String id = "\"variables\":{\"input\":{\"pullRequestId\":\"PR_1\"";
        assertThat(requests,
                sent(start + "ConvertPullRequestToDraftInput!) { convertPullRequestToDraft(input: $input) "
                        + "{ clientMutationId } }\"," + id + "}}}",
                        start + "MarkPullRequestReadyForReviewInput!) { markPullRequestReadyForReview(input: $input) "
                                + "{ clientMutationId } }\"," + id + "}}}",
                        start + "EnablePullRequestAutoMergeInput!) { enablePullRequestAutoMerge(input: $input) "
                                + "{ clientMutationId } }\"," + id + "}}}",
                        start + "EnablePullRequestAutoMergeInput!) { enablePullRequestAutoMerge(input: $input) "
                                + "{ clientMutationId } }\"," + id
                                + ",\"authorEmail\":\"octocat@example.com\",\"expectedHeadOid\":\"abc\","
                                + "\"commitBody\":\"a \\\"quote\\\"\",\"mergeMethod\":\"SQUASH\",\"commitHeadline\":\"Fix\"}}}"));
        assertThat("tests can match them", options.matches(options), is(true));
    }

    /** GraphQL answers with status 200 and a list of errors. */
    @Test
    public void mutationsFail() {
        answers.put("GET /repos/o/r/pulls/5", "{'number':5,'node_id':'PR_1','url':'" + API + "/repos/o/r/pulls/5'}");
        GHPullRequest pull = repository.pullRequest(5).read();
        answers.put("POST /graphql",
                "{'data':{'x':null},'errors':[{'type':'UNPROCESSABLE','message':'Pull request is in clean status'}]}");
        GHException refused = assertThrows(GHException.class, pull::enableAutoMerge);
        assertThat(refused.getMessage(), containsString("Pull request is in clean status"));
        assertThat(refused, not(instanceOf(HttpException.class)));
        answers.remove("POST /graphql");
        assertThat(assertThrows(HttpException.class, pull::convertToDraft).getStatusCode(), is(404));
    }

    /** GitHub Enterprise Server has GraphQL beside the REST API, and github.com has it below. */
    @Test
    public void mutationsOnOtherServers() {
        assertThat(GHEndpoint.graphqlUrl(API), is(API + "/graphql"));
        assertThat(GHEndpoint.graphqlUrl("https://github.example.com/api/v3"),
                is("https://github.example.com/api/graphql"));
    }

    /** The caller encrypts a secret. No object keeps the value. */
    @Test
    public void secrets() {
        answers.put("GET /repos/o/r/actions/secrets/public-key", "{'key_id':'12','key':'a2V5'}");
        answers.put("GET /repos/o/r/actions/secrets/TOKEN", "{'name':'TOKEN','created_at':'2026-01-02T03:04:05Z'}");
        answers.put("PUT /repos/o/r/actions/secrets/TOKEN", "");
        answers.put("DELETE /repos/o/r/actions/secrets/TOKEN", "");

        GHRepositoryPublicKey key = repository.publicKey().read();
        assertThat(key.getKey(), is("a2V5"));
        GHRepositorySecretReference secret = repository.secret("TOKEN");
        secret.replace("c2VjcmV0", key.getKeyId());
        assertThat(secret.toString(), not(containsString("c2VjcmV0")));
        assertThat(secret.read().getName(), is("TOKEN"));
        secret.delete();
        assertThat(repository.secret("OTHER").readOptional().isPresent(), is(false));
        assertThat(requests,
                sent("GET /repos/o/r/actions/secrets/public-key",
                        "PUT /repos/o/r/actions/secrets/TOKEN {\"encrypted_value\":\"c2VjcmV0\",\"key_id\":\"12\"}",
                        "GET /repos/o/r/actions/secrets/TOKEN",
                        "DELETE /repos/o/r/actions/secrets/TOKEN",
                        "GET /repos/o/r/actions/secrets/OTHER"));

        HttpException refused = assertThrows(HttpException.class,
                () -> repository.secret("OTHER").replace("c2VjcmV0", "12"));
        assertThat(refused.toString(), not(containsString("c2VjcmV0")));
    }

    /** GitHub answers a change of a variable with nothing, and its answers do not say where a variable is. */
    @Test
    public void variables() {
        answers.put("POST /repos/o/r/actions/variables", "{}");
        answers.put("GET /repos/o/r/actions/variables/COLOR", VARIABLE);
        answers.put("GET /repos/o/r/actions/variables", "{'total_count':1,'variables':[" + VARIABLE + "]}");
        answers.put("GET /repos/o/r/actions/variables?per_page=1", "{'total_count':31,'variables':[]}");
        answers.put("PATCH /repos/o/r/actions/variables/COLOR", "");
        answers.put("DELETE /repos/o/r/actions/variables/COLOR", "");

        repository.variables().create("COLOR", "red");
        GHRepositoryVariable variable = repository.variable("COLOR").read();
        assertThat(variable.getValue(), is("red"));
        assertThat(list(repository.variables().items()).get(0), equalTo(variable));
        assertThat(repository.variables().readTotalCount(), is(31L));
        repository.variable(variable.getName()).update(v -> v.name("SHADE").value("blue"));
        repository.variable("COLOR").delete();
        assertThat(requests,
                sent("POST /repos/o/r/actions/variables {\"name\":\"COLOR\",\"value\":\"red\"}",
                        "GET /repos/o/r/actions/variables/COLOR",
                        "GET /repos/o/r/actions/variables",
                        "GET /repos/o/r/actions/variables?per_page=1",
                        "PATCH /repos/o/r/actions/variables/COLOR {\"name\":\"SHADE\",\"value\":\"blue\"}",
                        "DELETE /repos/o/r/actions/variables/COLOR"));
    }

    /** These actions return nothing, because GitHub answers before it has done them. */
    @Test
    public void workflowsAndRuns() {
        answers.put("PUT /repos/o/r/actions/workflows/ci.yml/disable", "");
        answers.put("PUT /repos/o/r/actions/workflows/ci.yml/enable", "");
        answers.put("POST /repos/o/r/actions/runs/42/approve", "{}");
        answers.put("POST /repos/o/r/actions/runs/42/force-cancel", "{}");
        answers.put("POST /repos/o/r/actions/runs/42/rerun-failed-jobs", "{}");

        repository.workflow("ci.yml").disable();
        repository.workflow("ci.yml").enable();
        GHWorkflowRunReference run = repository.workflowRun(42);
        run.approve();
        run.forceCancel();
        run.rerunFailedJobs();
        run.rerunFailedJobs(r -> r.debugLogging(true));
        assertThat(requests,
                contains(startsWith("PUT /repos/o/r/actions/workflows/ci.yml/disable"),
                        startsWith("PUT /repos/o/r/actions/workflows/ci.yml/enable"),
                        startsWith("POST /repos/o/r/actions/runs/42/approve"),
                        startsWith("POST /repos/o/r/actions/runs/42/force-cancel"),
                        startsWith("POST /repos/o/r/actions/runs/42/rerun-failed-jobs"),
                        is("POST /repos/o/r/actions/runs/42/rerun-failed-jobs {\"enable_debug_logging\":true}")));
        assertThrows(GHNotFoundException.class, () -> repository.workflow("no.yml").enable());
    }
}
