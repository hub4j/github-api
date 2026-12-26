# github-api 2.x: critique of the design and proof of concept

> This covers the first version, commit 1907f59e1. The [design](design.md) has changed since: see its last section.

Written 2026-12-24 against branch `v2-api-poc` (source as committed in 21b18b784 and 890968cb0), the
[design](design.md), the [user guide](user-guide.md) and the three downstream reports
([jenkins](downstream/jenkins.md), [bots](downstream/bots.md), [tools](downstream/tools.md)).

Each finding says how I know it:

- **ran**: I compiled or ran it against `target/classes` of this worktree, on JDK 27, with a fake connector, Mockito 5.25 and
  OkHttp 4.12.
- **read**: it follows from source that I read.
- **reasoned**: an inference that I did not test.

Project counts are out of the ten main projects in the reports: github-branch-source-plugin (GBS), github-plugin,
plugin-modernizer-tool, quarkus-github-app, quarkus-github-bot, clearflask, github-contributors-list,
spring-cloud-release-tools, mojito and bazel-steward. detekt, checkstyle and pierrot are named separately.

Note: an earlier build of the classes is older than the source. Its `GHSnapshot.toString()` does not match the committed file. I used
`target/classes`.

## Verdict

Proceed. The five rules are right, and the downstream evidence supports them: six of ten projects depend on lazy loading
today without knowing what it costs, and in every sample the 2.x code shows the request that 1.x hid. Options as plain data,
one `update` per change and one kind of 404 are clear wins.

Do not ship it as the POC stands. The POC proves the easy half: objects that come from a REST read or list. It fails on the
other half: objects from webhooks, objects with missing fields, and objects reached by a key the caller already has. Five of
ten projects are driven by webhooks, and the design lists those as "not covered". Several choices that are cheap now are
frozen after 2.0: what `equals` means, primitive getters, what actions return, and the type that issues and pull requests
share. Settle items 1 to 9 below before 2.0 final.

The cost per entity is the other risk. The pull request alone took 14 files and 930 lines. Without generation or a cut in
boilerplate, 100 types is not a one-person job.

## What works

- **Getters that never send requests.** Removes `throws` from 268 methods in the two Quarkus projects, and makes the
  testing module's "answer `get*` from the payload" rule a promise instead of a guess. (read)
- **Summary types find real bugs.** quarkus-github-bot checks a head SHA and then calls `getChangedFiles()`, which replaces
  the SHA it just checked. bazel-steward and GBS loop on a `mergeable` value of unknown age. The types point at all three.
  (read)
- **Options as data.** No `done()` to forget, one request per `update`, and value equality. `null` passed to an overloaded
  `list`, `update` or `create` is a compile error, not a run-time one. (ran)
- **One 404.** A list throws the same `GHNotFoundException` as a read, with the status. GBS has a 65-line iterator wrapper
  because 1.x cannot do this. (ran)
- **Path escaping of spaces, `?`, `#` and `%` in keys works**, and GitHub Enterprise prefixes work. (ran)
- **Kotlin, Scala and Groovy** accept both forms with no annotations. (tools report ran it; I did not repeat it.)
- **Records inside.** Adding a field is a one-line change that touches no public signature. (read)

## Must fix before 2.0 final

Ranked. "Breaks later" means that changing it after 2.0 breaks users. "Blocks adoption" means it is additive in principle
but the release is not usable without it.

### 1. Names need validation — bug

`GHEndpoint.child()` accepts names that GitHub cannot have. Fixed.

### 2. Objects find their address by parsing `url`, which many objects lack (ran) — blocks adoption, 5 projects

- A repository from a `push` payload has a web `url`. `labels()`, `commits()` **and `toString()`** throw `GHException`.
- A pull request without `url` throws `NullPointerException` from `toString()`. Log lines call `toString()`.
- Repositories in `installation` payloads have no `url` and no owner. `getOwner().getLogin()` throws
  `NullPointerException`.

Fix, in this order of preference:

1. Pass the address down instead of parsing it. `GHEndpoint.list` and `read` know the endpoint. Give the reader a second
   injected value beside `root`, and let each object keep its `GHEndpoint`. Fall back to `url`, then to `full_name`.
2. Make `toString()` unable to throw: print the type and the identity.

This also fixes renamed repositories less badly than today, and it removes a regular expression from every action.

### 3. Webhook payloads have no design, and no object from JSON can act (read, ran) — breaks later, 5 projects

