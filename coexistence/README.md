# Coexistence test

Checks that one application can load the 1.x jar and the 2.x jar together, in both orders of the class path, and that 2.x works without 1.x.
It is not part of the main build.

```sh
mvn test-compile
coexistence/v2-jar.sh target/v2-only.jar               # a jar with only the classes and resources of 2.x
mvn -f coexistence/pom.xml test -Dv2.jar="$PWD/target/v2-only.jar"
```

- `-Dv1.jar=...` takes another 1.x jar. The default is 1.331 from the local Maven repository.
- `-Druntime.classpath=...` replaces the other jars of the application. Both libraries share its Jackson, which has to be 2.19.1 or later.
- Give `-Dv2.jar` the jar of the main build to see what still stands in the way of two artifacts. It fails until 2.x has an artifact of its own.
