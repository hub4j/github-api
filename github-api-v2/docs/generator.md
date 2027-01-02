# github-api 2.x: the code generator

The generator writes records, data types, options, enums, references, collections and the native-image lists. `GeneratedCodeTest`
has the list of public classes that we write by hand.

Records go to `org.kohsuke.github.v2.internal.records`, one component per line. Everything else goes to `org.kohsuke.github.v2`.

The paths here are below `github-api-v2/`.

| File | Content |
|---|---|
| `src/generator/mapping/*.yaml` | What we decide: names, texts, and which schemas form a type. Edit these. Each topic has a file. Files can add to the same entry, such as the nouns of `GHRepositoryReference`, but only one can decide a value. |
| `src/generator/openapi.json` | The part of GitHub's OpenAPI description that the mapping uses. Do not edit. |
| `src/generator/unmapped.txt` | Fields and parameters that nobody has decided on. It should be empty. Do not edit. |
| `src/generator/old-api.csv` | The operations that 1.x reaches, and the mapping file that has or will have each. |
| `src/generator/uncovered.txt` | Those that no file maps yet. Do not edit. |
| `src/main/resources/META-INF/native-image/org.kohsuke/github-api-v2/reflect-config.json` | The classes that Jackson creates, for native images. The generator writes the entries of its classes. |
| `src/test/resources/v2-no-reflection-list` | The other classes. Add each class that you write by hand to one of the two. |
| `src/generator/generate.sh` | Runs the generator and the formatter. |
| `src/test/java/org/kohsuke/github/generator` | The generator and its tests. It is not in the published jar. |

We commit the output. The Maven build does not run the generator. `CodeGeneratorTest` fails if a generated file differs from what the
mapping gives.

## Change a name or a text

1. Edit the file of the topic in `src/generator/mapping`.
2. Run `src/generator/generate.sh`.
3. Commit the mapping and the generated files together.

## Add a field

After an update, `unmapped.txt` lists the new fields. Add each to the mapping, or to `omitted` with a reason:

```yaml
locked: { doc: "Tells whether only collaborators can comment.", returns: "true if it is locked" }
```

`omitted` is for fields that GitHub describes. GitHub's example answers have some keys that it does not describe for the type. If the
record drops one, `V2ExamplesReplayTest` stops until the mapping has the field or a reason in `droppedFromExamples`.

- The type comes from GitHub's description.
- The getter is `isLocked` for a boolean and `getLocked` for anything else. `has_wiki` gives `hasWiki`, and `members_can_fork` gives
  `canMembersFork`. `name` overrides it.
- A field with `enum` gets two getters: `getState` returns the constant, and `getStateString` the text that GitHub sent. The generator
  writes the second one and what both say about `UNKNOWN`. `everyEnumHasItsText` of `GeneratedCodeTest` checks the pairs, also in
  classes that we write by hand.
- `nullWhen` says what null means. Without it, the Javadoc says "or null if GitHub did not send it".
- `{}` puts the field in the record without a getter.
- For a list or a map, the generator adds to `returns` that the caller cannot change it. Do not write that.

- `type: map` is for an object whose keys can change. The getter returns a `Map<String, String>`.
- `secret: true` is for a token or a key. The record then prints no values. The field cannot be in a nested record.

GitHub gives some answers no schema with a name. Then write `answer` with the operation in place of `schemas`, and a `recordDoc`.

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

More forms, each with an example in the mapping:

