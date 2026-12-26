# github-api 2.x: the code generator

The generator writes records, data types, options, enums, references, collections and the native-image lists. The shared base classes
and `GHIssueOrPullRequest` are by hand.

Records go to `org.kohsuke.github.internal.records`, one component per line. Everything else goes to `org.kohsuke.github`.

| File | Content |
|---|---|
| `src/generator/mapping.yaml` | What we decide: names, texts, and which schemas form a type. Edit this. |
| `src/generator/openapi.json` | The part of GitHub's OpenAPI description that the mapping uses. Do not edit. |
| `src/generator/unmapped.txt` | Fields and parameters that nobody has decided on. It should be empty. Do not edit. |
| `src/generator/generate.sh` | Runs the generator and the formatter. |
| `src/test/java/org/kohsuke/github/generator` | The generator and its tests. It is not in the published jar. |

We commit the output. The Maven build does not run the generator. `CodeGeneratorTest` fails if a generated file differs from what the
mapping gives.

## Change a name or a text

1. Edit `mapping.yaml`.
2. Run `src/generator/generate.sh`.
3. Commit the mapping and the generated files together.

## Add a field

After an update, `unmapped.txt` lists the new fields. Add each to the mapping, or to `omitted` with a reason:

```yaml
locked: { doc: "Tells whether only collaborators can comment.", returns: "true if it is locked" }
```

- The type comes from GitHub's description.
- The getter is `isLocked` for a boolean and `getLocked` for anything else. `has_wiki` gives `hasWiki`, and `members_can_fork` gives
  `canMembersFork`. `name` overrides it.
- `nullWhen` says what null means. Without it, the Javadoc says "or null if GitHub did not send it".
- `{}` puts the field in the record without a getter.

## Add verbs

A reference or a collection names operations, not addresses:

```yaml
GHLabels:
  doc: "The labels of one repository."
  noun: labels
  item: GHLabel
  list: { operation: issues/list-labels-for-repo }
  create: { operation: issues/create-label, noun: a label, type: GHLabel, options: GHLabelCreateOptions, params: { name: "the name" } }
```

GitHub's description gives the address, the HTTP method, the response and the link to the documentation. A noun, such as
`repo.labels()`, gets its address from the paths of the two classes.

## Tests

`GeneratedCodeTest` reads sample JSON and checks each getter against its own field. It also checks that each setter sends the name and the
spelling that GitHub documents, and that each verb sends one request with the right HTTP method, address, arguments and options. New
fields and verbs need no new test. `V2ApiTest` has the rest: errors, paging, equality and whole use cases.

## Add a type or options, or update GitHub's description

Download [the description](https://github.com/github/rest-api-description), then pass its path:

```sh
src/generator/generate.sh ~/Downloads/api.github.com.json
```

Review the changes in `openapi.json` and `unmapped.txt`: they show what GitHub added and removed.

## What stops the generator

- a field, schema or operation that GitHub does not have
- a value that GitHub documents and the enum lacks, including enums written by hand
- a filter value that GitHub does not accept
- an operation with another HTTP method, path or response than the mapping expects
- a reason in `omitted` that matches no field
- a required value that the options do not have and `required` does not list
- an address without a format, because GitHub's description leaves it out in places
- a key in the mapping that the generator does not know
