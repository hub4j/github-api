# github-api 2.x user guide

The classes are in the package `org.kohsuke.github.v2`. A `GitHubBuilder` makes the connection:

```java
GitHub github = new GitHubBuilder().withOAuthToken("token").build();
```

| On `GitHubBuilder` | For |
|---|---|
| `withOAuthToken`, `withJwtToken`, `withAppInstallationToken`, `withAuthorizationProvider` | the credentials. Without any, GitHub allows few requests. |
| `withEndpoint` | a GitHub Enterprise server: `https://github.example.com/api/v3` |
| `withConnector` | another HTTP client, a proxy or a cache. The default is the HTTP client of Java. |
| `withRateLimitChecker` | a check before each request, such as `new RateLimitChecker.LiteralValue(100)` |
| `withRateLimitHandler`, `withAbuseLimitHandler` | what happens when GitHub refuses. The default waits and tries again, and `FAIL` throws. |

`GitHubBuilder.fromEnvironment()` reads `GITHUB_OAUTH`, `GITHUB_JWT` and `GITHUB_ENDPOINT`. `fromPropertyFile()` reads `oauth`, `jwt` and
`endpoint` from the file `.github` in the home directory. For the logs of the requests, set the logger `org.kohsuke.github.v2.GitHubClient` to `FINE`.

### Beside 1.x

One application can use both APIs. They share no classes, so an object of one does not fit into the other. `V1Adapters` lets both use one HTTP client and
the same credentials. Give both the same endpoint:

```java
org.kohsuke.github.connector.GitHubConnector connector = org.kohsuke.github.connector.GitHubConnector.DEFAULT;
org.kohsuke.github.authorization.AuthorizationProvider credentials =
        org.kohsuke.github.authorization.ImmutableAuthorizationProvider.fromOauthToken("token");
org.kohsuke.github.GitHub old = new org.kohsuke.github.GitHubBuilder().withConnector(connector)
        .withAuthorizationProvider(credentials)
        .build();

GitHub both = new GitHubBuilder().withEndpoint(old.getApiUrl())
        .withConnector(org.kohsuke.github.v2.compat.V1Adapters.connector(connector))
        .withAuthorizationProvider(org.kohsuke.github.v2.compat.V1Adapters.authorization(credentials))
        .build();
```

- **A 1.x `GitHub` does not give away its connector or its credentials.** If you only have the `GitHub`, ask the code that built it for them.
- **To go from an object of one API to the other, use its name or number:** `both.repository(oldRepository.getFullName())`,
  `both.repository("o/r").issue(oldIssue.getNumber())`.
- **Each API counts the rate limit by itself**, from the answers it gets.
- **Both use Jackson**, which has to be 2.19.1 or later.

Many types have the same name in both packages. Import the 2.x types by their full names, such as `import org.kohsuke.github.v2.GHIssue;`. If a
file needs both types of one name, import one and write the full name of the other in the code, as above.

## The pattern

```java
GitHub github = GitHubBuilder.fromEnvironment().build();
GHRepositoryReference repo = github.repository("hub4j/github-api");           // no request

for (GHLabel label : repo.labels().items()) {                                 // plural: items, query, create
    System.out.println(label.getName());
}
repo.labels().create("stale", c -> c.color("cccccc"));

GHLabel stale = repo.label("stale").read();                                   // singular: read, update, delete
stale = stale.update(u -> u.description("No activity for 90 days"));
stale.delete();
```

- **Plural nouns**, such as `labels()`, have `items`, `pages`, `query` and `create`.
- **Singular nouns with a key**, such as `label("stale")`, have `read`, `readOptional`, `update` and `delete`.
- **Nouns and getters never send a request.** A getter starts with `get`, `is`, `has` or `can`. Verbs do. `items`, `pages` and
  `query` send theirs when you loop. SpotBugs and Error Prone report code that ignores the result of a noun, `items`, `pages` or `query`.
- **`checkRuns()` is a noun.** It looks like the verb `check`, which asks GitHub a question, but it sends nothing.
- **A few actions have their own verb:** `merge`, `close` and `cancel`, and `add` and `remove` for the labels on an issue.

