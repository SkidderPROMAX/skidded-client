// Build indépendant de la matrice de versions (P3). Le build racine (client Meteor, 26.2) n'en dépend pas.
// Lancement : ../gradlew -p platform <tâche>   (le wrapper est celui de la racine)
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        maven("https://maven.kikugie.dev/releases") { name = "Kikugie" }
        maven("https://maven.ornithemc.net/releases") { name = "Ornithe" }
    }
    // Versions exactes des plugins, jar SHA-256 dans docs/p3-matrix.md. Loom doit rester aligné à la main sur gradle/libs.versions.toml.
    plugins {
        id("net.fabricmc.fabric-loom-remap") version "1.17.21"
        id("ploceus") version "1.17.9"
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.10"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

stonecutter {
    create(rootProject) {
        version("1.8.9").buildscript("build.ornithe.gradle.kts")
        version("1.16.1").buildscript("build.loom.gradle.kts")
        version("1.16.5").buildscript("build.loom.gradle.kts")
        version("1.20.4").buildscript("build.loom.gradle.kts")
        version("1.21.11").buildscript("build.loom.gradle.kts")
        vcsVersion = "1.16.5"
    }
}

rootProject.name = "skidded-platform"
