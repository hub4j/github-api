# Downstream review: Jenkins

How three Jenkins projects use github-api 1.x, and what their code becomes with the [2.x design](../design.md).

Code samples use the final 2.x names. "Not in POC" marks an API that we made up by following the design's rules.

## Projects and usage counts

| Project | Commit read | Files that use the library (main / test) | Library calls (main / test) | Different methods |
|---|---|---|---|---|
| jenkinsci/github-branch-source-plugin ("GBS") | `c6908ea5342d`, 2026-12-23 | 26 / 13 | 560 / 161 | 171 |
| jenkinsci/github-plugin | `69196d6e0089`, 2026-12-04 | 27 / 17 | 54 / 30 | 39 |
| jenkins-infra/plugin-modernizer-tool ("modernizer") | `2f81e9c52641`, 2026-12-24 | 4 / 3 | 135 / 245 | 61 |

**How we counted.** A small program ran `javac`'s type analysis over each source tree and counted each method call whose
declaring class is in `org.kohsuke.github`. The classpath held github-api 1.325 for the two plugins and 2.0-rc.7 for the
modernizer, but no Jenkins jars. Calls whose receiver type depends on a Jenkins class are missed, so the counts are lower
bounds. A `grep` for the package name gives the same file counts.

Most used methods (main / test):

| GBS | github-plugin | modernizer |
|---|---|---|
| `GHRepository.getName` 74/3 | `GHRepository.hasAdminAccess` 1/11 | `GHMyself.getRepository` 0/20 |
| `GitHub.getRateLimit` 3/24 | `GitHub.getRepository` 1/7 | `GitHub.getMyself` 1/18 |
| `GHPullRequest.getHead` 17/2 | `GHRepository.getHtmlUrl` 6/0 | `GHRepository.getFullName` 11/7 |
| `GitHub.getRepository` 11/7 | `GHRepository.getName` 2/3 | `GitHub.getRepository` 4/14 |
| `GHPullRequest.getNumber` 13/4 | `GHRepository.getHooks` 1/3 | `GHPullRequest.getHtmlUrl` 11/5 |
| `GHCommitPointer.getRepository` 10/4 | `GHHook.getEvents`, `getName`, `getConfig` 2/1 each | `GHPullRequestQueryBuilder.list` 4/12 |

github-plugin makes few calls, but its extension points expose the types. It names `GHEvent` 37 times in main code and
`GHRepository` 38 times.

### Unusual uses

| Use | Where |
|---|---|
| Catches `java.io.FileNotFoundException` for a 404 | GBS: 25 places in 7 files |
| Expects `null` for a missing repository | GBS `GitHubSCMFileSystem:273`, `GitHubSCMNavigator:1399`, `:1461`, `:1532`; modernizer `GHService:408`, `:434` |
| Relies on `getMergeable()` reloading the object in place | GBS `GitHubSCMSource:1774` |
| Relies on `getName()` and `getEmail()` loading a listed user | GBS `GitHubSCMSource:2585` |
| Subclasses a data class: `new GHUser() {...}` | modernizer `GHService:887` |
| Subclasses `GitHub.DependentAuthorizationProvider`, `RateLimitChecker`, `RateLimitHandler` | GBS `GitHubAppCredentials`, `ApiRateLimitChecker`, `Connector`; github-plugin `GitHubLoginFunction` |
| Looks for Jackson's `JsonMappingException` as a cause, to tell a file from a directory | GBS `GitHubSCMFile:112` |
| Passes its own `OkHttpClient` with cache and proxy | both plugins |
| Parses webhooks with `GitHub.offline()` | GBS (3), github-plugin (2) |
| Mocks library classes with Mockito | modernizer: about 140 mocks in `GHServiceTest`; GBS: about 35 mocks and spies; github-plugin: `GHHook`, `GHRepository` |
| Serves recorded JSON with WireMock | GBS: 17 test files, 152 JSON files |
| Creates library exceptions in tests | GBS (4 `GHFileNotFoundException`, 4 `GHException`), modernizer (2) |
| Uses `GitHub` as a map key | GBS `Connector` (`reverseLookup`, `checked`) |
| `java.net.URL` in own fields and signatures | GBS `resolvedRepositoryUrl`, github-plugin `WebhookManager` |