You need no read before a change. This sends one request:

```java
github.repository("hub4j/github-api").pullRequest(5).comments().create("Thanks");
```

## Lists

```java
for (GHPullRequestSummary open : repo.pullRequests().items()) {               // what GitHub lists by default
    System.out.println(open.getTitle());
}
for (GHPullRequestSummary closed : repo.pullRequests().query(q -> q.state(GHPullRequestQuery.State.CLOSED).base("main"))) {
    System.out.println(closed.getTitle());
}
```

`items()` and `query(...)` send nothing. The first request goes out when you read the first item, and each page loads when you reach it.
Errors appear there too. The Javadoc of `items()` says what GitHub leaves out, such as closed pull requests.

To stop early, use a stream:

```java
List<String> titles = repo.pullRequests()
        .query(q -> q.sort(GHPullRequestQuery.Sort.UPDATED).direction(GHDirection.DESC).pageSize(10))
        .stream()
        .limit(10)
        .map(GHPullRequestSummary::getTitle)
        .toList();
```

`toList()` loads every page. Each loop, `stream()` and `toList()` sends the requests again, so keep the list if you need it twice.

`findFirst()` sends one request, which loads up to 100 items. If you want only the first item, ask for one. If you filter the stream, keep
the default, because a page size of 1 sends one request for each item:

```java
Optional<GHPullRequestSummary> newest = repo.pullRequests().query(q -> q.pageSize(1)).stream().findFirst();
Optional<GHPullRequestSummary> urgent = repo.pullRequests()
        .items()
        .stream()
        .filter(found -> found.getTitle().startsWith("Urgent"))
        .findFirst();
```

### Pages and totals

```java
for (GHPage<GHLabel> page : repo.labels().pages()) {
    System.out.println(page.getItems().size());
}
for (GHPage<GHIssue> page : repo.issues().query(q -> q.state(GHIssueQuery.State.ALL).pageSize(50)).pages(3, 5)) {
    System.out.println(page.getItems());                                      // items 101 to 250
}
for (GHLabel label : repo.labels().pages(2, 3).items()) {
    System.out.println(label.getName());
}
GHPage<GHLabel> second = repo.labels().readPage(2);                           // one request, now
long branches = repo.branches().readTotalCount();                             // one request, now
```

- `pages(3)` starts at the third page, and `pages(3, 5)` also stops after the fifth. Pages start at 1.
- `pageSize` sets how many items each request loads, up to 100. Without it, each request loads 100.
  `github.withDefaultPageSize(50)` returns a copy with another default, and `github.withoutDefaultPageSize()` one that leaves it to GitHub.
- `readPage(2)` is empty after the last page.
- Four lists have no page numbers, because GitHub names each next page itself: `github.users()`, `github.organizations()`,
  `github.publicRepositories()` and `org.externalGroups()`. They have `items()` and `pages()`, and `pages(3)` or `readPage(2)` does not compile. The
  first three can start after an id: `github.users().query(q -> q.since(lastId))`.
- Those three list all of GitHub, so `toList()` throws. Use `github.users().items().stream().limit(100).toList()`, or stop a loop when you
  have enough.
- `repo.issues()` has no `readTotalCount()`, because GitHub never tells how many there are. Use
  `github.search().issues().query("repo:o/r is:issue is:open").readTotalCount()`. Every list with a total is a `GHCounted`.
- GitHub limits some lists, and the total stops at the limit. A pull request with 342 commits has 250 in `pull.commits()`, and the total
  is 250 too. `pull.read().getCommitsCount()` returns 342. The Javadoc of such a list names the limit.

### Reuse a query

Every method that takes a lambda also takes an instance:

```java
GHIssueQuery stale = new GHIssueQuery().labels("stale");
if (onlyMine) {
    stale.creator("octocat");
}
repo.issues().query(stale);
repo.issues().query(stale.andThen(q -> q.sort(GHIssueQuery.Sort.UPDATED)));   // stale stays as it is
```

## Summaries and full objects

GitHub sends fewer fields in lists. The type tells you what you have, and `read()` gets the rest:

