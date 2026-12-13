// Build script for the Ornithe versions (1.8.9): Loom + Ploceus, Feather generation 2 mappings.
// There are no Mojang mappings before 1.14.4. Ornithe is still Fabric Loader + Loom; only the mappings set changes.
plugins {
    id("net.fabricmc.fabric-loom-remap")
    id("ploceus")
}

val mc = sc.current.version
version = "${sc.properties["mod.version"]}+$mc"
base.archivesName = "skidded-platform"

// Game Java version, derived from the Minecraft version; it is also the mod's --release (never a global constant).
val requiredJava: JavaVersion = when {
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    sc.current.parsed >= "1.18" -> JavaVersion.VERSION_17
    else -> JavaVersion.VERSION_1_8
}

// Must come before any Ploceus dependency: the generation selects the calamus/feather artifacts.
ploceus.setIntermediaryGeneration(2)

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(ploceus.featherMappings(sc.properties["deps.feather_build"].toString()))
    modImplementation("net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}")
}

extra["pins"] = listOf(
    "net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}",
    "net.ornithemc:feather-gen2:$mc+build.${sc.properties["deps.feather_build"]}:v2",
    "net.ornithemc:calamus-intermediary-gen2:$mc:v2",
)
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

// The game runs on the Java that Mojang requires for this version (8 for 1.8.9), not on the compilation JDK.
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

    // The 1.8 asset index lists duplicate hashes: in parallel, Loom deletes the same .lock twice and fails.
    withType<net.fabricmc.loom.task.DownloadAssetsTask>().configureEach { downloadThreads = 1 }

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
