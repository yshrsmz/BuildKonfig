BuildKonfig
===

[![Maven Central](https://maven-badges.herokuapp.com/maven-central/com.codingfeline.buildkonfig/buildkonfig-gradle-plugin/badge.svg)](https://maven-badges.herokuapp.com/maven-central/com.codingfeline.buildkonfig/buildkonfig-gradle-plugin)

BuildConfig for Kotlin Multiplatform and Kotlin/JVM projects. Define values once in your Gradle build file, and BuildKonfig generates a Kotlin object that every target can read, instead of wiring Android's `BuildConfig` and an iOS equivalent separately.

- [Requirements](#requirements)
- [Getting started](#getting-started)
- [Target-specific values](#target-specific-values)
- [Flavors](#flavors)
- [Multiple objects](#multiple-objects)
- [Kotlin/JVM projects](#kotlinjvm-projects)
- [HMPP](#hmpp)
- [Supported types](#supported-types)
- [Samples](#samples)

## Requirements

- Kotlin **2.4.20** or later. The plugin depends on the Kotlin Gradle Plugin 2.4.20, so declaring an older version resolves to 2.4.20 anyway.
- The Kotlin Multiplatform or Kotlin/JVM plugin. For Kotlin/JS, use the KMP `js()` target.
- Gradle **8.14** or later

## Getting started

<details open>
<summary>Kotlin DSL</summary>

```kotlin
import com.codingfeline.buildkonfig.compiler.FieldSpec.Type.STRING

plugins {
    kotlin("multiplatform") version "2.4.20"
    id("com.codingfeline.buildkonfig") version "latest_version"
}

kotlin {
    androidTarget()
    iosArm64()
}

buildkonfig {
    packageName = "com.example.app"

    defaultConfigs {
        buildConfigField(STRING, "name", "value")
    }
}
```

</details>

<details>
<summary>Groovy DSL</summary>

```gradle
plugins {
    id 'org.jetbrains.kotlin.multiplatform' version '2.4.20'
    id 'com.codingfeline.buildkonfig' version 'latest_version'
}

kotlin {
    androidTarget()
    iosArm64()
}

buildkonfig {
    packageName = 'com.example.app'

    defaultConfigs {
        buildConfigField 'STRING', 'name', 'value'
    }
}
```

The rest of this README uses the Kotlin DSL. In Groovy, pass the type as a string (`'STRING'`) and the modifiers as named arguments (`nullable: true`), and name `targetConfigs` entries directly (`android { ... }`) instead of `create("android") { ... }`. See [`sample`](sample) for a complete Groovy build.

</details>

The `generateBuildKonfig` task runs before Kotlin compilation and generates:

```kotlin
// commonMain
package com.example.app

internal object BuildKonfig {
    val name: String = "value"
}
```

| Option | Description |
| --- | --- |
| `packageName` | Package of the generated object. **Required**. |
| `objectName` | Name of the generated object. Defaults to `BuildKonfig`. |
| `exposeObjectWithName` | Name of the generated object, which is then made `public`. With a JS target, `@JsExport` is added too. |
| `defaultConfigs` | Values shared by all targets. If omitted, a warning is logged and nothing is generated. |
| `targetConfigs` | Target-specific values. See [Target-specific values](#target-specific-values). |
| `flavorPropertiesFile` | Properties file to read the flavor from. See [Flavors](#flavors). |

`buildConfigField(type, name, value, nullable = false, const = false)` adds a field, or overwrites one with the same name.

## Target-specific values

`targetConfigs` overrides or adds values per target. Each name must match a target name (or an [intermediate source set](#hmpp)).

```kotlin
buildkonfig {
    packageName = "com.example.app"

    defaultConfigs {
        buildConfigField(STRING, "name", "value")
        buildConfigField(STRING, "nullableField", null, nullable = true)
    }

    targetConfigs {
        create("android") {
            buildConfigField(STRING, "name2", "value2")
            buildConfigField(STRING, "nullableField", "NonNull-value", nullable = true)
        }
        create("ios") {
            buildConfigField(STRING, "name", "valueForNative")
        }
    }
}
```

With `targetConfigs`, the object is generated as `expect`/`actual`:

```kotlin
// commonMain
internal expect object BuildKonfig {
    val name: String
    val nullableField: String?
}

// androidMain
internal actual object BuildKonfig {
    actual val name: String = "value"
    actual val nullableField: String? = "NonNull-value"
    val name2: String = "value2"
}

// iosMain
internal actual object BuildKonfig {
    actual val name: String = "valueForNative"
    actual val nullableField: String? = null
}
```

> [!NOTE]
> Kotlin 2.x does not allow `expect const val`, so a `const = true` field is a plain `val` in commonMain and `actual const val` in each target. Common code cannot use it where a compile-time constant is required, such as annotation arguments. A warning is logged for such fields.

## Flavors

Kotlin Multiplatform has no product flavors, so BuildKonfig selects one with the `buildkonfig.flavor` property:

```properties
# gradle.properties
buildkonfig.flavor=dev
```

Pass the flavor name as the first argument of `defaultConfigs` or `targetConfigs`:

```kotlin
buildkonfig {
    packageName = "com.example.app"

    defaultConfigs {
        buildConfigField(STRING, "name", "value")
    }
    defaultConfigs("dev") {
        buildConfigField(STRING, "name", "devValue")
    }

    targetConfigs("dev") {
        create("ios") {
            buildConfigField(STRING, "name", "devValueIos")
        }
    }
}
```

When the same field is defined in several places, the most specific one wins:

```
Flavored targetConfigs > targetConfigs > Flavored defaultConfigs > defaultConfigs
```

In CI, pass the flavor from the command line: `./gradlew build -Pbuildkonfig.flavor=release`.

### Flavor from a properties file

To keep the flavor out of `gradle.properties`, for example in the git-ignored `local.properties`, set `flavorPropertiesFile`:

```kotlin
buildkonfig {
    flavorPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
}
```

The flavor is chosen in this order:

1. A flavor passed from outside the build: `-Pbuildkonfig.flavor`, then `-Dorg.gradle.project.buildkonfig.flavor`, then the `ORG_GRADLE_PROJECT_buildkonfig.flavor` environment variable
2. `buildkonfig.flavor` in `flavorPropertiesFile`
3. The `buildkonfig.flavor` project property (`gradle.properties`, or a property set from the build script)

A step applies when it defines the key, even with an empty value, and an empty value selects the non-flavored configs. Only `buildkonfig.flavor` is read from the file, and a missing file is skipped. Step 1 applies even without `flavorPropertiesFile`, so it also overrides a flavor that the build script sets through `extraProperties`.

## Multiple objects

Register more objects in `konfigs` to split values by concern, for example a public object for other modules and an internal one for the module itself. Each name becomes the name of a generated object.

```kotlin
import com.codingfeline.buildkonfig.gradle.Visibility

buildkonfig {
    packageName = "com.example.app"

    konfigs {
        register("ApiConfig") {
            visibility = Visibility.PUBLIC
            defaultConfigs {
                buildConfigField(STRING, "baseUrl", "https://example.com")
            }
            defaultConfigs("dev") {
                buildConfigField(STRING, "baseUrl", "https://dev.example.com")
            }
        }

        register("ApiInternalConfig") {
            defaultConfigs {
                buildConfigField(STRING, "clientId", "common-client")
            }
            targetConfigs {
                create("android") {
                    buildConfigField(STRING, "clientId", "android-client")
                }
            }
        }
    }
}
```

This generates `public object ApiConfig` in commonMain, and `internal expect object ApiInternalConfig` with an `actual` object for each target.

Each object takes the same `defaultConfigs` and `targetConfigs` blocks as `buildkonfig`, plus:

- `visibility`: `Visibility.PUBLIC` or `Visibility.INTERNAL` (default), shared by all fields of the object. In Groovy, import `Visibility` and assign the constant as well; assigning a string such as `'PUBLIC'` is deprecated by Gradle and fails in Gradle 10.
- `packageName`: defaults to the top-level `packageName`.

Rules:

- Each object needs a non-flavored `defaultConfigs` block.
- The selected flavor applies to every object, and each object decides on its own whether it needs `expect`/`actual`.
- The top-level `defaultConfigs` is optional when `konfigs` has entries. Without it, only the objects in `konfigs` are generated.
- Package-qualified object names, including the top-level object, must differ ignoring case.

> [!NOTE]
> `internal` keeps a value out of other modules' APIs, but the value is still compiled into the binary.

## Kotlin/JVM projects

Apply `kotlin("jvm")` instead of `kotlin("multiplatform")` and use the same `buildkonfig` block. A single object is generated into the `main` source set. Flavors work as usual; `targetConfigs` are ignored with a warning.

## HMPP

`targetConfigs` can also name an intermediate source set (see [Share code on platforms](https://kotlinlang.org/docs/mpp-share-on-platforms.html)). Its `actual` object is generated in that source set, so **you cannot also define `targetConfigs` for any source set below it**: a second `actual` would not compile.

```
- commonMain
  - appMain
    - androidMain
    - desktopMain
      - macosArm64Main
      - linuxX64Main
  - iosMain
    - iosArm64Main
```

With `targetConfigs` for `appMain`, you cannot add them for `androidMain`, `desktopMain`, or the children of `desktopMain`.

## Supported types

`STRING`, `INT`, `LONG`, `FLOAT`, `BOOLEAN`

## Samples

[`sample`](sample) uses the Groovy DSL, and [`sample-kts`](sample-kts) the Kotlin DSL with HMPP.

```shell
# Publish the plugin to ./build/localMaven
./gradlew publishAllPublicationsToTestMavenRepository -PRELEASE_SIGNING_ENABLED=false

# Generate BuildKonfig into ./sample/build/generated/source/buildkonfig
./gradlew -p sample generateBuildKonfig
```
