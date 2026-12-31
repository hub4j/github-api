# Downstream review: GitHub Apps and bots

How three real projects would look on the [2.x design](../design.md). Webhooks matter most to these users, and the design
does not cover them yet.

## Projects and usage counts

| Project | Commit read | github-api version | What it is |
|---|---|---|---|
| quarkiverse/quarkus-github-app | `66ec15f6` | `quarkus-github-api` 2.0.0.CR7. That project's main branch uses 2.0-rc.7 | Framework: turns webhooks into typed events, and has a testing module built on Mockito |
| quarkusio/quarkus-github-bot | `22410573` | through the framework | The bot of the Quarkus project |
| clearflask/clearflask | `57ad1270` | 1.326 | Feedback product. Its GitHub App syncs issues, comments and releases. No Quarkus |

**How we counted.** A Python script read every `.java` file that contains `org.kohsuke.github`, without `docs/` and
snapshot folders. It removed comments and import lines, then counted regular expression matches. It matches text, not types, so a call
such as `getId()` can belong to another library. "Test" includes the framework's testing module.

| | quarkus-github-app | quarkus-github-bot | clearflask |
|---|---|---|---|
| Files that use the library (main / test) | 97 / 50 | 39 / 16 | 6 / 0 |
| Most imported types | `GHEventPayload` 86, `GHEvent` 30, `GitHub` 22, `ReactionContent` 21, `GHRepository` 15 | `GHPullRequest` 31, `GHEventPayload` 24, `GHLabel` 14, `GHIssue` 13, `GHRepository` 11 | `GitHub` 4, `GHEventPayload` 2 |
| Payload types named most | `IssueComment` 57, `Issue` 17 | `PullRequest` 17, `Issue` 8, `WorkflowRun` 4 | `Release` 4, `Issue` 3, `IssueComment` 3 |
| `comment` / `addLabels` / `createReaction` calls | 74 / 49 / 40 | 38 / 12 / 0 | 2 / 1 / 0 |
| Methods with `throws IOException` | 162 | 97 | 9 |
| `catch` with `IOException` | 18 | 10 | 8 |
| `mock(` / `when(` / `verify(` | 25 / 202 / 86 | 38 / 164 / 75 | 0 |
| `GHObject` | 33 | 0 | 0 |

Some `when(` matches are the framework's own `given().when()`.

### Unusual use

| Use | Where |
|---|---|
| Subclass in the library's own package | clearflask `org/kohsuke/github/GHBaseEvent.java` extends `GHEventPayload` to parse events that the library does not know |
| Mocks of library objects | The testing module wraps each payload object in a spy, and merges it with a mock found by `getClass()` and `getId()`. It handles the methods `root`, `getRoot`, `intern`, `isOffline` and `getRepository` by name |
| Bytecode | `GitHubAppProcessor` removes the library's bridge methods, because they break Mockito. It also generates calls to `parseEventPayload`, `getRepository(String)` and `getComment().getBody()` |
| Reflection registration | `quarkus-github-api` keeps a list of library classes (`GitHubApiDotNames`) and registers them and their subclasses for native images |
| `HttpClientGitHubConnector`, `GitHubConnector.OFFLINE` | `GitHubService`, and the testing module |
| GraphQL | A separate SmallRye client. `GHIssues.getParticipatingUsers` picks the query with `issue instanceof GHPullRequest` |
| Client from an object | `pullRequest.getRepository().getRoot()` (`CheckPullRequestSimilarGitHubHandle.java:58`) |
| Client moved to another object | clearflask calls `installation.setRoot(installationClient)`. The 2.0 release candidates no longer have it |
| Lazy loading | Email and name of webhook users, `getChangedFiles()` of listed pull requests, `getSource()` of forks |
| Dry run | The bot tests `isDryRun()` around each action (36 calls). There is no wrapper class |
| `java.net.URL` | Only clearflask: `getHtmlUrl().toExternalForm()`, twice |
| Exceptions by type | `GHFileNotFoundException` and `ServiceDownException` in the framework. `HttpException` with status 403 in clearflask, which then unlinks the repository |

