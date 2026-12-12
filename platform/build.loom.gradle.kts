// Script de build des versions Fabric (Loom, mappings Mojang). Une version est un sous-projet versions/<mc>/.
plugins {
    id("net.fabricmc.fabric-loom-remap")
}

val mc = sc.current.version
version = "${sc.properties["mod.version"]}+$mc"
base.archivesName = "skidded-platform"

// Java du jeu, dérivé de la version Minecraft ; c'est aussi le --release du mod (jamais une constante globale).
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

extra["pins"] = listOf(
    "net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}",
    "net.fabricmc:intermediary:$mc:v2",
)
apply(from = rootProject.file("gradle/pins.gradle.kts"))

loom {
    runs.named("client") {
        // -Pskidded.smoke : le jeu s'arrête dès que l'écran titre est atteint (scripts/smoke-matrix.ps1)
        if (providers.gradleProperty("skidded.smoke").isPresent) property("skidded.smoke.exit", "true")
    }
}

java {
    toolchain {
        vendor = JvmVendorSpec.ADOPTIUM
        // JDK de compilation : jamais le JDK 8 (pas de --release avant JDK 9). Le niveau visé est options.release.
        languageVersion = JavaLanguageVersion.of(maxOf(21, requiredJava.majorVersion.toInt()))
    }
}

// Le jeu tourne sous le Java que Mojang exige pour cette version (8 pour 1.16.x), pas sous le JDK de compilation.
val gameLauncher = javaToolchains.launcherFor {
    vendor = JvmVendorSpec.ADOPTIUM
    languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
}

extra["gameLauncher"] = gameLauncher
apply(from = rootProject.file("gradle/core.gradle.kts"))

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        if (name != "verifyCore") options.release = requiredJava.majorVersion.toInt()   // verifyCore fixe son propre --release 8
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
