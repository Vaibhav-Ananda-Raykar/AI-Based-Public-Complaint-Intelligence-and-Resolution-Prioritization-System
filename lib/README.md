# External Libraries

This directory contains the small external JAR dependencies required by the Java project.

Current dependency:
- `minimal-json-0.9.5.jar` — used for local JSON parsing and persistence.

> Verified 2026-10-10: still the only vendored JAR, and still required by the plain-Java
> build (`javac -cp "lib/minimal-json-0.9.5.jar"`, clean compile of `src/` + `test/`). The
> Spring Boot backend declares its own dependencies through Maven (`backend/pom.xml`) and
> does not read this directory.

The project intentionally avoids a dependency/build framework; compilation uses `javac` as documented in the root README.
