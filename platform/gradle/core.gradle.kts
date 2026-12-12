// Contrôles du coeur Java 8 strict (src/main/java/skidded/core, voir docs/p3-matrix.md). Appliqué par les scripts de build
// après extra["gameLauncher"] : le JDK qui lance le jeu, 8, 17 ou 21 selon la version.
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.toolchain.JavaLauncher

@Suppress("UNCHECKED_CAST")
val gameLauncher = extra["gameLauncher"] as Provider<JavaLauncher>
val coreDir = rootProject.file("src/main/java/skidded/core")

// 1. Le coeur compile seul : aucun classpath, --release 8. Citer une classe Minecraft, Fabric ou Mixin est une erreur de
// compilation, pas une convention. Les directives Stonecutter y sont interdites : le coeur est le même texte pour toutes les
// versions, donc ce qui est vérifié ici est ce qui est livré partout. Sans -options : JDK 21 déclare la source 8 obsolète.
val verifyCore = tasks.register<JavaCompile>("verifyCore") {
    group = "verification"
    description = "Compile le coeur sans classpath, en Java 8 strict"
    source(fileTree(coreDir) { include("**/*.java") })
    classpath = files()
    destinationDirectory = layout.buildDirectory.dir("verifyCore")
    options.release = 8
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-options", "-Werror"))
    doFirst {
        val directive = Regex("""//[?$]|/\*[?$]""")
        val bad = coreDir.walkTopDown().filter { it.isFile && it.extension == "java" && directive.containsMatchIn(it.readText()) }.toList()
        check(bad.isEmpty()) { "directive Stonecutter dans le coeur : ${bad.joinToString { it.name }}" }
    }
}
tasks.named("compileJava") { dependsOn(verifyCore) }

// 2. Le coeur s'exécute tel que cette version le livre (compilé à son --release), sous le JDK du jeu, avec pour seul classpath
// ses propres classes : s'il lui fallait Minecraft, ce serait un NoClassDefFoundError. Les contrôles sont dans src/coreCheck.
val sourceSets = the<SourceSetContainer>()
val coreCheckSet = sourceSets.create("coreCheck") {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += output + sourceSets["main"].output
}
val coreCheck = tasks.register<JavaExec>("coreCheck") {
    group = "verification"
    description = "Execute les controles du coeur sous le JDK du jeu, sans Minecraft sur le classpath"
    classpath = coreCheckSet.runtimeClasspath
    mainClass = "skidded.core.CoreCheck"
    javaLauncher = gameLauncher
}
tasks.named("check") { dependsOn(coreCheck) }