## What webhook payloads contain

We compared GitHub's OpenAPI description (`x-webhooks`, read 2026-12-24) and the library's test payloads with the POC records.

| Object in the payload | Content | Type the design implies |
|---|---|---|
| `pull_request` in `pull_request` events | All fields of a single read | `GHPullRequest` |
| `pull_request` in `pull_request_review`, `..._review_comment`, `..._review_thread` | No `merged`, `mergeable`, `commits`, `additions`, `changed_files` | `GHPullRequestSummary` |
| `pull_requests[]` in `workflow_run` | Only `id`, `number`, `url`, `head`, `base` | **None.** It has less than a summary |
| `issue` in `issues` and `issue_comment` | All the POC fields | `GHIssue` |
| `repository` in most events | No `parent` or `source` | `GHRepositorySummary` |
| `repository` in `push` | The same, but `url` is `https://github.com/owner/name`, not an API address | `GHRepositorySummary`, but see problem 1 |
| `repositories[]` in `installation` | Only `id`, `node_id`, `name`, `full_name`, `private` | **None.** It has no owner and no `url` |
| `sender`, `user` | `simple-user` | `GHUserSummary` |

So 1.x hides three different shapes of pull request behind one class. The design's idea of naming the shapes is right. It needs
one more shape for pull requests and one for repositories.

## Before and after

Blocks marked `java` use only POC types. They compiled at the time, and the build does not compile them. The Mockito helper in sample 6 was
compiled and run separately. Other blocks are not compiled.

### 1. Webhook handler, full object

quarkus-github-bot, `MarkClosedPullRequestInvalid.java:26`

```text
void markClosedPullRequestInvalid(@PullRequest.Closed GHEventPayload.PullRequest payload, ...) throws IOException {
    GHPullRequest pullRequest = payload.getPullRequest();
    if (pullRequest.isMerged()) return;
    pullRequest.addLabels(Labels.TRIAGE_INVALID);
    for (GHLabel label : pullRequest.getLabels()) {
        if (label.getName().startsWith(Labels.TRIAGE_BACKPORT_PREFIX)) pullRequest.removeLabel(label.getName());
    }
}
```

After. `GHEventPayload` is not in the POC. The body is:

```java
GHPullRequest pullRequest = pull;   // payload.getPullRequest()
if (!pullRequest.isMerged()) {
    pullRequest.addLabels("triage/invalid");
    for (GHLabel label : pullRequest.getLabels()) {
        if (label.getName().startsWith("triage/backport")) {
            pullRequest.removeLabel(label.getName());
        }
    }
}
```

The code is the same, apart from `throws IOException`. That holds only if `GHEventPayload.PullRequest` returns the full type.
Declared as a summary, `isMerged()` does not exist, and three classes in this bot stop compiling or need an extra request.

`RemoveCiLabelsWhenClosed` and `AffectMilestone` call `removeLabels(...)`, which ignores labels that are already gone. The POC has only
`removeLabel`, which throws `GHNotFoundException`. If somebody removes the label first, the rest of the handler does not run.

### 2. A listed pull request that needs a full field

quarkus-github-bot, `ApproveWorkflow.java:104`. This check decides whether to run CI on code from strangers.

```text
String branch = workflowRun.getHeadRepository().getOwnerName() + ":" + workflowRun.getHeadBranch();
for (GHPullRequest pullRequest : workflowRun.getRepository().queryPullRequests().head(branch).list()) {
    if (sha.equals(pullRequest.getHead().getSha())) {
        if (pullRequest.getChangedFiles() > MAX_CHANGED_FILES) {   // hidden request, replaces all fields
            approval.shouldNotApprove = true;
            return;
        }
        ... matchRuleFromChangedFiles(pullRequest, rule.allow, true) ...   // pullRequest.listFiles()
```

