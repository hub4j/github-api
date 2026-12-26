# github-api 2.x user guide

This guide uses the final 2.x names. In the proof of concept, add `V2` to `GHRepository`, `GHPullRequest`, `GHIssue`,
`GHIssueComment`, `GHIssueState`, `GHLabel`, `GHUser`, `GHCommit`, `PagedIterable` and `HttpException`.

## The pattern

```java
GitHub github = GitHub.connect();
GHRepositoryReference repo = github.repository("hub4j/github-api");           // no request

for (GHLabel label : repo.labels().list()) {                                  // plural: list and create
    System.out.println(label.getName());
}
repo.labels().create("stale", c -> c.color("cccccc"));

GHLabel stale = repo.label("stale").read();                                   // singular: read, update, delete
stale = stale.update(u -> u.description("No activity for 90 days"));
stale.delete();
```

- **Plural nouns**, such as `labels()`, have `list` and `create`.
- **Singular nouns with a key**, such as `label("stale")`, have `read`, `readOptional`, `update` and `delete`.
- **Nouns, `get...()` and `is...()` never send a request.** Verbs do.
- **A few actions have their own verb:** `merge` and `close`, and `add` and `remove` for the labels on an issue.

You need no read before a change. This sends one request:

```java
github.repository("hub4j/github-api").pullRequest(5).comments().create("Thanks");
```

## Lists

```java
repo.pullRequests().list();                                                   // open pull requests
repo.pullRequests().list(q -> q.state(GHPullRequestQuery.State.CLOSED).base("main"));
```

`list` sends its first request when you read the first item, and loads one page at a time. Errors appear there too. To stop
early, use a stream:

```java
List<String> titles = repo.pullRequests()
        .list(q -> q.sort(GHPullRequestQuery.Sort.UPDATED).direction(GHDirection.DESC))
        .pageSize(10)
        .stream()
        .limit(10)
        .map(GHPullRequestSummary::getTitle)
        .toList();
```

`pageSize` sets how many items each request asks for, up to 100. `toList()` loads every page. Each loop, `stream()` and `toList()` sends the requests again, so keep the list if you need it
twice.

### Reuse a query

Every method that takes a lambda also takes an instance:

```java
GHIssueQuery stale = new GHIssueQuery().labels("stale");
if (onlyMine) {
    stale.creator("octocat");
}
repo.issues().list(stale);
repo.issues().list(stale.andThen(q -> q.sort(GHIssueQuery.Sort.UPDATED)));    // stale stays as it is
```

## Summaries and full objects

GitHub sends fewer fields in lists. The type tells you what you have, and `read()` gets the rest:

```java
for (GHPullRequestSummary summary : repo.pullRequests().list()) {
    GHPullRequest pull = summary.read();                                      // one request for each pull request
    System.out.println(pull.getTitle() + " +" + pull.getAdditions());
}
```

Every object is also a reference to itself, so `summary.close()` and `summary.comments()` work without the rest.

`read()` always sends a request. If you read the same user or pull request often, keep it in a map:

```java
Map<GHUserSummary, GHUser> users = new HashMap<>();
for (GHPullRequestSummary summary : repo.pullRequests().list()) {
    GHUser author = users.computeIfAbsent(summary.getUser(), GHUserReference::read);
    System.out.println(author.getCompany());
}
```

## Missing values

A getter returns `null` when GitHub did not send the field. A list getter returns an empty list when GitHub sent an empty
list, and `null` only when GitHub left it out.

```java
if (Boolean.TRUE.equals(summary.isDraft())) {
    return;
}
```

`if (summary.isDraft())` also works, and throws a `NullPointerException` if the value is missing. GitHub always sends the
fields of a normal read. Test data and old servers may not.

An enum getter returns `UNKNOWN` for a value that is newer than the library.

## Changes

Objects never change. An update returns a new one:

```java
GHIssue issue = repo.issue(42).update(u -> u.title("New title").assignees("octocat"));
```

- All values in one `update` go out in one request.
- To remove a value, call its `clear` method: `u.clearBody()`. Passing `null` is an error.
- `labels(...)` in an update replaces all labels. To add one, call `issue.labels().add("bug")`.

To see changes that others made, read again:

```java
GHPullRequest pull = repo.pullRequest(5).read();
while (pull.isMergeable() == null) {                                          // GitHub is still working it out
    Thread.sleep(1000);
    pull = pull.read();
}
```

## Missing objects

```java
GHLabel label = repo.label("stale").readOptional().orElseGet(() -> repo.labels().create("stale"));
```

`read()` throws `GHNotFoundException` when GitHub finds nothing, and `readOptional()` returns empty. Any other error throws from
both. GitHub also answers "not found" when the repository is missing or your token cannot see it.

## Kinds of object