GBS, github-plugin, quarkus-github-app, quarkus-github-bot and clearflask start from payloads. Open points:

- **Which type each payload getter returns.** I checked the library's own fixtures: `pull_request` in
  `pull_request_review` and `pull_request_review_comment` has no `merged`, `mergeable`, `additions`, `changed_files`,
  `labels` or `draft`. So it is less than the POC's summary. `workflow_run.pull_requests[]` and
  `installation.repositories[]` are smaller still.
- **A full type read from partial JSON lies.** A `GHPullRequest` parsed from summary JSON returns
  `getAdditions() == 0`, `isMerged() == false`, `isDraft() == false`. (ran) quarkus-github-bot's "do not approve above 1000
  files" would pass.
- **Parsed objects are offline.** `GitHub.getMappingObjectReader(Class)` is static and binds `GitHub.offline()`.
  `readFull()` on the result throws `GHException: Offline`. (ran) There is no public way to parse JSON for a connected
  client, which is what every webhook handler needs.
- **Unknown events.** clearflask subclasses `GHEventPayload` inside our package. The package move breaks that.

Recommendation: add a third, smallest shape: an address-only reference (see item 4). Payload getters return the reference,
the summary or the full type according to GitHub's `x-webhooks` schema, checked by a test per payload. Add
`github.parse(json, GHPullRequestSummary.class)` on the instance, and a generic payload for unknown events.

### 4. Nothing can be addressed without a read first (read) — additive, but it shapes the hierarchy; 3 projects

`github.repositories().read("o/r")` opens every sample in the guide. mojito reads the repository in 11 places and uses only
its address. `comment`, `addLabels`, `removeLabel`, `merge` and `close` exist only on objects, so "comment on pull request 5"
costs three requests, two of them to find an address.

Rule 3 already allows the answer: a noun that sends nothing.

```text
github.repository("o/r").pullRequest(5).comment("Thanks");          // one request
github.repository("o/r").pullRequests().list(q -> q.state(CLOSED)); // one request
```

`GHRepositoryRef` holds an endpoint, the nouns, `read()`, `update()` and `delete()`. `GHRepositorySummary extends
GHRepositoryRef`. Actions are then written once, on the reference. The same class serves the small payload shapes in item 3
and the address in item 2. Inserting a superclass later is binary compatible, but the guide, the payload types and
`GHSnapshot` all change shape, so decide now. Write references only for types that have actions or children. I estimate 15
to 20, not 100.

### 5. Equality: "same GitHub object" is implemented too loosely (ran) — breaks later

- `oldSnapshot.equals(updatedSnapshot)` is true, so `assertEquals(expected, actual)` passes for any content, and
  `if (!pr.equals(pr.reload()))` never detects a change.
- A commit equals the commit with the same SHA in another repository, though the two objects act on different addresses.
- Identity ignores the server. User 1 on github.com equals user 1 on GitHub Enterprise. GBS talks to several servers.
- A missing `id` parses as `0`, so all such objects of one kind are equal. `Set<GHLabel>` (clearflask) would collapse.
- 1.x differs per type: labels compare by value, users by login, pull requests by identity. So this changes behaviour
  without a compiler error.

Entity equality is defensible, and two samples (users as map keys) rely on it. Keep it, but: include the API host, include
the repository for commits, fall back to object identity when the id is absent, and add a named content comparison:

```text
pr.equals(reloaded)        // same pull request
pr.sameContent(reloaded)   // nothing changed: compares the records
```

Say in the migration notes that `GHLabel` equality changed.

### 6. Primitives and missing lists hide absence (ran) — breaks later

- `int getAdditions()`, `boolean isMerged()`, `boolean isDraft()` return 0 or false when GitHub sent nothing.
- `getLabels()`, `getAssignees()` throw `NullPointerException` when the list is absent. GBS's own recorded pull requests
  have no `labels` (checked: `body-yolo-pulls-open-pr.json`). 1.x returned an empty list.
- `getHead()` returns an object whose every getter throws when `head` is absent. `GHCommit.getAdditions()` throws when
  `stats` is absent.
- An unknown `state` becomes `OPEN` with a log warning. A new state from GitHub would make closed things look open.

Getter return types are frozen at 2.0, so set the policy now:

