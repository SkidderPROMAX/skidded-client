import net.ltgt.gradle.errorprone.errorprone
import skidded.Matrix
import java.security.MessageDigest

plugins {
    id("skidded.conventions") // nom du jar, manifest, cible bytecode : build-logic/
    alias(libs.plugins.fabric.loom)
    id("maven-publish")
    alias(libs.plugins.errorprone)
}

val archivesBaseName = providers.gradleProperty("archives_base_name").get()
val runErrorProne = providers.gradleProperty("errorprone").isPresent

repositories {
    maven {
        name = "meteor-maven"
        url = uri("https://maven.meteordev.org/releases")
    }
    maven {
        name = "meteor-maven-snapshots"
        url = uri("https://maven.meteordev.org/snapshots")
    }
    maven {
        name = "ViaVersion"
        url = uri("https://repo.viaversion.com")
    }
    mavenCentral()

    exclusiveContent {
        forRepository {
            maven {
                name = "modrinth"
                url = uri("https://api.modrinth.com/maven")
            }
        }
        filter {
            includeGroup("maven.modrinth")
        }
    }
}

val modInclude = configurations.create("modInclude")
val jij = configurations.create("jij")
// Jars epingles par horodatage (snapshots Maven) : verifyPins compare leur SHA-256 a gradle/pins.sha256.
val pinned = configurations.create("pinned") {
    isCanBeConsumed = false
    isTransitive = false
}
val launcher = sourceSets.create("launcher") {
    java.srcDir("src/launcher/java")
}
// Un jeu de sources de compat par mod tiers, et par version de son API quand elle bouge : compile contre le jar de ce mod
// seulement, jamais main. Ses classes sont dans le jar et au runtime de dev comme celles de main ; le MixinPlugin choisit
// ce qui s'applique (docs/compat-matrix.md). Au runtime : classesDirs seulement, ces jeux n'ont pas de ressources et un
// dossier build/resources/<nom> absent fait avertir Fabric Loader ("Class path entries reference missing files").
fun compatSet(name: String, dir: String): SourceSet = sourceSets.create(name) {
    java.srcDir(dir)
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
}.also { set -> sourceSets.main { runtimeClasspath += set.output.classesDirs } }
val sodium091 = compatSet("sodium091", "compat/sodium/v0_9_1/src/main/java")
val viafabricplus = compatSet("viafabricplus", "compat/viafabricplus/src/main/java")
val compat = listOf(sodium091, viafabricplus)

configurations {
    // include mods
    implementation.configure {
        extendsFrom(modInclude)
    }
    include.configure {
        extendsFrom(modInclude)
    }

    // include libraries (jar-in-jar)
    implementation.configure {
        extendsFrom(jij)
    }
    include.configure {
        extendsFrom(jij)
    }
}

// Smoke test : `./gradlew runClientGameTest`, source set `src/gametest`, jamais dans le jar principal.
fabricApi {
    configureTests {
        createSourceSet = true
        modId = "skidded-smoke"
        enableGameTests = false
        eula = true
    }
}

dependencies {
    // Fabric
    minecraft(libs.minecraft)
    implementation(libs.fabric.loader)

    val fapiVersion = libs.versions.fabric.api.get()
    modInclude(fabricApi.module("fabric-api-base", fapiVersion))
    modInclude(fabricApi.module("fabric-resource-loader-v1", fapiVersion))

    // Smoke test uniquement, jamais dans le jar principal. Mods tiers au runtime : -Psmoke.vfp, -Psmoke.sodium, -Psmoke.baritone
    "gametestImplementation"(fabricApi.module("fabric-client-gametest-api-v1", fapiVersion))
    "gametestCompileOnly"(libs.viafabricplus)
    "gametestRuntimeOnly"("net.fabricmc.fabric-api:fabric-api:${fapiVersion}")
    "gametestRuntimeOnly"(files(compat.map { it.output.classesDirs }))
    if (providers.gradleProperty("smoke.vfp").isPresent) "gametestRuntimeOnly"(libs.viafabricplus)
    // -Psmoke.sodium=<version> ne change que le runtime : la compilation reste sur le pin du catalogue
    providers.gradleProperty("smoke.sodium").orNull?.let { "gametestRuntimeOnly"(if (it.isBlank()) libs.sodium else "maven.modrinth:sodium:$it") }
    if (providers.gradleProperty("smoke.baritone").isPresent) "gametestRuntimeOnly"(libs.baritone)

    // Compat fixes
    compileOnly(fabricApi.module("fabric-renderer-indigo", fapiVersion))
    "sodium091CompileOnly"(libs.sodium) { isTransitive = false }
    compileOnly(libs.lithium) { isTransitive = false }
    compileOnly(libs.iris) { isTransitive = false }
    "viafabricplusCompileOnly"(libs.viafabricplus) { isTransitive = false }
    "viafabricplusCompileOnly"(libs.viafabricplus.api) { isTransitive = false }

    compileOnly(libs.baritone)
    pinned(libs.baritone)
    compileOnly(libs.modmenu)

    // Libraries (JAR-in-JAR)
    jij(libs.orbit)
    jij(libs.starscript)
    jij(libs.discord.ipc)
    jij(libs.reflections)
    jij(libs.netty.handler.proxy) { isTransitive = false }
    jij(libs.netty.codec.socks) { isTransitive = false }
    jij(libs.waybackauthlib)
    jij(libs.minecraft.auth) {
        exclude("com.google.code.gson")
        exclude("com.google.errorprone")
    }

    // Error Prone
    errorprone(libs.errorprone.core)
    errorprone(libs.nullaway)
}

