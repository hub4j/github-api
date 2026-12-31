package org.kohsuke.github.v2;

import org.junit.Test;
import org.kohsuke.github.GHEventPayload;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests the payloads of webhooks. The recorded payloads are the ones that the tests of the old API read.
 */
public class V2PayloadsTest extends V2TestBase {

    /** What the old API returns for a value that GitHub did not send. */
    private static final Set<String> MISSING = Set.of("0", "-1", "false", "UNKNOWN", "[]");

    private static final Path RECORDED = V1_RECORDED.resolve("GHEventPayloadTest");

    /** The events whose recorded file does not start with their name. */
    private static final Map<String, String> EVENTS = Map.ofEntries(Map.entry("check-run", "check_run"),
            Map.entry("check-suite", "check_suite"),
            Map.entry("issue_body_edited", "issues"),
            Map.entry("issue_labeled", "issues"),
            Map.entry("issue_title_edited", "issues"),
            Map.entry("issue_unlabeled", "issues"),
            Map.entry("issue_unlabeled_deleted_label", "issues"),
            Map.entry("projectsv2item_archived", "projects_v2_item"),
            Map.entry("projectsv2item_created", "projects_v2_item"),
            Map.entry("projectsv2item_edited", "projects_v2_item"),
            Map.entry("projectsv2item_reordered", "projects_v2_item"),
            Map.entry("projectsv2item_restored", "projects_v2_item"),
            Map.entry("push.fork", "push"),
            Map.entry("starred", "star"),
            Map.entry("status2", "status"));

    /** The old classes, by the name of the event. */
    private static final Map<String, Class<? extends GHEventPayload>> OLD = Map.ofEntries(
            Map.entry("check_run", GHEventPayload.CheckRun.class),
            Map.entry("check_suite", GHEventPayload.CheckSuite.class),
            Map.entry("commit_comment", GHEventPayload.CommitComment.class),
            Map.entry("create", GHEventPayload.Create.class),
            Map.entry("delete", GHEventPayload.Delete.class),
            Map.entry("deployment", GHEventPayload.Deployment.class),
            Map.entry("deployment_status", GHEventPayload.DeploymentStatus.class),
            Map.entry("discussion", GHEventPayload.Discussion.class),
            Map.entry("discussion_comment", GHEventPayload.DiscussionComment.class),
            Map.entry("fork", GHEventPayload.Fork.class),
            Map.entry("installation", GHEventPayload.Installation.class),
            Map.entry("installation_repositories", GHEventPayload.InstallationRepositories.class),
            Map.entry("issue_comment", GHEventPayload.IssueComment.class),
            Map.entry("issues", GHEventPayload.Issue.class),
            Map.entry("label", GHEventPayload.Label.class),
            Map.entry("member", GHEventPayload.Member.class),
            Map.entry("membership", GHEventPayload.Membership.class),
            Map.entry("ping", GHEventPayload.Ping.class),
            Map.entry("projects_v2_item", GHEventPayload.ProjectsV2Item.class),
            Map.entry("public", GHEventPayload.Public.class),
            Map.entry("pull_request", GHEventPayload.PullRequest.class),
            Map.entry("pull_request_review", GHEventPayload.PullRequestReview.class),
            Map.entry("pull_request_review_comment", GHEventPayload.PullRequestReviewComment.class),
            Map.entry("push", GHEventPayload.Push.class),
            Map.entry("release", GHEventPayload.Release.class),
            Map.entry("repository", GHEventPayload.Repository.class),
            Map.entry("star", GHEventPayload.Star.class),
            Map.entry("status", GHEventPayload.Status.class),
            Map.entry("team", GHEventPayload.Team.class),
            Map.entry("team_add", GHEventPayload.TeamAdd.class),
            Map.entry("workflow_dispatch", GHEventPayload.WorkflowDispatch.class),
            Map.entry("workflow_job", GHEventPayload.WorkflowJob.class),
            Map.entry("workflow_run", GHEventPayload.WorkflowRun.class));

