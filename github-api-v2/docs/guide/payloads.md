# Webhooks

## Read a payload

```java
if (!GHEventPayload.isSignatureValid(secret, signatureHeader, body)) {
    throw new SecurityException("Not from GitHub");
}
GHEventPayload received = GHEventPayload.parse(eventName, new String(body, StandardCharsets.UTF_8));
if (received instanceof GHIssueEventPayload opened && opened.getAction() == GHIssueEventPayload.Action.OPENED) {
    opened.bind(github).getIssue().comments().create("Thanks");
}
```

- `eventName` is the `X-GitHub-Event` header. `parse` picks the type for it.
- Before `bind(github)`, getters work and verbs throw a `GHException`. `bind` returns a new payload and sends nothing.
- If you know the event and have a client, call `github.parse(json, GHIssueEventPayload.class)`.

| 1.x | 2.x |
|---|---|
| `github.parseEventPayload(reader, GHEventPayload.PullRequest.class)` | `GHEventPayload.parse(eventName, json)` or `github.parse(json, GHPullRequestEventPayload.class)` |
| `GHEventPayload.X` | `GHXEventPayload`, for each X |
| `payload.getAction().equals("opened")` | `payload.getAction() == GHIssueEventPayload.Action.OPENED`, or `getActionName()` for the text |
| `payload.getChanges().getTitle().getFrom()` | `payload.getOldTitle()` |
| `push.getHead()` | `push.getAfter()` |
| `push.getPusher().getName()` | `push.getPusherName()` |
| `push.getSize()` | `push.getCommits().size()`. GitHub sends at most 2,048 commits |
| `commit.getAuthor().getName()` in a push | `commit.getAuthorName()` |
| `create.getMasterBranch()`, `create.getDescription()` | `create.getRepository().getDefaultBranch()`, `create.getRepository().getDescription()` |
| `checkRun.getRequestedAction().getIdentifier()` | `checkRun.getRequestedActionIdentifier()` |
| `checkRun.getNumber()` | gone, because GitHub does not send it |
| `dispatch.getWorkflow()` | `dispatch.getWorkflowPath()` |
| `dispatch.getInputs()` with values of any type | the same with texts: `"true"`, `"3"` |
| `installation.getRepositories()`, `getRawRepositories()` | `installation.getRepositories()`. Call `read()` on one for the rest of its fields |

## Actions and events that the library does not know

GitHub adds events and actions without notice. They do not break an app:

- For an event without a type, such as `gollum` or `page_build`, `parse` returns a plain `GHEventPayload`. It has the action, the repository, the
  organization, the sender and the installation, and `getJson()` has everything.
- For a new action, `getAction()` returns `UNKNOWN` and `getActionName()` has the text.
- JSON that is not valid throws a `GHException`.

You can bring your own type for such an event:

```java
record PageBuild(long id, GHRepositorySummary repository) {}

if (payload.getEventName().equals("page_build")) {
    PageBuild build = github.parse(payload.getJson(), PageBuild.class);
    System.out.println(build.repository().getFullName());
}
```

## What changed

A payload has the fields of all its actions. A getter returns null if the action does not send its value.

```java
if (payload instanceof GHPullRequestEventPayload edited && edited.getAction() == GHPullRequestEventPayload.Action.EDITED) {
    if (edited.getOldBaseRef() != null) {
        System.out.println("The base branch was " + edited.getOldBaseRef());
    }
    if (edited.getOldTitle() != null) {
        System.out.println(edited.getOldTitle() + " is now " + edited.getPullRequest().getTitle());
    }
}
```

The object in the payload has the new value, so most changes have only an old one. If GitHub sends both, there are two getters, such as
`getOldPermission()` and `getNewPermission()` for a member.

A null can also mean that the old value was empty, for example the home page of a repository. In a project, the value of a field can be a
text, a number or an object, so `getOldFieldValueJson()` returns JSON.

## Objects with a few fields

GitHub shortens some objects. Their other getters return null, and `read()` on a bound payload gets the rest:

```java
if (payload instanceof GHWorkflowRunEventPayload ended && ended.getAction() == GHWorkflowRunEventPayload.Action.COMPLETED) {
    for (GHPullRequestSummary found : ended.bind(github).getWorkflowRun().getPullRequests()) {
        System.out.println(found.read().getTitle());
    }
}
```

- 1.x read these pull requests by itself when you called a getter.
- A team that someone deleted has only an id and a name, so it has no address, and verbs on it throw.
- `getWorkflowRun().getRepository()` has only the fields that GitHub sends for the run. `payload.getRepository()` has more.

A push has commits of their own type. For the changes in the files, read the commit:

```java
if (payload instanceof GHPushEventPayload push) {
    GHRepositorySummary pushed = push.bind(github).getRepository();
    for (GHPushCommit added : push.getCommits()) {
        System.out.println(added.getMessage() + " " + pushed.commit(added.getSha()).read().getFiles().size());
    }
}
```

Discussions, their comments, check suites and items of projects have no verbs. The library reads none of them, and GraphQL can do it with
their `getNodeId()`.

## Payloads from the list of events

`event.parsePayload(GHPushEventPayload.class)` reads the payload of a [`GHEventInfo`](activity.md) into the same types. That list has other
fields for some events: a push there has `head` in place of `after`, so `getAfter()` returns null. Use `event.getPayloadJson()` for such
a field.
