# github-api 2.x: webhook design

Status: 2026-12-27. `payload.bind(github)` and the signature check are approved. The POC has a type for each of the 34 events that 1.x has.
The old values have getters on the payload, in place of `getChanges()`: see [What changed](#what-changed).
The other 44 events are plain payloads. The [guide](guide/payloads.md) is for callers.
The [API design](design.md) has the rules for everything else.

## What GitHub sends

Counts are from the `x-webhooks` part of GitHub's OpenAPI description, read 2026-12-24.

- There are 78 events with 278 variants, one for each action. `pull_request` alone has 22.
- `sender` is in all 278 variants, `installation` in 275, `repository` in 254.

| Object | Content | Type of the getter |
|---|---|---|
| `pull_request` in `pull_request` events | every field of a single read | `GHPullRequest` |
| `pull_request` in `pull_request_review*` events | the fields of a list | `GHPullRequestSummary` |
| `pull_requests[]` in `workflow_run` | id, number, address, branches | `GHPullRequestSummary`, other fields null |
| `issue` | every field | `GHIssue` |
| `repository` | the summary fields and more | `GHRepositorySummary` |
| `repositories[]` in `installation` | id, name, full name, private | `GHRepositorySummary`, other fields null |
| `sender` | the fields of a list | `GHUserSummary` |
| `organization` | 12 fields | `GHOrganizationSummary` |
| `installation` | 2 fields in 268 variants, all fields in 7 | `GHInstallation`, other fields null |

## The design

### Payloads hold the same types as the rest of the API

```java
GHPullRequestEventPayload payload = GitHub.offline().parse(json, GHPullRequestEventPayload.class);
GHPullRequest pull = payload.getPullRequest();
```

A method that takes a `GHPullRequestSummary` works for a list, a single read and a webhook. A second family of types, such as
`PullRequestPayloadData`, would need its own copy of every helper.

This works because null means that GitHub did not send the field. In 1.x a small shape gave `false` or 0.

Tested: we read the 181 repositories, pull requests, issues, users, comments, labels and organizations in the library's 71 recorded
payloads as these types. None failed, and neither did any of the 2,533 getter calls on them.

### Parse first, then bind

An app must read the installation id before it can create a client. So a payload starts without a connection:

```java
GHPullRequestEventPayload payload = GitHub.offline().parse(json, GHPullRequestEventPayload.class);
GitHub github = clientFor(payload.getInstallation().getId());
payload.bind(github).getPullRequest().comments().create("Thanks");
```

- `bind` returns a new payload. Every object in it uses the new client.
- It parses the JSON again, so the payload keeps the JSON. `getJson()` returns it.
- Without `bind`, getters work and requests throw a `GHException` that names `bind`.
- An app that already has its client calls `github.parse(json, type)` and needs no `bind`.

Tested: an object from the bound payload has the same address as `github.repository("o/r").pullRequest(1)`. The same object
without a connection has no address, so it is not equal to it, although its data is the same.

`parse` and `bind` are verbs that send nothing. They are the two exceptions to "verbs send requests".

### One type for each event

`GHPullRequestEventPayload` covers all 22 actions. A type for each action would mean 278 types, and handlers often treat several
actions alike. A field that only some actions have is null for the others.

- `getAction()` returns an enum for that event, `GHPullRequestEventPayload.Action`, with `UNKNOWN`. `getActionName()` returns the text.
- The old values that some actions send in `changes` have getters on the payload too, such as `getOldTitle()`.

### What changed

An edit sends the values that it replaced: `"changes": {"title": {"from": "Old"}}`. 14 of the 34 events have such values.

```java
if (payload.getOldTitle() != null) {
    System.out.println(payload.getOldTitle() + " is now " + payload.getIssue().getTitle());
}
```

- The getters are on the payload, so there is no `getChanges()`. A type for each event would add 14 classes, most with one to three
  getters, and callers would check for null twice. 1.x has eight such classes with classes inside.
- One type for all events would have getters that most events never fill.
- `getOldTitle()` and `getNewTitle()` are also the names in `GHIssueRenameEvent`. `from` and `to` are GitHub's names, and 1.x had them.
- There is a getter for the new value only if the object in the payload does not have it, such as `getNewPermission()` of a member.
- Null says that the edit did not change the value, or that it was empty. GitHub sends an explicit null for the second case in a few
  places, such as the home page of a repository. A caller who needs the difference reads `getJson()`.

### Choose the type by event name

The JSON does not name its event. The name is in the `X-GitHub-Event` header:

```java
GHEventPayload payload = GHEventPayload.parse(eventName, json);
if (payload instanceof GHPullRequestEventPayload pull && pull.getAction() == GHPullRequestEventPayload.Action.OPENED) {
    ...
}
```

For an event that this version does not know, `parse` returns a plain `GHEventPayload`. It has `getEventName()`, `getActionName()`,
`getRepository()`, `getOrganization()`, `getSender()`, `getInstallation()` and `getJson()`. A new event does not break an app.

### Unknown events and own types

clearflask puts a class in our package to parse an event we lack. `github.parse` replaces that, because it accepts any type:

```java
record StarEvent(String action, String starredAt, GHRepositorySummary repository) {}

StarEvent event = github.parse(json, StarEvent.class);
```

Tested with a record in another package. Its repository has the same address as the one from `github.repository(name)`.

`parse` also reads JSON that a caller stored earlier, such as a cached `GHPullRequestSummary`.

## Package and names

Payloads stay in `org.kohsuke.github.v2`, one file for each, and their names end in `EventPayload`: `GHPushEventPayload`.

- A package of their own would make the main one 6% smaller, and a name that ends in `EventPayload` finds them as well. Payloads make API
  objects with package-private constructors, which another package could not call.
- `Payload` alone is not clear. A deployment has a payload of its own, which is not the event `deployment`.
- `Event` alone is taken: `GHIssueEvent` is an entry in the event list of an issue, and `GHPullRequestReviewEvent` is an enum.
- The common type is `GHEventPayload`, the same name as in 1.x. There, the types are nested, as in `GHEventPayload.Push`, so code that
  names an event does not compile with the wrong import.

## Generation

The types come from the same generator as the rest, from the `webhook-*` schemas:

- the payload, its action enum and its changes
- the table from event name to type
- a test for each payload that compares its fields with GitHub's schema

The mapping picks the full type only if every variant of the event has all of its fields. Otherwise it picks the summary.

These exist only for payloads and have no verbs: `GHCheckSuite`, `GHPushCommit`, `GHRepositoryDiscussion` with its category,
`GHRepositoryDiscussionComment` and `GHProjectsV2Item`.

The recorded payloads stay as tests, because GitHub's description has gaps. `push` is an example: its repository has a web address in `url`,
and `created_at` can be a number.

## From 1.x

| 1.x | 2.x |
|---|---|
| `github.parseEventPayload(reader, GHEventPayload.PullRequest.class)` | `github.parse(json, GHPullRequestEventPayload.class)` |
| `GHEventPayload.IssueComment` | `GHIssueCommentEventPayload`, and the same for each other class |
| `payload.getChanges().getTitle().getFrom()` | `payload.getOldTitle()` |
| `payload.getInstallation().getId()` | the same |
| `payload.getAction()` returns a `String` | `getActionName()`, or the enum from `getAction()` |
| A getter loads what the payload lacks | `payload.getSender().read()` |

1.x has 34 payload classes and their base class. `V2PayloadsTest` reads the 71 recorded payloads of 1.x with both APIs and compares what the
getters return.

## Signature check

GitHub signs each delivery with the webhook secret and sends the result in `X-Hub-Signature-256`. 1.x has no check, so each app
writes its own. 2.x has one:

```java
if (!GHEventPayload.isSignatureValid(secret, signatureHeader, body)) {
    return 401;
}
```

- It takes the body as `byte[]`, because the signature covers the bytes that GitHub sent. Decoding and encoding again can change them.
- It compares in constant time with `MessageDigest.isEqual`.
- A missing or malformed header gives `false`. A null or empty secret throws, because it is a configuration error.
- Its test uses the example from GitHub's documentation.

## Open questions

**Events that 1.x lacks.** 44 events have no type. A type needs only an entry in the mapping.

**Quarkus testing module.** It merges payload objects with mocks by class and `getId()`, for which it uses the public `GHObject`.
Does `GHReference` with address equality serve it, or does it need an interface with `getId()`? Ask its maintainers.
