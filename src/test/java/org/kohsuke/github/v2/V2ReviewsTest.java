package org.kohsuke.github.v2;

import org.junit.Test;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks milestones, assignees, locks, events, reviews, comments on code, and reactions.
 */
public class V2ReviewsTest extends V2TestBase {

    private static final String BASE = "/repos/o/r";

    private static final String MILESTONE = "{'id':31,'number':3,'url':'" + API + BASE
            + "/milestones/3','title':'v2','state':'open','due_on':null,'open_issues':4,'closed_issues':1}";

    private static final String ISSUE = "{'id':50,'number':5,'url':'" + API + BASE
            + "/issues/5','state':'open','title':'Broken','milestone':" + MILESTONE + ",'assignees':[" + BOT + "]}";

    private static final String PULL = "{'id':51,'number':5,'url':'" + API + BASE
            + "/pulls/5','state':'open','title':'Fix','milestone':null,'requested_reviewers':[" + BOT + "]}";

    private static final String REVIEW_COMMENT = "'id':9,'url':'" + API + BASE
            + "/pulls/comments/9','pull_request_url':'" + API + BASE
            + "/pulls/5','path':'src/A.java','position':4,'body':'Why?'";

    private static final String COMMIT_COMMENT = "{'id':8,'url':'" + API + BASE
            + "/comments/8','commit_id':'abc','path':null,'line':null,'body':'Nice'}";

    private static String event(String kind, String more) {
        return "{'id':70,'url':'" + API + BASE + "/issues/events/70','event':'" + kind + "','actor':" + BOT
                + ",'commit_id':null" + more + "}";
    }

    private static String reaction(String content) {
        return "{'id':6,'user':null,'content':'" + content + "'}";
    }

    private static String review(String state, String submitted) {
        return "{'id':80,'user':" + BOT + ",'body':'','state':'" + state + "','pull_request_url':'" + API + BASE
                + "/pulls/5','submitted_at':" + submitted + "}";
    }

    /** GitHub has no list of the users of one issue. The issue has them, and says so after each change. */
    @Test
    public void assignees() {
        answers.put("GET /repos/o/r/assignees", "[" + BOT + "]");
        answers.put("GET /repos/o/r/assignees/octocat", "");
        answers.put("POST /repos/o/r/issues/5/assignees", ISSUE);
        answers.put("DELETE /repos/o/r/issues/5/assignees", ISSUE.replace("[" + BOT + "]", "[]"));

        assertThat(repository.assignees().items().toList().get(0).getLogin(), is("dependabot[bot]"));
        assertThat(repository.assignee("octocat").exists(), is(true));
        assertThat(repository.assignee("nobody").exists(), is(false));
        requests.clear();
        assertThat(repository.issue(5).assignees().add("dependabot[bot]", "octocat").getAssignees(), hasSize(1));
        assertThat(repository.pullRequest(5).issue().assignees().remove("octocat").getAssignees(), empty());
        assertThat(requests,
                sent("POST /repos/o/r/issues/5/assignees {\"assignees\":[\"dependabot[bot]\",\"octocat\"]}",
                        "DELETE /repos/o/r/issues/5/assignees {\"assignees\":[\"octocat\"]}"));
    }

