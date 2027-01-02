# github-api 2.x: API design

Status: fourth version, 2026-12-26, with a proof of concept. The code is on branch `v2-api-poc`. The [user guide](user-guide.md)
shows the API from the caller's side. [Webhooks](webhooks.md) have their own design.
The [critique](critique.md) and the [downstream reviews](downstream) cover the first version, commit 1907f59e1: the last section
says what changed since. This design settles #589.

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

1. **Plural nouns are groups, and their verbs sit on them.** `repo.pullRequests()` has `items`, `pages`, `query`, `readPage` and `create`.
2. **Singular nouns are references.** Most have a key: `repo.pullRequest(5)` has `read`, `readOptional`, `update` and `delete`.
   `repo.latestRelease()` has none, because there is only one.
3. **Nouns, getters and `query` never send a request.** Getters start with `get`, `is`, `has` or `can`. Other verbs always send one.
   Reading `items`, `pages` or the result of `query` sends a request for each page as you reach it.
   A method whose Javadoc says "Sends no request" has `@CheckReturnValue`, so that SpotBugs and Error Prone report a caller who ignores the
   result. Most getters do not have it, because nobody expects one to do something. `V2CheckReturnValueTest` guards this.
4. **Objects never change.** `update`, `close` and `read` return a new object.
5. **A type has only fields that GitHub sends for it.** Partial objects have their own type.
6. **Null means that GitHub did not send the field.** An empty list means that GitHub sent an empty list.
7. **Actions return what GitHub returns**, as a type.

There is one way to do each thing, and a verb means the same everywhere:

| Verb | Meaning |
|---|---|
| `create` | Makes a thing. |
| `read` | Gets data. `readOptional`, `readRaw`, `readPage` and `readTotalCount` are forms of it. |
| `update` | Changes what the caller names, and keeps the rest. |
| `replace` | Changes what the caller names, and turns off the rest. GitHub decides whether an address has this or `update`. |
| `delete` | Deletes a thing. |
| `add`, `remove` | Change what belongs to a group. |
| `check` | Asks a question that GitHub answers with a status alone: 204 is true and 404 is false. It never returns data, and `read` never returns a boolean. |

Named actions, such as `merge` and `close`, create no object.

A check run is a thing at GitHub, so `checkRuns()` and `checkRun(id)` are nouns. They look like the verb `check`, but they send nothing.

A verb that lists or changes a group sits on the plural noun of the group, whatever GitHub answers with. The noun has `items` if GitHub
can list the things, and `create`, `add` or `remove` for changes. The verb returns what GitHub returns:

- `repo.languages().items()` gives each language, although GitHub sends one object with all of them.
- `repo.topics().items()` gives each name, and `repo.topics().replace(...)` returns the new names as `GHTopics`.
- `repo.traffic().topPaths().items()` and `topReferrers().items()` give the pages and the sites. `readViews` and `readClones` stay verbs of
  `traffic()`, because each reads one object with the totals.
- `installation.tokens().create(...)` and `repo.sbomReports().create()` make a thing that GitHub does not list, so there is no `items`.
  `repo.sbomReport(id).read()` reads a report.
- `issue.assignees().add("octocat")` returns the issue. It has no `items`, because GitHub has no list of them: `issue.read()` has them.
- `pull.reviewers().remove("octocat")` returns the summary of the pull request. It has no `items`, because GitHub sends users and teams
  in one object, which is not a list of one type. The summary has a getter for each.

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

A class ends in `Reference` if its `read()` returns a data object. The suffix tells `GHLabelReference`, the address, from `GHLabel`, the
data.

- The suffix also marks the address of one object that GitHub cannot read alone, such as `GHMemberReference` with `check()` and
  `GHRepositoryInvitationReference` with `update` and `delete`.
- An address that only offers actions, raw content or several reads has no suffix: `GHMarkdown` renders, `GHTarball` downloads, and
  `GHRepositoryStatistics` has a verb for each statistic. `GHMarkdownReference` would suggest a `GHMarkdown` to read, and there is none.

| GitHub schema | Summary | Full | Only in the full type |
|---|---|---|---|
| `pull-request-simple` | `GHPullRequestSummary` | `GHPullRequest` | mergeable, line counts, who merged it |
| `simple-user` | `GHUserSummary` | `GHUser` | name, company, counts, creation time |
| `minimal-repository`, `repository` | `GHRepositorySummary` | `GHRepository` | parent, source, subscriber count |
| `commit` | `GHCommitSummary` | `GHCommit` | line counts, files |
| `organization-simple-webhooks`, `organization-full` | `GHOrganizationSummary` | `GHOrganization` | name, company, counts, creation time |
| `issue`, `label`, `issue-comment` | none | `GHIssue`, `GHLabel`, `GHIssueComment` | lists return every field |

GitHub has two partial repository schemas, and the summary has the fields both share. GitHub has one commit schema and does not
say that lists leave out `stats` and `files`, so we define that summary by hand.

### More than one way to find an object

The parent holds the nouns and the collection holds the verbs. Another way to find an object is therefore another noun on the parent, not
a method of the collection:

```java
repo.releases().items();                            // the collection: items and create
repo.release(5).read();                             // GET releases/5
repo.latestRelease().read();                        // GET releases/latest
repo.releaseByTag("v1").read();                     // GET releases/tags/v1
```

Most types need only the plural noun and the singular one. GitHub's description has hundreds of `GET` paths that return one object, and few
kinds of object have a second selector:

| Object | Own address for each | One address for all | In 2.x |
|---|---|---|---|
| Release | id, `latest`, `tags/{tag}` | | `release`, `latestRelease`, `releaseByTag` |
| Pages build | id, `latest` | | one more noun |
| User | login, account id, the token's user | | `user`, `myself` |
| App installation | id, or by organization, repository or user | | a noun on each parent |
| File | path, `readme` | | `file`, one more noun for `readme` |
| Team | organization and slug, team id (deprecated) | | the first only |
| Workflow | | id or file name | `workflow(long)`, `workflow(String)` |
| Commit, Git tree | | SHA, branch or tag | `commit(String)` |
| Pages deployment | | id or commit SHA | one noun |
| Pull request artifact | | number or name | one noun |
| Copilot space collaborator | | name or numeric id | one noun |

A noun has the verbs that GitHub accepts at its address. `releases/latest` accepts only `GET`, so `latestRelease()` can only read, and
`assets()` is on the release that it returns. A workflow accepts its file name everywhere, so
`workflow("ci.yml")` has every verb.

Several addresses of one kind of object share a class if they have the same methods: `latestRelease()` and `releaseByTag(tag)` both give a
`GHPublishedReleaseReference`, and `installation()` gives a `GHAccountInstallationReference` on a user and on an organization. The addresses
differ, so the references are not equal. On a repository, `installation()` gives a `GHRepositoryInstallationReference`, because only that one
has `repository()`.

`directory(path).at(ref)` is the one noun on a collection. It selects the branch for the whole directory.

## Bytes

`readRaw` gets bytes instead of an object. The caller passes a function that reads the stream, and gets what it returns:

```java
long size = release.asset(7).readRaw(in -> Files.copy(in, target));
```

The library opens and closes the stream, so nobody can forget to. An error from GitHub throws before the function runs. A log has only
`readRaw`, because GitHub sends no object for it.

An upload is a `create` with a stream. It goes to another host, and the library derives that host from the address of the API. GitHub
also sends it as `upload_url`, but using that would cost a read.

## Files

A path means something only on a branch, so the branch is part of the address:

```java
GHFile file = repo.file("docs/index.md").at("main").read();
file.update("Fix a typo", content);                 // sends the SHA that this object has
repo.directory("docs").at("main").items();
```

- `at` also takes a tag or a commit. Without it, GitHub uses the default branch.
- `update` and `delete` are only on objects that GitHub sent, because GitHub requires the SHA of the content that they replace. A
  reference has no SHA. If someone changed the file in between, GitHub refuses the change.
- Both return a `GHFileChange` with the new commit. A deletion has no file. Returning only the file would lose the commit, and finding it
  takes a request that can return a later commit of someone else.
- GitHub uses one address for files and directories. `file(path).read()` on a directory throws an error that says so, and so does
  `directory(path).items()` on a file.

## Options

`query`, `create`, `update` and `merge` accept a lambda or an instance:

```java
repo.pullRequests().query(q -> q.state(CLOSED));

var closed = new GHPullRequestQuery().state(CLOSED);
repo.pullRequests().query(closed);
repo.pullRequests().query(closed.andThen(q -> q.base("main")));        // closed stays as it is
```

Each method has one signature, `query(Consumer<GHPullRequestQuery>)`. An options instance is itself a `Consumer` that copies its
values. Two overloads would make `query(any())` ambiguous in Mockito, and a stub for one form would miss the other.
`add` and `remove` of `pull.reviewers()` are the exception: they take logins, or options for teams too. A stub of the
second form needs `any(Consumer.class)`. So does `create(name, options)` of the repositories, beside `create(name, template)`.

- **Options hold only data.** They cannot send anything, so there is no `done()` to forget.
- **Options do not know their repository.** One query works for many. `head("fix")` gets its owner when `query()` runs.
- **Each call copies the values when it starts.** The lambda runs once, before the call returns.
- **`null` is an error.** To remove a value, call `clearBody()`. Leaving a value out keeps it. The message names the setter, and the `clear`
  method if there is one.
- **An `update` without values is an error.** It would send a request that changes nothing. An empty `replace` is fine, because it removes what the
  options leave out.
- **`clearX()` hides what goes over the wire.** GitHub wants null for some fields and an empty text for others, and a caller does not need to
  know which. The setter and the `clear` method overwrite each other, so the last call counts.
- **Required values are parameters** of `create`, so the compiler checks them.

### How GitHub removes a value

Its description does not say this, so we tested it on github.com on 2026-12-27: set a value, send null or an empty text, and read it back.

| Field | Null | Empty text | `clear...` sends |
|---|---|---|---|
| Description of a milestone | removes it | makes it empty | null |
| Due date of a milestone | removes it | is an error, and the date stays | null |
| Home page of a repository | removes it | makes it empty | null |
| Description of a repository | removes it | removes it | null |
| Text and title of a release | answers 200 and ignores it | makes it empty | an empty text |
| Label of a release file | refuses it with 422 | makes it empty | an empty text |
| Description of a gist | refuses it with 422 | makes it empty | an empty text |

After an empty text, the getter returns an empty text and not null.

Nobody tested the texts of a team or of an organization, so their options have no `clear` methods for texts yet.

## Lists

```java
for (GHLabel label : repo.labels().items()) { ... }                            // what GitHub lists by default
for (GHPage<GHIssue> page : repo.issues().pages(3, 5)) { ... }                 // three requests
for (GHIssue issue : repo.issues().query(q -> q.state(ALL).pageSize(50))) { ... }
for (GHPage<GHIssue> page : repo.issues().query(q -> q.state(ALL)).pages()) { ... }
GHPage<GHLabel> second = repo.labels().readPage(2);                            // one request
long total = repo.branches().readTotalCount();                                 // one request
```

