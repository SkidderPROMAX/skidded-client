// Build script for the Fabric versions (Loom, Mojang mappings). A version is a versions/<mc>/ subproject.
plugins {
    id("net.fabricmc.fabric-loom-remap")
}

val mc = sc.current.version
version = "${sc.properties["mod.version"]}+$mc"
base.archivesName = "skidded-platform"

// Game Java version, derived from the Minecraft version; it is also the mod's --release (never a global constant).
val requiredJava: JavaVersion = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    sc.current.parsed >= "1.18" -> JavaVersion.VERSION_17
    sc.current.parsed >= "1.17" -> JavaVersion.VERSION_16
    else -> JavaVersion.VERSION_1_8
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}")
}

// Optimization mods of this Minecraft version, added to the development runtime. compat/mods.json is the single source: the
// launcher installs the same files. Each coordinate is pinned below (SHA-256 in pins.sha256) like the toolchain.
repositories {
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") { name = "Modrinth" } }
        filter { includeGroup("maven.modrinth") }
    }
}

@Suppress("UNCHECKED_CAST")
val optimizationMods: List<String> = ((groovy.json.JsonSlurper().parse(rootProject.file("../compat/mods.json")) as Map<String, Any>)["versions"] as Map<String, List<Map<String, Any>>>)[mc]
    .orEmpty().filter { it["dev_runtime"] == true }.map { it["maven"] as String }

// -Pskidded.extraMods=group:artifact:version,...  : mods for one experiment (for instance Sodium, which mods.json keeps out of the development runtime). Not pinned.
val extraMods: List<String> = providers.gradleProperty("skidded.extraMods").orNull?.split(",")?.filter { it.isNotBlank() }.orEmpty()

dependencies {
    optimizationMods.forEach { modLocalRuntime(it) }
    extraMods.forEach { modLocalRuntime(it) }
}

extra["pins"] = listOf(
    "net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}",
    "net.fabricmc:intermediary:$mc:v2",
) + optimizationMods
apply(from = rootProject.file("gradle/pins.gradle.kts"))

loom {
    runs.named("client") {
        // -Pskidded.smoke: the game exits as soon as the title screen is reached (scripts/smoke-matrix.ps1)
        if (providers.gradleProperty("skidded.smoke").isPresent) property("skidded.smoke.exit", "true")
        // -Pskidded.worldshot: development only, a flat world, screenshots of the cosmetics avatar, then exit (skidded.platform.dev.WorldShot)
        if (providers.gradleProperty("skidded.worldshot").isPresent) property("skidded.worldshot", "true")
    }
}

java {
    toolchain {
        vendor = JvmVendorSpec.ADOPTIUM
        // Compilation JDK: never JDK 8 (no --release before JDK 9). The target level is options.release.
        languageVersion = JavaLanguageVersion.of(maxOf(21, requiredJava.majorVersion.toInt()))
    }
}

// The game runs on the Java that Mojang requires for this version (8 for 1.16.x), not on the compilation JDK.
val gameLauncher = javaToolchains.launcherFor {
    vendor = JvmVendorSpec.ADOPTIUM
    languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
}

extra["gameLauncher"] = gameLauncher
apply(from = rootProject.file("gradle/core.gradle.kts"))

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        if (name != "verifyCore") options.release = requiredJava.majorVersion.toInt()   // verifyCore sets its own --release 8
    }

    withType<JavaExec>().configureEach {
        if (name.startsWith("run")) javaLauncher = gameLauncher
    }

    processResources {
        val props = mapOf(
            "id" to sc.properties["mod.id"],
            "name" to sc.properties["mod.name"],
            "version" to version.toString(),
            "minecraft" to sc.properties["mod.mc_compat"],
            "loader" to sc.properties["deps.fabric_loader"],
            "java" to requiredJava.majorVersion,
        )
        props.forEach { (k, v) -> inputs.property(k, v) }
        filesMatching("fabric.mod.json") { expand(props) }
        filesMatching("*.mixins.json") { expand(props) }
    }
}
