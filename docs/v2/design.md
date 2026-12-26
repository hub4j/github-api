# github-api 2.x: API design

Status: third version, 2026-12-24, with a proof of concept. The code is on branch `v2-api-poc`. The [user guide](user-guide.md)
shows the API from the caller's side. [Webhooks](webhooks.md) have their own design.
The [critique](critique.md) and the [downstream reviews](downstream) cover the first version, commit 1907f59e1: the last section
says what changed since. This design settles #589 and replaces the "API review" step of the 2.0 plan.

## Problems in the current API

Counts are from `main` at c021b563c.

1. **Getters send requests.** 194 `get*()` methods declare `IOException`. Most of those can call GitHub, and nothing in
   the name says which. Unchecked exceptions would remove the only hint.
2. **Getters change their object.** GitHub returns fewer fields in lists than in single reads. 1.x uses one class for
   both, and a getter that needs a missing field reloads the whole object in place (`populate()`). After
   `pr.getMergeable()`, `pr.getTitle()` can return a different title.
3. **Changing an object works in several ways.** `setTitle()` sends a request and leaves the object stale.
   `set().name()` sends a request and returns a new object. `update().name().done()` sends one request for many
   values, and none if the caller forgets `done()`.
4. **Listing works in several ways.** `getPullRequests(state)`, `listIssues(state)` and `queryPullRequests().list()` do the
   same job. GitHub keeps adding filters: of its 274 paged lists, 121 take at least one and 69 take two or more.
5. **`GHRepository` is too large.** It has about 222 public methods, and about 148 start with `list`, `get`, `create`,
   `query` or `search`.

## The rules

1. **Plural nouns are collections.** `repo.pullRequests()` has `list` and `create`.
2. **Singular nouns with a key are references.** `repo.pullRequest(5)` has `read`, `readOptional`, `update` and `delete`.
3. **Nouns and getters never send a request.** Verbs do. Getters start with `get`, `is`, `has` or `can`.
4. **Objects never change.** `update`, `close` and `read` return a new object.
5. **A type has only fields that GitHub sends for it.** Partial objects have their own type.
6. **Null means that GitHub did not send the field.** An empty list means that GitHub sent an empty list.
7. **Actions return what GitHub returns**, as a type.

There is one way to do each thing. Verbs outside the five are for two cases only: `add` and `remove` change membership, such as the
labels on an issue, and named actions such as `merge` and `close` create no object.

## References

A reference holds only an address, so it needs no read:

```java
github.repository("o/r").pullRequest(5).comments().create("Thanks");   // one request
```

Data types extend their reference. The chain for pull requests is:

```text
GHPullRequestReference      address: read, update, merge, close, comments(), labels(), commits(), issue()
  GHPullRequestSummary      + the fields that lists have
    GHPullRequest           + the fields that only a single read has
```

- Actions are written once, on the reference, and work on all three.
- `summary.read()` returns the full object. `pull.read()` reads it again.
- Code that takes a `GHPullRequestSummary` accepts the full type too.

| GitHub schema | Summary | Full | Only in the full type |
|---|---|---|---|
| `pull-request-simple` | `GHPullRequestSummary` | `GHPullRequest` | mergeable, line counts, who merged it |
| `simple-user` | `GHUserSummary` | `GHUser` | name, company, counts, creation time |
| `minimal-repository`, `repository` | `GHRepositorySummary` | `GHRepository` | parent, source, subscriber count |
| `commit` | `GHCommitSummary` | `GHCommit` | line counts, files |
| `organization-simple`, `organization-full` | `GHOrganizationSummary`, not in the POC | `GHOrganization` | name, company, counts, creation time |
| `issue`, `label`, `issue-comment` | none | `GHIssue`, `GHLabel`, `GHIssueComment` | lists return every field |

GitHub has two partial repository schemas, and the summary has the fields both share. GitHub has one commit schema and does not
say that lists leave out `stats` and `files`, so we define that summary by hand.

## Options

`list`, `create`, `update` and `merge` accept a lambda or an instance:

