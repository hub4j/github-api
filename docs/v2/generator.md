# github-api 2.x: the code generator

The generator writes records, data types, options and enums. References and collections, such as `GHPullRequests`, are still by hand.

| File | Content |
|---|---|
| `src/generator/mapping.yaml` | What we decide: names, texts, and which schemas form a type. Edit this. |
| `src/generator/openapi.json` | The part of GitHub's OpenAPI description that the mapping uses. Do not edit. |
| `src/generator/unmapped.txt` | Fields and parameters that GitHub has and the mapping lacks. Do not edit. |
| `src/generator/generate.sh` | Runs the generator and the formatter. |
| `src/test/java/org/kohsuke/github/generator` | The generator and its tests. It is not in the published jar. |

We commit the output. The Maven build does not run the generator. `CodeGeneratorTest` fails if a generated file differs from what the
mapping gives.

## Change a name or a text

1. Edit `mapping.yaml`.
2. Run `src/generator/generate.sh`.
3. Commit the mapping and the generated files together.

## Add a field

Move it from `unmapped.txt` to the mapping:

```yaml
locked: { doc: "Tells whether only collaborators can comment.", returns: "true if it is locked" }
```

- The type comes from GitHub's description.
- The getter is `isLocked` for a boolean and `getLocked` for anything else. `name` overrides it.
- `nullWhen` says what null means. Without it, the Javadoc says "or null if GitHub did not send it".
- `{}` puts the field in the record without a getter.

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
- a required value that the options do not have and `required` does not list
- an address without a format, because GitHub's description leaves it out in places
- a key in the mapping that the generator does not know
