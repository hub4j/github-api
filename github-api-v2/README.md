# github-api-v2

The 2.x API of github-api, in an artifact of its own for Java 17. An application can load it beside `github-api` 1.x.

- [User guide](docs/user-guide.md)
- [Design](docs/design.md)
- [Code generator](docs/generator.md), which writes most of the classes

## Build

The build in the directory above does not include this one. Run Maven here:

```sh
mvn verify                                              # tests, and CoexistenceIT with the finished jar
mvn verify -D enable-ci                                 # what CI runs, with the coverage limits
mvn test -Djackson.version=2.19.1                       # the lowest Jackson that works
mvn verify -Dcoexistence.v1.jar=/path/to/github-api.jar # CoexistenceIT with another 1.x jar than 1.331
```

`V2GuideSamplesTest` compiles each `java` sample of the user guide and of `docs/guide`. It does not run them.

`CoexistenceIT` checks that one application can load both jars, in both orders of the class path, and that 2.x works without 1.x.
