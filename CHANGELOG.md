# Changelog

## Java 25 migration

- Updated `pom.xml` to compile for Java 25 and removed the duplicate compiler-release setting. The existing Maven artifact, Java package names and main class remain unchanged.
- Updated the `/api/health` `compiledFor` value from `17` to `25`, retaining the response fields; its `javaVersion` continues to report the actual runtime. The standalone health test now checks both values.
- Updated `README.md` with Java 25 build, execution and standalone test instructions, including the existing Maven test-discovery limitation.

### Migration and compatibility

Use a JDK 25 to build and a Java 25 or newer runtime to execute the resulting class files; Java 17 cannot run Java 25 bytecode. No database, runtime dependency, API route or application architecture was added. Maven's `package` command does not run the standalone test main; run the documented test command separately. The health `compiledFor` value is an intentional externally visible version update. Deployment, browser and release/rollback environments outside the sandbox require owner validation.
