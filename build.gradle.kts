import net.ltgt.gradle.errorprone.errorprone
import skidded.Matrix
import java.security.MessageDigest

plugins {
    id("skidded.conventions") // jar name, manifest, bytecode target: build-logic/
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
// Jars pinned by timestamp (Maven snapshots): verifyPins compares their SHA-256 to gradle/pins.sha256.
val pinned = configurations.create("pinned") {
    isCanBeConsumed = false
    isTransitive = false
}
val launcher = sourceSets.create("launcher") {
    java.srcDir("src/launcher/java")
}
// The 3D avatar and emotes of the other versions (platform/, plain Java 8 without Minecraft): the same sources and model
// files, compiled into this jar for the custom-model module.
val cosmetics = sourceSets.create("cosmetics") {
    java.srcDir("platform/src/main/java")
    java.include("skidded/core/cosmetics/**", "skidded/core/json/**", "skidded/core/model/**", "skidded/core/module/Keys.java")
    resources.srcDir("platform/src/main/resources")
    resources.include("skidded/cosmetics/model/**", "skidded/cosmetics/anims/**")
}
sourceSets.main {
    compileClasspath += cosmetics.output
    runtimeClasspath += cosmetics.output
}
// One compat source set per third-party mod, and per version of its API when it changes: compiled against that mod's jar
// only, never against main. Its classes are in the jar and in the dev runtime like those of main; the MixinPlugin picks
// what applies (docs/compat-matrix.md). At runtime: classesDirs only, these sets have no resources and a missing
// build/resources/<name> directory makes Fabric Loader warn ("Class path entries reference missing files").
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

// Smoke test: `./gradlew runClientGameTest`, source set `src/gametest`, never in the main jar.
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

    // Smoke test only, never in the main jar. Third-party mods at runtime: -Psmoke.vfp, -Psmoke.sodium, -Psmoke.baritone
    "gametestImplementation"(fabricApi.module("fabric-client-gametest-api-v1", fapiVersion))
    "gametestCompileOnly"(libs.viafabricplus)
    "gametestRuntimeOnly"("net.fabricmc.fabric-api:fabric-api:${fapiVersion}")
    "gametestRuntimeOnly"(files(compat.map { it.output.classesDirs }))
    "gametestRuntimeOnly"(cosmetics.output)
    if (providers.gradleProperty("smoke.vfp").isPresent) "gametestRuntimeOnly"(libs.viafabricplus)
    // -Psmoke.sodium=<version> only changes the runtime: compilation stays on the catalog pin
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

// Detects a jar republished under the same coordinates, or tampered with. Does not protect against a Maven purge: a cold
// build then fails, see docs/compat-matrix.md.
val verifyPins = tasks.register("verifyPins") {
    group = "verification"
    description = "Compares the SHA-256 of the timestamp-pinned jars to gradle/pins.sha256"
    val pins = layout.projectDirectory.file("gradle/pins.sha256")
    inputs.files(pinned, pins)
    doLast {
        val expected = pins.asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore(' ') }.toSet()
        pinned.files.forEach { jar ->
            val sha = MessageDigest.getInstance("SHA-256").digest(jar.readBytes()).joinToString("") { "%02x".format(it) }
            check(sha in expected) { "${jar.name}: SHA-256 $sha is not in gradle/pins.sha256. Tampered jar or new version: check it, then add the line." }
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
        from(cosmetics.output)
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