| | `items()` | `pages()`, `pages(from)`, `pages(from, to)` | `readPage(n)` | `readTotalCount()` | `query(q)` |
|---|---|---|---|---|---|
| Collection | yes | yes, and with numbers if it is a `GHNumberedCollection` | if it is a `GHNumberedCollection` | if it is `GHCounted` | yes |
| Result of `query(q)` | it is the `Iterable` | yes, and with numbers if it is a `NumberedQuery` | if it is a `NumberedQuery` | if it is `GHCounted` | |
| Result of `pages(...)` | yes | it is the `Iterable` | | | |
| Directory, which GitHub does not split | yes | | | | |
| Search | | | | | `query(terms)`, `query(terms, q)` |

- **There is no `list()`.** It would be a verb that sends nothing, against rule 3.
- **`items()` returns an `Iterable`, and looping starts the requests.** The collection itself is not `Iterable`: it is an address, and
  Jackson, AssertJ and Kotlin treat an `Iterable` as data. It can become one later, and could not go back.
- **`items()` says what GitHub leaves out.** GitHub lists only open issues, and only the repositories that a user owns. The generator stops
  if GitHub hides items by default and the mapping does not say so.
- **`query(q)` returns a `PagedQuery`**, which is a `PagedIterable` with pages. `items()` promises only the
  `PagedIterable`, so pages have one path: `repo.labels().pages()`.

### Pages

The page size is part of the query. A query without one gets the default of the `GitHub`, which never changes:

```java
GitHub github = new GitHubBuilder().build();                 // 100, the most that GitHub allows
GitHub small = github.withDefaultPageSize(50);               // a copy
GitHub plain = github.withoutDefaultPageSize();              // the library sends no size, and GitHub uses 30
```

`github.getDefaultPageSize()` returns an `Optional<Integer>`.

Lists without filters take a `GHPageQuery`, which has only the page size.

`pages(...)` sends nothing and gives an `Iterable`, whose `items()` are the items on those pages. `readPage(n)` is the verb for one page: it sends
one request at once. `pages(from, to)` sends no request after page `to`. The library asks for the first page by number, and then follows GitHub's links. There
is always one page: an empty list has an empty page, and so has a page after the end. This lets a search with no results still say that it
was incomplete.

A page number means little while the list changes. If someone opens an issue between two requests, the last item of one page is also the
first of the next. This is the same for `items()`.

### Lists without page numbers

GitHub does not count the pages of every list. In some, each page names the next one with a cursor, with the last id or with a token. Page 3 of
such a list means nothing: `GET /users?page=3` answers with the first page. So the types say what a list can do, and calling the rest does not compile:

| Collection | Result of `query(q)` | Adds |
|---|---|---|
| `GHCollection` | `PagedQuery` | `items()` and `pages()`, which every list with pages has |
| `GHNumberedCollection` | `NumberedQuery` | `pages(from)`, `pages(from, to)` and `readPage(n)` |
| `GHCountedCollection` | `CountedQuery` | `readTotalCount()` |

- **Each type extends the one above it.** A total without page numbers does not occur in a list that we map. GitHub's usual way to tell a total is the number
  of the last page, so the third type extends the second.
- **The names say what a caller gains.** The base has no word such as "cursor", because every list has what it offers. `Numbered` stands beside `Counted`.
- **The generator picks the type** from the parameters in GitHub's description: see [its guide](generator.md#add-verbs). There is no list by hand.
- **A `GHPage` has no number.** It could be wrong for the lists without numbers, and the caller who asked for a page knows its number.
- **A caller goes on later with `since`**: `github.users().query(q -> q.since(lastId))`. It is an option like the others, because GitHub describes it as one.
- **`github.publicRepositories()` has no page size.** GitHub always sends 100 and ignores `per_page` there, so the library does not send it and the
  query has no `pageSize`.
- **`toList()` throws on `github.users()`, `github.organizations()` and `github.publicRepositories()`**, for the items, a query and the pages.
  They list all of GitHub, so nobody can load them whole. `stream().limit(n)` works. `tooLong: true` in the mapping does this.

The lists without page numbers are `github.users()`, `github.organizations()`, `github.publicRepositories()` and `organization.externalGroups()`. GitHub's description calls
the `page` of the last one a token.

The issues of a repository are between the two. GitHub documents `page` and accepts it, and its links have a cursor too. In a repository with
very many issues, it answers a high page number with status 422 (checked on 2026-12-30: page 100 of 100 items). `items()` and `pages()` follow the links and go on.
So the issues have page numbers, and the Javadoc of `GHIssues` names the limit.

### Totals

`readTotalCount()` asks for one item per page. Some answers hold the total. In the others, the number of the last page is the total.

GitHub never links to the last page of a repository's issues, whatever the filter. That belongs to the address and does not change from one
call to the next, so the type says it. Collections and queries with a total implement `GHCounted`, and `repo.issues()` has no
`readTotalCount()`: calling it does not compile. A search can count issues. If GitHub leaves out the total where we expect one, the method
throws a `GHException`.

GitHub limits some lists, and most totals stop at the limit (checked 2026-12-31):