```java
for (GHPullRequestSummary summary : repo.pullRequests().items()) {
    GHPullRequest pull = summary.read();                                      // one request for each pull request
    System.out.println(pull.getTitle() + " +" + pull.getAdditions());
}
```

Every object is also a reference to itself, so `summary.close()` and `summary.comments()` work without the rest.

`read()` always sends a request. If you read the same user or pull request often, keep it in a map:

```java
Map<GHUserSummary, GHUser> users = new HashMap<>();
for (GHPullRequestSummary summary : repo.pullRequests().items()) {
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

An enum getter returns `UNKNOWN` for a value that is newer than the library. The getter with `String` at the end returns the text that
GitHub sent:

```java
if (issue.getState() == GHIssueState.UNKNOWN) {
    System.out.println("New state: " + issue.getStateString());
}
```

## Changes

Objects never change. An update returns a new one:

```java
GHIssue issue = repo.issue(42).update(u -> u.title("New title").assignees("octocat"));
```

- All values in one `update` go out in one request.
- To remove a value, call its `clear` method: `u.clearBody()`. Passing `null` is an error, and the message names the
  method to call.
- An `update` that sets nothing throws an `IllegalArgumentException`, and sends no request.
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

## Waiting for GitHub

GitHub makes some things in the background: statistics, forks and reports about dependencies. The method for those sends one request,
does not wait, and returns a `GHPending`. You decide what to do with it:

```java
GHPending<List<GHContributorStats>> pending = repo.statistics().readContributors();

pending.getResult();                                          // what GitHub said so far, as an Optional. Sends nothing
pending.poll();                                               // asks once more, and does not wait
pending.await();                                              // waits for up to a minute
pending.await(Duration.ofMinutes(5));                         // waits longer
pending.await(Duration.ofMinutes(5), GHPollStrategy.backoff(Duration.ofSeconds(5), Duration.ofMinutes(1)));
java.util.concurrent.CompletableFuture.supplyAsync(pending::await);    // waits on another thread
```

- Without a strategy, the library asks after 1, 2, 4 and 8 seconds and then every 10 seconds. `attempt -> Duration.ofSeconds(3)` is a
  strategy too.
- The library sends at most one request per second, whatever the strategy or your own loop does. If GitHub asks for a longer pause, that
  counts. A `poll()` that comes too early sends nothing and returns empty.
- When the time is over, `await` asks once more if the last request was at least a second ago. If GitHub is still not ready, it throws
  `GHTimeoutException`. You can wait again with the same object.
- In tests of your own code, use `GHPending.completed(result)`.

[Notifications](guide/activity.md#notifications) use it too: the result is there when something is new. For them, `await()` has no
time limit.

## Kinds of object

| | Plural | Singular | A list has | `read` returns |
|---|---|---|---|---|
| Repository | `github.user("x").repositories()`, `github.organization("o").repositories()`, `github.myself().repositories()`, `github.publicRepositories()` for all public ones | `github.repository("o/r")` | `GHRepositorySummary` | `GHRepository` |
| Pull request | `repo.pullRequests()` | `repo.pullRequest(5)` | `GHPullRequestSummary` | `GHPullRequest` |
| Issue | `repo.issues()` | `repo.issue(5)` | `GHIssue` | `GHIssue` |
| Comment | `issue.comments()`, `pull.comments()` | `issue.comment(id)` | `GHIssueComment` | `GHIssueComment` |
| Label | `repo.labels()` | `repo.label("bug")` | `GHLabel` | `GHLabel` |
| Labels of an issue | `issue.labels()` | | `GHLabel` | |
| Commit | `repo.commits()`, `pull.commits()` | `repo.commit("main")` | `GHCommitSummary` | `GHCommit` |
| Organization | `github.organizations()` | `github.organization("o")` | `GHOrganizationSummary` | `GHOrganization` |
| User | `github.users()` | `github.user("x")`, `github.myself()` | `GHUserSummary` | `GHUser` |
| Release | `repo.releases()` | `repo.release(id)`, `repo.releaseByTag("v1")`, `repo.latestRelease()` | `GHRelease` | `GHRelease` |
| Release file | `release.assets()` | `release.asset(id)` | `GHReleaseAsset` | `GHReleaseAsset` |
| File | `repo.files()`, `repo.directory("src")` | `repo.file("pom.xml")` | `GHFileSummary` | `GHFile` |
| Branch | `repo.branches()` | `repo.branch("main")` | `GHBranch` | `GHBranch` |
| Branch protection | | `branch.protection()` | | `GHBranchProtection` |
| Timeline | `issue.timeline()`, `pull.timeline()` | | `GHTimelineItem` | |
| Workflow | `repo.workflows()` | `repo.workflow("ci.yml")`, `repo.workflow(id)` | `GHWorkflow` | `GHWorkflow` |
| Workflow run | `repo.workflowRuns()`, `workflow.runs()` | `repo.workflowRun(id)`, `run.attempt(1)` | `GHWorkflowRun` | `GHWorkflowRun`, `GHWorkflowRunAttempt` |
| Workflow job | `run.jobs()`, `attempt.jobs()` | `repo.workflowJob(id)` | `GHWorkflowJob` | `GHWorkflowJob` |

### Repositories of an organization

`github.user("o").repositories()` lists only public repositories. To include private ones, ask the organization:

```java
github.organization("o").repositories().query(q -> q.type(GHOrganizationRepositoryQuery.Type.PRIVATE));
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
repo.issues().query(q -> q.labels("bug")).stream().filter(issue -> !issue.isPullRequest()).forEach(System.out::println);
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
repo.commits().query(q -> q.from("main").path("pom.xml"));
GHCommit commit = repo.commit("main").read();
System.out.println(commit.getAuthorName() + " changed " + commit.getFiles().size() + " files");
```

`getAuthor()` returns the GitHub account, or null if the email address matches none. `getAuthorName()` comes from Git.

### Files

```java
GHFile file = repo.file("docs/index.md").at("main").read();
String text = new String(file.getContent(), StandardCharsets.UTF_8);
GHFileChange change = file.update("Fix a typo", text.replace("teh", "the").getBytes(StandardCharsets.UTF_8));
System.out.println(change.getCommitSha());