    /** A comment is on a commit or on a line of its diff. */
    @Test
    public void commitComments() {
        answers.put("GET /repos/o/r/commits/abc/comments", "[" + COMMIT_COMMENT + "]");
        answers.put("GET /repos/o/r/comments", "[" + COMMIT_COMMENT + "]");
        answers.put("POST /repos/o/r/commits/abc/comments", COMMIT_COMMENT);
        answers.put("PATCH /repos/o/r/comments/8", COMMIT_COMMENT.replace("Nice", "Good"));
        answers.put("DELETE /repos/o/r/comments/8", "");

        GHCommitComment comment = repository.commit("abc").comments().items().toList().get(0);
        assertThat(comment, isAddressEqualTo(repository.commitComment(8)));
        assertThat(comment.getCommitId(), is("abc"));
        assertThat(comment.getPath(), nullValue());
        assertThat(repository.commitComments().items().toList(), contains(comment));
        requests.clear();
        repository.commit("abc").comments().create("Nice");
        repository.commit("abc").comments().create("Nice", c -> c.path("src/A.java").position(4));
        assertThat(comment.update(u -> u.body("Good")).getBody(), is("Good"));
        assertThat(comment.getBody(), is("Nice"));
        comment.delete();
        assertThat(requests,
                sent("POST /repos/o/r/commits/abc/comments {\"body\":\"Nice\"}",
                        "POST /repos/o/r/commits/abc/comments {\"body\":\"Nice\",\"path\":\"src/A.java\",\"position\":4}",
                        "PATCH /repos/o/r/comments/8 {\"body\":\"Good\"}",
                        "DELETE /repos/o/r/comments/8"));
    }

    /** Only the events of the whole repository, and a single one, have the issue. */
    @Test
    public void events() {
        String team = event("review_requested", ",'requested_team':{'id':1,'slug':'core'}");
        answers.put("GET /repos/o/r/issues/5/events",
                "[" + event("labeled", ",'label':{'name':'bug','color':'ff0000'}") + ","
                        + event("assigned", ",'assignee':" + BOT + ",'assigner':{'login':'octocat'}") + "," + team + ","
                        + event("review_dismissed",
                                ",'dismissed_review':{'review_id':80,'state':'changes_requested',"
                                        + "'dismissal_message':'Old'}")
                        + "," + event("locked", ",'lock_reason':null") + ","
                        + event("renamed", ",'rename':{'from':'a','to':'b'}") + "," + event("new_kind", "") + "]");
        answers.put("GET /repos/o/r/issues/events", "[" + event("locked", ",'issue':" + ISSUE) + "]");
        answers.put("GET /repos/o/r/issues/events/70", event("labeled", ",'issue':" + ISSUE));

        List<GHIssueEvent> events = repository.issue(5).events().items().toList();
        assertThat(events.stream().map(GHIssueEvent::getEvent).toList(),
                contains("labeled",
                        "assigned",
                        "review_requested",
                        "review_dismissed",
                        "locked",
                        "renamed",
                        "new_kind"));
        assertThat(((GHIssueLabelEvent) events.get(0)).getLabelName(), is("bug"));
        assertThat(events.get(0).getIssue(), nullValue());
        GHIssueAssignmentEvent assignment = (GHIssueAssignmentEvent) events.get(1);
        assertThat(assignment.getActor(), equalTo(assignment.getAssignee()));
        assertThat(assignment.getAssigner().getLogin(), is("octocat"));
        assertThat(((GHIssueReviewRequestEvent) events.get(2)).getRequestedTeam().getSlug(), is("core"));
        GHIssueReviewDismissalEvent dismissal = (GHIssueReviewDismissalEvent) events.get(3);
        assertThat(dismissal.getDismissedReviewState(), is(GHPullRequestReviewState.CHANGES_REQUESTED));
        assertThat(dismissal.getDismissedReviewId(), is(80L));
        assertThat(events.get(4), instanceOf(GHIssueLockEvent.class));
        assertThat(((GHIssueRenameEvent) events.get(5)).getNewTitle(), is("b"));
        assertThat("later versions can have a type for it", events.get(6).getClass(), is(GHIssueEvent.class));

        GHIssueEvent event = events.get(0).read();
        assertThat(event, instanceOf(GHIssueLabelEvent.class));
        assertThat(event, isAddressEqualTo(repository.issueEvent(70)));
        assertThat(event.getIssue(), isAddressEqualTo(repository.issue(5)));
        assertThat(repository.issueEvents().items().toList().get(0).getIssue().getNumber(), is(5));
    }