| List | GitHub returns | GitHub counts | Without the limit |
|---|---|---|---|
| Commits of a pull request | 250 | 250 | `GHPullRequest.getCommitsCount()` |
| Files of a pull request | 3,000 | 3,000 | `GHPullRequest.getChangedFilesCount()` |
| Events | 300 | 300 | |
| Issue events of a repository | 30,000 | 30,000 | |
| Workflow runs with a filter | 1,000 | 2,500 | |
| Workflow runs without a filter | not checked | 40,000 | |

These lists keep `readTotalCount()`, because the total is right below the limit. The Javadoc names each limit.

GitHub's description does not say which lists have the link. The mapping does, after a check against GitHub. A list that nobody could check
counts as one without a total, because adding the method later breaks nobody. The invitations of a repository are such a list.

## Members

Some collections hold objects that exist without them. `add` and `remove` change who belongs to a repository, and create no user:

```java
Optional<GHRepositoryInvitation> invitation = repo.collaborators().add("octocat", c -> c.permission("triage"));
boolean member = repo.collaborator("octocat").check();
repo.collaborators().remove("octocat");
```

- GitHub has no object for one collaborator. It answers with status 204 or 404, so the reference has `check()` and no `read()`. Other `GET`
  operations answer with a status only, too.
- `add` returns what GitHub returns (rule 7): an `Optional` with the invitation, which is empty if the user needs none. A verb whose answer
  can be missing returns `Optional`, like `readOptional`. Getters return null instead, because most of their values can be missing.
- The list gives a `GHCollaborator`, which holds a `GHUserSummary` and the permissions. It has no address, because GitHub's address in it is
  the one of the user.
- GitHub cannot read one invitation. `repo.invitation(id)` has `update` and `delete`, and the list has the data.

## Search

A search has only `query`, because GitHub requires terms:

```java
GHSearchResults<GHIssue> found = github.search().issues().query("repo:o/r is:open", q -> q.sort(Sort.UPDATED));
for (GHSearchPage<GHIssue> page : found.pages()) {
    System.out.println(page.getTotalCount() + " " + page.isIncomplete());
}
```

- **The items are the same types as elsewhere.** GitHub has a schema of its own for them, which adds only a score.
- **A search can be incomplete.** GitHub stops when it runs out of time and says so on each page. Looping over the items hides it, so
  `pages()` and `readPage` give a `GHSearchPage` with the items, the total and `isIncomplete()`.
- **GitHub returns at most 1,000 results.** Iterating stops there without an error, and the total can be higher. `readPage`
  throws beyond it.
- **A result for code is not a file.** `GHCodeSearchResult` holds the file and its repository.

GitHub writes some addresses with the id of the repository: `/repositories/1/contents/a.txt`. They work, but would not have the same
address as `/repos/o/r/contents/a.txt`. The library builds the address from the name of the repository, which is beside them.

## Settings that replace each other

GitHub's request for branch protection replaces every setting. A method named `update` would turn off what the caller forgot:

```java
protection.replace(p -> p.enforceAdmins(true));                        // turns off everything else
protection.requiredReviews().update(r -> r.requiredApprovals(2));      // changes only that
protection.replace(protection.read().toOptions().allowDeletions(true));
```

- Many operations of GitHub are named "set" or "replace". They get this verb.
- GitHub reads and writes these settings in different forms. `toOptions()` converts them, by hand.
- `toOptions()` copies only the settings that this version of the library knows. If GitHub adds one, `replace` turns it off. A request
  that merges in the library would have the same problem and hide it.
- Two callers that read, change and replace at the same time overwrite each other. GitHub offers nothing against that.
- Options can have options of their own: `p.requiredReviews(r -> r.requiredApprovals(2))`. The same class serves the part's own
  `update`.

## Lists with several types of item

A timeline holds labels, comments, commits and more, and they share almost no fields. Each shape has a type:

```java
for (GHTimelineItem item : issue.timeline().items()) {
    if (item instanceof GHTimelineComment comment) {
        System.out.println(comment.getComment().getBody());
    } else if (item instanceof GHTimelineLabelChange change) {
        System.out.println(change.getActor().getLogin() + " " + change.getEvent() + " " + change.getLabelName());
    }
}
```

```text
GHTimelineItem                the kind, which is all that every item has
  GHTimelineEvent             + id, actor, time: also for every kind that the library does not know
    GHTimelineLabelChange     + the label
    ...
  GHTimelineComment           holds a GHIssueComment, with its verbs
  GHTimelineCommit            what Git knows: no actor and no id
```

- One class with every getter would break rule 5: most getters would return null for most items.
- Callbacks such as `onComment(c -> ...)` need one method per type, and make it hard to stop early. They can come later, on top of this.
- The classes are not `sealed`: a new subtype could break callers that match every type. `getEvent()` is a `String`, because GitHub sends kinds that its description
  does not have, such as `merged` and `head_ref_force_pushed`.
- A later version can give a kind its own subclass of `GHTimelineEvent`. Code that expects `GHTimelineEvent` still works.
- Items have no address, so an item equals only itself.

GitHub has two more such lists: the events of an issue, and the rules of a branch. Both work the same way. `GHIssueEvent` is the base of
`GHIssueLabelEvent`, `GHIssueAssignmentEvent` and so on. An issue event has an address, unlike an item of a timeline. `getIssue()` is null
for the events of one issue, because GitHub sends the issue only with an event of the repository or a single event.

## Objects without an address

GitHub sends some objects without saying where they are, such as an autolink, a variable or a collaborator. The request knows. So the library
gives its address to the objects in the answer, and `autolink.delete()` works. An object from stored JSON has no request, and its verbs throw
a `GHException`.