repo.directory("docs").at("main").create("new.md", "Add a page", new byte[0]);
for (GHFileSummary entry : repo.directory("docs").at("main").items()) {
    System.out.println(entry.getType() + " " + entry.getPath());
}
```

- `at` takes a branch, a tag or a commit. Without it, GitHub uses the default branch. To change a file, use a branch.
- To change or delete a file, read or list it first. GitHub refuses the change if someone else changed the file in between.
- `getContent()` returns null for a file above 1 MB. Use `readRaw` for those.

### Bytes

`readRaw` passes the stream to your function and closes it afterwards:

```java
Path target = Path.of("index.md");
long size = repo.file("docs/index.md").at("main").readRaw(in -> Files.copy(in, target));
```

It works for files, release files and logs.

### Releases

```java
GHRelease release = repo.releases().create("v1.0", c -> c.name("1.0").draft(true));
try (InputStream jar = Files.newInputStream(Path.of("app.jar"))) {
    release.assets().create("app.jar", "application/java-archive", jar);
}
release.update(u -> u.draft(false));
```

`repo.latestRelease().readOptional()` is empty if the repository has no release.

### Workflows

```java
GHWorkflowDispatch started = repo.workflow("ci.yml").dispatch("main", d -> d.input("level", "debug")).orElseThrow();
GHWorkflowRun run = repo.workflowRun(started.getRunId()).read();
if (run.getStatus() != GHRunStatus.COMPLETED) {
    run.cancel();                                                             // returns before the run stops
}
long failed = repo.workflowRuns().query(q -> q.status(GHWorkflowRunQuery.Status.FAILURE)).readTotalCount();
```

- `dispatch` returns an empty `Optional` on GitHub Enterprise servers that do not say which run they started.
- `run.rerun()` starts a new attempt. `run.read()` gives the latest one, and `run.attempt(1).read()` an earlier one.

### Branch protection

`replace` sets everything at once, and **turns off what you leave out**:

```java
GHBranchProtectionReference protection = repo.branch("main").protection();
protection.replace(p -> p.enforceAdmins(true)
        .requiredReviews(r -> r.requiredApprovals(1))
        .requiredStatusChecks(c -> c.strict(true).check("build").check("site")));