After. `workflowRun` and `pullRequest.files().list()` are not in the POC.

```java
class ApproveWorkflow {
    static final int MAX_CHANGED_FILES = 1000;

    boolean isTooLarge(GHRepositorySummary repository, String branch, String sha) {
        for (GHPullRequestSummary each : repository.pullRequests().list(q -> q.head(branch))) {
            if (!sha.equals(each.getHead().getSha())) {
                continue;
            }
            GHPullRequest full = each.readFull();
            if (!sha.equals(full.getHead().getSha()) || full.getChangedFiles() > MAX_CHANGED_FILES) {
                return true;
            }
        }
        return false;
    }
}
```

This is better. The request is visible, and so is a race: someone can push between the list and the read. Today
`getChangedFiles()` replaces the head SHA after the code has checked it, and nobody notices.

### 3. The config repository of a fork

quarkus-github-app, `GitHubConfigFileProviderImpl.java:83`. The argument is usually `payload.getRepository()`.

```text
private GHRepository getConfigRepository(GHRepository ghRepository, ConfigFile.Source source, String path) {
    if (!ghRepository.isFork()) return ghRepository;
    try {
        GHRepository sourceRepository = ghRepository.getSource();   // hidden request
        ...
    } catch (IOException e) { throw new IllegalStateException(...); }
```

After:

```java
class ConfigFiles {
    GHRepositorySummary getConfigRepository(GHRepositorySummary repository) {
        return repository.isFork() ? repository.readFull().getSource() : repository;
    }
}
```

The body is shorter, but the type changes in the public interface `GitHubConfigFileProvider` too. Every application that calls
or implements it must follow. See problem 6.

### 4. One helper for issues and pull requests

quarkus-github-bot, `GHIssueService.java:15`. `GitHubBotActions` passes a `GHPullRequest`.

```text
public void setIssueTitle(GHIssue issue, String newTitle, boolean isDryRun) {
    if (!isDryRun) {
        try { issue.setTitle(newTitle); } catch (IOException e) { LOG.errorf(e, ...); }
```

After. In the POC a pull request is not a `GHIssue`, and the class they share, `GHIssueSnapshot`, is not public. So each
helper needs two versions:

```java
class IssueService {
    void setTitle(GHIssue issue, String title) {
        issue.update(u -> u.title(title));
    }

    void setTitle(GHPullRequestSummary pullRequest, String title) {
        pullRequest.update(u -> u.title(title));
    }

    void addComment(GHIssue issue, String text) {
        issue.comment(text);
    }

    void addComment(GHPullRequestSummary pullRequest, String text) {
        pullRequest.comment(text);
    }
}
```

This is worse than today. Nine methods in the bot take a `GHIssue`, and at least `hasLabel`, `getParticipatingUsers`, `addComment`,
`findBotCommentInIssue` and `setIssueTitle` receive pull requests.

`getParticipatingUsers` also shows a second gap. It calls `issue.getRepository()`, which the POC does not have. For a pull
request, `getBase().getRepository()` works. For an issue, the caller must pass the repository.

### 5. Retry after a bad token

quarkus-github-app, `GitHubService.java:130`

```text
public GitHub getInstallationClient(long installationId) {
    try {
        return createInstallationClient(installationId);       // declares throws IOException, calls getRateLimit()
    } catch (IOException e1) {
        synchronized (this) {
            try { return createInstallationClient(installationId); } catch (IOException e2) {
                installationTokenCache.invalidate(installationId);
                return createInstallationClient(installationId);
```

After. Rate limits and installation tokens are not in the POC.

```text
    } catch (GHException e1) {
```

**This one compiles unchanged and stops working.** `createInstallationClient` is the project's own method. Its unneeded
`throws IOException` stays legal, so the compiler accepts the old `catch` blocks. The unchecked exception passes all of them.
With `checkInstallationTokenValidity` on, a token that
GitHub has revoked then stays in the cache, and each event for that installation fails until the cache entry expires.