We found no library data object in saved Jenkins configuration. The fields that hold them in GBS are `transient`.

## Before and after

### 1. Waiting for the merge commit (GBS)

`GitHubSCMSource.java:1774`, called from `:1270`. The method returns nothing. It works because `getMergeable()` reloads `pr`
in place while the value is null. An anonymous class and `MergabilityWitness` later read the same `pr`.

```text
private static void ensureDetailedGHPullRequest(GHPullRequest pr, TaskListener listener, ...) {
    int retryCountdown = mergeableStatusRetries;
    while (pr.getMergeable() == null && retryCountdown > 1) {
        listener.getLogger().format("Waiting ... %d more times...%n", pr.getNumber(), --retryCountdown);
        Thread.sleep(1000);
    }
}
```

2.x (compiled):

```java
class MergeCheck {
    static GHPullRequest readWhenChecked(GHPullRequestSummary listed, int retries) throws InterruptedException {
        GHPullRequest pr = listed instanceof GHPullRequest full ? full : listed.readFull();
        while (pr.getMergeable() == null && retries > 1) {
            System.out.printf("Waiting for pull request %d, %d more times%n", pr.getNumber(), --retries);
            Thread.sleep(1000);
            pr = pr.reload();
        }
        return pr;
    }
}
```

- **Better:** the signature shows that there is a new object, and the loop shows its request.
- **Trap 1:** a caller that ignores the returned object sees the old value. `reload()` without assignment compiles.
- **Trap 2:** `pr = pr.reload()` stops `pr` from being effectively final. The caller has an anonymous class that captures `pr`,
  so it needs a second variable. A lambda gives the same compiler error (checked).
- **Trap 3:** a `GHPullRequestSummary` may already be a full object: GBS reads one pull request by number or lists many, and
  passes both on. `readFull()` on a full object sends a second request, so the `instanceof` is needed.
- `MergabilityWitness` calls `getMergeable()` for the HEAD strategy too. Today that costs a hidden request for each pull request, to
  write one log line. In 2.x a summary has no `getMergeable()`, so the author must choose.
- The next step needs `getMergeCommitSha()`. **The POC has it on neither type.**

### 2. Contributor names (GBS)

`GitHubSCMSource.java:2569`. The plugin keeps its own map of "populated" users.

```text
user = pr.getUser();
String login = user.getLogin();
if (users.containsKey(login)) {
    user = users.get(login);
}
contributor = new ContributorMetadataAction(login, user.getName(), user.getEmail());
users.put(login, user);
```

2.x (compiled):

```java
Map<Long, GHUser> users = new HashMap<>();
for (GHPullRequestSummary pr : repo.pullRequests().list()) {
    GHUserSummary author = pr.getUser();
    if (author == null) {
        continue;   // the account was deleted
    }
    GHUser user = users.computeIfAbsent(author.getId(), id -> author.readFull());
    System.out.println(author.getLogin() + " " + user.getName() + " " + user.getEmail());
}
```

This is clearly better: the request is visible, and the unchecked exception lets `computeIfAbsent` work. One thing is lost: a
1.x `GitHub` object remembers users and organizations by login. In 2.x `github.users().read(login)` always sends a request,
and the design does not say so.

### 3. A repository without tags (GBS)

`GitHubSCMSource.java:2703-2770`. The plugin wraps the iterator in 65 lines, because a 404 could arrive as an `Error`, a
`GHException` or a `FileNotFoundException`. Trimmed:

```text
public boolean hasNext() {
    try {
        return iterator.hasNext();
    } catch (Error e) {
        if (e.getCause() instanceof GHFileNotFoundException) return false;
        throw e;
    } catch (GHException e) {
        if (hadAtLeastOne) throw e;
        try {
            hasNone = hasNone || repo.getRefs("tags").length == 0;   // ask again to learn what went wrong
            if (hasNone) return false;
            throw e;
        } catch (FileNotFoundException e1) {
            return false;
        } ...
```