```

To change one setting, start with the ones that the branch has:

```java
GHBranchProtection now = repo.branch("main").protection().read();
now.replace(now.toOptions().allowDeletions(true));
```

Reviews and checks also have an `update`, which keeps what you leave out:

```java
repo.branch("main").protection().requiredReviews().update(r -> r.requiredApprovals(2));
```

- `readOptional()` is empty if nobody protected the branch. Rulesets are not part of it.
- `check("build")` lets GitHub choose the app that has to report the check. `check("build", -1)` accepts any app.

### Timelines

The items of a timeline have different types:

```java
for (GHTimelineItem item : repo.issue(42).timeline().items()) {
    if (item instanceof GHTimelineComment comment) {
        System.out.println(comment.getComment().getBody());
    } else if (item instanceof GHTimelineLabelChange change) {
        System.out.println(change.getEvent() + " " + change.getLabelName());
    } else if (item instanceof GHTimelineEvent event) {
        System.out.println(event.getEvent() + " at " + event.getCreatedAt());
    }
}
```

Test for `GHTimelineEvent` last, because other types extend it. A kind that the library does not know has this type.

### Collaborators

```java
Optional<GHRepositoryInvitation> invitation = repo.collaborators().add("octocat", c -> c.permission("triage"));
boolean member = repo.collaborator("octocat").check();
String role = repo.collaborator("octocat").readPermission().getRoleName();
repo.collaborators().remove("octocat");
```

- `add` returns an empty `Optional` if the user needs no invitation, for example because they have access already.
- `remove` also cancels an invitation. `repo.invitations().items()` gives the ones that wait for an answer.

### Search

```java
for (GHIssue found : github.search().issues().query("repo:hub4j/github-api is:open label:bug")) {
    System.out.println(found.getNumber() + " " + found.getTitle());
}
for (GHCodeSearchResult found : github.search().code().query("PagedIterable repo:hub4j/github-api")) {
    System.out.println(found.getFile().getPath());
}
```

GitHub returns at most 1,000 results, and leaves some out if the search takes too long. To see that, look at the pages:

```java
for (GHSearchPage<GHIssue> page : github.search().issues().query("is:open label:bug").pages()) {
    if (page.isIncomplete() || page.getTotalCount() > 1000) {
        System.out.println("Use terms that match less");
    }
}
```

### Webhooks

`eventName` is the `X-GitHub-Event` header, and `body` has the bytes that arrived:

```java
if (!GHEventPayload.isSignatureValid(secret, signatureHeader, body)) {
    throw new SecurityException("Not from GitHub");
}
GHEventPayload payload = GHEventPayload.parse(eventName, new String(body, StandardCharsets.UTF_8));
if (payload instanceof GHPullRequestReviewCommentEventPayload review
        && review.getAction() == GHPullRequestReviewCommentEventPayload.Action.CREATED) {
    System.out.println(review.getComment().getBody());
}
```

The objects in it have no connection, because you need the id of the installation to create a client. Then bind the payload to the client:

```java
long installation = payload.getInstallation().getId();
payload.bind(github).getRepository().issue(42).comments().create("Thanks");
```

- An event that the library does not know is a plain `GHEventPayload`. `getJson()` has everything.
- The [guide to webhooks](guide/payloads.md) has old values, short objects and the changes since 1.x.
- `github.parse(json, type)` reads a payload with a client that you have already. It also reads your own types.

## Store objects as JSON

Use the mapper of the library, in both directions. It writes the names that GitHub uses, such as `node_id`. An `ObjectMapper` of your own writes
`nodeId`, which the library does not read back.

```java
String json = GitHub.getMappingObjectWriter(ObjectWriter.class).writeValueAsString(issue);
GHIssue stored = GitHub.getMappingObjectReader(ObjectReader.class).forType(GHIssue.class).readValue(json); // has no connection
GHIssue connected = github.parse(json, GHIssue.class);
```

## Equality

`equals` is strict: two objects are equal when they have the same address and the same data. A summary is never equal to its full object,
and a reference is never equal to the object read from it. To compare only the
addresses, use `isAddressEqual`:

```java
GHPullRequest before = repo.pullRequest(5).read();
GHPullRequest after = before.read();
boolean unchanged = before.equals(after);                          // true: the same address and the same data
boolean sameAddress = repo.pullRequest(5).isAddressEqual(before);  // true: the same pull request
```

After a rename, the old object and the new one are not equal, because their values differ.

`repo.latestRelease()` and `repo.workflow("ci.yml")` do not have the same address as what `read()` returns for them, because GitHub
sends the address with the id.

`equals` compares everything the library reads. A new version of the library can read more fields, and then two objects can be equal
in one version and not in another.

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
when(pulls.query(argThat(closed::matches))).thenReturn(CountedQuery.of(List.of(pull)));
when(label.read()).thenThrow(new GHNotFoundException("no such label"));
```