1. Records hold boxed types. A record's compact constructor turns a missing list into `List.of()`.
2. A getter is primitive only if GitHub's schema marks the field required and non-null. The full type's constructor then
   rejects JSON without those fields: `GHException("pull request 5: not the full form, 'merged' is missing")`.
3. Everything else returns a nullable boxed type or `Optional`. Pick one and use it everywhere.
4. Unknown enum values never map to a real constant. Either add `UNKNOWN` to each enum, or return `String`. The POC does
   both: `getState()` is an enum, `getType()` and `getMergeableState()` are strings.

### 7. A pull request is not an issue, and their shared type is hidden (ran) — breaks later; quarkus-github-bot, pierrot

`comment`, `addLabels` and `removeLabel` are `final` methods of package-private `GHIssueSnapshot`.

- A helper that takes "an issue or a pull request" cannot be written. quarkus-github-bot has nine.
- `GHIssueV2.class.getMethod("comment", String.class).invoke(...)` from another package throws
  `IllegalAccessException`. So does `GHLabelQuery.pageSize` (declared in `GHListQuery`). (ran) Because the methods are
  `final`, `javac` cannot generate the bridge that normally hides this. Frameworks that call by reflection (the Quarkus
  testing module, Groovy, expression languages) will hit it.

Fix: make the four base classes public and abstract with package-private constructors, under their final names. Put the
shared getters (number, title, body, state, labels, user, HTML address) on the issue base too. Add
`issue.readPullRequest()` to match `pull.readIssue()`; pierrot cuts up a URL for it today.

### 8. Actions return too little (read) — breaks later; clearflask, quarkus-github-bot

The plan says return types never change within a major version. In the POC:

| Method | Returns | GitHub returns | Consequence |
|---|---|---|---|
| `comment(body)` | `void` | the comment | clearflask needs the comment's id in two places |
| `merge(...)` | `String` | `sha`, `merged`, `message` | no room for the rest |
| `removeLabel(name)` | `void` | the remaining labels | inconsistent with `addLabels`, which returns them |
| `delete()` | `void` | nothing | correct |

Rule to add to the design: an action returns what GitHub returns, as a type. Until `GHIssueComment` exists in 2.x, do not
ship `comment()`.

Also decide `removeLabel` on a label that is absent. 1.x `removeLabels` ignores it; the POC throws, which ends the
handler when a human removed the label first.

### 9. `readFull()` and `reload()` on the full type (ran) — breaks later; GBS, bazel-steward

`GHPullRequest` inherits `readFull()` and adds `reload()`. Both send the same request. Code that accepts a summary cannot
tell whether it already has the full object, so every such method needs
`listed instanceof GHPullRequest full ? full : listed.readFull()` (Jenkins sample 1) or pays a second request (ran: 3
requests where 2 were needed).

Two consistent choices. Pick one and write it into rule 1:

- `readFull()` always sends a request, and the full type deprecates nothing. Then delete `reload()`: it is the same thing.
- **Recommended:** the full type overrides `readFull()` to return `this`, documented as "sends at most one request".
  `reload()` is the only call that promises fresh data. This is the one exception to "`read*` sends a request", and it
  removes the `instanceof`.

`GHCommit` has no `reload()` at all. Add the two methods to the base classes so that an entity cannot forget one.

### 10. `github.repositories()` mixes two addresses, and organizations have no place (read) — breaks later

- `repositories().read("o/r")` reads any repository. `repositories().create("r")` creates under the signed-in user
  (`/user/repos`). There is no `list`, no keyed `update` or `delete`, although the design says collections have them.
- `user.repositories()` is a different class. For an organization it calls `/users/{org}/repos`, which answers 200 (checked)
  but lists public repositories only, per GitHub's documentation. GBS needs private ones.
- `repo.getOwner()` returns `GHUserSummary` for organizations. `getType()` is a `String`.

Recommendation: `github.repositories()` reads only. `github.myself().repositories()` lists and creates.
`github.organizations().read("hub4j").repositories()` lists and creates for the organization. Decide before final whether
the owner type is `GHUserSummary` with `isOrganization()` or a common `GHAccountSummary`: the return type of `getOwner()`
cannot change later.

### 11. Tests cannot build what the library returns (ran) — blocks adoption, 6 projects mock

- `PagedIterable` is final with no public factory. A mock with only `iterator()` stubbed gives an empty `stream()` and
  `toList()`. (ran)
