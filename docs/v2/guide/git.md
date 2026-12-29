# Git data, commits and deployments

## References

| 1.x | 2.x |
|---|---|
| `repository.getRef("heads/main")` | `repo.ref("heads/main").read()` |
| `repository.listRefs()` | `repo.refs().items()` |
| `repository.listRefs("tags")` | `repo.matchingRefs("tags").items()` |
| `repository.createRef("refs/heads/new", sha)` | `repo.refs().create("refs/heads/new", sha)` |
| `ref.updateTo(sha, true)` | `ref.update(sha, u -> u.force(true))` |

You read a reference by its name without `refs/`, and create it with `refs/`. GitHub works that way.
`matchingRefs("heads/a")` finds each reference that starts with this text, such as `heads/a` and `heads/abc`.

## A commit with several files

| 1.x | 2.x |
|---|---|
| `repository.createTree()...create()` | `repo.trees().create(options)` |
| `repository.createCommit()...create()` | `repo.commits().create(message, treeSha, options)` |
| `repository.createBlob()...create()` | `repo.blobs().create(bytes)` |
| `repository.getTreeRecursive(sha, 1)` | `repo.tree(sha).readRecursive()` |
| `repository.readBlob(sha)` | `repo.blob(sha).readRaw(reader)` |

```java
GHRef main = repo.ref("heads/main").read();
GHBlobSummary logo = repo.blobs().create(content);                  // bytes need a blob, text does not
GHTree tree = repo.trees().create(t -> t
        .baseTree(main.getObjectSha())
        .file("docs/a.txt", "text")
        .executable("run.sh", "#!/bin/sh")
        .blob("logo.png", logo.getSha())
        .delete("old.txt"));
GHGitCommit commit = repo.commits().create("Move the documents", tree.getSha(), c -> c.parents(main.getObjectSha()));
main.update(commit.getSha());
```

- Without `baseTree`, the new tree has only the files that you name.
- Without `parents`, the commit has no history.
- No branch has the commit until you update a reference.

## Tags

`repo.tags()` lists names and commits. An annotated tag is an object of its own, and needs two requests:

```java
GHTagObject tag = repo.tagObjects().create("v1", "First release", "6dcb09b", GHGitObjectType.COMMIT);
repo.refs().create("refs/tags/v1", tag.getSha());
```

## Comparisons and merges

| 1.x | 2.x |
|---|---|
| `repository.getCompare("main", "dev")` | `repo.comparison("main", "dev").read()` |
| `compare.listCommits()` | `repo.comparison("main", "dev").commits().items()` |
| `branch.merge("dev", message)` | `repo.merge("main", "dev", m -> m.message(message))` |
| `repository.sync("main")` | `repo.syncFork("main")` |

```java
GHComparison comparison = repo.comparison("main", "octocat:dev").read();
System.out.println(comparison.getAheadCount() + " ahead, " + comparison.getFiles().size() + " files");

Optional<GHCommitSummary> merged = repo.merge("main", "dev");       // empty: main has all commits of dev
```

- One `read()` has up to 250 commits and 300 files. `commits()` has all commits, on pages.
- 1.x returned `null` if there was nothing to merge.
- If the branches conflict, `merge` throws an `HttpException` with status 409.

## Commit statuses and deployments

| 1.x | 2.x |
|---|---|
| `repository.createCommitStatus(sha, state, url, text, context)` | `repo.commit(sha).statuses().create(state, options)` |
| `repository.listCommitStatuses(sha)` | `repo.commit(sha).statuses().items()` |
| `commit.listPullRequests()` | `repo.commit(sha).pullRequests().items()` |
| `repository.createDeployment(ref)...create()` | `repo.deployments().create(ref, options)` |
| `repository.listDeployments(sha, ref, task, environment)` | `repo.deployments().query(q -> q.environment("qa"))` |
| `deployment.createStatus(state)...create()` | `deployment.statuses().create(state, options)` |

```java
repo.commit("6dcb09b").statuses().create(GHCommitState.SUCCESS, s -> s.context("ci").description("Passed"));
Optional<GHCommitStatus> last = repo.commit("6dcb09b").statuses().query(q -> q.pageSize(1)).stream().findFirst();

Optional<GHDeployment> deployment = repo.deployments().create("v1", d -> d.environment("qa").payload(Map.of("color", "red")));
deployment.ifPresent(d -> d.statuses().create(GHDeploymentState.IN_PROGRESS));
```

- `last` replaces `getLastCommitStatus(sha)`. GitHub sends the newest status first.
- `create` gives an empty `Optional` if GitHub merged the default branch into your branch first. Then it made no deployment, and you
  call `create` again. `autoMerge(false)` turns this off.
- You send the payload as a `Map`, a `String` or another object that Jackson can write. `getPayloadJson()` returns it as JSON, and you read
  that with the library of your choice.

## Archives, readme, rules and events

| 1.x | 2.x |
|---|---|
| `repository.readTar(reader, "v1")` | `repo.tarball("v1").readRaw(reader)` |
| `repository.readZip(reader, null)` | `repo.zipball().readRaw(reader)` |
| `repository.getReadme()` | `repo.readme().read()`, or `repo.readme().at("v1").read()` |
| `repository.listCodeownersErrors()` | `repo.codeownersErrors().items()` |
| `repository.dispatch(type, payload)` | `repo.dispatch(type, d -> d.clientPayload(payload))` |

```java
repo.zipball("v1").readRaw(zip -> Files.copy(zip, target));

for (GHRepositoryRule rule : repo.branch("main").rules().items()) {
    if (rule instanceof GHPullRequestRule reviews) {
        System.out.println(reviews.getRequiredApprovingReviewCount() + " reviews");
    } else {
        System.out.println(rule.getType());
    }
}
```

A rule with settings has a class of its own, such as `GHPullRequestRule`, so you no longer name the type of each parameter.