Every reference in a repository has `repository()`, which cuts the address and sends nothing.

## A repository from a template

GitHub has two operations that create a repository. `POST /user/repos` and `POST /orgs/{org}/repos` take more than 20 values.
`POST /repos/{owner}/{repo}/generate` takes a name, an owner, a description, and whether to be private or to copy all branches. GitHub documents no other
setting there.

```java
github.organization("o").repositories().create("new", template, t -> t.includeAllBranches(true));
```

- **`create` is on the collection that gets the new repository**, like every other `create`. The library sends the login of the organization as `owner`.
  For your own account it sends none, because that is GitHub's default. So the options have no `owner`, which could contradict the collection.
- **The template is a parameter and not an option.** With `create("new", c -> c.fromTemplate(template).licenseTemplate("mit"))` the compiler accepts
  a license that GitHub does not take there. The library could only throw when it runs. An option would also change the address of the request, and options hold only
  data.
- **The credentials are the ones of the collection**, also if the template comes from another `GitHub` or from a payload.

## Organizations

`getOwner()` returns a `GHUserSummary` for users and organizations, because GitHub sends the same fields for both.
`getType()` tells them apart, and `organization()` gives the organization with that login:

- `github.user("o").repositories()` lists the public repositories.
- `github.organization("o").repositories()` also lists the private ones that the token can see, and has `create`.

A user and an organization with the same login have different addresses, so they are not equal and `isAddressEqual` is false.

## Missing and unknown values

- Records and getters use `Integer`, `Long` and `Boolean`. `if (pull.isMerged())` throws if the value is missing. A primitive
  would answer `false`.
- Ids, sizes, disk usage and download counts are `Long`, because they can exceed an `Integer` and GitHub gives no range. The generator knows them by
  name. Line numbers and the other counts are `Integer`.
- Ids stay `Long` and do not become `String`, as in 1.x, so code that moves keeps its types. GitHub sends the numeric id of a notification or an
  event as a text, and it is a `Long` too. An id that is not a number is a `String`, such as the one of a gist and every node id.
- A missing list is null. An empty list is empty.
- Records store enums as `String`. The getter returns null for a missing value and `UNKNOWN` for one that this version does not
  know. Options refuse to send `UNKNOWN`.
- Each enum getter has a second one with the text that GitHub sent: `getState()` and `getStateString()`. The generator writes both. A list
  has a list of texts. The action of a webhook payload already has `getActionName()`.
- The library logs a value that it does not know once for each enum, not on every call. It remembers a limited number of them.
- For `GHMergeableState`, GitHub itself sends `unknown` while it works out whether a pull request can merge. That is `UNKNOWN` too and is not
  logged. The text tells the two apart.
- `ALL` is a state to search for, not a state an issue has, so it is only in the query's own enum.

Because every field can be missing, we need no list of the fields each GitHub Enterprise version sends.

### Numbers

A getter for the number of some things ends in `Count`: `getCommitsCount()`. Without it, the name promises the things, as `getCommits()` does.

- `getAdditions()`, `getDeletions()` and `getChanges()` count lines and keep the names of 1.x and of GitHub.
- `GHReactionCounts` says it in its own name, so it has `getHeart()`.
- A size, a limit and a position are not numbers of things: `getSize()`, `getRemaining()`, `getLine()`.

### Types that look alike

One set of values in GitHub's description gets one type. Two sets that GitHub describes apart keep two types, also if they have the same
values today.

- **One: `GHRunStatus`** for check runs, check suites, workflow runs, jobs and steps. GitHub makes a check run for each job, and describes the
  status of all of them with the same values and almost the same words.
- **Two: `GHCheckRunConclusion` and `GHWorkflowConclusion`.** Only a workflow run or a check suite can end with `STARTUP_FAILURE`.
- **Two: `GHIssueState` and `GHMilestoneState`.** Nothing ties a milestone to the states of an issue. A pull request uses `GHIssueState`,
  because GitHub treats each pull request as an issue.
- **Two: `GHStatusCheck` and `GHStatusCheckRuleCheck`.** One belongs to the protection of a branch and one to a rule. The two features can
  change apart, and GitHub already names the app `app_id` in one and `integration_id` in the other.

### Permissions and roles

GitHub has several sets of permissions with overlapping names. An organization can also define roles of its own.

- **`String` where such a role can occur:** the `permission` that adds a collaborator or a repository of a team, `GHTeamSummary.getPermission()`,
  and every `getRoleName()`. The payload of the event `member` has text too, because GitHub does not describe the values after an edit.
- **`GHPermissionType` for the old set** of admin, write, read and none: the default permission of an organization, to read and to set, and the
  permission of a collaborator. The value that a getter returns fits the option.
- **`GHInvitationPermission` for invitations**, which GitHub describes as a closed set with other names.
- **An enum inside the options where one request has a set of its own.** A new team accepts pull and push, a change of a team also accepts
  admin, and the filter for collaborators has six values. One shared enum would offer values that GitHub refuses.

## Equality

`equals` is strict: two objects are equal when they have the same address and the same data. A reference equals another reference at
the same address, and never an object that has data. A summary never equals a full object. An object without an address equals only itself.
`equals` and `hashCode` decide whether an object is already in a set, so use `equals` for sets and maps.

`isAddressEqual(other)` is true when both have the same address: the server, the path and the key. It compares no data. GitHub ignores
case in logins and repository names, and so does the comparison.

