pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "javalens"

include(
    "javalens-api",
    "javalens-vfs",
    "javalens-index",
    "javalens-decompiler",
    "javalens-decompiler:engine-vineflower",
    "javalens-decompiler:engine-cfr",
    "javalens-decompiler:engine-bytecode",
    "javalens-core",
    "javalens-ui-common",
    "javalens-ui-swing",
    "javalens-ui-fx",
    "javalens-cli",
    "javalens-testkit",
    "bench",
)
