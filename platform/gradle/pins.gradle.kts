// Épingle la chaîne d'outils d'une version : le SHA-256 de chaque jar listé dans extra["pins"]
// (group:artifact:version[:classifier]) doit figurer dans versions/<mc>/pins.sha256, une ligne "<sha256>  <coordonnées>".
// Détecte un jar republié sous les mêmes coordonnées, ou altéré. Un build à froid échoue si le Maven a purgé le jar.
// Appliqué par chaque build.*.gradle.kts, après extra["pins"] = listOf(...).
import java.security.MessageDigest

@Suppress("UNCHECKED_CAST")
val coordinates = extra["pins"] as List<String>
val pinFile = layout.projectDirectory.file("pins.sha256")
val pinned = configurations.detachedConfiguration(*coordinates.map { dependencies.create(it) }.toTypedArray())
pinned.isTransitive = false

val verifyPins = tasks.register("verifyPins") {
    group = "verification"
    description = "Compare le SHA-256 des jars épinglés de cette version à pins.sha256"
    inputs.files(pinned, pinFile)
    doLast {
        // removePrefix : un éditeur Windows ajoute un BOM, qui ferait lire le premier commentaire comme une ligne de hash
        val expected = pinFile.asFile.readText().removePrefix("﻿").lines().filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { it.substringAfter("  ").trim() to it.substringBefore("  ") }
        val found = pinned.resolvedConfiguration.resolvedArtifacts.associate { a ->
            val id = a.moduleVersion.id
            val key = (listOf(id.group, id.name, id.version) + listOfNotNull(a.classifier)).joinToString(":")
            key to MessageDigest.getInstance("SHA-256").digest(a.file.readBytes()).joinToString("") { "%02x".format(it) }
        }
        check(found.keys == expected.keys) {
            "pins.sha256 de ${project.name} : coordonnées ${expected.keys} dans le fichier, ${found.keys} résolues. Les deux listes doivent être identiques."
        }
        found.forEach { (key, sha) ->
            check(expected[key] == sha) { "$key : SHA-256 $sha, attendu ${expected[key]}. Jar altéré ou nouvelle version : vérifier, puis corriger la ligne de ${project.name}/pins.sha256." }
        }
    }
}

tasks.named("compileJava") { dependsOn(verifyPins) }
tasks.named("check") { dependsOn(verifyPins) }
