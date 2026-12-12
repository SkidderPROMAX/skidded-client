package skidded

/** Cible bytecode de chaque version de Minecraft, jamais une constante ailleurs. Doublee par docs/compat-matrix.md. */
object Matrix {
    private val release = mapOf("26.2" to 25, "1.21.11" to 21, "1.21.4" to 21, "1.20.1" to 17)

    fun release(mcVersion: String): Int =
        release[mcVersion] ?: error("Minecraft $mcVersion absent de la matrice (${release.keys}), voir Matrix.kt et docs/compat-matrix.md")
}
