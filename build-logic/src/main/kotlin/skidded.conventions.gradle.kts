// Conventions communes a tous les jars : nom, manifest, cible bytecode.
import skidded.Matrix

plugins {
    base
    java
}

val mcVersion = extensions.getByType<VersionCatalogsExtension>().named("libs").findVersion("minecraft").get().requiredVersion
val modVersion = providers.gradleProperty("build_number").getOrElse("local")

fun git(vararg args: String) = runCatching { providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim() }.getOrNull()

// -Pcommit en CI, sinon HEAD ; "-dirty" si l'arbre a des changements, suivis ou non. shortcut: "unknown" hors depot git
// (archive des sources), a durcir si un jar sans SHA gene.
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