2.x (`refs()` is not in POC):

```text
try {
    return repo.refs().list("tags").toList();
} catch (GHNotFoundException e) {
    return List.of();
}
```

This is the best result in the review: a list throws the same exception as a read. Two open points:

- `toList()` loads every page. Today's code is lazy and stops when the scan has what it needs. A lazy version still needs a
  wrapper around `hasNext()`.
- `"tags"` is part of the address, not a query parameter. The design says only that *creation* takes required values as parameters.
  It should say the same for `list`.

### 4. File or directory? (GBS)

`GitHubSCMFile.java:105`. GitHub answers one address with an object for a file and an array for a directory.

```text
try {
    metadata = repo.getFileContent(getPath(), ref);
    info = TypeInfo.NON_DIRECTORY_CONFIRMED;
} catch (IOException e) {
    if (e.getCause() instanceof JsonMappingException
            || e.getCause() != null && e.getCause().getCause() instanceof JsonMappingException) {
        metadata = repo.getDirectoryContent(getPath(), ref);
        info = TypeInfo.DIRECTORY_CONFIRMED;
    } else {
        throw e;
    }
}
```

**The design has no answer.** Following its rules (not in POC):

```text
repo.contents().read(path, q -> q.ref(ref));   // a file. What happens for a directory?
repo.contents().list(path, q -> q.ref(ref));   // a directory. What happens for a file?
```

- `read` would take options here. The design gives options only to `list`, `create`, `update` and `merge`.
- The check must keep working without Jackson, because 2.x hides Jackson's types. The conversion also adds one cause level, so today's
  check, which looks one and two levels down, could fail without an error. The library should throw its own exception, or offer one read
  that returns either kind.

### 5. Webhook and scan share a constructor (GBS)

`PullRequestSCMHead.java:93` takes a pull request from a scan or from a webhook payload.

```text
PullRequestSCMHead(GHPullRequest pr, String name, boolean merge) {
    this.number = pr.getNumber();
    GHRepository repository = pr.getHead().getRepository(); // may be null for deleted forks
    this.sourceOwner = repository == null ? null : repository.getOwnerName();
    try {
        this.sourceAuthorLogin = pr.getUser() == null ? null : pr.getUser().getLogin();
    } catch (IOException e) {
        this.sourceAuthorLogin = null; // Fail closed
    }
    if (repository != null && repository.getId() == pr.getRepository().getId()) { ... }
}
```

2.x (compiled):

```java
record Source(int number, String owner, String branch, String author, boolean fork) {
    static Source of(GHPullRequestSummary pr) {
        GHRepositorySummary head = pr.getHead().getRepository();   // null if the fork was deleted
        return new Source(pr.getNumber(),
                head == null ? null : head.getOwner().getLogin(),
                pr.getHead().getRef(),
                pr.getUser() == null ? null : pr.getUser().getLogin(),
                !pr.getBase().getRepository().equals(head));
    }
}
System.out.println(Source.of(repo.pullRequests().read(5)));
```

The summary type fits both sources, and the `catch` goes away because no getter sends a request. Open points:

- **Payload types are undecided.** `payload.getPullRequest()` should probably be a `GHPullRequest`: a payload has the full fields.
  `payload.getRepository()` is harder, because payloads differ (see problem 5).
- `GitHub.offline()` objects behave differently. In 1.x a getter that cannot load returns what it has. In the POC `readFull()` throws
  `GHException: Offline` (checked). The guide should say it.
- `PullRequestGHEventSubscriber:278` calls `getHead().getUser()`, which works when the fork is deleted. The POC's `GHPullRequestBranch`
  has no `getUser()`.

### 6. Forks, the bot user and updates (modernizer)

`GHService.java:408`, `:1038`, `:887`.

