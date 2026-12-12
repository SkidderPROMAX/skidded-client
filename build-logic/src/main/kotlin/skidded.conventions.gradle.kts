// Conventions shared by all jars: name, manifest, bytecode target.
import skidded.Matrix

plugins {
    base
    java
}

val mcVersion = extensions.getByType<VersionCatalogsExtension>().named("libs").findVersion("minecraft").get().requiredVersion
val modVersion = providers.gradleProperty("build_number").getOrElse("local")

fun git(vararg args: String) = runCatching { providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim() }.getOrNull()

// -Pcommit in CI, otherwise HEAD; "-dirty" if the tree has changes, tracked or not. shortcut: "unknown" outside a git repo
// (source archive), tighten if a jar without a SHA becomes a problem.
val head = providers.gradleProperty("commit").orNull ?: git("rev-parse", "HEAD")
val commit = when {
    head == null -> "unknown"
    git("status", "--porcelain").isNullOrEmpty() -> head
    else -> "$head-dirty"
}

group = providers.gradleProperty("maven_group").get()
version = "$mcVersion-$modVersion"
base.archivesName = providers.gradleProperty("archives_base_name").get()

java.toolchain.languageVersion = JavaLanguageVersion.of(Matrix.release(mcVersion))

tasks.named<Jar>("jar") {
    manifest.attributes("Minecraft-Version" to mcVersion, "Git-Commit" to commit)
}
