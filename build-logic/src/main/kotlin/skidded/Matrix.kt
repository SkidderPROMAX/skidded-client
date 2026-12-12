package skidded

/** Bytecode target of each Minecraft version, never a constant elsewhere. Mirrored by docs/compat-matrix.md. */
object Matrix {
    private val release = mapOf("26.2" to 25, "1.21.11" to 21, "1.21.4" to 21, "1.20.1" to 17)

    fun release(mcVersion: String): Int =
        release[mcVersion] ?: error("Minecraft $mcVersion is not in the matrix (${release.keys}), see Matrix.kt and docs/compat-matrix.md")
}