```text
private boolean isRepositoryForked(GHOrganization organization, String repoName) throws IOException {
    return organization.getRepository(repoName) != null;       // null means 404
}
...
pr.setTitle(prTitle);                                          // two requests
pr.setBody(prBody);
...
return new GHUser() {                                          // GitHub Actions token: getMyself() is not allowed
    @Override public String getLogin() { return "github-actions[bot]"; }
    @Override public String getType() { return "Bot"; }
    @Override public String getEmail() { return "41898282+github-actions[bot]@users.noreply.github.com"; }
};
```

2.x (compiled):

```java
class Forks {
    static Optional<GHRepository> find(GitHub github, String fullName) {
        try {
            return Optional.of(github.repositories().read(fullName));
        } catch (GHNotFoundException e) {
            return Optional.empty();
        }
    }
}
boolean forked = Forks.find(github, "my-org/my-plugin").isPresent();

var open = new GHPullRequestQuery().state(GHIssueState.OPEN).head("my-org:my-branch").base("main");
Optional<GHPullRequestSummary> existing = repo.pullRequests().list(open).stream().findFirst();
existing.ifPresent(pr -> pr.update(u -> u.title("New title").body("New body")));
```

- The update is better: one request, and the listed object is enough.
- `isForked` is worse. A plain rename to `read(...) != null` compiles, and the first missing fork ends the run with an exception.
  Every project will write its own `find`.
- The bot user cannot be written at all: the constructors are package-private. The modernizer needs its own type for "who am I",
  such as `record Account(String login, String type, String email)`. That is a better design, but `getCurrentUser()` is public and
  returns `GHUser`.

### 7. Tests with mocks (modernizer)

`GHServiceTest.java:1155`. Each builder step has its own stub.

```text
GHPullRequestQueryBuilder prQuery = Mockito.mock(GHPullRequestQueryBuilder.class);
GHPullRequestQueryBuilder prQueryWithFilter = Mockito.mock(GHPullRequestQueryBuilder.class);
doReturn(prQuery).when(repository).queryPullRequests();
doReturn(prQuery).when(prQuery).state(eq(GHIssueState.OPEN));
doReturn(prQueryWithFilter).when(prQuery).head(any());
doReturn(prQueryWithFilter).when(prQueryWithFilter).base(any());
doReturn(emptyIterable).when(prQueryWithFilter).list();
doReturn(prQueryList).when(prQuery).list();
doReturn(List.of(toDeletePr)).when(prQueryList).toList();
doReturn(pr).when(repository)
        .createPullRequest(anyString(), anyString(), any(), anyString(), eq(true), eq(false));
```

2.x (compiled and run on its own, with Mockito 5.25):

```text
GHPullRequests pulls = mock(GHPullRequests.class);
when(repository.pullRequests()).thenReturn(pulls);
when(pulls.list(new GHPullRequestQuery().state(OPEN))).thenReturn(open);
when(pulls.list(new GHPullRequestQuery().state(OPEN).head("test:b").base("main"))).thenReturn(empty);
when(pulls.create("Title", "test:b", "main", new GHPullRequestCreateOptions().body("Body").draft(false)))
        .thenReturn(pr);
```

This is shorter and checks real values, **but only if the production code passes instances.** If it uses the lambda form that the guide
puts first, the same stubs return `null`. See problem 3.

### 8. The event extension point (github-plugin)

`GHEventsSubscriber.java:115`. Other plugins, GBS among them, extend this class.

```text
public abstract class GHEventsSubscriber implements ExtensionPoint {
    protected abstract Set<GHEvent> events();
    protected void onEvent(GHSubscriberEvent event) { ... }   // event.getGHEvent() returns GHEvent
}
```

If 2.x lives in its own package with no bridges, `events()` cannot return the new `GHEvent` without breaking each subscriber.
github-plugin must keep the 1.x type in this class for years, or add a parallel method that does not name a library type:

```text
protected Set<String> eventNames() { ... }   // "push", "pull_request"
```

**The design has no answer.** It talks about one application that migrates, not about libraries that pass our types to each other.

## Problems for these users

Ranked by harm. "Checked" means that we compiled or ran it against the POC.