```java
repo.pullRequests().list(q -> q.state(CLOSED));

var closed = new GHPullRequestQuery().state(CLOSED);
repo.pullRequests().list(closed);
repo.pullRequests().list(closed.andThen(q -> q.base("main")));         // closed stays as it is
```

Each method has one signature, `list(Consumer<GHPullRequestQuery>)`. An options instance is itself a `Consumer` that copies its
values. Two overloads would make `list(any())` ambiguous in Mockito, and a stub for one form would miss the other.

- **Options hold only data.** They cannot send anything, so there is no `done()` to forget.
- **Options do not know their repository.** One query works for many. `head("fix")` gets its owner when `list()` runs.
- **Each call copies the values when it starts.** The lambda runs once, before the call returns.
- **`null` is an error.** To remove a value, call `clearBody()`. Leaving a value out keeps it.
- **Required values are parameters** of `create`, so the compiler checks them.

### Page size

The page size belongs to the result: `list().pageSize(50)`. It returns a new iterable and leaves the first as it is. Of GitHub's 274
paged lists, 153 have no filter, and those need no options class. They have only `list()`.

## Organizations

`getOwner()` returns a `GHUserSummary` for users and organizations, because GitHub sends the same fields for both.
`getType()` tells them apart, and `organization()` gives the organization with that login:

- `github.user("o").repositories()` lists the public repositories.
- `github.organization("o").repositories()` also lists the private ones that the token can see, and has `create`.

A user and an organization with the same login have different addresses, so they are not equal.

## Missing and unknown values

- Records and getters use `Integer`, `Long` and `Boolean`. `if (pull.isMerged())` throws if the value is missing. A primitive
  would answer `false`.
- A missing list is null. An empty list is empty.
- Records store enums as `String`. The getter returns null for a missing value and `UNKNOWN` for one that this version does not
  know. Options refuse to send `UNKNOWN`.
- `ALL` is a state to search for, not a state an issue has, so it is only in the query's own enum.

Because every field can be missing, we need no list of the fields each GitHub Enterprise version sends.

## Equality

Two objects are equal when their address is equal: the server, the path and the key. This holds for references, summaries and full
objects, for commits in different forks, and for the same user id on two servers. GitHub ignores case in owners and repository
names, and so does the comparison.

- `sameContent(other)` compares the data, to detect changes.
- An object without an address equals only itself.
- An object read before a rename does not equal one read afterwards.
- JSON parsed without a connection belongs to no server, so it does not equal an object from GitHub.

An object's address comes from the `url` that GitHub sent, which has the current name even if the caller used an old one. A
repository uses `full_name` first, because webhook payloads put a web address in `url`.

## Issues and pull requests

`GHIssueOrPullRequest` is a public interface with the shared getters, `comments()`, `labels()` and `issue()`. `GHIssue` and
`GHPullRequestSummary` implement it. `issue()` gives the issue with the same number, where GitHub keeps labels, assignees and
comments.

It is an interface because both types already extend their own reference. Only the library implements it, so later versions can
add methods.

## Records inside

Each class wraps a record from `org.kohsuke.github.internal.records`. The record has the fields of GitHub's schema that the mapping
uses. It is `public` because Java requires that across packages, but it is not part of the API:

```java
public record PullRequestRecord(
    @JsonUnwrapped PullRequestSummaryRecord summary,
    Boolean mergeable,
    Integer additions,
    ...) {
}
```

- Jackson 2.22 maps this with no custom code. The wrapper gets the record through a constructor.
- Records stay internal because adding a field to a public record changes its constructor and breaks its patterns.
- Java 27 warns when a library changes a `final` field by reflection, and says that a later release will block it. The current
  classes depend on that for their `root` field. The new classes do not.

## Errors

- Every exception is unchecked and extends `GHException`.
- `HttpException` carries the status code. `GHNotFoundException` extends it for 404 and 410.
- `readOptional()` returns empty for those two and throws for everything else.
- A lost connection is a plain `GHException` with the `IOException` as its cause.