| Address | `isAddressEqual` with what GitHub returns for it? |
|---|---|
| `workflow(172)` | yes |
| `workflow("ci.yml")` | no, GitHub sends the address with the id |
| `latestRelease()`, `releaseByTag("v1")` | no, the same |
| `file("a").at("main")` | yes |
| `file("a")` | no, GitHub adds the name of the default branch |

For one entry per GitHub object in a set or a map, use references as the keys, because references at one address are equal. A set of the
objects that `read()` returns keeps one entry per content: two reads around a change make two entries.

- An object read before a rename is not equal to one read afterwards, because their data differs.
- There is no comparison that ignores missing fields. The library cannot tell a value that someone removed from one that GitHub did not send.
- JSON parsed without a connection belongs to no server. It has no address, so it equals only itself.

### Which answers are snapshots

A `GHSnapshot` is what GitHub stores about one thing, at one time. What `read()` returns is one, and so is each item of a collection.
Both also extend `GHReference`. If GitHub gives the thing no address, it has none, so it equals only itself, such as a `GHEmail`.

These answers are plain classes, with getters alone:

- **A part of another object**, such as `GHUserPlan`.
- **What an action did:** `GHBranchSync`, `GHFileChange`, `GHInstallationToken`, `GHPullRequestMergeResult`, `GHTopics`, `GHWorkflowDispatch`. Nobody can read
  it again.
- **What GitHub computes when someone asks:** `GHCollaboratorPermission`, `GHSbom`, `GHLanguage`, and the types of `statistics()` and `traffic()`. No verb
  changes it, so a caller compares the getters that matter.

An object's address comes from the `url` that GitHub sent, which has the current name even if the caller used an old one. A
repository uses `full_name` first, because webhook payloads put a web address in `url`.

## Issues and pull requests

`GHIssueOrPullRequest` is a public interface with the shared getters, `comments()`, `labels()`, `timeline()` and `issue()`. `GHIssue` and
`GHPullRequestSummary` implement it. `issue()` gives the issue with the same number, where GitHub keeps labels, assignees and
comments.

A pull request has four shortcuts to its issue: `comment(id)`, `comments()`, `labels()` and `timeline()`. They are what most callers of a
pull request look for on the pull request itself. The rest is only on `issue()`: `assignees()`, `lock`, `events()`, `reactions()`. A shortcut
is a second way to do one thing, so we add another only if callers look for it in the wrong place. Its verbs must
not return the issue: `issue.assignees().add` returns a `GHIssue`, and the caller of a shortcut would lose the pull request.

It is an interface because both types already extend their own reference. Only the library implements it, so later versions can
add methods.

## Records inside

Each class wraps a record from `org.kohsuke.github.v2.internal.records`. The record has the fields of GitHub's schema that the mapping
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
- If GitHub's answer is good and reading it fails, that is a plain `GHException` too. It has no status, because 200 is no error.
- A lost connection is a plain `GHException` with the `IOException` as its cause.

GitHub answers 404 for a missing object, a missing parent and a token without access. The library cannot tell them apart.

## What GitHub makes later

GitHub answers some requests with status 202 and does the work in the background. A method for one of those sends its request and returns
a `GHPending<T>`, and the caller decides whether, how long and how often to ask again. The library starts no thread.

| Answer | Examples | Result |
|---|---|---|
| The same request answers 202 until the data is there | statistics, `sbomReport(id).read()` | `GHPending<T>` |
| A new object that GitHub creates after the answer | `forks().create()` | `GHPendingFork`, which also has the address |
| Something new can happen at any time | `notifications().poll(q)` | `GHPending<GHNotificationUpdates>`, and `next()` for the one after it |
| There is nothing to get | cancel a run, update a branch, mark as read | `void` |

- `GHPending` is the only object that changes, because its purpose is to wait for a change.
- A fork is ready when GitHub finds its default branch, because the repository can exist before its commits. This ran only against a fake
  server.
- GitHub no longer answers 304 for unchanged notifications (checked 2026-12-27), so `poll` uses `since` and leaves out what the caller has.
- `await()` gives up after a minute. For notifications it has no limit, because GitHub wants a minute between two requests, and nobody knows
  when the next notification comes. So `updates.next().await()` is enough, and there is no `awaitNext()`.
- When the time is over, `await` polls once more. Without that, a wait shorter than the strategy's first delay could never find the result.
- `getResult()` sends nothing, like every getter. `poll()` and `await()` are verbs.
- At least a second passes between two requests, or longer if GitHub asks for that. The first request and failed ones count. `poll()` never
  waits, so it returns empty if it is too early.

A question about the user of the credentials that GitHub answers with a status alone is a noun with `check()`: `repo.starred().check()` and `gist.starred().check()`. The same noun has the changes, `repo.starred().add()` and `repo.starred().remove()`, as
`myself().following()` does. Verbs `star` and `unstar` beside the noun would be a second place for one thing.
A getter such as `isStarred()` would look as if it sent nothing.

## Names

A name that is empty, `.` or `..`, or has such a part, throws before any request.

## Tests of callers

- `PagedIterable.of(items)`, `PagedQuery.of(items)`, `NumberedQuery.of(items)`, `CountedQuery.of(items)`, `GHSearchResults.of(items)`, and public constructors for pages and exceptions
- `options.matches(...)`, which accepts a lambda or an instance: `argThat(closed::matches)`

## Beside the old API

The new API is in `org.kohsuke.github.v2`, in the artifact `github-api-v2` for Java 17. One application can load that jar beside the 1.x jar: both have different
packages, module names, loggers and system properties, and neither needs the other. The old API stays as it is.

