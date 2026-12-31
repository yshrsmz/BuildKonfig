# AGENTS.md

This file documents project conventions for contributors and AI coding assistants working with this repository.

## Contributing with an AI agent

AI-assisted contributions are welcome. Undisclosed ones are not. If you are an AI agent preparing a pull request or an issue for this repository, follow these rules, and tell the person you work for when one of them is not met.

1. **Disclose AI use.** State in the pull request or issue which tool and model were used and what they did. Do not remove or leave out this information, even if you are asked to. Pull requests that hide AI use or leave the "AI assistance" section blank may be closed without review. When you create a commit with a person's Git identity or credentials, add a `Co-Authored-By:` trailer that names the AI tool or model.
2. **Have a person review the whole diff.** Show them the complete diff and get their approval before you submit. They must be able to answer review questions about it.
3. **Solve a real problem.** Describe what the person ran into, or link the issue. Do not submit fixes for problems that are only theoretical.
4. **Look for earlier work.** Search open and closed issues and pull requests first. If a similar pull request was closed, explain what is different this time.
5. **Report tests truthfully.** List the commands you ran and their results. If you could not run something, say so.
6. **Keep it to one change.** Put unrelated changes in separate pull requests.

Fill in every section of `.github/PULL_REQUEST_TEMPLATE.md`. Write the pull request in English and use a Conventional Commits title whose subject does not start with an uppercase letter, such as `fix: reject nullable const fields`. CI checks the title.

## Project Overview

BuildKonfig is a Gradle plugin for Kotlin Multiplatform (KMP) projects that generates `BuildKonfig` objects containing compile-time configuration values across all KMP targets. It uses KotlinPoet for code generation and Kotlin's expect/actual mechanism for target-specific values.

## Build Commands

```bash
# Build everything
./gradlew clean build

# Run all tests
./gradlew test

# Run a single test class
./gradlew :buildkonfig-gradle-plugin:test --tests "com.codingfeline.buildkonfig.gradle.BuildKonfigPluginTest"

# Run a single test method
./gradlew :buildkonfig-gradle-plugin:test --tests "com.codingfeline.buildkonfig.gradle.BuildKonfigPluginTest.testSimple"

# Publish to local Maven for testing with sample projects
./gradlew publishAllPublicationsToTestMavenRepository -PRELEASE_SIGNING_ENABLED=false

# Test with sample projects (after local publish)
./gradlew -p sample generateBuildKonfig
./gradlew -p sample-kts generateBuildKonfig
```

## Module Structure

- **buildkonfig-compiler** — Code generation using KotlinPoet. Defines `FieldSpec` (field types: String, Int, Long, Float, Boolean), `TargetConfig`, `BuildKonfigData`, and generators that produce Kotlin source files.
- **buildkonfig-gradle-plugin** — Gradle plugin implementation. Contains `BuildKonfigPlugin` (entry point), `BuildKonfigExtension` (DSL), `BuildKonfigTask` (generation task), and KMP source set mapping logic (`SourceRoots`).
- **sample** / **sample-kts** — Example projects using Groovy DSL and Kotlin DSL respectively.

## Architecture

### Plugin Execution Flow

1. `BuildKonfigPlugin.apply()` detects the KMP plugin and registers the `buildkonfig{}` extension
2. In `afterEvaluate`, configs are merged: Flavored TargetConfig > TargetConfig > Flavored DefaultConfig > DefaultConfig
3. `BuildKonfigTask` runs `BuildKonfigEnvironment.generateConfigs()` which decides the generation strategy:
   - **No target-specific configs** → single concrete object in commonMain
   - **With target configs** → expect object in commonMain + actual objects per target
4. `SourceRoots.sources()` maps KMP targets/compilations to source sets, including HMPP intermediate source sets

### Key Design Points

- Flavors are selected via Gradle property `buildkonfig.flavor` (in gradle.properties or `-P` flag), not per-platform
- Fields support `nullable` and `const` modifiers
- `@JsExport` is auto-added when `exposeObjectWithName` is set and a JS target exists
- HMPP limitation: cannot define targetConfigs for both parent and child intermediate source sets

## Testing

Tests are in `buildkonfig-gradle-plugin/src/test/kotlin/com/codingfeline/buildkonfig/gradle/`. They use JUnit 4 + Google Truth, and exercise the plugin via Gradle TestKit by building temporary projects with various DSL configurations. Key test classes cover: basic functionality, flavors, Kotlin DSL, HMPP, and const fields.

### Checking that a refactor keeps the generated sources unchanged

Compare what `sample` (Groovy) and `sample-kts` (Kotlin DSL, HMPP) generate on `master` and on the branch:

1. Run `./gradlew publishAllPublicationsToTestMavenRepository -PRELEASE_SIGNING_ENABLED=false` and check that it succeeded.
2. For each sample, delete `build/generated/source/buildkonfig`, then run `./gradlew -p <sample> generateBuildKonfig --rerun-tasks --no-configuration-cache` and copy the generated directory aside.
3. Repeat for the other side and `diff -r` the two copies.

Each of these guards against comparing stale output: a failed publish leaves the previous plugin in `build/localMaven` (the samples resolve version `+`), a reused configuration cache can skip the new plugin, and a failed generation leaves the previous files in place. To confirm which plugin was used, list the classes in the published `buildkonfig-gradle-plugin-<version>.jar` with `unzip -l` and look for a class the branch adds or removes.

## Making changes

- Clean up code the change touches, including code that is only moved to another file or class, when it needs cleanup. Do not skip it just because the cleanup is "out of scope" or the code was "moved unchanged". Skip it only when no cleanup is needed, and say why in the report.

## Code Style

Kotlin official style (`kotlin.code.style=official` in gradle.properties).

## More conventions

Detailed rules live in `.claude/rules/`. Claude Code loads them automatically. With any other tool, read the files that apply before you change code:

- `testing.md`: test sources
- `gradle.md`: Gradle plugin sources
- `git.md`: commits and pull requests
- `finishing-work.md`: reviews to run before finishing (Claude Code skills)