GitHub answers 404 for a missing object, a missing parent and a token without access. The library cannot tell them apart.

## Names

A name that is empty, `.` or `..`, or has such a part, throws before any request.

## Tests of callers

- `PagedIterable.of(items)` and public constructors for exceptions
- `options.matches(...)`, which accepts a lambda or an instance: `argThat(closed::matches)`

## How the code fits together

| Class | Job |
|---|---|
| `GHEndpoint` | One address. Sends requests, converts exceptions, compares addresses. |
| `GHReference` | Base of references and objects: equality and `toString`. |
| `GHSnapshot` | Interface of objects that have data: `sameContent`. |
| `GHPullRequests` and the like | One collection: `list` and `create`. |
| `GHOptions` | Base of all options. |
| `*Record` | The data. |

The base classes are public with package-private constructors. Public methods in hidden base classes fail under reflection.

## What the POC covers

Repository, pull request, issue, label, user, organization, commit and issue comment. It sits beside the old API in `org.kohsuke.github`.

New types whose final name is taken have a temporary `V2` suffix, such as `GHPullRequestV2`. The documents use the final names.

## Scope of 2.0

2.0 waits until every entity uses this style. A mix would break rule 3, because an old getter can still send a request. Release
candidates before that can have both.

## Generation

Every entity by hand is too much code: pull requests alone take 15 files and 1,121 lines. A generator is part of 2.0.
[Its guide](generator.md) says how to use it.

**Status, 2026-12-25:** it writes 99 files with 7,244 lines from a mapping of 1,070 lines. That is every class of this POC except the shared
base classes and `GHIssueOrPullRequest`. It also writes the native-image lists. Webhook payloads come next.

It found problems that hand-written code hid: `GHIssueStateReason` lacked `DUPLICATE`, and GitHub's description gives no format for the
avatar address of an organization.

- **Input:** a pinned copy of GitHub's OpenAPI description, and a mapping file that we write. The mapping has what the description
  does not: type names, nouns, which schemas form a summary and its full type, and names to keep from 1.x.
- **Output:** records, getters, options, enums, webhook payloads, native-image lists, and tests of fields and request parameters.
- **By hand:** `GHEndpoint`, `GHReference`, `GHOptions`, `PagedIterable`, exceptions, and methods that do more than one request or
  need a rule of their own.
- **We commit the output.** A GitHub change then arrives as a pull request with a diff that we review. Users and the build do not
  run the generator.
- **Check:** a test fails if a generated file differs from what the mapping gives.

Removing a field from the description must not remove a getter within 2.x. The build compares each release with japicmp.

## Next steps

1. **Generator:** add webhook payloads.
2. **All other entities and webhooks**, in groups small enough to review.
3. **Migration recipe.** It must flag `catch (IOException e)` and `catch (FileNotFoundException e)` blocks that still compile but
   never run. Five of the ten projects have them.

This follows rc.9, which has the package move, Java 17 and unchecked exceptions.

## Open questions

1. **Search, uploads and an address that returns a file or a directory** have no rule yet. The generator needs one for each.
2. **Must 1.x and 2.x share one connection?** Jenkins plugins pass a `GitHub` to each other.

## What changed after the critique

| Critique item | Result |
|---|---|
| 1. Names need validation | Fixed, with a test |
| 2, 4. Address needs `url`, nothing works without a read | References |
| 3. Webhooks | [Separate design](webhooks.md) |
| 5. Equality | By address, plus `sameContent` |
| 6. Missing values | Nullable types, `UNKNOWN` |
| 7. No shared type for issues and pull requests | `GHIssueOrPullRequest` |
| 8. Actions return too little | They return GitHub's answer: the comment, the labels, a merge result |
| 9. `readFull()` and `reload()` | Both are `read()` |
| 10. `github.repositories()` | Replaced by `github.repository(name)` and `github.myself().repositories()`, and `github.organization(name).repositories()` |
| 11. Tests | One signature, `matches`, `PagedIterable.of`, public constructors |
| 12. Cost per entity | One method in place of two overloads. Generation is part of 2.0 |