The directory `github-api-v2/` has everything of 2.x, with a build of its own. The build in the root does not read it, so its releases and its Java
version stay as they are. The v2 build takes 1.x from the released jar 1.331, as an optional dependency for the adapters. Its tests read the
answers that 1.x recorded from `../src/test/resources`. `CoexistenceIT` loads the two finished jars together.

- **The two share no types.** A 1.x `GitHub` does not fit into the new API. We gave up an earlier promise for that: a Jenkins plugin that gets a 1.x
  `GitHub` from another plugin cannot move by itself. The plugin that builds the `GitHub` has to offer its connector and its credentials as well, or a 2.x
  `GitHub`. The [user guide](user-guide.md#beside-1x) shows the code.
- **`org.kohsuke.github.v2.compat` is optional.** `V1Adapters` turns a connector and a credentials provider of 1.x into those of 2.x. It is the only class that
  names 1.x types, so 2.x works without the 1.x jar. It converts no objects: pass their names and numbers.
- **Both packages have a `GitHub`, a `GHIssue` and so on.** Import the 2.x types by their full names. If a file needs both types of one name, import
  one and write the full name of the other in the code, such as `org.kohsuke.github.GitHub`.
- **Helpers have no `public`.** They stay in the package of the API, because a move to an internal package would make them public.

| Package below `org.kohsuke.github.v2` | Contents |
|---|---|
| (itself) | What callers use, and `GitHubBuilder` with the handlers and checkers for limits |
| `connector`, `authorization` | What callers can implement: the HTTP client and the credentials |
| `extras`, `extras.okhttp3` | Connectors for the HTTP client of Java and for OkHttp |
| `compat` | The adapters for 1.x |
| `internal`, `internal.records` | The engine and the data. They can change in any release. |

`V2ArchTest` guards this: 2.x depends on no 1.x type outside `compat`, and no public method shows an internal type.
`GeneratedCodeTest` fails if a class becomes public and neither the mapping nor the list in the test names it. `V2NativeImageTest` checks the configuration for
native images.

### The engine is a copy

The engine started as a copy of the 1.x one, without what 2.x does not use. **Port a fix of one engine to the other by hand**, and check whether the
other has the bug before you do. The tests of the two are apart as well.

| 1.x | 2.x |
|---|---|
| `GitHubClient`, `GitHubRequest`, `GitHubResponse`, `Requester` | the same names in `v2.internal`. `Requester` also builds the request. |
| `PaginatedEndpoint` and its parts | `PaginatedEndpointPages`, `PageSource` |
| `GHRateLimit`, `GitHubRateLimitChecker` | `RateLimits`, `GitHubRateLimitChecker` |
| `GitHubRateLimitHandler`, `GitHubAbuseLimitHandler` | the same names, and `LimitErrors` |
| `JWTTokenProvider` with jjwt 0.11 or later | `JWTTokenProvider` with jjwt 0.12 or later, without reflection |

## How the code fits together

| Class | Job |
|---|---|
| `GitHubBuilder`, `GitHub` | Make and hold the connection. |
| `GitHubClient` | The engine: credentials, limits, redirects, retries, and exceptions for the caller. |
| `Requester` | Builds one request. |
| `GHEndpoint` | One address. Sends requests, compares addresses. |
| `GHReference` | Base of references and objects: equality and `toString`. |
| `GHSnapshot` | Interface of objects that have data. `equals` compares their records. |
| `GHCollection` | Base of collections: `items` and `pages`. |
| `GHNumberedCollection`, `NumberedQuery` | Lists whose pages have numbers: `pages(from)` and `readPage`. |
| `GHCounted`, `GHCountedCollection`, `CountedQuery` | Lists whose total GitHub tells: `readTotalCount`. |
| `GHPullRequests` and the like | One collection: `query` and `create`. |
| `PageSource` | Requests the pages and the total of one list. |
| `GHOptions`, `GHQuery` | Base of all options, and of those with a page size. |
| `*Record` | The data. |

The base classes are public with package-private constructors. Public methods in hidden base classes fail under reflection.

## What the POC covers

The POC maps the operations that 1.x reaches, and the payloads of webhook events. It leaves out the
operations that need no mapping, and `settled` in the mapping gives the reason for each.

## Probes

The first entities were alike. A probe is an entity that we expect to break a rule. We write the caller's code first, then make the
generator produce it.

| Probe | What broke | What we did |
|---|---|---|
| Files | One address holds a file or a directory | Two nouns, and an error that names the other |
| Files | A change needs a value that only a read gives | `update` and `delete` on the object, not on the reference |
| Files | `update` cannot return the new object: GitHub sends a file and a commit | `GHFileChange` |
| Files | The caller chooses the address of a new object | `create(path, ...)` with PUT |
| Files | A raw read of a directory returns its list as JSON | `readRaw` throws |
| Releases | An object without a key, and three addresses for one release | `latestRelease()` and `releaseByTag(tag)` can only read |
| Releases | Bytes in both directions, and a second host | `readRaw`, and `create` with a stream |
| Runs | Lists inside an object with the total | `readTotalCount()`, on every list whose total GitHub tells |
| Runs | Two kinds of key for one workflow | `workflow(String)` and `workflow(long)` |
| Runs | GitHub accepts `cancel` and `rerun` and sends nothing | They return `void`. Read the run to see its status |
| Runs | An attempt has the fields of a run, but another address and other verbs | `GHWorkflowRunAttempt`, a type of its own |
| Runs | Starting a workflow returns a run only on new servers | `Optional`, which is empty on the others |
| Protection | The request turns off what it leaves out | The verb `replace`, `toOptions()`, and `update` for the parts |
| Protection | Settings inside settings | Options with options of their own |
| Protection | GitHub sends no name and no branch, only an address | The endpoint comes from the whole address |
| Protection | No check of an app means "any app" when reading, and "choose one" when writing | `toOptions()` sends -1, GitHub's number for any |
| Timeline | Many types in one list, some undocumented | Subtypes, and a type for the rest |
| Timeline | A comment in it is a whole object | `getComment()` returns a `GHIssueComment` |
| Collaborators | GitHub says with a status only that one exists | `check()` |
| Collaborators | Adding one creates an invitation, or nothing | `add` returns an `Optional` |
| Collaborators | An invitation has verbs but no read, and its address has the id of the repository | A reference without `read`, and an address from the name |
| Search | Each page can be incomplete, and the results end at 1,000 | `GHSearchResults`, whose `pages()` say so |
| Search | The address of a found file has the id of the repository | The result gives the file its address |
| Search | One enum mixes `reactions-+1` and `reactions-thinking_face` | The generator writes the exceptions |
| Webhooks | An app needs the payload before it has a client | `GHEventPayload.parse`, then `bind(github)` |
| Webhooks | The text of the action is in the parent, and its values belong to the event | `getActionName()` on the parent, `getAction()` with an enum on the event |
| Webhooks | A field can be in some actions only | A payload has the fields of all its actions. Null covers the rest |
| Webhooks | Ids over 2,147,483,647, which the description does not mark as 64 bits | Every id is a `Long` |

All probes are done. No probe broke the split into references, collections, summaries and full objects.

These came up and are not solved:

- **The client drops the body of most answers with status 202.** `forks().create` reads it. The others say nothing that a caller misses, except
  the 202 of a new deployment, whose text says that GitHub merged the default branch.
- **An upload loads the whole file into memory.** The engine keeps the body, so that it can send it again.
- **`GHWorkflowRun` and `GHWorkflowRunAttempt` have no common type.** `GHIssueOrPullRequest` is the example if callers need one.
- **The writes of branch protection ran only against a fake server.**
- **An installation of an enterprise app** has an enterprise as its account. The library shows only its id and its web address.
- **The list of a directory calls a submodule a file.** `read()` gives the correct type.

## Scope of the first release

The first release of `github-api-v2` covers what 1.x covers, and the POC has that. The rest of GitHub's API comes in later releases.

The artifact has no class of the old API, so it cannot mix the two styles: every getter in it follows rule 3. Releases of `github-api` do not
include `github-api-v2`. The two have separate builds, and the release workflows build and publish only `github-api`.

Nobody has decided the version of the first release. The one in `github-api-v2/pom.xml` is a placeholder.

## Generation

Every entity by hand is too much code, so a generator writes most of them.
[Its guide](generator.md) says how to use it.

It writes every class except the shared base classes, `GitHub`, and the few that `GeneratedCodeTest.everyOtherPublicClassIsIntended` lists. It
also writes the native-image lists.

It found problems that hand-written code hid: `GHIssueStateReason` lacked `DUPLICATE`, and GitHub's description gives no format for the
avatar address of an organization.

- **Input:** a pinned copy of GitHub's OpenAPI description, and a mapping file that we write. The mapping has what the description
  does not: type names, nouns, which schemas form a summary and its full type, and names to keep from 1.x.
- **Output:** records, getters, options, enums, references, collections, webhook payloads and native-image lists.
  `GeneratedCodeTest` checks every field and request parameter from the mapping.
- **By hand:** `GHEndpoint`, `GHReference`, `GHOptions`, the base classes of collections, `PagedIterable`, exceptions, and methods that do more than one request or
  need a rule of their own.
- **We commit the output.** A GitHub change then arrives as a pull request with a diff that we review. Users and the build do not
  run the generator.
- **Check:** a test fails if a generated file differs from what the mapping gives.

Removing a field from the description must not remove a getter within 2.x. The build will compare each release with japicmp after the first one.

## Next steps

1. **The rest of GitHub's API.** The 2.x API covers what 1.x has. New entities come in groups small enough
   to review.
2. **Migration recipe.** It must flag `catch (IOException e)` and `catch (FileNotFoundException e)` blocks that still compile but
   never run. Five of the ten projects have them.
3. **A release of the artifact.** The build makes the jar, and nothing publishes it yet. After the first release, add japicmp with that release
   as the baseline.

## What changed after the critique

| Critique item | Result |
|---|---|
| 1. Names need validation | Fixed, with a test |
| 2, 4. Address needs `url`, nothing works without a read | References |
| 3. Webhooks | [Separate design](webhooks.md) |
| 5. Equality | `equals`: same address and data; `isAddressEqual`: the address |
| 6. Missing values | Nullable types, `UNKNOWN` |
| 7. No shared type for issues and pull requests | `GHIssueOrPullRequest` |
| 8. Actions return too little | They return GitHub's answer: the comment, the labels, a merge result |
| 9. `readFull()` and `reload()` | Both are `read()` |
| 10. `github.repositories()` | Replaced by `github.repository(name)` and `github.myself().repositories()`, and `github.organization(name).repositories()` |
| 11. Tests | One signature, `matches`, `PagedIterable.of`, public constructors |
| 12. Cost per entity | One method in place of two overloads. A generator writes most classes |