- Exception constructors are package-private. GBS and the modernizer create 404 exceptions in tests. (ran)
- A stub for `list(GHPullRequestQuery)` returns `null` when the code calls `list(q -> ...)`. (ran)

Fixes, all small:

```text
PagedIterable.of(List<T> items)                        // public, for tests and fakes
new GHNotFoundException(String message)                // public constructors
mock(GHPullRequests.class, CALLS_REAL_METHODS)         // document: lambda forms then reach the stubbed instance form (ran)
```

The third line works today because the lambda overloads only call the instance overloads. Put it in the guide's test
section, with `any(GHPullRequestQuery.class)` for the ambiguity.

### 12. Cost per entity (ran, read) — decides whether 2.0 finishes

Measured in the POC: 57 new main files and 4,166 lines for six entities. The pull request takes 14 files and 930 lines.
Each verb needs three public overloads on the collection and `update` needs two more on the object. Each new class also
needs an entry in `reflect-config.json` (30 added) and in the test's class list.

Cuts that change the public shape, so decide now:

- **Move `pageSize` to the result:** `list().pageSize(50)`. Then a list with no filters needs no query class. By the
  design's own count that is 153 of 274 lists. A filter that GitHub adds later arrives as a new `list(Consumer<XQuery>)`
  overload, which is compatible. `GHLabelQuery` and `GHPullRequestCommitQuery` are empty classes today.
- **Generate records and options from GitHub's OpenAPI description** before writing entity 7, not as "a later step".
  Hand-written records are also where item 6 goes wrong.
- **Generate or script** the reflection entries.

## Can wait

Additive after 2.0, in rough order of value.

| Topic | Evidence | Recommendation |
|---|---|---|
| A read that may find nothing | 1.x returns `null` from `user.getRepository`, `getReleaseByTagName`. `!= null` compiles and is always true (read). GBS, modernizer, detekt | One `find(key)` returning `Optional` on each collection that has `read`. One generic method in `GHEndpoint` serves all. Add the row to the migration table now |
| `getNodeId()` | mojito, and quarkus-github-bot's GraphQL. A JSON round trip drops `node_id` and every other unmapped field (ran) | Put it on the public base type |
| Back to the parent | `issue.getRepository()`: 9 uses in quarkus-github-bot, mojito, pierrot | `issue.repository()` returns the reference from item 4, no request |
| `HttpException` detail | bazel-steward matches "403" and "rate limit" in message text. 1.x headers are reachable only through `getCause()` | `getResponseHeader(name)`, `getResponseBody()`. A `GHRateLimitException` subclass |
| Lost connections | A plain `GHException` also means "offline" and "bad address" (ran) | A `GHConnectionException` subclass, so retry code need not inspect causes |
| User cache | 1.x shares one `GHUser` per login. The obvious port sends 321 requests where 1.x sent 221 (tools report ran it) | Show the `computeIfAbsent` map in the guide next to `readFull()`. No library cache |
| Search, total counts, uploads | github-contributors-list, pierrot, detekt | State that `search` is a sixth verb with its own result type that has `getTotalCount()` |
| Public base for ids | The Quarkus testing module needs `Class<T extends GHObject>` and `getId()` | Comes with item 7 |
| Mock matcher helper | `verify(pr).update(...)` on a lambda needs a captor and five lines | A small test artifact, later |
| Running 1.x and 2.x together | GBS and github-plugin expose `GitHub`, `GHRepository`, `GHEvent` in their own APIs, quarkus-github-app too | A guide page. The two versions have separate connector interfaces, so shared caches and rate limits need a recipe |
| HTTP caching | `GHEndpoint` goes through `Requester`, so connector caches still work (read). `reload()` under a cache may return the same data | One sentence in the guide |
| Naming of counts | `getCommentsCount`, `getCommitCount`, `getPublicRepoCount`, `getSubscribersCount` | Pick singular or plural before final; cheap now, a deprecation later |

## Gotchas for users

1. **`catch (IOException e)` still compiles and stops catching.** Legal whenever the `try` body has any other call that
   declares `IOException`. Verified shape in mojito (`GithubClient` has 13 `catch (IOException` blocks and its own helper is called inside them; the report says 10 have this shape)
   and GBS (25 `catch (FileNotFoundException)` in 7 files). Five projects are shown to be affected: GBS,
   quarkus-github-app, quarkus-github-bot, clearflask, mojito. Kotlin never warns. This is the largest migration risk and
   follows directly from the unchecked decision. I do not think it reverses that decision, because the package rename forces
   an edit of every file anyway, but the recipe that flags these blocks is not optional. (read)