    /** The events that have a class here. */
    private static final Set<String> TYPED = Stream.concat(OLD.keySet().stream(), Stream.of("milestone"))
            .collect(Collectors.toUnmodifiableSet());

    private static Object call(Object target, Method getter) {
        try {
            return getter.invoke(target);
        } catch (InvocationTargetException e) {
            throw new AssertionError(getter + " failed", e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Compares the getters that both objects have. */
    private static void compare(String path, Object old, Object current, Set<String> differences) {
        for (Method getter : getters(old.getClass())) {
            Method same = getters(current.getClass()).stream()
                    .filter(other -> other.getName().equals(getter.getName()))
                    .findFirst()
                    .orElse(null);
            if (same == null || !Modifier.isPublic(old.getClass().getModifiers())) {
                continue;
            }
            Object before;
            try {
                before = getter.invoke(old);
            } catch (ReflectiveOperationException e) {
                continue; // it sends a request, and the old client is offline
            }
            Object now = call(current, same);
            String name = path + "." + getter.getName();
            if (before instanceof List<?> many && now instanceof List<?> list && many.size() == list.size()) {
                for (int i = 0; i < list.size(); i++) {
                    compareValue(name, many.get(i), list.get(i), differences);
                }
            } else {
                compareValue(name, before, now, differences);
            }
        }
    }

    private static void compareValue(String name, Object before, Object now, Set<String> differences) {
        if (now != null && before != null && isOurs(now)) {
            compare(name, before, now, differences);
        } else if (now == null) {
            if (before != null && !MISSING.contains(before.toString())) {
                differences.add(name + ": " + before + " became null");
            }
        } else if (before == null || !plain(before).equals(plain(now))) {
            differences.add(name + ": " + before + " became " + now);
        }
    }

    private static String event(String file) {
        return EVENTS.getOrDefault(file,
                TYPED.stream().filter(file::startsWith).max((a, b) -> a.length() - b.length()).orElse(file));
    }

    private static List<Method> getters(Class<?> type) {
        return Arrays.stream(type.getMethods())
                .filter(m -> m.getParameterCount() == 0 && !m.isBridge() && !Modifier.isStatic(m.getModifiers())
                        && m.getName().matches("(get|is|has|can)[A-Z].*") && m.getDeclaringClass() != Object.class)
                .toList();
    }

    private static boolean isOurs(Object value) {
        return value.getClass().getPackageName().equals(GHPayload.class.getPackageName()) && !(value instanceof Enum);
    }

    /** Makes values comparable, because the old API uses other types for addresses, times, enums and numbers. */
    private static String plain(Object value) {
        Object same = value instanceof Date date ? date.toInstant() : value;
        return same.toString().toUpperCase(Locale.ROOT).replace('-', '_');
    }

    private static String read(String file) throws IOException {
        return Files.readString(RECORDED.resolve(file + ".json"));
    }

    private static <T extends GHPayload> T recorded(String file, Class<T> type) throws IOException {
        return type.cast(GHPayload.parse(event(file), read(file)));
    }

    /** Lists the files, which are the payloads of the old tests. */
    private static List<String> recordings() throws IOException {
        try (Stream<Path> files = Files.list(RECORDED)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .map(name -> name.replaceAll("\\.json$", ""))
                    .sorted()
                    .toList();
        }
    }

    /** Calls every getter of an object, and of the objects that it returns. */
    private static void walk(String path, Object target, BiConsumer<String, Object> visitor) {
        visitor.accept(path, target);
        if (target instanceof List<?> list) {
            list.forEach(item -> walk(path, item, visitor));
        } else if (target instanceof Map<?, ?> map) {
            map.values().forEach(item -> walk(path, item, visitor));
        } else if (isOurs(target)) {
            for (Method getter : getters(target.getClass())) {
                Object value = call(target, getter);
                if (value != null) {
                    walk(path + "." + getter.getName(), value, visitor);
                }
            }
        }
    }

    /**
     * Every object that has verbs has the address that GitHub documents, whatever its {@code url} says.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void addressesOfObjectsInPayloads() throws IOException {
        Map<String, Set<String>> addresses = new TreeMap<>();
        for (String file : recordings()) {
            walk(file, GHPayload.parse(event(file), read(file)), (path, value) -> {
                if (value instanceof GHReference reference && !(value instanceof GHPayload)) {
                    String type = value.getClass().getSimpleName();
                    String address = reference.toString()
                            .replaceFirst("^\\w+\\((.*)\\)$", "$1")
                            .replaceFirst("^/(repos/)[^/]+/[^/]+", "/$1o/r")
                            .replaceFirst("^/(orgs|users)/[^/]+", "/$1/o")
                            .replaceFirst("^/licenses/.*", "/licenses/text")
                            .replaceFirst("/[0-9a-f]{40}$", "/SHA")
                            .replaceFirst("/\\d+", "/7")
                            .replaceFirst("(labels|branches|teams)/.*", "$1/text");
                    addresses.computeIfAbsent(type, key -> new TreeSet<>()).add(address);
                }
            });
        }
        String none = "no address";
        Map<String, Set<String>> documented = new TreeMap<>();
        documented.put("GHApp", Set.of(none));
        documented.put("GHBranch", Set.of("/repos/o/r/branches/text"));
        documented.put("GHCheckRun", Set.of("/repos/o/r/check-runs/7"));
        documented.put("GHCheckSuite", Set.of(none));
        documented.put("GHCommitComment", Set.of("/repos/o/r/comments/7"));
        documented.put("GHCommitSummary", Set.of("/repos/o/r/commits/SHA"));
        documented.put("GHDeployment", Set.of("/repos/o/r/deployments/7"));
        documented.put("GHDeploymentStatus", Set.of(none));
        documented.put("GHHook", Set.of("/repos/o/r/hooks/7"));
        documented.put("GHInstallation", Set.of("/app/installations/7"));
        documented.put("GHIssue", Set.of("/repos/o/r/issues/7"));
        documented.put("GHIssueComment", Set.of("/repos/o/r/issues/comments/7"));
        documented.put("GHLabel", Set.of("/repos/o/r/labels/text"));
        documented.put("GHLicenseSummary", Set.of("/licenses/text"));
        documented.put("GHMilestone", Set.of("/repos/o/r/milestones/7"));
        documented.put("GHOrganizationSummary", Set.of("/orgs/o"));
        documented.put("GHProjectsV2Item", Set.of(none));
        documented.put("GHPullRequest", Set.of("/repos/o/r/pulls/7"));
        documented.put("GHPullRequestReview", Set.of("/repos/o/r/pulls/7/reviews/2626884"));
        documented.put("GHPullRequestReviewComment", Set.of("/repos/o/r/pulls/comments/7"));
        documented.put("GHPullRequestSummary", Set.of("/repos/o/r/pulls/7"));
        documented.put("GHRelease", Set.of("/repos/o/r/releases/7"));
        documented.put("GHRepositoryDiscussion", Set.of(none));
        documented.put("GHRepositoryDiscussionComment", Set.of(none));
        documented.put("GHRepositorySummary", Set.of("/repos/o/r"));
        documented.put("GHTeamSummary", Set.of("/orgs/o/teams/text", none)); // one recording is from before teams had a
                                                                             // page
        documented.put("GHUserSummary", Set.of("/users/o", none)); // one is from before the owner of a push had a login
        documented.put("GHWorkflow", Set.of("/repos/o/r/actions/workflows/7"));
        documented.put("GHWorkflowJob", Set.of("/repos/o/r/actions/jobs/7"));
        documented.put("GHWorkflowRun", Set.of("/repos/o/r/actions/runs/7"));
        assertThat(addresses, is(documented));
    }

    /** The commands of a bot: the payload has the issue, and the comment is on it. */
    @Test
    public void answerFromPayload() {
        GHIssueCommentPayload payload = parse("issue_comment",
                "'action':'created','comment':{'id':9,'body':'/close'," + "'url':'" + API
                        + "/repos/o/r/issues/comments/9'},'issue':{'number':5,'pull_request':{},'url':'" + API
                        + "/repos/o/r/issues/5'}",
                GHIssueCommentPayload.class);
        assertThat(payload.getIssue().isPullRequest(), is(true));
        answers.put("POST /repos/o/r/issues/5/comments", "{'id':10}");
        answers.put("DELETE /repos/o/r/issues/comments/9", "");
        payload.getIssue().comments().create("Done");
        payload.getComment().delete();
        assertThat(requests,
                sent("POST /repos/o/r/issues/5/comments {\"body\":\"Done\"}", "DELETE /repos/o/r/issues/comments/9"));
        GHIssueCommentPayload offline = GitHub.offline().parse(payload.getJson(), GHIssueCommentPayload.class);
        assertThat(assertThrows(GHException.class, () -> offline.getComment().delete()).getMessage(),
                containsString("bind(github)"));
    }

    /**
     * Reads every recorded payload by the name of its event. No getter of the payload, or of an object in it, fails or
     * sends a request, with a client and without one. Nothing has a value that the library does not know.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void everyGetterOfEveryRecordedPayload() throws IOException {
        Set<String> read = new TreeSet<>();
        for (String file : recordings()) {
            String event = event(file);
            GHPayload offline = GHPayload.parse(event, read(file));
            GHPayload online = offline.bind(gitHub);
            for (GHPayload payload : List.of(offline, online)) {
                assertThat(file, payload.getEventName(), is(event));
                assertThat(file, payload.getClass() == GHPayload.class, is(!TYPED.contains(event)));
                List<String> values = new ArrayList<>();
                walk(file, payload, (path, value) -> {
                    values.add(path);
                    if (!path.endsWith("getMergeableState")) { // GitHub itself says unknown there
                        assertThat(path, value.toString(), not("UNKNOWN"));
                    }
                });
                assertThat(file, values, hasSize(greaterThan(10)));
            }
            assertThat(file, online.record(), equalTo(offline.record()));
            read.add(event);
        }
        assertThat("getters send nothing", requests, empty());
        assertThat("each event has a recording", read, hasItems(TYPED.toArray(new String[0])));
        assertThat("these have no type", read, hasItems("gollum", "page_build", "watch"));
    }

    /** The recordings lack some actions and fields that GitHub documents. */
    @Test
    public void fieldsWithoutRecording() {
        GHPullRequestPayload review = parse("pull_request",
                "'action':'review_requested',"
                        + "'requested_team':{'slug':'t','html_url':'https://github.com/orgs/o/teams/t'}",
                GHPullRequestPayload.class);
        assertThat(review.getAction(), is(GHPullRequestPayload.Action.REVIEW_REQUESTED));
        assertThat(review.getRequestedTeam(), isAddressEqualTo(gitHub.organization("o").team("t")));
        assertThat(review.getRequestedReviewer(), nullValue());
        assertThat(
                parse("check_run",
                        "'action':'requested_action','requested_action':{'identifier':'fix'}",
                        GHCheckRunPayload.class).getRequestedActionIdentifier(),
                is("fix"));
        assertThat("0 for a branch that did not exist",
                parse("push", "'before':'0000','head_commit':null", GHPushPayload.class).getHeadCommit(),
                nullValue());
        GHDeploymentPayload deployment = parse("deployment",
                "'deployment':{'id':5,'url':'" + API
                        + "/repos/o/r/deployments/5','payload':{'a':1}},'workflow_run':{'id':7,'url':'" + API
                        + "/repos/o/r/actions/runs/7'}",
                GHDeploymentPayload.class);
        assertThat(deployment.getDeployment(), isAddressEqualTo(repository.deployment(5)));
        assertThat(deployment.getDeployment().getPayloadJson(), is("{\"a\":1}"));
        assertThat(deployment.getWorkflowRun(), isAddressEqualTo(repository.workflowRun(7)));
        assertThat(parse("ping", "'hook':{'id':7,'url':'" + API + "/orgs/o/hooks/7'}", GHPingPayload.class).getHook(),
                isAddressEqualTo(gitHub.organization("o").hook(7)));
        assertThat(parse("create", "'ref':'v1','ref_type':'tag'", GHCreatePayload.class).getRefType(),
                is(GHRefType.TAG));
        assertThat(parse("delete", "'ref':'x','ref_type':'other'", GHDeletePayload.class).getRefType(),
                is(GHRefType.UNKNOWN));
    }

    /** The workflow file decides which inputs there are, and a run without inputs has none. */
    @Test
    public void inputsOfWorkflows() {
        GHWorkflowDispatchPayload payload = parse("workflow_dispatch",
                "'ref':'refs/heads/main',"
                        + "'workflow':'.github/workflows/main.yml','inputs':{'level':'warning','dry':true,'count':3,'note':null}",
                GHWorkflowDispatchPayload.class);
        Map<String, String> inputs = payload.getInputs();
        assertThat(inputs, allOf(hasEntry("level", "warning"), hasEntry("dry", "true"), hasEntry("count", "3")));
        assertThat(inputs, hasEntry(is("note"), nullValue()));
        assertThat(payload.getWorkflowPath(), is(".github/workflows/main.yml"));
        assertThat(parse("workflow_dispatch", "'inputs':null", GHWorkflowDispatchPayload.class).getInputs(),
                nullValue());
    }

    /**
     * An edit sends the values that it replaced. A getter for something that nobody changed returns null.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void oldValues() throws IOException {
        GHIssuePayload issue = recorded("issue_title_edited", GHIssuePayload.class);
        assertThat(issue.getAction(), is(GHIssuePayload.Action.EDITED));
        assertThat(issue.getOldTitle(), is("Test GHEventPayload.Issue changes"));
        assertThat(issue.getOldBody(), nullValue());
        assertThat(recorded("issue_body_edited", GHIssuePayload.class).getOldBody(), is("Description."));
        assertThat("no changes at all", recorded("issue_labeled", GHIssuePayload.class).getOldTitle(), nullValue());
        assertThat(recorded("issue_comment_edited", GHIssueCommentPayload.class).getOldBody(),
                is("This is the issue comment BEFORE edit."));
        assertThat(recorded("pull_request_review_comment_edited", GHPullRequestReviewCommentPayload.class).getOldBody(),
                is("This is the pull request review comment BEFORE edit."));

        GHPullRequestPayload pull = recorded("pull_request_edited_base", GHPullRequestPayload.class);
        assertThat(pull.getOldBaseRef(), is("develop"));
        assertThat(pull.getOldBaseSha(), is("4b0f3b9fd582b071652ccfccd10bfc8c143cff96"));
        assertThat(pull.getOldTitle(), nullValue());
        assertThat(recorded("pull_request_edited_title", GHPullRequestPayload.class).getOldTitle(),
                is("REST-276 - easy-random"));

        GHLabelPayload label = recorded("label_edited", GHLabelPayload.class);
        assertThat(label.getOldName(), is("new-label"));
        assertThat(label.getOldColor(), is("f9d0c4"));
        assertThat(label.getOldDescription(), nullValue());

        GHMemberPayload member = recorded("member_edited", GHMemberPayload.class);
        assertThat(List.of(member.getOldPermission(), member.getNewPermission()), contains("admin", "triage"));
        member = recorded("member_added_role_name", GHMemberPayload.class);
        assertThat(member.getOldPermission(), nullValue());
        assertThat(List.of(member.getNewPermission(), member.getNewRoleName()), contains("write", "maintain"));

        assertThat(recorded("repository_renamed", GHRepositoryPayload.class).getOldName(), is("react-workshop"));
        GHRepositoryPayload moved = recorded("repository_transferred_to_org", GHRepositoryPayload.class);
        assertThat(moved.getOldOwnerUser(), isAddressEqualTo(GitHub.offline().user("eleanorgoh")));
        assertThat(moved.getOldOwnerOrganization(), nullValue());
        moved = recorded("repository_transferred_to_user", GHRepositoryPayload.class).bind(gitHub);
        assertThat(moved.getOldOwnerOrganization(), isAddressEqualTo(gitHub.organization("EJG-Organization")));
        assertThat(moved.getOldOwnerUser(), nullValue());

        assertThat(recorded("team_edited_description", GHTeamPayload.class).getOldDescription(), is("Description"));
        GHTeamPayload team = recorded("team_edited_visibility", GHTeamPayload.class);
        assertThat(team.getOldPrivacy(), is(GHTeamPrivacy.CLOSED));
        assertThat(team.getOldNotificationSetting(), nullValue());
        GHRepositoryPermissions permissions = recorded("team_edited_permission", GHTeamPayload.class)
                .getOldPermissions();
        assertThat(List.of(permissions.canAdmin(), permissions.canPush(), permissions.canPull()),
                contains(false, false, true));

        GHProjectsV2ItemPayload item = recorded("projectsv2item_archived", GHProjectsV2ItemPayload.class);
        assertThat(item.getOldArchivedAt(), nullValue());
        assertThat(item.getNewArchivedAt(), is(Instant.parse("2022-08-09T23:10:29Z")));
        item = recorded("projectsv2item_reordered", GHProjectsV2ItemPayload.class);
        assertThat(item.getOldPreviousItemNodeId(), is("PVTI_lADOBNft-M4AEjBWzgB7VzY"));
        assertThat(item.getNewPreviousItemNodeId(), is("PVTI_lADOBNft-M4AEjBWzgB7VzY"));
        item = recorded("projectsv2item_edited", GHProjectsV2ItemPayload.class);
        assertThat(List.of(item.getFieldNodeId(), item.getFieldType()),
                contains("PVTF_lADOBNft-M4AEjBWzgCnp5Q", "single_select"));
        assertThat(item.getNewFieldValueJson(), nullValue());
    }

    /** The recordings have no example of these. Each action of an event sends other old values. */
    @Test
    public void oldValuesWithoutRecording() {
        GHIssuePayload away = parse("issues",
                "'action':'transferred','changes':{'new_issue':{'number':3,'url':'" + API
                        + "/repos/o/new/issues/3'},'new_repository':{'full_name':'o/new'}}",
                GHIssuePayload.class);
        assertThat(away.getNewIssue(), isAddressEqualTo(gitHub.repository("o/new").issue(3)));
        assertThat(away.getNewRepository(), isAddressEqualTo(gitHub.repository("o/new")));
        assertThat(away.getOldIssue(), nullValue());
        GHIssuePayload here = parse("issues",
                "'action':'opened','changes':{'old_issue':{'number':1,'url':'" + API
                        + "/repos/o/r/issues/1'},'old_repository':{'full_name':'o/r'}}",
                GHIssuePayload.class);
        assertThat(here.getOldIssue(), isAddressEqualTo(repository.issue(1)));
        assertThat(here.getOldRepository(), isAddressEqualTo(repository));
        GHIssuePayload planned = parse("issues",
                "'action':'status_changed','changes':{'status':{'from':null},"
                        + "'state':{'from':'closed'},'state_reason':{'from':'not_planned'}}",
                GHIssuePayload.class);
        assertThat(planned.getAction(), is(GHIssuePayload.Action.STATUS_CHANGED));
        assertThat(planned.getOldState(), is(GHIssueState.CLOSED));
        assertThat(planned.getOldStateReason(), is(GHIssueStateReason.NOT_PLANNED));

        GHProjectsV2ItemPayload field = parse("projects_v2_item",
                "'action':'edited','changes':{'field_value':{"
                        + "'field_name':'Size','project_number':2,'from':7,'to':{'id':'a','name':'Big'}}}",
                GHProjectsV2ItemPayload.class);
        assertThat(field.getFieldName() + " " + field.getProjectNumber(), is("Size 2"));
        assertThat(field.getOldFieldValueJson(), is("7"));
        assertThat(field.getNewFieldValueJson(), is("{\"id\":\"a\",\"name\":\"Big\"}"));
        GHProjectsV2ItemPayload converted = parse("projects_v2_item",
                "'action':'converted',"
                        + "'projects_v2_item':{'content_type':'Issue'},'changes':{'content_type':{'from':'DraftIssue','to':'Issue'}}",
                GHProjectsV2ItemPayload.class);
        assertThat(converted.getOldContentType() + " " + converted.getNewContentType(), is("DraftIssue Issue"));
        assertThat(converted.getProjectsV2Item().getContentType(), is(GHProjectsV2ItemContentType.ISSUE));

        GHReleasePayload release = parse("release",
                "'action':'edited','changes':{'name':{'from':'One'},"
                        + "'tag_name':{'from':'v1'},'make_latest':{'to':true}}",
                GHReleasePayload.class);
        assertThat(release.getOldName() + " " + release.getOldTagName(), is("One v1"));
        assertThat(release.isMadeLatest(), is(true));
        assertThat("any form will do",
                parse("milestone", "'changes':{'due_on':{'from':'2026-01-02'}}", GHMilestonePayload.class)
                        .getOldDueOn(),
                is("2026-01-02"));
        GHRepositoryPayload topics = parse("repository",
                "'changes':{'topics':{'from':['a','b']}," + "'homepage':{'from':null}}",
                GHRepositoryPayload.class);
        assertThat(topics.getOldTopics(), contains("a", "b"));
        assertThat(topics.getOldHomepage(), nullValue());
        GHDiscussionPayload discussion = parse("discussion",
                "'action':'transferred','changes':{"
                        + "'new_discussion':{'number':3},'new_repository':{'full_name':'o/new'},'category':{'from':{'slug':'q-a'}}}",
                GHDiscussionPayload.class);
        assertThat(discussion.getNewDiscussion().getNumber(), is(3));
        assertThat(discussion.getNewRepository(), isAddressEqualTo(gitHub.repository("o/new")));
        assertThat(discussion.getOldCategory().getSlug(), is("q-a"));
    }

    /**
     * A run and a check suite have pull requests with a few fields, and their address is enough for the rest.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void pullRequestsOfRuns() throws IOException {
        GHWorkflowRun run = recorded("workflow_run_pull_request", GHWorkflowRunPayload.class).bind(gitHub)
                .getWorkflowRun();
        assertThat(run.getHeadCommit().getSha(), is(run.getHeadSha()));
        GHPullRequestSummary pull = run.getPullRequests().get(0);
        assertThat("GitHub leaves out the title", pull.getTitle(), nullValue());
        assertThat("the branches are there", pull.getBase().getRef(), is("main"));
        String address = "GET /repos/gsmet/quarkus-bot-java-playground/pulls/" + pull.getNumber();
        answers.put(address, "{'title':'A change'}");
        assertThat(pull.read().getTitle(), is("A change"));
        assertThat(requests, sent(address));

        GHCheckSuite suite = recorded("check-suite", GHCheckSuitePayload.class).getCheckSuite();
        assertThat(suite.getConclusion(), is(GHWorkflowConclusion.SUCCESS));
        assertThat(suite.getStatus(), is(GHRunStatus.COMPLETED));
        assertThat(suite.getPullRequests(), hasSize(1));
        assertThat(recorded("check-run", GHCheckRunPayload.class).getCheckRun().getPullRequests(), hasSize(1));
    }

    /**
     * A push has commits of its own kind, and puts web addresses where other payloads have API addresses.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void push() throws IOException {
        GHPushPayload push = recorded("push", GHPushPayload.class).bind(gitHub);
        assertThat(push.getRef(), is("refs/heads/changes"));
        assertThat(push.isForced(), is(false));
        assertThat(push.getBaseRef(), nullValue());
        assertThat(push.getPusherName(), is("baxterthehacker"));
        GHPushCommit commit = push.getCommits().get(0);
        assertThat(commit.getSha(), is(push.getAfter()));
        assertThat("GitHub sends the time with an offset",
                commit.getCommittedAt(),
                is(Instant.parse("2015-05-05T23:40:15Z")));
        assertThat(commit.getAuthorLogin(), is("baxterthehacker"));
        assertThat(commit.getModified(), contains("README.md"));
        assertThat(commit.getAdded(), empty());
        assertThat(commit.getHtmlUrl(),
                is(URI.create("https://github.com/baxterthehacker/public-repo/commit/" + commit.getSha())));
        assertThat(push.getHeadCommit().getSha(), is(commit.getSha()));

        String address = "GET /repos/baxterthehacker/public-repo/commits/" + commit.getSha();
        answers.put(address, "{'sha':'" + commit.getSha() + "','stats':{'additions':1}}");
        assertThat(push.getRepository().commit(commit.getSha()).read().getAdditions(), is(1));
        assertThat(requests, sent(address));
    }

    /**
     * The repository of a push has a web address where the API has its own, and it is still the same repository.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void repositoryOfPushCorrespondsToTheOneThatWasRead() throws IOException {
        GHRepositorySummary pushed = recorded("push", GHPushPayload.class).bind(gitHub).getRepository();
        answers.put("GET /repos/baxterthehacker/public-repo",
                "{'id':" + pushed.getId() + ",'name':'public-repo','full_name':'baxterthehacker/public-repo','url':'"
                        + API + "/repos/baxterthehacker/public-repo'}");
        GHRepository read = pushed.read();

        assertThat(pushed.correspondsTo(read), is(true));
        assertThat(read.correspondsTo(pushed), is(true));
    }

    /**
     * Getters with the same name return the same as in the old API, except where the old one was wrong or GitHub sent
     * nothing.
     *
     * @throws IOException
     *             if a recorded payload is missing
     */
    @Test
    public void sameValuesAsTheOldApi() throws IOException {
        Set<String> differences = new TreeSet<>();
        for (String file : recordings()) {
            Class<? extends GHEventPayload> type = OLD.get(event(file));
            if (type != null) {
                GHEventPayload old = org.kohsuke.github.GitHub.offline()
                        .parseEventPayload(new StringReader(read(file)), type);
                compare(file, old, GHPayload.parse(event(file), read(file)), differences);
            }
        }
        // the old API puts the repository of the payload in place of the one of the run, and one user for each login
        differences.removeIf(difference -> difference.contains(".getWorkflowRun.getRepository.")
                || difference.contains(".getAvatarUrl: "));
        assertThat(String.join("\n", differences), differences, empty());
    }

    /** A new action does not break an app, and neither does an object in place of null. */
    @Test
    public void unknownActionsOfEveryEvent() {
        for (String event : TYPED) {
            GHPayload payload = GHPayload.parse(event, "{\"action\":\"exploded\",\"new_thing\":{\"id\":1}}");
            assertThat(event, payload.getClass().getSimpleName(), endsWith("Payload"));
            assertThat(event, payload.getActionName(), is("exploded"));
            getters(payload.getClass()).stream()
                    .filter(getter -> getter.getName().equals("getAction"))
                    .forEach(getter -> assertThat(event, call(payload, getter), hasToString("UNKNOWN")));
        }
    }

    private <T extends GHPayload> T parse(String event, String json, Class<T> type) {
        return type.cast(GHPayload.parse(event, "{" + json.replace('\'', '"') + "}").bind(gitHub));
    }
}