| | Plural | Singular | `list` returns | `read` returns |
|---|---|---|---|---|
| Repository | `github.user("x").repositories()`, `github.organization("o").repositories()`, `github.myself().repositories()` | `github.repository("o/r")` | `GHRepositorySummary` | `GHRepository` |
| Pull request | `repo.pullRequests()` | `repo.pullRequest(5)` | `GHPullRequestSummary` | `GHPullRequest` |
| Issue | `repo.issues()` | `repo.issue(5)` | `GHIssue` | `GHIssue` |
| Comment | `issue.comments()`, `pull.comments()` | `issue.comment(id)` | `GHIssueComment` | `GHIssueComment` |
| Label | `repo.labels()` | `repo.label("bug")` | `GHLabel` | `GHLabel` |
| Labels of an issue | `issue.labels()` | | `GHLabel` | |
| Commit | `repo.commits()`, `pull.commits()` | `repo.commit("main")` | `GHCommitSummary` | `GHCommit` |
| Organization | | `github.organization("o")` | | `GHOrganization` |
| User | | `github.user("x")`, `github.myself()` | | `GHUser` |

### Repositories of an organization

`github.user("o").repositories()` lists only public repositories. To include private ones, ask the organization:

```java
github.organization("o").repositories().list(q -> q.type(GHOrganizationRepositoryQuery.Type.PRIVATE));
```

### Pull requests

```java
GHPullRequest pull = repo.pullRequests().create("Fix typo", "my-branch", "main", c -> c.body("See #42").draft(true));
pull.labels().add("documentation");
String head = pull.getHead().getSha();
pull.merge(m -> m.method(GHMergeMethod.SQUASH).expectedHeadSha(head));
```

GitHub keeps assignees on the issue with the same number: `pull.issue().update(u -> u.assignees("octocat"))`.

### Issues

GitHub includes pull requests in lists of issues. Skip them with `isPullRequest()`:

```java
repo.issues().list(q -> q.labels("bug")).stream().filter(issue -> !issue.isPullRequest()).forEach(System.out::println);
```

`GHIssueOrPullRequest` is the common type of both:

```java
class Titles {
    void addPrefix(GHIssueOrPullRequest item, String prefix) {
        item.issue().update(u -> u.title(prefix + item.getTitle()));
    }
}
```

### Commits

```java
repo.commits().list(q -> q.from("main").path("pom.xml"));
GHCommit commit = repo.commit("main").read();
System.out.println(commit.getAuthorName() + " changed " + commit.getFiles().size() + " files");
```

`getAuthor()` returns the GitHub account, or null if the email address matches none. `getAuthorName()` comes from Git.

## Equality

Two objects are equal when they have the same address on the same server. A summary equals its full object, and an object equals
its updated copy. To detect changes, use `sameContent`:

```java
GHPullRequest before = repo.pullRequest(5).read();
GHPullRequest after = before.read();
boolean same = before.equals(after);                                          // true: the same pull request
boolean unchanged = before.sameContent(after);
```

After a rename, the old object and the new one are not equal.

`sameContent` compares everything the library reads. A new version of the library can read more fields.

## Errors

Exceptions are unchecked:

```java
try {
    repo.label("stale").delete();
} catch (GHNotFoundException e) {
    System.out.println("Already gone");
} catch (HttpException e) {
    System.out.println("GitHub answered " + e.getStatusCode());
}
```

All of them extend `GHException`. A lost connection is a `GHException` whose cause is an `IOException`.

## Tests

Options compare by value, and `matches` accepts a lambda or an instance. With Mockito:

```text
GHPullRequestQuery closed = new GHPullRequestQuery().state(CLOSED);
when(pulls.list(argThat(closed::matches))).thenReturn(PagedIterable.of(List.of(pull)));
when(label.read()).thenThrow(new GHNotFoundException("no such label"));
```

`list(any())` compiles and matches both forms.

## From 1.x to 2.x

**Check every `catch (IOException e)`.** 2.x does not throw it. If the `try` block has other code that declares it, the old block
still compiles and never runs. The same is true for `catch (FileNotFoundException e)`.

| 1.x | 2.x |
|---|---|
| `github.getRepository("o/r")` | `github.repository("o/r")`, and `.read()` if you need its data |
| `github.getUser("x")` | `github.user("x").read()` |
| `repo.getPullRequest(5)` | `repo.pullRequest(5).read()` |
| `repo.getPullRequests(OPEN)`, `repo.queryPullRequests()...list()` | `repo.pullRequests().list(...)` |
| `repo.createPullRequest(title, head, base, body)` | `repo.pullRequests().create(title, head, base, c -> c.body(body))` |
| `repo.createIssue(title).body(body).create()` | `repo.issues().create(title, c -> c.body(body))` |
| `issue.comment("x")` | `issue.comments().create("x")` |
| `issue.addLabels("x")` | `issue.labels().add("x")` |
| `issue.setTitle("x")` | `issue = issue.update(u -> u.title("x"))` |
| `label.update().name("x").done()` | `label = label.update(u -> u.name("x"))` |
| `pr.refresh()` | `pr = pr.read()` |
| `pr.getMergeable()` on a listed pull request | `pr.read().isMergeable()` |
| `repo.getCommit(sha)`, `repo.queryCommits()...list()` | `repo.commit(sha).read()`, `repo.commits().list(...)` |
| a call that returned `null` for a missing object | `readOptional()` |
| `catch (IOException e)` | `catch (GHException e)` |
| `catch (GHFileNotFoundException e)` | `catch (GHNotFoundException e)` |

If `body` can be null, leave it out: `if (body != null) c.body(body);`.
