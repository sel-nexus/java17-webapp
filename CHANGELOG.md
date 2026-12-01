# Changelog

## Java 25 migration

- Updated `pom.xml` to compile for Java 25 and removed the duplicate compiler-release setting. The existing Maven artifact, Java package names and main class remain unchanged.
- Updated the `/api/health` `compiledFor` value from `17` to `25`, retaining the response fields; its `javaVersion` continues to report the actual runtime. The standalone health test now checks both values.
- Bound the existing standalone test runner to Maven's test phase via the pinned `exec-maven-plugin`, and expanded regression checks for API validation, state transitions, JSON, limits and hostile input. Both direct execution and Maven now run 12 named suites; no runtime dependency was added.
- Updated the existing page's title, subtitle and initial runtime badge to Java 25 and added an inline empty favicon to prevent the pre-existing browser 404; existing layout and interactions are unchanged.
- Updated `README.md` with Java 25 build, execution and test instructions.

### Migration and compatibility

Use a JDK 25 to build and a Java 25 or newer runtime to execute the resulting class files; Java 17 cannot run Java 25 bytecode. No database, runtime dependency, API route or application architecture was added. Maven uses the standalone runner rather than Surefire reports; its named suites run during `test` and `package` and fail the build on assertion failures. The health `compiledFor` value is an intentional externally visible version update. A representative Chromium create-and-render journey passed in the sandbox; other browsers, deployment environments and release/rollback processes require owner validation.
