// Pins the toolchain of a version: the SHA-256 of each jar listed in extra["pins"]
// (group:artifact:version[:classifier]) must appear in versions/<mc>/pins.sha256, one line "<sha256>  <coordinates>".
// Detects a jar republished under the same coordinates, or tampered with. A cold build fails if the Maven purged the jar.
// Applied by each build.*.gradle.kts, after extra["pins"] = listOf(...).
import java.security.MessageDigest

@Suppress("UNCHECKED_CAST")
val coordinates = extra["pins"] as List<String>
val pinFile = layout.projectDirectory.file("pins.sha256")
val pinned = configurations.detachedConfiguration(*coordinates.map { dependencies.create(it) }.toTypedArray())
pinned.isTransitive = false

val verifyPins = tasks.register("verifyPins") {
    group = "verification"
    description = "Compares the SHA-256 of this version's pinned jars to pins.sha256"
    inputs.files(pinned, pinFile)
    doLast {
        // removePrefix: a Windows editor adds a BOM, which would make the first comment read as a hash line
        val expected = pinFile.asFile.readText().removePrefix("﻿").lines().filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { it.substringAfter("  ").trim() to it.substringBefore("  ") }
        val found = pinned.resolvedConfiguration.resolvedArtifacts.associate { a ->
            val id = a.moduleVersion.id
            val key = (listOf(id.group, id.name, id.version) + listOfNotNull(a.classifier)).joinToString(":")
            key to MessageDigest.getInstance("SHA-256").digest(a.file.readBytes()).joinToString("") { "%02x".format(it) }
        }
        check(found.keys == expected.keys) {
            "pins.sha256 of ${project.name}: coordinates ${expected.keys} in the file, ${found.keys} resolved. The two lists must be identical."
        }
        found.forEach { (key, sha) ->
            check(expected[key] == sha) { "$key: SHA-256 $sha, expected ${expected[key]}. Tampered jar or new version: check it, then fix the line in ${project.name}/pins.sha256." }
        }
    }
}

tasks.named("compileJava") { dependsOn(verifyPins) }
tasks.named("check") { dependsOn(verifyPins) }
