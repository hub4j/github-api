# Downstream use: build tools, release tools and applications

This looks at real programs that use `org.kohsuke:github-api` and shows their code after the 2.x change. Names are the final
2.x names. "Not in POC" marks code that extends the design's rules to types the proof of concept lacks.

## Projects and usage counts

| Project | Commit read | What it is | github-api | Files (main + test) |
|---|---|---|---|---|
| [koppor/github-contributors-list](https://github.com/koppor/github-contributors-list) | 331eb98, 2026-12-17 | Mines commits, pull requests and users for a contributor table | 2.0-rc.7 | 1 + 0 |
| [spring-cloud/spring-cloud-release-tools](https://github.com/spring-cloud/spring-cloud-release-tools) | f788761, 2026-05-22 | Releases Spring Cloud: milestones, releases, issues | 1.315 | 4 + 3 |
| [box/mojito](https://github.com/box/mojito) | a395cc4, 2026-12-20 | Translation server and CLI. A GitHub App that comments on, labels and creates pull requests | 1.325 | 5 + 3 |
| [VirtusLab/bazel-steward](https://github.com/VirtusLab/bazel-steward) | 15ed794, 2026-11-23 | Kotlin. Updates Bazel dependencies through pull requests | 1.321 | 3 + 2 |

Three more projects supply single examples: [detekt](https://github.com/detekt/detekt) d8ea649 (Kotlin, Gradle release task),
[checkstyle/contribution](https://github.com/checkstyle/contribution) 91059b3 (release notes) and
[agorapulse/pierrot](https://github.com/agorapulse/pierrot) 6a074a9 (bulk changes across repositories).

A script read every source file that names `org.kohsuke.github`. It dropped comments, imports and string contents, then counted
library type names and calls to methods with the names of public library methods. I removed calls to other libraries' methods by
hand. Counts are source lines in main code, not requests.

| Project | Types | Calls |
|---|---|---|
| github-contributors-list | `GHUser` 16, `GitHub` 12, `GHRepository` 7, `GHPullRequestCommitDetail` 4, `GHCommit` 2, `GHException` 2 | `getLogin` 6; user `getName`, `getHtmlUrl`, `getAvatarUrl` and commit `getAuthor` 3 each; user `getEmail` and `getCommit(sha)` 2 each; `getPullRequest`, `listCommits`, `searchUsers`, `getTotalCount`, `searchCommits`, `withPageSize` 1 each |
| spring-cloud-release-tools | `GHMilestone` 9, `GitHub` 8, `GHRepository` 3, `GHIssue` 3 | `getRepository` 3; `listMilestones` 2; `getTitle` 2; `getNumber` 2; `createRelease`, `createIssue`, `getIssues`, milestone `close` and `getUrl` 1 each |
| mojito | `GHIssueComment` 7, `GHPullRequest` 6, `GHCommitState` 4, `GHAppInstallationToken` 2 | `getRepository` 11; `getPullRequest` 7; comment `getBody` 3; `addLabels`, `getUser`, `getHtmlUrl` 2 each; `comment`, `removeLabel`, `createCommitStatus`, `requestReviewers`, `getNodeId`, `isCredentialValid`, `createReaction` 1 each |
| bazel-steward | `GitHub` 4, `GHRelease` 4, `GHPullRequest` 3 | `queryPullRequests` 3; `getTagName` 3; `getRepository` 2; `close` 2; `isMerged`, `mergeable`, `listCommits`, `createPullRequest`, `addLabels`, `reopen`, `listReleases`, `rateLimit` 1 each |

Unusual use:

- **Lazy loading** decides the request count in github-contributors-list (`gcl.java:656`, `682`) and bazel-steward (`GithubPlatform.kt:85`).
- **IOException** is caught 8 times in github-contributors-list, 9 in spring-cloud-release-tools and 15 in mojito. One of
  mojito's and three of spring's concern only files, HTTP or the client setup.
- **Mocks**: mojito mocks eight library types and calls `new GHIssueComment()`. checkstyle overrides four getters in
  `new GHIssue() {...}` (`GhIssueUtil.java`). pierrot returns `new GHUser()` when a read fails.
- **App tokens and GraphQL**: mojito refreshes an installation token, and enables auto-merge with a node id.
- **Custom connector**: spring-cloud-release-tools uses `OkHttpGitHubConnector` with a disk cache. This design does not change it.
- **Native image**: pierrot lists about 430 library class names, some of them not public, for GraalVM. Internal records will change that list.
- No project uses Jackson mapping, library objects as map keys, organizations, or `refresh()`. Only pierrot reads and writes file contents.

## Before and after

**Compiled:** all four ```` ```java ```` blocks, against the POC at the time. The build does not compile them. The block in sample 2 is part of a Kotlin
file that I compiled with Kotlin 2.2.21 and ran, with a constant in place of `gitAuthor.name`. Blocks tagged `text` are current code, or not in the POC, and are not compiled.
**Requests:** counted on a local HTTP server that stood in for GitHub, running both APIs from the POC sources.

### 1. Mining pull requests (github-contributors-list): lazy loading and a hidden cache

`gcl.java:502-547` and `634-692`, for every pull request in a range:

```text
pullRequest = ghRepository.getPullRequest(prNumber);
GHUser user = pullRequest.getUser();
...  name = ghUser.getName();                 // loads the user
...  email = ghUser.getEmail();               // for known contributors too
while (ghCommitIterator.hasNext()) {          // pullRequest.listCommits()
    // GHPullRequestCommitDetail does not offer the GitHub account of the author.
    ... ghRepository.getCommit(sha).getAuthor()   // once for each new email address
}
```

After:

```java
Map<GHUserSummary, GHUser> users = new HashMap<>();     // 1.x keeps this map inside GitHub
for (int number : List.of(2370, 2372)) {
    GHPullRequest pull;
    try {
        pull = repo.pullRequests().read(number);
    } catch (GHNotFoundException e) {
        continue;
    }
    if (pull.getUser() != null) {
        GHUser author = users.computeIfAbsent(pull.getUser(), GHUserSummary::readFull);
        System.out.println(author.getName() + " " + author.getEmail());
    }
    for (GHCommitSummary commit : pull.commits().list()) {
        GHUserSummary account = commit.getAuthor();     // no extra request
        System.out.println(commit.getAuthorEmail() + " is " + (account == null ? "unknown" : account.getLogin()));
    }
}
```

Requests for 100 pull requests by 10 authors, one new email address for each author:

| | Repository | Pull requests | Their commits | Single commits | Users | Total |
|---|---|---|---|---|---|---|
| 1.x | 1 | 100 | 100 | 10 | 10 | 221 |
| 2.x, `readFull()` where 1.x called a getter | 1 | 100 | 100 | 0 | 120 | **321** |
| 2.x, with the map above | 1 | 100 | 100 | 0 | 10 | 211 |

1.x replaces each `GHUser` with one shared object for each login (`GitHub.intern`), so each author loads once. 2.x has no such
cache. **The obvious port is worse than today.** The careful port is better, because the commits of a pull request now carry the
author's account.

### 2. Pull request status (bazel-steward, Kotlin): lazy loading in a loop

`GithubPlatform.kt:32-35` and `82-98`. `getOpenPrs()` calls `checkPrStatus` for each open pull request, once for the limits and again
before each new pull request:

```text
private val cachedOpenPRs: List<GHPullRequest> =
  ghRepository.queryPullRequests().state(GHIssueState.OPEN).list().toList()

return if (pr == null) PrStatus.NONE
  else if (pr.isMerged) PrStatus.MERGED                      // loads the pull request, and the cached object keeps the result
  else if (pr.state == GHIssueState.CLOSED) PrStatus.CLOSED
  else if (pr.listCommits().any { it.commit.author.name != gitAuthor.name }) PrStatus.OPEN_MODIFIED
  else when (pr.mergeable) { null -> ...; true -> ...; false -> ... }   // asks again each time it is null
```

After:

```kotlin
private val cachedOpenPRs: List<GHPullRequestSummary> = repo.pullRequests().list { it.pageSize(100) }.toList()

fun checkPrStatus(pr: GHPullRequestSummary?): PrStatus = when {
  pr == null -> PrStatus.NONE
  pr.mergedAt != null -> PrStatus.MERGED          // isMerged is only on the full type
  pr.state == GHIssueState.CLOSED -> PrStatus.CLOSED
  pr.commits().list().any { it.authorName != gitAuthor.name } -> PrStatus.OPEN_MODIFIED
  else -> when (pr.readFull().mergeable) {
    null -> PrStatus.OPEN_MODIFIED
    true -> PrStatus.OPEN_MERGEABLE
    false -> PrStatus.OPEN_NOT_MERGEABLE
  }
}
```

Requests for 30 open pull requests, each checked twice:

| | All unmodified | One third unmodified |
|---|---|---|
| 1.x | 92 | 92 |
| 2.x, `readFull()` first | **122** | **122** |
| 2.x, as above | **122** | 82 |
| 2.x, as above, and keep each status in a map | 62 | 42 |

In 1.x the cached list fills itself in. An immutable list cannot, so the caller must keep the full objects or the result. The
2.x code no longer hides that `mergeable` can be minutes old, which is a real risk in this program today.

### 3. Comment on a pull request (mojito): the catch that stops catching

`GithubClient.java:155-169`:

```text
try {
  getGithubClient(repository).getRepository(getRepositoryPath(repository)).getPullRequest(prNumber).comment(comment);
} catch (IOException | NoSuchAlgorithmException | InvalidKeySpecException e) {
  logger.error(...);           // a failed comment must not stop the program
}
```

After:

```java
String repository = "box/mojito";
int number = 5;
try {
    github.repositories().read(repository).pullRequests().read(number).comment("Test comment");
} catch (GHException e) {
    System.err.println("Error adding comment to PR " + number + ": " + e.getMessage());
}
```

The danger is code that nobody changes. mojito's own helper `getGithubClient` declares `throws IOException`, so the old `catch` still
compiles (I checked this with a small example). It then never catches a library error. A failed comment would leave this method
and could stop the caller. Ten places in `GithubClient` have this shape. Where a `try` block calls only the library, the compiler reports the
unused `catch`.

This takes three requests before and after. Two only find the address. `update` and `delete` work by key on the collection, but `comment`,
`addLabels` and `removeLabel` do not.

### 4. Create a pull request (mojito): null and reviewers

`GithubClient.java:329-358`. `--body` is optional in `GithubCreatePRCommand.java:67-72`, so `body` can be null:

```text
GHPullRequest pullRequest = getGithubClient(repository).getRepository(repoFullPath).createPullRequest(title, head, base, body);
if (reviewers != null) {
  List<GHUser> reviewersGH = reviewers.stream().map(s -> { try { return gitHubClient.getUser(s); } catch ... }).toList();
  pullRequest.requestReviewers(reviewersGH);
}
```

After:

```java
String body = System.getenv("PR_BODY");      // can be null
GHPullRequest pull = repo.pullRequests().create("Title", "my-branch", "main", c -> {
    if (body != null) {
        c.body(body);
    }
});
```

```text
pull.requestReviewers("octocat", "hubot");   // not in POC: logins, as in update(u -> u.assignees("octocat"))
```

The user guide's migration table says `c -> c.body(body)`. That compiles and throws `NullPointerException` when the user leaves out
`--body`. Reviewers by login save one request each.

### 5. Tests with mocks (mojito, checkstyle)

`GithubClientTest.java:65-74` and `GhIssueUtil.java:48-69`:

```text
when(gitHubMock.getRepository(isA(String.class))).thenReturn(ghRepoMock);
when(ghRepoMock.getPullRequest(isA(Integer.class))).thenReturn(ghPullRequestMock);
...
return new GHIssue() { @Override public String getTitle() { return ghTitle; } ... };
```

After, both ways work:

```java
GHRepository mocked = org.mockito.Mockito.mock(GHRepository.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
org.mockito.Mockito.when(mocked.pullRequests().read(1).getTitle()).thenReturn("Fix typo");

GHIssue fixture = GitHub.getMappingObjectReader(com.fasterxml.jackson.databind.ObjectReader.class)
        .forType(GHIssue.class)
        .readValue("""
                {"id": 1, "number": 7, "title": "Fix typo", "state": "closed", "labels": [{"name": "bug"}],
                 "url": "https://api.github.com/repos/o/r/issues/7"}""");
```

Results with Mockito 5.25:

- `new GHIssue() {...}` and `new GHIssueComment()` no longer compile, because the constructors are package-private. The JSON form replaces
  them, but neither document mentions it.
- `list(any())` is ambiguous between the lambda and the instance. The test must name the type.
- A mock with `when(pulls.list(new GHPullRequestQuery().state(OPEN)))` returns null if the program calls `pulls.list(q -> q.state(OPEN))`,
  since that is another method. The equality of options helps only when the program passes an instance.
- `PagedIterable` is final and nobody else can create one, so a test cannot return a list of two items without mocking the
  iterable too.

### 6. Search for users by email (github-contributors-list)

`gcl.java:844-872`. Not in POC, and **the design gives no clear answer**:

```text
PagedSearchIterable<GHUser> list = gitHub.searchUsers().q(email).list();
if (list.getTotalCount() == 1) {
    return list.iterator().next();
}
```

```text
List<GHUserSummary> found = github.users().search(email, q -> q.pageSize(2)).stream().limit(2).toList();
return found.size() == 1 ? found.get(0) : null;
```

`search` is not one of the five verbs and is not an action on an object. `list(q -> q.text(email))` would follow the rules but hide a
different endpoint, with its own rate limit and 1,000 result cap. The 2.x list also has no total count. This caller can manage without it.
Others cannot.

### 7. Find a milestone (spring-cloud-release-tools)

`GithubMilestones.java:172-233` and `248-256`. Not in POC:

```text
return this.github.getRepository(org() + "/" + version.projectName).listMilestones(GHIssueState.CLOSED).toList();
...
if (counter++ >= numberOfCheckedMilestones) return null;
...
foundUrl = url.toString().replace("https://api.github.com/repos", "https://github.com").replace("milestones", "milestone") + "?closed=1";
```

```text
GHMilestone found = github.repositories().read(name).milestones().list(q -> q.state(GHIssueState.CLOSED))
        .stream().limit(numberOfCheckedMilestones).filter(m -> tagVersion.equals(m.getTitle())).findFirst().orElse(null);
String url = found == null ? "" : found.getHtmlUrl() + "?closed=1";
```

The stream stops at the threshold. Today `toList()` loads every closed milestone first. The string surgery goes away. This design helps
here, but nothing forces the change: `.list(...).toList()` still works.

### 8. Replace a release and upload files (detekt, Gradle task in Kotlin)

`GithubReleaseTask.kt:81-94`. Not in POC:

```text
githubRepository.getReleaseByTagName(releaseTag)?.delete()
val release = githubRepository.createRelease(releaseTag).name(releaseTitle).body(releaseBody).draft(true).create()
assets.forEach { (asset, contentType) -> release.uploadAsset(asset, contentType) }
release.update().draft(false).update()
```

```text
try {
  repo.releases().readByTag(releaseTag).delete()
} catch (_: GHNotFoundException) {
  // the first attempt for this tag
}
val release = repo.releases().create(releaseTag) { it.name(releaseTitle).body(releaseBody).draft(true) }
assets.forEach { (asset, contentType) -> release.assets().create(asset, contentType) }
release.update { it.draft(false) }
```

Creating and publishing reads better. The first line is **worse**. 1.x returns null for a missing release, and `read` throws. If someone
only renames the call, `readByTag(releaseTag)?.delete()` compiles in Kotlin and every new release fails.

## Problems for these users

Ranked by harm. "Silent" means that the old code, or its renamed form, still compiles.

1. **Old `catch (IOException e)` blocks stop catching. Silent.** Sample 3 has ten in one class. Kotlin and Scala never warn about an unused
   `catch`, so nothing flags them there. The release notes should say this first, and a migration recipe should add `GHException` to every such
   block around a library call.
2. **The same code sends more requests. Silent.** Samples 1 and 2: 221 became 321, and 92 became 122. Two things vanish: the filled-in object
   and the shared `GHUser`. The guide should show the map from sample 1 beside `readFull()`. Consider an opt-in cache on
   `github.users()`.
3. **A missing object becomes an exception where 1.x returned null. Silent.** This affects `getReleaseByTagName`, `getRelease` and
   `getLatestRelease`. The design does not say which reads can find nothing. It should offer one form for that, such as
   `find...` returning null or `Optional`, or say that there is none.
4. **`null` options fail at run time. Silent.** mojito passes a null body. Kotlin accepts a `String?` for `c.body(...)` without a warning,
   because the parameter has no annotation. Add `@Nonnull` to option parameters. Consider letting null mean "leave out" in `create`, where
   no old value exists to clear.
5. **An object does not lead back to its repository, and other members are missing.** mojito calls `pullRequest.getRepository()` and
   `getNodeId()`. pierrot turns each search result into a pull request by cutting up `issue.getUrl()` (`DefaultGitHubService.java:539-542`).
   bazel-steward and pierrot call `reopen()`. The POC has none of these. `pull.getBase().getRepository()` works for pull requests, and
   `GHIssue` has nothing. Each object knows its address, so `issue.repository()` could cost no request. `getNodeId()` belongs on every object,
   since GraphQL needs it.
6. **Actions by number still need two reads.** Sample 3. The guide offers `update(5, ...)` as the saving, so users will look for
   `pullRequests().comment(5, ...)`. The missing "entry point that skips reading the repository" matters most to such tools: mojito reads the
   repository in 11 places and uses nothing from it but its address.
7. **Tests get harder at the edges.** Sample 5. Provide a public way to build a `PagedIterable` from a list, and document the JSON fixture.
8. **The rules do not cover search, total counts or file uploads.** Samples 6 and 8.
9. **`HttpException` has only a status code.** bazel-steward looks for "403" and "rate limit" in message text
   (`GithubRulesResolver.kt:70-76`). `getStatusCode()` fixes half of that. A 403 can also mean "no permission", and the response headers that
   tell them apart (`GHIOException.getResponseHeaderFields()` in 1.x) are reachable only through `getCause()`.
10. **Kotlin code needs small edits.** `pr.user.login` and `pr.body.length` stop compiling because the new getters are marked as nullable. That is
    correct, since a deleted account has no user, but every Kotlin caller sees it. detekt passes `issue.htmlUrl` to a `URL` parameter, which
    also stops compiling.

### Lambda or instance in other languages

I compiled the same calls in each language against the POC.

| | `list { it.state(CLOSED) }` | Instance | Notes |
|---|---|---|---|
| Kotlin 2.2.21 | works | works | `list { state(CLOSED) }` without `it` fails: a Java `Consumer` has no receiver. `list(null)` is ambiguous. |
| Scala 3.7.4 and 2.12.20 | `list(_.state(CLOSED))` works | works | No type annotations needed. |
| Groovy 5.0.2 | works, dynamic and `@CompileStatic` | works | `{ state(CLOSED) }` without `it` compiles in dynamic code and fails at run time. |

The overload pair causes no trouble in any of them. Property syntax (`pr.title`, `pr.isDraft`) works in Kotlin. Collections keep their
brackets (`repo.pullRequests()`), which now marks the difference between data and address.

## What improves

- **The types show the cost.** `isMerged` and `mergeable` do not exist on a listed pull request, so the compiler points at both loops above.
- **Fewer reads.** Commit authors arrive with the commits (sample 1). Reviewers go by login (sample 4).
  `getMergedAt()` answers "merged?" without a read.
- **Less code.** mojito wraps `getUser` in a `try` inside a stream lambda (`GithubClient.java:347-353`), and `close()` in another
  (`GithubCreatePRCommand.java:141-152`). Unchecked exceptions remove both.
- **Better error text.** On `main`, a failure inside a list says "Failed to retrieve" and an address.
  In the POC it is an `HttpException` with a status.
- **Objects work as map keys**, and a summary finds its full object. Sample 1 depends on this.
- **Acting on a listed object still costs one request:** `close()`, `addLabels()` and `comment()` are on the summary.
- **`release.update().draft(false).update()`** and a forgotten `create()` are no longer possible.

## Migration effort

| Project | Estimate | Main work |
|---|---|---|
| github-contributors-list | small | Users: decide where to read them and keep them. Search. |
| spring-cloud-release-tools | small | Renames. Review 6 `catch` blocks. |
| mojito | medium | 14 `catch` blocks, null body, tests, node id and repository. |
| bazel-steward | small | `checkPrStatus` needs new logic. The rest is renames. |

A rename recipe (OpenRewrite, for Java and Kotlin) could do these:

- One-to-one calls: `getRepository(x)` to `repositories().read(x)`, `getPullRequest(n)`, `getCommit(sha)`, `listCommits()`, `reopen()`.
- Builder chains that end in the same expression: `queryPullRequests().state(s).list()`, `createIssue(t).body(b).create()`.
- `GHFileNotFoundException` to `GHNotFoundException`, and adding `GHException` to a `catch (IOException e)` whose block calls the library.
- `URL` to `URI` where the value is only printed.
- Marking each call that could return null in 1.x with a comment.

A person must do these:

- Choose between the summary and the full type for each variable, field and method signature, and decide where to call `readFull()`. A recipe that
  inserts it before each missing getter gives the slower results in samples 1 and 2.
- Keep the results that 1.x kept inside its objects.
- Assign the returned object after a change, where later code reads it.
- Decide what a missing object or a null option means.
- Rewrite mocks and subclasses in tests.