### 6. A test with mocks

quarkus-github-bot, `WorkflowApprovalTest.java`, `setupMockQueriesAndCommits`

```text
GHRepository repoMock = mocks.repository(repository);
GHPullRequestQueryBuilder builder = mock(GHPullRequestQueryBuilder.class, withSettings().defaultAnswer(RETURNS_SELF));
when(repoMock.queryPullRequests()).thenReturn(builder);
PagedIterable<GHPullRequest> iterableMock = MockHelper.mockPagedIterable(pr(mocks));
when(builder.list()).thenReturn(iterableMock);
...
when(pr(mocks).getChangedFiles()).thenReturn(1001);
```

After (`mocks` belongs to the framework, the rest is in the POC):

```text
GHPullRequests pulls = mock(GHPullRequests.class);
when(repoMock.pullRequests()).thenReturn(pulls);
PagedIterable<GHPullRequestSummary> page = mockPagedIterable(prMock);
when(pulls.list(ArgumentMatchers.<Consumer<GHPullRequestQuery>>any())).thenReturn(page);
when(prMock.readFull()).thenReturn(prMock);
when(prMock.getChangedFiles()).thenReturn(1001);
```

The size is about the same, but there are four new traps. We ran each against the POC with Mockito 5:

- `any()` alone does not compile for `update` and `list`: "reference to update is ambiguous".
- A stub for the lambda form does not match a call with an instance, and the reverse. A test now depends on which form the
  code uses. A wrong guess returns null.
- A check of an update sees only a lambda. `verify(pr).setTitle("[3.8] Upgrade...")` (`PullRequestOpenedTest.java:199`) becomes:

```text
ArgumentCaptor<Consumer<GHPullRequestUpdateOptions>> change = ArgumentCaptor.captor();
verify(prMock).update(change.capture());
var sent = new GHPullRequestUpdateOptions();
change.getValue().accept(sent);
assertEquals(new GHPullRequestUpdateOptions().title("[3.8] Upgrade..."), sent);
```

- `PagedIterable` is final and has no public way to build one. A mock with only `iterator()` stubbed, as today's helpers do, loops over one
  item but gives an empty `stream()` and an empty `toList()`.

Code that passes an instance is easy to check: `verify(pr).update(new GHPullRequestUpdateOptions().title("..."))` works by value.

### 7. Lazy user details from a payload

clearflask, `GitHubStoreImpl.java:830`. `ghUser` comes from `issue.getUser()` or `payload.getSender()`.

```text
private UserModel getCfUserFromGhUser(String projectId, GHUser ghUser) {
    return userStore.createOrGet(projectId, USER_GUID_GITHUB_PREFIX + ghUser.getId(),
            () -> { try { return Optional.ofNullable(emptyToNull(ghUser.getEmail())); } catch (IOException ex) { ... } },
            () -> { try { return Optional.ofNullable(emptyToNull(ghUser.getName())); } catch (IOException ex) { ... } },
            false);
}
```

After:

```text
Supplier<GHUser> full = Suppliers.memoize(ghUser::readFull);   // Guava
return userStore.createOrGet(projectId, USER_GUID_GITHUB_PREFIX + ghUser.getId(),
        () -> Optional.ofNullable(emptyToNull(full.get().getEmail())),
        () -> Optional.ofNullable(emptyToNull(full.get().getName())),
        false);
```

The compiler forces the change, because `GHUserSummary` has neither getter. The obvious fix, `ghUser.readFull()` in each supplier,
sends two requests where 1.x sent one. The error handling (log, then go on without the value) must stay, with `GHException`.

### 8. Sync the status label