`query(any())` compiles and matches both forms. The type of the result depends on what GitHub offers for the list: `CountedQuery` has a total,
`NumberedQuery` has page numbers, and `PagedQuery` has neither. Each has `of(items)`.

## From 1.x to 2.x

**Check every `catch (IOException e)`.** 2.x does not throw it. If the `try` block has other code that declares it, the old block
still compiles and never runs. The same is true for `catch (FileNotFoundException e)`.

| 1.x | 2.x |
|---|---|
| `GitHub.connect()` | `GitHubBuilder.fromEnvironment().build()`, or `fromPropertyFile()` |
| `org.kohsuke.github.GitHubBuilder` | `org.kohsuke.github.v2.GitHubBuilder`. `build()` declares no exception. |
| `github.getRepository("o/r")` | `github.repository("o/r")`, and `.read()` if you need its data |
| `github.getUser("x")` | `github.user("x").read()` |
| `repo.getPullRequest(5)` | `repo.pullRequest(5).read()` |
| `repo.getPullRequests(OPEN)`, `repo.queryPullRequests()...list()` | `repo.pullRequests().items()`, `repo.pullRequests().query(...)` |
| `repo.createPullRequest(title, head, base, body)` | `repo.pullRequests().create(title, head, base, c -> c.body(body))` |
| `repo.createIssue(title).body(body).create()` | `repo.issues().create(title, c -> c.body(body))` |
| `issue.comment("x")` | `issue.comments().create("x")` |
| `issue.addLabels("x")` | `issue.labels().add("x")` |
| `issue.setTitle("x")` | `issue = issue.update(u -> u.title("x"))` |
| `label.update().name("x").done()` | `label = label.update(u -> u.name("x"))` |
| `pr.refresh()` | `pr = pr.read()` |
| `pr.getMergeable()` on a listed pull request | `pr.read().isMergeable()` |
| `repo.getCommit(sha)`, `repo.queryCommits()...list()` | `repo.commit(sha).read()`, `repo.commits().query(...)` |
| `repo.getFileContent("a", "main")` | `repo.file("a").at("main").read()` |
| `repo.getDirectoryContent("src")` | `repo.directory("src").items()` |
| `content.read()` | `file.getContent()`, or `file.readRaw(...)` |
| `repo.getLatestRelease()` | `repo.latestRelease().readOptional()` |
| `release.uploadAsset(name, stream, type)` | `release.assets().create(name, type, stream)` |
| `branch.enableProtection()...enable()` | `repo.branch("main").protection().replace(p -> ...)` |
| `issue.listEvents()` | `issue.events().items()`. `issue.timeline().items()` has the comments and the commits too. |
| `run.downloadLogs(...)` | `run.logs().readRaw(...)` |
| `issue.getRepository()`, `comment.getParent()` | `issue.repository()`, `comment.issue()`. They send nothing. |
| `commit.listFiles()` | `repo.commit(sha).files().items()`. `getFiles()` has the first 300. |
| `e.getResponseHeaderFields()` on an exception | `e.getResponseHeaders()` on `HttpException` |
| a call that returned `null` for a missing object | `readOptional()` |
| `catch (IOException e)` | `catch (GHException e)` |
| `catch (GHFileNotFoundException e)` | `catch (GHNotFoundException e)` |

If `body` can be null, leave it out: `if (body != null) c.body(body);`.