2. **`list()` sends nothing until you loop.** A `try` around `list()` alone catches nothing; the 404 arrives in the loop.
   (ran) Rule 1 says `list` sends a request. Reword it.
3. **Reassignment breaks lambdas.** `issue = issue.update(u -> u.title(issue.getTitle() + "!"))` and a `reload()` loop
   followed by `pull.merge(m -> m.expectedHeadSha(pull.getHead().getSha()))` do not compile: the variable is no longer
   effectively final. (ran) The instance form is the way out; say so in the guide.
4. **An ignored result compiles.** `pr.reload();` and `issue.update(...)` without assignment do nothing visible. Add
   `@CheckReturnValue`.
5. **`c.body(body)` throws when `body` is null.** The guide's own migration table writes it that way. mojito passes an
   optional body. (ran) Keep "null is an error" in both `create` and `update` so the rule stays one rule, annotate the
   parameters `@Nonnull` so Kotlin and IDEs warn, and fix the table.
6. **The same code can send more requests.** Lazy loading filled a cached list in place. An immutable list cannot.
   bazel-steward goes from 92 to 122 requests with the obvious port and to 42 with a map. (tools report)
7. **`toString()` output and option `toString()` use wire names** (`per_page`, `new_name`). Fine, but tests that match text
   will see them. (ran)
8. **Mocks of the nouns.** `repo.labels()` on a plain mock returns `null`, and counts as an interaction:
   `verifyNoMoreInteractions(mocks.ghObjects())` appears 85 times in the Quarkus projects (checked).
9. **Labels in an `update` replace all labels**, while `addLabels` adds. Documented, still easy to get wrong.
10. **`head("fix")` gains the listed repository's owner.** Helpful, but it is the one place where options are not sent as
    written.

## Gotchas for maintainers

1. **Rule 5 is "at most", not "exactly".** A type has the fields we chose to map. Everything else is dropped on read and
   on write. (ran) Do not promise more in the design.
2. **`final` public methods in hidden base classes** break reflection (item 7). Never combine the two.
3. **Each entity is checked by hand against the schema.** Nothing in the POC fails when a record misses a required field
   or marks an optional one primitive. A test that compares records with the OpenAPI description should come before the
   seventh entity.
4. **Old servers and old fixtures.** GitHub Enterprise versions lack fields that github.com requires. Item 6's "reject
   JSON without required fields" needs a list of supported server versions.
5. **The JSON form is public.** `@JsonValue` on `record()` writes snake-case names and explicit nulls. Anyone who stores
   it depends on the record layout.
6. **Overload growth.** Adding a required value to a `create` means a new overload set of three. Adding
   `Consumer<A>` and `Consumer<B>` overloads on one method is impossible (same erasure), so an options type can never be
   swapped.
7. **Enum constants shared with 1.x names** (`GHIssueState`, `GHDirection`, `GHPullRequest.MergeMethod`) need their own
   review in the new package; the POC borrows them.
8. **The design's counts** (274 lists, 121 with filters, lambda timings) are not reproduced here. I did not check them.

## What downstream changes look like

Across the ten projects the pattern is the same. Mechanical renames cover most call sites. The work is in four places:
deciding summary or full for each signature, keeping what 1.x kept inside its objects, reviewing every `catch`, and
rewriting mocks. Three intermediaries (GBS, github-plugin, quarkus-github-app) expose our types in their own APIs, so their
users cannot move before they do.

| Problem | Main projects hit |
|---|---|
| Relies on lazy loading | 6: GBS, quarkus-github-app, quarkus-github-bot, clearflask, github-contributors-list, bazel-steward |
| Mocks library types | 6: GBS, github-plugin, modernizer, quarkus-github-app, quarkus-github-bot, mojito (and checkstyle) |
| `catch` that silently stops working | 5 shown: GBS, quarkus-github-app, quarkus-github-bot, clearflask, mojito |
| Starts from webhook payloads | 5: GBS, github-plugin, quarkus-github-app, quarkus-github-bot, clearflask |
| Creates or subclasses library objects or exceptions | 4: GBS, modernizer, mojito, clearflask (and checkstyle, pierrot) |
| Library types in its own public API | 3: GBS, github-plugin, quarkus-github-app |
| Reads a repository only for its address | 3: mojito, spring-cloud-release-tools, clearflask |
| Expects `null` for a missing object | 2: GBS, modernizer (and detekt) |
| Needs the repository of an issue or pull request | 2: quarkus-github-bot, mojito (and pierrot) |
| Helpers shared by issues and pull requests | 1: quarkus-github-bot (and pierrot) |