**1. The types are part of other plugins' APIs, so nobody can move alone.** GBS's `Connector.connect()` returns a `GitHub`, and
`GitHubSCMSourceRequest` has public methods with `GHPullRequest`, `GHBranch`, `GHRef` and `GHRepository`. In github-plugin,
`GHEventsSubscriber`, `GitHubRepositoryName.resolve()`, `GitHubReposSource` and `GitHubServerConfig.loginToGithub()` do the same.
Jenkins plugins share classes at run time. A plugin that gets a 1.x `GitHub` from `Connector` cannot use 2.x with it.
*Suggestion:* say in the design that both versions can be loaded side by side, and offer one documented way to build a 2.x
`GitHub` from an existing connection. One connector and one authorization provider that both versions accept may be enough.

**2. `catch (FileNotFoundException e)` still compiles and stops working.** 1.x's 404 exception extends
`java.io.FileNotFoundException`. GBS relies on it in 25 places. If any other call in the `try` block can throw `IOException`, the old
`catch` compiles and never runs (checked). If nothing else can, the compiler reports it. Example of the bad case:
`GitHubSCMSource:1115` skips one broken pull request. Its `try` body calls a private method that declares `throws IOException`, so
after the move one 404 stops the whole scan. The same holds for `catch (IOException e)` when the `try` body has other I/O. The guide lists only `GHFileNotFoundException`.
*Suggestion:* put this first in the migration guide, and have the recipe flag each such `catch`.

**3. Lambda and instance overloads are awkward in tests** (checked).
- `when(pulls.list(any()))`, `update(eq(5), any())` and `create("t", "h", "b", null)` do not compile: "reference to list is ambiguous".
  The fix is `any(GHPullRequestQuery.class)`.
- A mock does not run the lambda overload, so a stub for the instance form returns `null` when the code under test uses a lambda. The test
  must capture the `Consumer` and run it by hand.
- So the guide's promise that tests can compare options holds only for code that builds instances.

*Suggestion:* say in the guide "use instances in code that you test with mocks", and show the `any(Class)` form.

**4. A missing object was `null`, now it throws.** In 1.x `user.getRepository(name)` and `organization.getRepository(name)` return `null`
for a 404. The modernizer's `isForked` depends on it, and GBS checks for it in 4 places. The old `!= null` check compiles and is always true.
*Suggestion:* decide whether to add `find(key)`, which returns an `Optional`. At the least, add a row to the migration table.

**5. A type can promise fields that are not there** (checked). Rule 5 says that a type has exactly the fields GitHub sent. In practice:
- GBS's own recorded pull requests (`api/PRs/_files/body-yolo-pulls-open-pr.json`) have no `labels`. `getLabels()` throws a
  `NullPointerException`.
- A missing count becomes `0` and a missing `draft` becomes `false`.
- A repository without `url`, as in installation webhooks, throws a `NullPointerException` from `pullRequests()`.

1.x returned an empty list for labels. Old GitHub Enterprise servers and recorded test data will hit this. *Suggestion:* treat missing lists
as empty, and build a repository's address from `full_name` when there is no `url`.

**6. Tests cannot create library objects or exceptions** (checked). `new GHNotFoundException(...)` and `new HttpException(...)` are
package-private. Today GBS creates the 404 exception in 4 places and the modernizer creates both. `mock(GHNotFoundException.class)` works but has no message or status.
For data, `GitHub.getMappingObjectReader(ObjectReader.class).forType(GHPullRequestSummary.class).readValue(json)` works and is better
than a mock. *Suggestion:* make the exception constructors public, and document the JSON route as the way to make test data.

**7. A changed object must be kept.** See sample 1: an ignored return value, loss of "effectively final", and `readFull()` on
an object that is already full. *Suggestion:* add `@CheckReturnValue` to `reload`, `readFull` and `update`, or let `readFull()` on a full
object return itself, since `reload()` already covers the other meaning.

