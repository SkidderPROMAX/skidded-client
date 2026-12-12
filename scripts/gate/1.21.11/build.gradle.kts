// Compiles the shared code against 1.21.11, nothing else: no jar, no tests. Only used by scripts/gate.ps1, which runs javac
// itself on the classpath written by gateInfo (Gradle's diagnostics are not usable as they are).
// The dependencies mirror those of build.gradle.kts, in remap mode (mods through modCompileOnly). Goes away in P3, when
// 1.21.11 gets its real subproject.
plugins {
    java
    alias(libs.plugins.fabric.loom)
}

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

// Matrix.release("1.21.11") dans build-logic
java.toolchain.languageVersion = JavaLanguageVersion.of(21)

dependencies {
    minecraft(libs.minecraft)
    mappings(loom.officialMojangMappings())
    modImplementation(libs.fabric.loader)

    val fapiVersion = libs.versions.fabric.api.get()
    modImplementation(fabricApi.module("fabric-api-base", fapiVersion))
    modImplementation(fabricApi.module("fabric-resource-loader-v1", fapiVersion))
    modCompileOnly(fabricApi.module("fabric-renderer-indigo", fapiVersion))

    modCompileOnly(libs.sodium) { isTransitive = false }
    modCompileOnly(libs.lithium) { isTransitive = false }
    modCompileOnly(libs.iris) { isTransitive = false }
    modCompileOnly(libs.viafabricplus) { isTransitive = false }
    modCompileOnly(libs.viafabricplus.api) { isTransitive = false }
    modCompileOnly(libs.baritone)
    modCompileOnly(libs.modmenu)

    // The embedded libraries (jij in build.gradle.kts)
    implementation(libs.orbit)
    implementation(libs.starscript)
    implementation(libs.discord.ipc)
    implementation(libs.reflections)
    implementation(libs.netty.handler.proxy) { isTransitive = false }
    implementation(libs.netty.codec.socks) { isTransitive = false }
    implementation(libs.waybackauthlib)
    implementation(libs.minecraft.auth) {
        exclude("com.google.code.gson")
        exclude("com.google.errorprone")
    }
}

loom {
    accessWidenerPath = file("src/main/resources/meteor-client.classtweaker")
}

tasks.register("gateInfo") {
    val classpath = sourceSets.main.get().compileClasspath
    val javac = javaToolchains.compilerFor(java.toolchain).map { it.executablePath.asFile.absolutePath }
    val out = layout.buildDirectory.dir("gate")
    doLast {
        out.get().asFile.mkdirs()
        out.get().file("classpath.txt").asFile.writeText(classpath.files.joinToString("\n") { it.absolutePath })
        out.get().file("javac.txt").asFile.writeText(javac.get())
    }
}