java {
    if (System.getenv("CI")?.toBoolean() == true) {
        withSourcesJar()
        withJavadocJar()
    }
}

// Handle transitive dependencies for jar-in-jar
// Based on implementation from BaseProject by florianreuth/EnZaXD
// Source: https://github.com/florianreuth/BaseProject/blob/main/src/main/kotlin/de/florianreuth/baseproject/Fabric.kt
// Licensed under Apache License 2.0
val jijExcluded = setOf("org.slf4j", "jsr305")
listOf("api", "implementation", "include").forEach { configName ->
    configurations.named(configName).configure {
        defaultDependencies {
            configurations.getByName("jij").incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .forEach { id ->
                    val notation = "${id.group}:${id.module}:${id.version}"
                    if (jijExcluded.none { notation.contains(it) }) {
                        add(project.dependencies.create(notation) {
                            isTransitive = false
                        })
                    }
                }
        }
    }
}

loom {
    accessWidenerPath = file("src/main/resources/meteor-client.classtweaker")
}

fun toMinecraftCompat(version: String): String {
    // Stable release
    val stable = Regex("""^(\d{2})\.([1-9]\d*)(?:\.(\d+))?$""")

    stable.matchEntire(version)?.let {
        val (year, drop, _) = it.destructured
        return "~$year.$drop"
    }

    // Prerelease
    val pre = Regex("""^(\d{2})\.([1-9]\d*)-pre[-.](\d+)$""")
    pre.matchEntire(version)?.let {
        return version.replace("-pre-", "-pre.")
    }

    // Release Candidate
    val rc = Regex("""^(\d{2})\.([1-9]\d*)-rc[-.](\d+)$""")
    rc.matchEntire(version)?.let {
        return version.replace("-rc-", "-rc.")
    }

    // fallback
    return version
}

// Detecte un jar republie sous les memes coordonnees, ou altere. Ne protege pas d'une purge du Maven : un build a
// froid echoue alors, voir docs/compat-matrix.md.
val verifyPins = tasks.register("verifyPins") {
    group = "verification"
    description = "Compare le SHA-256 des jars epingles par horodatage a gradle/pins.sha256"
    val pins = layout.projectDirectory.file("gradle/pins.sha256")
    inputs.files(pinned, pins)
    doLast {
        val expected = pins.asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore(' ') }.toSet()
        pinned.files.forEach { jar ->
            val sha = MessageDigest.getInstance("SHA-256").digest(jar.readBytes()).joinToString("") { "%02x".format(it) }
            check(sha in expected) { "${jar.name} : SHA-256 $sha absent de gradle/pins.sha256. Jar altere ou nouvelle version : verifier, puis ajouter la ligne." }
        }
    }
}

tasks {
    compileJava { dependsOn(verifyPins) }
    check { dependsOn(verifyPins) }

    processResources {
        val buildNumber = providers.gradleProperty("build_number").getOrElse("")
        val commit = providers.gradleProperty("commit").getOrElse("")

        val propertyMap = mapOf(
            "version" to project.version,
            "build_number" to buildNumber,
            "commit" to commit,
            "jdk_version" to Matrix.release(libs.versions.minecraft.get()),
            "minecraft_version" to toMinecraftCompat(libs.versions.minecraft.get()),
            "loader_version" to libs.versions.fabric.loader.get()
        )

        inputs.properties(propertyMap)
        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    // Compile launcher with Java 8 for backwards compatibility
    named<JavaCompile>("compileLauncherJava").configure {
        sourceCompatibility = JavaVersion.VERSION_1_8.toString()
        targetCompatibility = JavaVersion.VERSION_1_8.toString()
        options.compilerArgs.add("-Xlint:-options")
    }

    jar {
        inputs.property("archivesName", archivesBaseName)

        from("LICENSE") {
            rename { "${it}_$archivesBaseName" }
        }

        // Include launcher classes
        from(launcher.output)
        compat.forEach { from(it.output) }

        manifest {
            attributes["Main-Class"] = "meteordevelopment.meteorclient.Main"
        }
    }

    withType<JavaCompile>().configureEach {
        options.compilerArgs.addAll(
            listOf(
                "-Xlint:deprecation",
                "-Xlint:unchecked"
            )
        )

        options.errorprone.enabled.set(runErrorProne)

        if (runErrorProne) {
            options.errorprone {
                check("NullAway", net.ltgt.gradle.errorprone.CheckSeverity.ERROR)
                option("NullAway:AnnotatedPackages", "meteordevelopment.meteorclient")
                option("NullAway:JSpecifyMode", "true")
                // Event handlers are discovered reflectively by Orbit.
                option("UnusedMethod:ExcludedAnnotations", "meteordevelopment.orbit.EventHandler")
            }
        }
    }

    javadoc {
        with(options as StandardJavadocDocletOptions) {
            addStringOption("Xdoclint:none", "-quiet")
            addStringOption("encoding", "UTF-8")
            addStringOption("charSet", "UTF-8")
        }
    }

    build {
        if (System.getenv("CI")?.toBoolean() == true) {
            dependsOn("javadocJar")
        }
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            artifactId = "meteor-client"

            version = "${libs.versions.minecraft.get()}-SNAPSHOT"
        }
    }

    repositories {
        maven("https://maven.meteordev.org/snapshots") {
            name = "meteor-maven"

            credentials {
                username = System.getenv("MAVEN_METEOR_ALIAS")
                password = System.getenv("MAVEN_METEOR_TOKEN")
            }

            authentication {
                create<BasicAuthentication>("basic")
            }
        }
    }
}