    /** One reason to lock has a space, and GitHub refuses any other spelling. */
    @Test
    public void locks() {
        answers.put("PUT /repos/o/r/issues/5/lock", "");
        answers.put("DELETE /repos/o/r/issues/5/lock", "");
        repository.issue(5).lock();
        repository.issue(5).lock(l -> l.reason(GHIssueLockOptions.Reason.TOO_HEATED));
        repository.pullRequest(5).issue().lock(l -> l.reason(GHIssueLockOptions.Reason.OFF_TOPIC));
        repository.issue(5).unlock();
        assertThat(requests,
                sent("PUT /repos/o/r/issues/5/lock {}",
                        "PUT /repos/o/r/issues/5/lock {\"lock_reason\":\"too heated\"}",
                        "PUT /repos/o/r/issues/5/lock {\"lock_reason\":\"off-topic\"}",
                        "DELETE /repos/o/r/issues/5/lock"));
        assertThrows(GHNotFoundException.class, () -> repository.issue(6).lock());
    }

    /** One request changes several values. Issues and pull requests both name their milestone. */
    @Test
    public void milestones() {
        answers.put("GET /repos/o/r/milestones?state=all&sort=due_on&direction=desc", "[" + MILESTONE + "]");
        answers.put("POST /repos/o/r/milestones", MILESTONE);
        answers.put("PATCH /repos/o/r/milestones/3", MILESTONE.replace("'open'", "'closed'"));
        answers.put("DELETE /repos/o/r/milestones/3", "");
        answers.put("GET /repos/o/r/issues/5", ISSUE);
        answers.put("GET /repos/o/r/pulls/5", PULL);

        GHMilestone milestone = repository.milestones()
                .query(q -> q.state(GHMilestoneQuery.State.ALL)
                        .sort(GHMilestoneQuery.Sort.DUE_ON)
                        .direction(GHDirection.DESC))
                .toList()
                .get(0);
        assertThat(milestone, isAddressEqualTo(repository.milestone(3)));
        assertThat(milestone.getOpenIssuesCount(), is(4));
        assertThat(milestone.getDueOn(), nullValue());
        GHIssueOrPullRequest issue = repository.issue(5).read();
        assertThat(issue.getMilestone(), equalTo(milestone));
        GHIssueOrPullRequest pull = repository.pullRequest(5).read();
        assertThat(pull.getMilestone(), nullValue());

        requests.clear();
        repository.milestones().create("v2", m -> m.description("Next").dueOn(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(milestone.close().getState(), is(GHMilestoneState.CLOSED));
        assertThat(milestone.getState(), is(GHMilestoneState.OPEN));
        milestone.update(u -> u.title("v3").state(GHMilestoneState.OPEN));
        milestone.delete();
        assertThat(requests,
                sent("POST /repos/o/r/milestones "
                        + "{\"title\":\"v2\",\"description\":\"Next\",\"due_on\":\"2026-01-02T03:04:05Z\"}",
                        "PATCH /repos/o/r/milestones/3 {\"state\":\"closed\"}",
                        "PATCH /repos/o/r/milestones/3 {\"title\":\"v3\",\"state\":\"open\"}",
                        "DELETE /repos/o/r/milestones/3"));
    }

    /** The same kinds of reaction work at four addresses. */
    @Test
    public void reactions() {
        for (String address : List.of("issues/5", "issues/comments/9", "pulls/comments/9", "comments/8")) {
            answers.put("POST /repos/o/r/" + address + "/reactions", reaction("+1"));
            answers.put("DELETE /repos/o/r/" + address + "/reactions/6", "");
        }
        GHReaction reaction = repository.issue(5).reactions().add(GHReactionContent.PLUS_ONE);
        assertThat(reaction.getContent(), is(GHReactionContent.PLUS_ONE));
        assertThat(reaction.getUser(), nullValue());
        assertThat("a reaction has no address", reaction, not(equalTo(repository.issue(5))));
        repository.issue(5).reactions().remove(reaction.getId());
        repository.issue(5).comment(9).reactions().add(GHReactionContent.MINUS_ONE);
        repository.issue(5).comment(9).reactions().remove(6);
        repository.pullRequestReviewComment(9).reactions().add(GHReactionContent.HEART);
        repository.pullRequestReviewComment(9).reactions().remove(6);
        repository.commitComment(8).reactions().add(GHReactionContent.ROCKET);
        repository.commitComment(8).reactions().remove(6);
        assertThat(requests,
                sent("POST /repos/o/r/issues/5/reactions {\"content\":\"+1\"}",
                        "DELETE /repos/o/r/issues/5/reactions/6",
                        "POST /repos/o/r/issues/comments/9/reactions {\"content\":\"-1\"}",
                        "DELETE /repos/o/r/issues/comments/9/reactions/6",
                        "POST /repos/o/r/pulls/comments/9/reactions {\"content\":\"heart\"}",
                        "DELETE /repos/o/r/pulls/comments/9/reactions/6",
                        "POST /repos/o/r/comments/8/reactions {\"content\":\"rocket\"}",
                        "DELETE /repos/o/r/comments/8/reactions/6"));

        GHReactions reactions = repository.issue(5).reactions();
        assertThrows(IllegalArgumentException.class, () -> reactions.add(GHReactionContent.UNKNOWN));
        assertThrows(NullPointerException.class, () -> reactions.add(null));
    }

    /** A plus in an address means a space, so the library has to escape it. */
    @Test
    public void reactionsOfOneKind() {
        answers.put("GET /repos/o/r/issues/5/reactions?content=%2B1", "[" + reaction("+1") + "]");
        answers.put("GET /repos/o/r/issues/5/reactions",
                "[" + reaction("-1") + "," + reaction("eyes") + "," + reaction("wave") + "]");
        GHReactions reactions = repository.issue(5).reactions();
        assertThat(reactions.query(q -> q.content(GHReactionContent.PLUS_ONE)).toList(), hasSize(1));
        assertThat(reactions.items().toList().stream().map(GHReaction::getContent).toList(),
                contains(GHReactionContent.MINUS_ONE, GHReactionContent.EYES, GHReactionContent.UNKNOWN));
    }

    /** One request asks users and teams. */
    @Test
    public void requestedReviewers() {
        answers.put("POST /repos/o/r/pulls/5/requested_reviewers", PULL);
        answers.put("DELETE /repos/o/r/pulls/5/requested_reviewers", PULL);
        GHPullRequestReviewers reviewers = repository.pullRequest(5).reviewers();
        GHPullRequestSummary pull = reviewers.add(r -> r.users("octocat").teams("core"));
        assertThat(pull.getRequestedReviewers(), hasSize(1));
        assertThat(reviewers.add("alice", "bob"), equalTo(pull));
        assertThat(reviewers.remove("alice"), equalTo(pull));
        String users = "\"reviewers\":[\"octocat\"]";
        String teams = "\"team_reviewers\":[\"core\"]";
        reviewers.remove(r -> r.users("octocat").teams("core"));
        assertThat(requests,
                sent("POST /repos/o/r/pulls/5/requested_reviewers {" + users + "," + teams + "}",
                        "POST /repos/o/r/pulls/5/requested_reviewers {\"reviewers\":[\"alice\",\"bob\"]}",
                        "DELETE /repos/o/r/pulls/5/requested_reviewers {\"reviewers\":[\"alice\"]}",
                        "DELETE /repos/o/r/pulls/5/requested_reviewers {" + users + "," + teams + "}"));
    }

    /** GitHub requires the users when a request goes away, also if there are only teams. */
    @Test
    public void requestedTeams() {
        answers.put("POST /repos/o/r/pulls/5/requested_reviewers", PULL);
        answers.put("DELETE /repos/o/r/pulls/5/requested_reviewers", PULL);
        repository.pullRequest(5).reviewers().add(r -> r.teams("core"));
        repository.pullRequest(5).reviewers().remove(r -> r.teams("core"));
        assertThat(requests,
                sent("POST /repos/o/r/pulls/5/requested_reviewers {\"team_reviewers\":[\"core\"]}",
                        "DELETE /repos/o/r/pulls/5/requested_reviewers {\"team_reviewers\":[\"core\"],\"reviewers\":[]}"));
    }

    /** The comments of one review lack the line. A comment leads to its pull request, which answers need. */
    @Test
    public void reviewComments() {
        answers.put("GET /repos/o/r/pulls/5/reviews/80/comments", "[{" + REVIEW_COMMENT + "}]");
        answers.put("GET /repos/o/r/pulls/comments/9", "{" + REVIEW_COMMENT + ",'line':12,'side':'RIGHT'}");
        answers.put("GET /repos/o/r/pulls/5/comments?sort=updated&direction=desc&since=2026-01-02T03%3A04%3A05Z",
                "[{" + REVIEW_COMMENT + ",'line':12,'side':'RIGHT'}]");
        answers.put("POST /repos/o/r/pulls/5/comments", "{" + REVIEW_COMMENT + ",'line':12}");
        answers.put("POST /repos/o/r/pulls/5/comments/9/replies", "{'id':10,'in_reply_to_id':9}");

        GHPullRequestReference pull = repository.pullRequest(5);
        GHPullRequestReviewCommentSummary summary = pull.review(80).comments().items().toList().get(0);
        assertThat(summary.getPosition(), is(4));
        assertThat(summary.pullRequest(), isAddressEqualTo(pull));
        GHPullRequestReviewComment comment = summary.read();
        assertThat(comment, isAddressEqualTo(summary));
        assertThat(comment.getLine(), is(12));
        assertThat(comment.getSide(), is(GHDiffSide.RIGHT));
        assertThat(comment.getPath(), is("src/A.java"));
        assertThat(
                pull.reviewComments()
                        .query(q -> q.sort(GHPullRequestReviewCommentQuery.Sort.UPDATED)
                                .direction(GHDirection.DESC)
                                .since(Instant.parse("2026-01-02T03:04:05Z")))
                        .toList(),
                contains(comment));

        requests.clear();
        pull.reviewComments().create("abc", "src/A.java", 12, "Why?");
        pull.reviewComments()
                .create("abc",
                        "src/A.java",
                        12,
                        "Why?",
                        c -> c.side(GHDiffSide.RIGHT).startLine(10).startSide(GHDiffSide.LEFT));
        assertThat(comment.reply("Because").getInReplyToId(), is(9L));
        assertThat(requests,
                sent("POST /repos/o/r/pulls/5/comments "
                        + "{\"commit_id\":\"abc\",\"path\":\"src/A.java\",\"line\":12,\"body\":\"Why?\"}",
                        "POST /repos/o/r/pulls/5/comments {\"commit_id\":\"abc\",\"path\":\"src/A.java\",\"line\":12,"
                                + "\"body\":\"Why?\",\"side\":\"RIGHT\",\"start_line\":10,\"start_side\":\"LEFT\"}",
                        "POST /repos/o/r/pulls/5/comments/9/replies {\"body\":\"Because\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> new GHPullRequestReviewCommentCreateOptions().side(GHDiffSide.UNKNOWN));
    }

    /** A pending review has no time. Its author adds comments at once, and submits it later. */
    @Test
    public void reviews() {
        answers.put("GET /repos/o/r/pulls/5/reviews",
                "[" + review("APPROVED", "'2026-01-02T03:04:05Z'") + "," + review("PENDING", "null") + "]");
        answers.put("GET /repos/o/r/pulls/5/reviews/80", review("NEW_STATE", "null"));
        answers.put("POST /repos/o/r/pulls/5/reviews", review("PENDING", "null"));
        answers.put("POST /repos/o/r/pulls/5/reviews/80/events", review("CHANGES_REQUESTED", "null"));
        answers.put("PUT /repos/o/r/pulls/5/reviews/80/dismissals", review("DISMISSED", "null"));
        answers.put("DELETE /repos/o/r/pulls/5/reviews/80", review("PENDING", "null"));

        GHPullRequestReviews reviews = repository.pullRequest(5).reviews();
        List<GHPullRequestReview> all = reviews.items().toList();
        assertThat(all.get(0).getState(), is(GHPullRequestReviewState.APPROVED));
        assertThat(all.get(0).getSubmittedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(all.get(1).getState(), is(GHPullRequestReviewState.PENDING));
        assertThat(all.get(1).getSubmittedAt(), nullValue());

        requests.clear();
        GHPullRequestReview review = reviews.create();
        assertThat(review, isAddressEqualTo(repository.pullRequest(5).review(80)));
        assertThat(review.pullRequest(), isAddressEqualTo(repository.pullRequest(5)));
        assertThat(review.read().getState(), is(GHPullRequestReviewState.UNKNOWN));
        reviews.create(r -> r.commitId("abc")
                .body("Two things")
                .event(GHPullRequestReviewEvent.REQUEST_CHANGES)
                .comment("src/A.java", 12, "Why?")
                .comment("src/B.java", 7, "Old", c -> c.side(GHDiffSide.LEFT).startLine(5)));
        assertThat(review.submit(GHPullRequestReviewEvent.REQUEST_CHANGES, s -> s.body("No")).getState(),
                is(GHPullRequestReviewState.CHANGES_REQUESTED));
        review.submit(GHPullRequestReviewEvent.APPROVE);
        assertThat(review.dismiss("Done").getState(), is(GHPullRequestReviewState.DISMISSED));
        review.delete();
        String path = "/repos/o/r/pulls/5/reviews";
        assertThat(requests,
                sent("POST " + path + " {}",
                        "GET " + path + "/80",
                        "POST " + path
                                + " {\"commit_id\":\"abc\",\"body\":\"Two things\",\"event\":\"REQUEST_CHANGES\","
                                + "\"comments\":[{\"path\":\"src/A.java\",\"line\":12,\"body\":\"Why?\"},"
                                + "{\"path\":\"src/B.java\",\"line\":7,\"body\":\"Old\",\"side\":\"LEFT\",\"start_line\":5}]}",
                        "POST " + path + "/80/events {\"event\":\"REQUEST_CHANGES\",\"body\":\"No\"}",
                        "POST " + path + "/80/events {\"event\":\"APPROVE\"}",
                        "PUT " + path + "/80/dismissals {\"message\":\"Done\"}",
                        "DELETE " + path + "/80"));
    }

    /** Without the address of the pull request, only what needs it fails. */
    @Test
    public void reviewWithoutPullRequest() {
        answers.put("GET /repos/o/r/pulls/5/reviews", "[{'id':80,'state':'APPROVED'}]");
        GHPullRequestReview review = repository.pullRequest(5).reviews().items().toList().get(0);
        assertThat(review.getState(), is(GHPullRequestReviewState.APPROVED));
        assertThat(assertThrows(GHException.class, review::read).getMessage(),
                is("GitHub sent no address for this GHPullRequestReview"));
        GHPullRequestReference pull = review.pullRequest();
        assertThat(assertThrows(GHException.class, pull::read).getMessage(),
                is("GitHub sent no address for this GHPullRequestReference"));
    }

    /** GitHub merges the base branch later, so there is nothing to return. */
    @Test
    public void updatesTheBranch() {
        answers.put("PUT /repos/o/r/pulls/5/update-branch", "{'message':'Updating pull request branch.'}");
        answers.put("GET /repos/o/r/pulls/5/files", "[{'filename':'src/A.java','status':'renamed','additions':1}]");
        GHPullRequestReference pull = repository.pullRequest(5);
        pull.updateBranch();
        pull.updateBranch(u -> u.expectedHeadSha("abc"));
        assertThat(requests,
                sent("PUT /repos/o/r/pulls/5/update-branch {}",
                        "PUT /repos/o/r/pulls/5/update-branch {\"expected_head_sha\":\"abc\"}"));
        assertThat(pull.files().items().toList().get(0).getStatus(), is(GHCommitFileStatus.RENAMED));
    }
}
