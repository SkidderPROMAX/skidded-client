// Checks for the strict Java 8 core (src/main/java/skidded/core, see docs/p3-matrix.md). Applied by the build scripts
// after extra["gameLauncher"]: the JDK that launches the game, 8, 17 or 21 depending on the version.
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.toolchain.JavaLauncher

@Suppress("UNCHECKED_CAST")
val gameLauncher = extra["gameLauncher"] as Provider<JavaLauncher>
val coreDir = rootProject.file("src/main/java/skidded/core")

// 1. The core compiles on its own: no classpath, --release 8. Naming a Minecraft, Fabric or Mixin class is a compile
// error, not a convention. Stonecutter directives are forbidden there: the core is the same text for all versions, so what
// is checked here is what ships everywhere. Without -options: JDK 21 declares source 8 obsolete.
val verifyCore = tasks.register<JavaCompile>("verifyCore") {
    group = "verification"
    description = "Compiles the core without a classpath, in strict Java 8"
    source(fileTree(coreDir) { include("**/*.java") })
    classpath = files()
    destinationDirectory = layout.buildDirectory.dir("verifyCore")
    options.release = 8
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-options", "-Werror"))
    doFirst {
        val directive = Regex("""//[?$]|/\*[?$]""")
        val bad = coreDir.walkTopDown().filter { it.isFile && it.extension == "java" && directive.containsMatchIn(it.readText()) }.toList()
        check(bad.isEmpty()) { "Stonecutter directive in the core: ${bad.joinToString { it.name }}" }
    }
}
tasks.named("compileJava") { dependsOn(verifyCore) }

// 2. The core runs as this version ships it (compiled at its --release), under the game's JDK, with only its own classes
// on the classpath: if it needed Minecraft, that would be a NoClassDefFoundError. The checks are in src/coreCheck.
val sourceSets = the<SourceSetContainer>()
val coreCheckSet = sourceSets.create("coreCheck") {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += output + sourceSets["main"].output
}
val coreCheck = tasks.register<JavaExec>("coreCheck") {
    group = "verification"
    description = "Runs the core checks under the game JDK, without Minecraft on the classpath"
    classpath = coreCheckSet.runtimeClasspath
    mainClass = "skidded.core.CoreCheck"
    javaLauncher = gameLauncher
}
tasks.named("check") { dependsOn(coreCheck) }
