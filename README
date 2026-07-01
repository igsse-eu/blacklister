# Commit Blacklister for Atlassian Bitbucket

A Bitbucket Server / Data Center plugin that blocks pushes introducing blacklisted
commits or file contents. It installs a per-repository pre-receive hook: a push is
rejected if its revision list contains a listed commit SHA, or if a pushed commit adds
a file whose content (git blob SHA) is listed.

- **Per-repository configuration.** Enabled and configured from *Repository Settings →
  Hooks* ("Commit Blacklist"). The hook is disabled by default.
- **Two lists.** Two text areas — blacklisted commit SHAs and blacklisted file-content
  (blob) SHAs. One entry per line; lines starting with `#` are comments. A blob SHA
  matches exact file content regardless of path or name.
- **Exact, O(1) matching.** SHAs are held in a hash set, so each pushed commit/blob is
  checked in constant time, independent of the blacklist size. Blob scanning only runs
  when the blob list is non-empty.

Target platform: Bitbucket 8.19.6, AMPS 9.9.1. Built with JDK 17 (the version Atlassian
recommends for Bitbucket 8.19; Java 11 and 8 are deprecated there). The plugin still
compiles to Java 8 bytecode (`maven.compiler.target=1.8`).

## Prerequisites

- [Atlassian Plugin SDK](https://developer.atlassian.com/server/framework/atlassian-sdk/)
  — provides the `atlas-mvn`, `atlas-run` and `atlas-debug` commands used below.
- JDK 17 (recommended for Bitbucket 8.19; JDK 11 also works but is deprecated by Atlassian).

Note: use `atlas-mvn` (the SDK's Maven wrapper), not a bare `mvn`. Add `-o` to any
command to run offline once dependencies have been cached by a first online build.

## Build for testing

Compile and package the installable plugin JAR:

    atlas-mvn package

The artifact is written to `target/blacklister-1.0.0.jar`. Upload it via *Manage apps →
Upload app* in a running Bitbucket instance, or use QuickReload during development.

To launch a throwaway Bitbucket with the plugin already installed (for manual UI testing):

    atlas-run       # starts Bitbucket at http://localhost:7990/bitbucket
    atlas-debug     # same, with a debugger attach point on port 5005

## Run unit tests

    atlas-mvn test

## Run unit tests with coverage

Coverage runs automatically as part of `atlas-mvn test` (JaCoCo is bound to the `test`
phase). After the run, open the HTML report:

    target/site/jacoco/index.html          # human-readable report
    target/site/jacoco/jacoco.xml          # for CI tooling

A coverage gate fails the build if bundle coverage drops below its minimums
(instructions 95%, branches 90%, lines 95%).

## Make a release package

    atlas-mvn clean package

`target/blacklister-<version>.jar` is the release artifact, installable through the
Bitbucket Universal Plugin Manager. Bump `<version>` in `pom.xml` before releasing.

## License

Apache License 2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).
