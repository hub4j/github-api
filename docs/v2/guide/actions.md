# Actions and checks

## Artifacts

| 1.x | 2.x |
|---|---|
| `repository.listArtifacts()` | `repo.artifacts().items()`, or `query(q -> q.name("logs"))` |
| `run.listArtifacts()` | `run.artifacts().items()` |
| `repository.getArtifact(id)` | `repo.artifact(id).read()` |
| `artifact.download(reader)` | `artifact.readRaw(reader)` |
| `artifact.delete()` | `artifact.delete()` |

```java
for (GHArtifact artifact : repo.workflowRun(42).artifacts().items()) {
    if (!artifact.isExpired()) {
        artifact.readRaw(zip -> Files.copy(zip, target));
    }
}
repo.artifact(5).readRaw(zip -> Files.copy(zip, target)); // you know the id, so you need no read
```

GitHub sends a zip file. After an artifact expires, you can read the object, and `readRaw` throws a `GHNotFoundException`.

## Secrets and variables

| 1.x | 2.x |
|---|---|
| `repository.getPublicKey()` | `repo.publicKey().read()` |
| `repository.createSecret(name, value, keyId)` | `repo.secret(name).replace(value, keyId)` |
| `repository.createVariable(name, value)` | `repo.variables().create(name, value)` |
| `repository.getVariable(name)` | `repo.variable(name).read()` |
| `variable.set().value(value)` | `repo.variable(name).update(v -> v.value(value))` |
| `variable.delete()` | `repo.variable(name).delete()` |

You encrypt a secret with the key of the repository. The library does not encrypt:

```java
GHRepositoryPublicKey key = repo.publicKey().read();
String encrypted = Base64.getEncoder().encodeToString(content); // the output of a sealed box of libsodium, made with key.getKey()
repo.secret("TOKEN").replace(encrypted, key.getKeyId());

repo.variables().create("COLOR", "red");
repo.variable("COLOR").update(v -> v.value("blue"));
```

- `replace` also creates the secret if it does not exist.
- GitHub answers these changes with nothing, so they return nothing.
- GitHub does not say where a variable or a secret is. The library takes the repository from the request, so `variable.delete()` works. It
  does not work for one that you stored as JSON and read again. For that one, use `repo.variable(name)`.

## Workflows and runs

| 1.x | 2.x |
|---|---|
| `workflow.disable()`, `workflow.enable()` | `repo.workflow("ci.yml").disable()`, `enable()` |
| `run.approve()`, `run.forceCancel()` | the same |
| `run.rerunFailedJobs(true)` | `run.rerunFailedJobs(r -> r.debugLogging(true))` |

## Check runs

| 1.x | 2.x |
|---|---|
| `repository.createCheckRun(name, sha)...create()` | `repo.checkRuns().create(name, sha, options)` |
| `repository.updateCheckRun(id)...create()` | `repo.checkRun(id).update(options)` |
| `commit.getCheckRuns()`, `repository.getCheckRuns(ref)` | `repo.commit(ref).checkRuns().items()` |
| `repository.getCheckRuns(ref, params)` | `repo.commit(ref).checkRuns().query(q -> q.name("lint"))` |

```java
GHCheckRun run = repo.checkRuns().create("lint", "6dcb09b", c -> c
        .conclusion(GHCheckRunConclusion.FAILURE)
        .output("One problem", "See the line below", o -> o
                .annotation("a.txt", 3, 3, GHCheckRunAnnotationLevel.WARNING, "Too long", a -> a.title("Length")))
        .action("Fix", "Shortens the line", "fix"));
```

GitHub accepts 50 annotations in one request. 1.x split a longer list and sent several requests. In 2.x each verb sends one request, so
you split the list. GitHub adds the annotations of an update to the ones that it has:

```java
List<Integer> longLines = List.of(3, 8, 90); // more than 50 in real life
GHCheckRunReference check = repo.checkRun(4);
for (int from = 0; from < longLines.size(); from += 50) {
    List<Integer> some = longLines.subList(from, Math.min(from + 50, longLines.size()));
    check.update(c -> c.output("Long lines", "See the lines below", o -> some
            .forEach(line -> o.annotation("a.txt", line, line, GHCheckRunAnnotationLevel.WARNING, "Too long"))));
}
```

## Drafts and auto-merge

| 1.x | 2.x |
|---|---|
| `pull.convertToDraft()`, `pull.markReadyForReview()` | the same |
| `pull.enablePullRequestAutoMerge(...)` | `pull.enableAutoMerge(options)` |

```java
pull.markReadyForReview();
pull.enableAutoMerge(m -> m.method(GHMergeMethod.SQUASH).expectedHeadSha(pull.getHead().getSha()));
boolean draft = pull.read().isDraft();
```

- These verbs use GraphQL, which needs the node id. So they are on a pull request that you read or listed, and not on
  `repo.pullRequest(5)`.
- They return nothing. 1.x sent a second request to read the pull request. Call `read()` if you need the new state.
- 1.x threw an `IllegalStateException` if its copy of the pull request already had the state. 2.x asks GitHub, because the copy can be old.
- If GitHub refuses, the verb throws a `GHException` with the message from GitHub. It has no status, because GraphQL answers with 200.