| You need | Write | Example |
|---|---|---|
| Bytes of an address | `raw: { operation, accept, doc }`, with or without `read` | `GHFileReference`, `GHWorkflowRunLogs` |
| Bytes at an address below the object | `child` in `raw` | `GHArtifactReference` |
| A verb that needs the object's data | `actions` on the type, `sends` for the values the library adds | `GHFileSummary` |
| A verb that only GraphQL has | `mutation` in `actions` of the type, with `sends` for the node id. Write its options by hand. | `convertToDraft` |
| Something that GitHub first has to make, and answers with status 202 until then | `pending: true` on the action or on `raw`: the method returns `GHPending` | `readContributors`, `GHSbomReportReference` |
| An object that GitHub creates after its answer | `pending` in `create`: a class that takes what GitHub sent | `GHForks` |
| An address without an operation of its own, only with nouns or actions | `path` | `GHMarketplace` |
| An object whose data does not say where it is | `address: "GHEndpoint.besideRequest(request, ...)"` | `GHAutolink` |
| One text with several values of an enum | `csv: true` beside `enum` | `GHMyRepositoryQuery` |
| Text in place of JSON | `type: String` on the action | `render` |
| An action without an answer | leave out `type` | `cancel` |
| A new object that GitHub does not list there | a collection without `list` and `item` | `GHCheckRuns` |
| A new object at an address from the caller | `key` in `create` | `GHDirectory` |
| A new object at another address than the list | `elsewhere: true` in `create` | `GHCommits` |
| An object that GitHub reads at another address than it changes | `address`: an operation at the address that GitHub sends for it | `GHRefReference` |
| A noun whose key has two parts | `params` in place of `key`, and `endpoint` | `comparison` |
| A method that removes a value | `clear` with its text. It sends null. With `emptyText: true` it sends an empty text, for a field where GitHub ignores or refuses null | `clearHomepage`, `clearBody` of `GHReleaseUpdateOptions` |
| An upload | `upload: true` in `create` | `GHReleaseAssets` |
| Two nouns with one name | `name` on the second | `workflowById` |
| An object in the body with settings of its own | `options` on the value, `path` on the inner options, `defaults` | `GHBranchProtectionOptions` |
| An option that adds to a list of objects | `append: true`, `parts`, `optional` | `check` |
| Values that GitHub requires and accepts as null | `nulls` on the action | `replace` |
| Values that GitHub requires and the caller can leave out | `defaults` on the action, as Java expressions | `add` of `GHPullRequestReviewers` |
| Two forms of one verb, such as names alone or options | two actions, with `name` on the second | `add` of `GHPullRequestReviewers` |
| A second form of `create` that is another operation | an action with `name: create`, whose `params` have other types | `create` from a template, of `GHMyRepositories` |
| An object of the caller whose address gets the request | its type in `params`, named like a key in the path, and `endpoint` | the same |
| A group that GitHub changes and does not list | a collection with `actions` alone | `GHIssueAssignees` |
| A method that sends nothing and is written by hand | `expression` on the action, with `params` and `emptyWhen` if it needs them. With `, or null if` in `returns` the method gets `@CheckForNull` | `toOptions`, `parsePayload`, `pullRequest` |
| A field that only some schemas of a type have | `onlyIn` with the names of those schemas | `last_response` of `GHHook` |
| A type that GitHub describes in two schemas | `schemas: [first+second]` | `GHPullRequestRule` |
| A list with several types | `subtypes` on the base type | `GHTimelineItem` |
| A type that holds another one from the same JSON | `wraps` | `GHTimelineComment` |
| An address for the object it holds | `address` in `wraps` | `GHCodeSearchResult` |
| A verb that asks for a status only | `check` on the reference | `GHCollaboratorReference` |
| Another verb than `create` | `verb`, `doc`, `returns` and `emptyWhen` in `create` | `GHCollaborators` |
| A `create` without an answer | leave out `type` | `GHTeamRepositories` |
| An `update` without an answer | nothing: the generator sees it | `GHRepositoryVariableReference` |
| Members that GitHub lists at one address and changes at another | nothing: the generator takes both from the paths | `GHTeamMembers` |
| An action or a `create` that can return nothing | `emptyWhen`: the method returns `Optional` | `dispatch` |
| A list inside an object without `total_count` | `within` in `list`: the names of the list and of the total | `GHComparisonCommits` |
| The same with page numbers, if the object does not have the total either | `total: false` beside `within` | `GHExternalGroupMembers` |
| A required value that is an enum | the enum as the type in `params` | `submit`, `GHReactions` |
| Any number of values of one kind | `String... name` in `params` | `add` of `GHIssueAssignees` |
| A parameter with another name than GitHub's value | `labels as names` in `params` | `add` of `GHIssueLabels` |
| An action that does nothing without options | `needsOptions: true` | `add` of `GHPullRequestReviewers` |
| A member with an id | a type in the `param` of `remove` | `GHReactions` |
| Parts of an object that the caller has to give, and options for the rest | `options` beside `parts`, with or without `append` | `comment` of `GHPullRequestReviewCreateOptions`, `output` of `GHCheckRunCreateOptions` |
| An enum value that GitHub lists by mistake | `mistakes` on the value | `start_side` |
| A search | `params` in `list`, and `schema` if GitHub has another one for the items | `GHIssueSearch` |
| A webhook payload | `event` with the name and the actions, and one schema for each action | `GHInstallationEventPayload` |
| A webhook payload of an event without actions | leave out `actions` | `GHPushEventPayload` |
| The old values that some actions of an event send | `changes` with a `record` and `fields`: the getters go on the payload | `GHIssueEventPayload` |
| An option that is an object | `parts` and `optional`, and `map: true` if the caller chooses the keys | `inputs` |
| A list without pages whose items have no address | `items` in `actions`, with `operation` and an `expression` | `GHTrafficPaths` |
| A list that GitHub sends as an object with names as keys and numbers as values | `items` in `actions`, with `operation` and an `expression`. Write the type of the items by hand | `GHLanguages` |
| A list of texts inside an object | the same | `GHRepositoryTopics` |
| An object that GitHub sends as a list of values | `row: true` on the type, with the fields in order | `GHCodeFrequency` |
| A value inside an object, beside the others for the caller | the object and a dot in front of the name, in `values` or `params`: `config.secret` | `GHHookCreateOptions` |
| A value that goes out in another form | `expression` on the value, in Java | `insecureSsl` |
| The same thing below another kind of parent | `also` on the reference or the collection, with the operations there | `GHHookReference`, `GHReactions` |
| The same object at an address of another form, for a reference that can only read | `also` too | `GHPublishedReleaseReference` |
| The text `1` or `0` as a boolean | `type: Boolean` on the field | `GHHook` |
| A held object that can be missing | `nullWithout` in `wraps`, with a field that it always has | `GHContributor` |
| An option that adds an object under a key from the caller | `map: true`, `parts` with `key` and the names of the object, `param` for the name of the key. With `key` alone it sends null | `file` in `GHGistUpdateOptions` |
| Several methods for one value of the body, such as one for each kind of object in a list | `more` on the value. `sends` and `nulls` have what the library adds to the object | `renameFile`, `deleteFile`, `GHTreeCreateOptions` |
| An object in an answer whose keys are data | `type` with the type of the values, and `schemas: [thing/field]` on that type. The getter returns a `Map` | `GHGistFile` |
| A value in an answer that has many shapes | `type: JSON`: the getter returns the text | `getPayloadJson` |
| A number or a time that GitHub describes as text, or a number that can exceed an `int` | `type: Long` or `type: Instant`. Ids, sizes and download counts are `Long` without it | `GHNotification` |
| One collection or reference at several addresses | `operation` on each noun | `GHEvents` |
| A list that needs a media type | `accept` in `list` | `GHStargazers` |
| A list that nobody can load as a whole, so that `toList()` throws | `tooLong: true` in `list`, for a list without page numbers | `GHUsers` |
| An action on a whole collection | `actions` on the collection | `markAsRead` |
| An action at an address elsewhere | `endpoint` on the action | `reply` |
| An action that asks for a status only | `type: boolean` on the action. If the operation has a key in its address, put it in `params` and in `endpoint` | `check` of `GHRepositoryStarredReference` and of `GHMyFollowing` |
| A value of `create` that the library adds, or that GitHub needs in another form | `sends` in `create` | `GHHooks`, `GHMyGists`, `GHBlobs` |