clearflask, `GitHubStoreImpl.java:760` to `810`: find or create a label, add it, remove the other status labels, then close or
reopen. The old code uses `listLabels`, `createLabel(name, color, description)`, `addLabels(GHLabel)`, a `Set<GHLabel>`,
`removeLabels(set)`, `close()` and `reopen()`. After:

```java
class StatusSync {
    GHIssue sync(GHRepositorySummary repository, int number, String status, String color, Set<String> statuses, boolean close) {
        GHIssue issue = repository.issues().read(number);
        if (repository.labels().list().stream().noneMatch(label -> label.getName().equals(status))) {
            repository.labels().create(status, c -> c.color(color).description("Managed by ClearFlask"));
        }
        for (GHLabel label : issue.addLabels(status)) {
            if (!label.getName().equals(status) && statuses.contains(label.getName())) {
                issue.removeLabel(label.getName());
            }
        }
        GHIssueState wanted = close ? GHIssueState.CLOSED : GHIssueState.OPEN;
        return issue.getState() == wanted ? issue : issue.update(u -> u.state(wanted));
    }
}
```

This reads well. Three things are missing for the code around it:

- `comment()` returns nothing. The app needs the new comment (`GitHubStoreImpl.java:710` and `766`), and 1.x returns it.
- There is no read by repository id. The app stores ids, because names change.
- There is no way to act on a known repository without reading it first.

## Problems for these users

Ranked by harm. "Ran" means that we saw it with the POC sources of 2026-12-24, on JDK 27. "Read" means that
it follows from the source.

1. **Objects from some payloads cannot send requests, or even be printed.** Ran. The POC finds the address of a repository in its `url` field.
   In `push` events that is a web address, so `repository.commits()` and `toString()` throw `GHException`. The repositories in `installation`
   events have no `url`: both throw `NullPointerException`. So does `getOwner().getLogin()`. Log lines call `toString()`.
   *Fix:* build the address from `full_name`, and make `toString()` safe.
2. **`catch (IOException)` can stop working with no compiler error.** Read. The compiler rejects the block only when nothing in it declares
   `IOException`. These projects have their own methods that do. We found nine such blocks: three in `GitHubService.java` (sample 5),
   `ApproveWorkflow.java:188`, `CheckPullRequestEditorialRules.java:96`, and `GitHubStoreImpl.java:227`, `338`, `351` and `380`. The last
   four turn failures into clear HTTP answers, which would become error 500. *Fix:* say this in the user guide, and ship a recipe that
   finds these blocks. An unchecked type cannot help a `catch (IOException)`.
3. **A partial object read as the full type gives wrong values, not errors.** Ran. We read a `pull_request_review_comment` payload as
   `GHPullRequest`: `getChangedFiles()` was 0 and `isMerged()` was false. 1.x would send a request here. A rule such as "do not approve
   above 1000 files" would then pass. *Fix:* test each payload type against GitHub's schema, and make the full records
   reject JSON without their required numbers.
4. **Webhooks have no design.** Read. The payload types are the main entry point for apps: 86 files in the framework import `GHEventPayload`, and the design lists them as "not covered". It must say which type each getter returns (table above), name the two smaller shapes,
   and keep a way to parse an event that the library does not know. clearflask needs that and wrote a class in our package, which the
   package move breaks. `parseEventPayload` with a public generic event would do.
5. **`GHPullRequest` is no longer a `GHIssue`, and the shared type is hidden.** Ran. Sample 4: shared helpers double. *Fix:* a public
   type for what both share (number, title, body, labels, user, `comment`, `addLabels`, `removeLabel`), and a common `update` for title and body.
   As it is, a reflective call to `GHIssue.comment` from another package fails with `IllegalAccessException`, because the
   class that declares it is not public.
6. **The short names go to the rarer types.** Read. Payloads and lists give `GHRepositorySummary` and `GHUserSummary`. Every signature that says `GHRepository`
   today should become `GHRepositorySummary`: 10 parameters in the framework, some in public interfaces. If someone keeps
   `GHRepository`, callers must call `readFull()` only to match the type, one needless request for each event. *Consider* giving the plain name to the common type and a longer
   name, such as `GHRepositoryDetails`, to the full one.