**8. The entities that these plugins need most are not in the POC.** GBS needs refs, branches, tags, file contents, collaborators
and permissions, topics, organizations, teams, app installations, repository search, hooks, commit statuses and rate limits. Smaller gaps in types that the POC
has: `getMergeCommitSha()`, `getHead().getUser()`, `GHRepositorySummary.getTopics()`, `getSshUrl()`, `getHttpTransportUrl()`, a commit's tree SHA and
committer name, and a list of my own repositories. Without the last, `github.users().read(me).repositories()` would leave out private repositories.

**9. Exceptions from a rate limit handler are hidden.** GBS throws its own `RateLimitExceededException` from the handler and catches it in
about 10 places. In the POC the caller gets an `HttpException` with that exception as its second cause (checked). **This is not new:** the 1.330
source wraps it too, so those `catch` blocks are probably dead already. 2.x could fix it: let the handler throw an unchecked exception
and pass it through, or add a `GHRateLimitException`.

**10. `URL` becomes `URI`.** `toExternalForm()` does not exist on `URI`, and `resolvedRepositoryUrl` and `GitHubLink` are typed `URL`. The compiler finds
every case. String concatenation and `getHost()` work as before.

Not a problem: `GitHub` as a map key, `OkHttpGitHubConnector`, and WireMock stubs with exact addresses. For the pull request
stubs with a query, the POC sends the same `/pulls?state=open` (checked).

## What improves

- **Hidden requests disappear.** `GitHubSCMNavigator` calls `repo.getSource() != null` in 6 places to detect a fork. For a listed repository
  that loads the whole repository. A summary has no `getSource()`, so the compiler leads the author to `isFork()`, which is free.
- **One kind of 404** for reads and lists (sample 3).
- **Much less exception code.** The modernizer has a `catch (IOException e)` around almost every call only to wrap it. GBS has a `WrappedException` class to
  carry `IOException` through iterators. Both can shrink.
- **Fewer requests by accident:** `setTitle` and `setBody` become one update.
- **Getters on webhook objects** no longer declare `IOException` (sample 5).
- **Query stubs in tests** go from seven lines to two, if the code uses instances.
- **Java 17 is no obstacle.** GBS builds on Jenkins 2.541 and github-plugin on 2.504, which already need Java 17.

## Migration effort

**A recipe can do:**

- Imports, and class renames such as `GHFileNotFoundException` to `GHNotFoundException`.
- `github.getRepository(x)`, `getUser(x)`, `getPullRequest(n)` and `getCommit(sha)` to `read`.
- `queryPullRequests().state(s).list()` to `pullRequests().list(q -> q.state(s))`, when the chain is one expression.
- `getOwnerName()` to `getOwner().getLogin()`, `getCommitDate().getTime()` to `getCommittedAt().toEpochMilli()`,
  `toExternalForm()` to `toString()`, `getResponseCode()` to `getStatusCode()`.
- Flag, but not fix: `catch` of `FileNotFoundException` or `IOException` around library calls, and `== null` after `getRepository`.

**A person must do:**

- Decide for each 1.x `GHPullRequest` or `GHRepository` parameter whether it is a summary or a full object.
- Every place that relied on loading in place (samples 1 and 2).
- Every `catch` that a recipe flags, because the `try` body may still throw other `IOException`s.
- Public extension points (sample 8), and the mocks.

| Project | Size | Why |
|---|---|---|
| modernizer | Small for main code, large for tests | One class does all the work. `GHServiceTest` stubs builders that are gone. |
| github-plugin | Small code change, hard API decision | 54 calls, but its extension points decide when others can move. |
| GBS | Large | 560 calls, 25 `FileNotFoundException` handlers, public API, and most needed entities are not designed yet. Must follow github-plugin. |

## Which samples were compiled

- The four ```` ```java ```` blocks (samples 1, 2, 5 and 6) compiled against the POC at the time. The build does not compile them.
- The test in sample 7 was compiled and run separately, with the POC's temporary `V2` names.
- All ```` ```text ```` blocks marked "not in POC" are proposals. "Before" blocks are trimmed quotes and were not compiled.
