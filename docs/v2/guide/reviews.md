# Milestones, assignees, reviews and reactions

## Reviews

`create` without an event makes a pending review, which only you can see. With an event, it submits the review at once:

```java
GHPullRequestReview review = pull.reviews().create(r -> r
        .event(GHPullRequestReviewEvent.REQUEST_CHANGES)
        .body("Two things")
        .comment("src/A.java", 12, "Can this be null?")
        .comment("src/B.java", 20, "Still needed?", c -> c.startLine(15)));
pull.reviews().create(r -> r.body("Not finished")).submit(GHPullRequestReviewEvent.COMMENT);
review.dismiss("Fixed in the last commit");
```

- A line is a line of the file, and the diff has to show it. For a line that the change removes, add `side(GHDiffSide.LEFT)`.
- A pending review has no `getSubmittedAt()`. GitHub deletes a review only while it is pending.
- `reviewers().add` takes logins, or options with users and teams. A team has its name from the address, such as `core`.
- `reviewers()` has no `items()`: the pull request has `getRequestedReviewers()` and `getRequestedTeams()`.

```java
repo.pullRequest(5).reviewers().add("octocat");
repo.pullRequest(5).reviewers().remove(r -> r.users("octocat").teams("core"));
repo.pullRequest(5).updateBranch(u -> u.expectedHeadSha(pull.getHead().getSha()));
```

`updateBranch` returns before GitHub has merged. 1.x always sent the commit that the object had. Now you decide.

## Comments on code

```java
GHPullRequestReviewComment comment = pull.reviewComments().create(pull.getHead().getSha(), "src/A.java", 12, "Why?");
comment.reply("Because of the cache");
for (GHPullRequestReviewCommentSummary part : pull.review(80).comments().items()) {
    System.out.println(part.getPath() + " " + part.read().getLine());
}
```

GitHub leaves the line out of the comments of one review. They have a type of their own, and `read()` gets the rest.
`pull.reviewComments()` lists the comments of all reviews with their lines, so it needs fewer requests.

## Milestones and assignees

```java
GHMilestone milestone = repo.milestones().create("2.0", m -> m.dueOn(Instant.parse("2027-03-01T00:00:00Z")));
issue.update(u -> u.milestone(milestone.getNumber()));
milestone.close();
if (repo.assignee("octocat").exists()) {
    repo.issue(5).assignees().add("octocat");
}
```

`milestones().items()` has only the open ones. `assignees().add` ignores users whom GitHub cannot assign, and returns
the issue with the users that it has now. `issue.assignees()` has no `items()`, because GitHub has no list for it: use
`issue.read().getAssignees()`. `repo.assignees()` lists the users whom you can assign.

## Reactions

Issues, their comments, comments on code and comments on commits all have `reactions()`:

```java
GHReaction reaction = repo.issue(5).reactions().add(GHReactionContent.PLUS_ONE);
repo.issue(5).reactions().remove(reaction.getId());
long hearts = repo.commitComment(8).reactions().query(q -> q.content(GHReactionContent.HEART)).readTotalCount();
```

An issue has the counts already: `issue.getReactions().getHeart()` needs no request.

## From 1.x to 2.x

A pull request has its lock, assignees, events and reactions on its issue: `pull.issue().lock()`.

| 1.x | 2.x |
|---|---|
| `pr.createReview().body(b).event(APPROVE).create()` | `pr.reviews().create(r -> r.body(b).event(APPROVE))` |
| `.event(PENDING)` | leave the event out |
| `.singleLineComment(body, path, line)` | `.comment(path, line, body)` |
| `.multiLineComment(body, path, start, end)` | `.comment(path, end, body, c -> c.startLine(start))` |
| `.comment(body, path, position)` | the same with a line. GitHub is closing positions down. |
| `review.submit(body, event)` | `review.submit(event, s -> s.body(body))` |
| `review.listReviewComments()` | `review.comments().items()` |
| `pr.listReviewComments()` | `pr.reviewComments().items()` |
| `pr.createReviewComment()...create()` | `pr.reviewComments().create(sha, path, line, body)` |
| `pr.listFiles()` | `pr.files().items()`, with the type `GHCommitFile` |
| `pr.requestReviewers(users)`, `pr.requestTeamReviewers(teams)` | `pr.reviewers().add(r -> r.users("a").teams("b"))` |
| `comment.getParent()` | `comment.pullRequest()` |
| `issue.listEvents()` | `issue.events().items()`, or `issue.timeline().items()` for comments too |
| `event.getRename().getTo()`, `event.getLabel().getName()` | `getNewTitle()` of `GHIssueRenameEvent`, `getLabelName()` of `GHIssueLabelEvent` |
| `repo.listIssueEvents()`, `repo.getIssueEvent(id)` | `repo.issueEvents().items()`, `repo.issueEvent(id).read()` |
| `repo.listMilestones(ALL)` | `repo.milestones().query(q -> q.state(ALL))` |
| `milestone.reopen()` | `milestone.update(u -> u.state(OPEN))` |
| `issue.assignTo(user)`, `issue.setAssignees(users)` | `issue.update(u -> u.assignees(logins))` |
| `issue.addAssignees(users)` | `issue.assignees().add(logins)` |
| `issue.removeAssignees(users)` | `issue.assignees().remove(logins)` |
| `repo.listAssignees()` | `repo.assignees().items()` |
| `repo.hasAssignee(user)` | `repo.assignee(login).exists()` |
| `issue.createReaction(HEART)`, `issue.deleteReaction(r)` | `issue.reactions().add(HEART)`, `issue.reactions().remove(r.getId())` |
| `commit.createComment(text, path, line, position)` | `commit.comments().create(text, c -> c.path(path).position(position))` |

Each kind of event has a type:

```java
for (GHIssueEvent event : issue.events().items()) {
    if (event instanceof GHIssueLabelEvent change) {
        System.out.println(change.getEvent() + " " + change.getLabelName());
    }
}
```

For a `GHIssueAssignmentEvent`, `getActor()` is the assigned user and `getAssigner()` is who did it. That is what GitHub sends.