A list inside an object with `total_count` needs nothing. The generator sees it in GitHub's description. It also sees from the
parameters how GitHub splits a list, and picks the superclass:

| Parameters of the operation | Superclass | Methods |
|---|---|---|
| `page`, described as a number | `GHNumberedCollection`, or `GHCountedCollection` with a total | `items`, `pages`, `pages(from)`, `pages(from, to)`, `readPage`, `query`, and `readTotalCount` with a total |
| `page`, described as a token | `GHCollection` | `items`, `pages`, `query` |
| no `page`, but `after`, `before`, `cursor`, `per_page`, or a `since` that is an integer | `GHCollection` | the same |
| none of these | none | `items` |

A `since` that is a time only filters. If a list without page numbers has no `per_page` either, GitHub ignores that value. Then the library does not
send it, and the options of the list have no `pageSize`.

Without `total_count`, a list with page numbers needs `total` in `list`: `true` if GitHub links to the last page, and `false` if it does not or if you
cannot tell. To check, ask for a list of two or more items with `per_page=1` and look for `rel="last"` in the `Link` header.

## Take an operation from another description

GitHub describes some operations only for GitHub Enterprise Cloud, in the description `ghec`. Name each one under `descriptions`, and each
schema that you map from there:

```yaml
descriptions:
  external-group: ghec
  teams/external-idp-group-info-for-org: ghec
```

Everything else comes from `api.github.com`. `openapi.json` has both. The name of a description is its `x-github-plan`.

## Leave out an operation

If an operation of 1.x needs no mapping, because GitHub closed it or hand-written code has it, put it under `settled` with the reason. It then leaves
`uncovered.txt`.

## Tests

`GeneratedCodeTest` reads sample JSON and checks each getter against its own field. It also checks that each setter sends the name and the
spelling that GitHub documents, and that each verb sends one request with the right HTTP method, address, arguments and options. New
fields and verbs need no new test. `V2ApiTest` has the rest: errors, paging, equality and whole use cases.

## Add a type or options, or update GitHub's description

Download the descriptions `api.github.com` and `ghec` from [GitHub](https://github.com/github/rest-api-description), then pass the
paths, `api.github.com` first:

```sh
src/generator/generate.sh ~/Downloads/api.github.com.json ~/Downloads/ghec.json
```

Review the changes in `openapi.json` and `unmapped.txt`: they show what GitHub added and removed.

## What stops the generator

- a field, schema or operation that GitHub does not have
- a value that GitHub documents and the enum lacks
- a filter value that GitHub does not accept
- an operation with another HTTP method, path or response than the mapping expects
- a reason in `omitted` that matches no field
- a reason in `settled` for an operation that 1.x does not reach or that has a mapping
- a name in `descriptions` that the mapping does not use or that `api.github.com` has too
- an action of an event that the payload does not list
- a required value that the options do not have and `required` does not list
- a list that hides items by default, without a `doc` that says so
- a list with page numbers and without `total`, or one with `total` and without page numbers
- a list without page numbers that sends its total: no collection has both yet
- a list whose page size nobody can choose, without `options`
- a list of a type without `reference`
- an action without a type, although GitHub sends an answer
- a reference without an operation and without a `path`, or with both
- an address without a format, because GitHub's description leaves it out in places
- a key in the mapping that the generator does not know
- two keys of one action, noun, `create` or option that do not fit together, such as `pending` and `params`