7. **Mock-based tests must be rewritten, and lambdas are hard to check.** Ran. See sample 6. The nouns also return null from a plain mock, and
   count as interactions: `verifyNoMoreInteractions(mocks.ghObjects())` appears about 85 times across both projects, and would fail on a mocked `repo.labels()`
   call that nothing verified. *Fix:* publish a small test helper: a `PagedIterable` built from a list, and a matcher
   such as `update(options(o -> o.title("x")))` that accepts both forms.
8. **The testing module loses its base type.** Read. `mocks.ghObject(Class<T extends GHObject>, long id)` and the merge of payload and mock need a
   public type with `getId()`. `GHSnapshot` is not public and has no `getId()`. The module looks up mocks by exact class, so a summary in the payload
   and a full mock for the same id would not match. *Fix:* a public base type or interface.
9. **Missing ways to move between objects.** Read. The bot calls `getRepository()` on an issue or a pull request in nine places, and `getRoot()` once.
   `ServiceDownException` has no place in the design, so the framework's "GitHub is down" message would stop with no compiler error if the old
   class stays. `HttpException` with a 503 status can replace it, if the design says so.

**Not a problem.** Mockito 5 mocks the final methods. Mocks and spies compare by identity, so `equals` is safe on them, but a spy is not equal to
the object it wraps while the reverse is true.

## What improves

- **Getters are safe.** The testing module answers methods that start with `get` or `is` from the payload and everything else from a mock.
  In 1.x that rule is a guess. In 2.x it is a promise.
- **Fewer hidden requests.** At least three places in these projects depend on lazy loading (samples 2, 3 and 7). All three become visible.
- **No bridge methods.** `GitHubAppProcessor` can drop `removeCompatibilityBridgeMethodsFromGitHubApi` and its class visitor.
- **Less exception noise.** Most of the 268 `throws IOException` clauses can go. `catch` blocks that only wrap or log get shorter.
- **One request per change.** Setting the state, title and labels of an issue is one `update`.
- **Options compare by value.** Code that passes an instance is easier to test than the 1.x builders, which need `RETURNS_SELF`.
- **Bot names work.** `dependabot[bot]` is the author in one of the framework's own test payloads, and the POC escapes it.

## Migration effort

| Project | Estimate of the change |
|---|---|
| quarkus-github-app | Large, and first. A new major version: public interfaces, generated calls, the testing module, the native image list |
| quarkus-github-bot | Medium, after the framework. About 40 main files with small edits. The mock tests take most of the work |
| clearflask | Small: 6 files. It is still on 1.326, so it also meets the changes of 2.0 itself |

**A recipe could do**

- The package, `GHFileNotFoundException` to `GHNotFoundException`, `getResponseCode` to `getStatusCode`, `toExternalForm()` to `toString()`.
- One-to-one calls: `getRepository(name)`, `getPullRequest(n)`, `getIssue(n)`, `getLabel(n)`, `listLabels()`, `createLabel(...)`.
- `issue.setTitle(x)` to `issue.update(u -> u.title(x))` when the variable is not read later.
- Removing `throws IOException` from the inside out. This also turns the blocks in problem 2 into compiler errors, so it should run first.

**A person must**

- Choose between summary and full type in each signature. A recipe can suggest the summary.
- Decide where `readFull()` goes, so that it runs once and not in a loop.
- Check every remaining `catch (IOException)`.
- Find code that reads an object after changing it. The sample handlers do not, which is typical for webhooks.
- Split or widen the helpers that take a `GHIssue`.
- Rewrite stubs and `verify` calls on query builders and setters.

**Order.** The bot cannot move before the framework, and the framework cannot run both versions at once unless 2.x has its own package and artifact.
With both, an application can move one handler at a time.