**Best case: one 404 (GBS).** 65 lines of iterator wrapper become:

```text
try {
    return repo.refs().list("tags").toList();
} catch (GHNotFoundException e) {
    return List.of();
}
```

**Typical case: the hidden request becomes visible (quarkus-github-bot).**

```text
// 1.x
if (sha.equals(pullRequest.getHead().getSha())) {
    if (pullRequest.getChangedFiles() > MAX_CHANGED_FILES) { ... }   // reloads, may replace the SHA just checked

// 2.x
GHPullRequest full = each.readFull();
if (!sha.equals(full.getHead().getSha()) || full.getChangedFiles() > MAX_CHANGED_FILES) { ... }
```

**Worst silent case: the retry that no longer runs (quarkus-github-app).** Unchanged code, compiles, and a revoked token
stays cached:

```text
try {
    return createInstallationClient(installationId);   // own method, still declares throws IOException
} catch (IOException e1) {                              // never entered in 2.x
    installationTokenCache.invalidate(installationId);
```

**Worse than today: issue and pull request helpers double (quarkus-github-bot).**

```text
// 1.x
void setIssueTitle(GHIssue issue, String title)        // receives pull requests too

// 2.x POC
void setTitle(GHIssue issue, String title)             { issue.update(u -> u.title(title)); }
void setTitle(GHPullRequestSummary pull, String title) { pull.update(u -> u.title(title)); }
```

### Where the reports are wrong or disagree

- **Jenkins sample 5** says `payload.getPullRequest()` "should probably be a `GHPullRequest`: a payload has the full
  fields". That holds only for `pull_request` events. The library's `pull_request_review` and
  `pull_request_review_comment` fixtures lack `merged`, `additions`, `labels` and `draft`. (checked) The bots report is
  right.
- **Tools report**, "objects work as map keys" is listed as an improvement with no caveat. It is true for users on one
  server and false across servers, for commits across forks, and for objects without an id (item 5).
- **Tools report** suggests that `null` could mean "leave out" in `create`. I recommend against: one rule for `null` is
  worth more than the convenience.
- **Jenkins problem 7** offers `@CheckReturnValue` or "`readFull()` returns itself" as alternatives. They solve different
  problems. Do both (item 9 and gotcha 4).
- **Bots problem 6** asks to give the short name to the summary. That reopens a made decision. The evidence is real
  (payloads and lists give summaries, so most signatures name the long type), but with `GHRepository extends
  GHRepositorySummary` the rule "accept the summary, return the full type" is teachable. I would keep the names.
- I found no other false claim in the ones I re-ran: the ambiguity errors, the mock behaviour, the `NullPointerException`s,
  the `toString()` failure, the 25 `FileNotFoundException` handlers and the 85 `verifyNoMoreInteractions` calls all
  check out.

## Questions only the maintainer can answer

1. **Is a reference type (item 4) acceptable as a third level**, given the class count? It is the single change that
   answers items 2, 3 and 4. Without it, what do `workflow_run.pull_requests[]` and `installation.repositories[]` return?
2. **Which GitHub Enterprise versions does 2.0 support?** Item 6 cannot be decided without it.
3. **`Optional` or `@CheckForNull`** for absent values? The POC uses nullable returns. Kotlin users prefer those; Java
   users forget the check.
4. **Is generating records and options from OpenAPI in scope for 2.0**, or does 2.0 ship with a subset of entities in the
   new style and the rest in the old style? Mixed styles in one package would undo rule 2.
5. **How many entities must 2.0 have in the new style?** GBS needs refs, branches, contents, hooks, statuses, teams, apps
   and rate limits, none of which is designed. "File or directory" on one address has no answer under the five verbs.
6. **Does `removeLabel` on an absent label throw?**
7. **Do 1.x and 2.x need a supported way to share one connection**, for the Jenkins plugins that hand a `GitHub` to each
   other? If yes, that constrains the connector interfaces in PR 1 of the plan.
8. **Is rc.10 still the target?** Items 3, 4 and 12 are each larger than the POC.
