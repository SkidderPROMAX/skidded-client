package skidded.core.cosmetics;

/**
 * Tout ce que le module cosmétique demande au moteur de rendu du jeu, rien d'autre : le code métier (modèle, animations, auras, effets,
 * skybox) n'appelle jamais Minecraft, il appelle ce pont. Une implémentation par famille de versions, écrite avec le premier rendu réel
 * (Lot 1) qui ajuste ce contrat. Fil de rendu seulement.
 *
 * <p>Isolation de l'état GL : toute section de dessin tient entre {@link #begin()} et {@link #end()}, et {@code end()} restaure exactement
 * ce que {@code begin()} a trouvé (mélange, profondeur, culling, éclairage, texture liée, programme, matrices), même quand le dessin a
 * levé une exception : {@link SafeRender} l'impose. Compatible shaders (Iris, OptiFine) actifs ou non : le pont n'installe ni ne lit
 * aucun programme du jeu.
 */
public interface RenderBridge {
    /** Dessin additif (lueurs, auras, particules). */
    int ADDITIVE = 1;
    /** Sans éclairage du jeu : la couleur de la texture telle quelle. */
    int UNLIT = 2;

    /** Sauve l'état GL et ouvre une section de dessin. */
    void begin();

    /** Restaure l'état sauvé par {@link #begin()}. */
    void end();

    /** Charge une texture PNG sous cet identifiant (ou la retrouve) ; renvoie un handle opaque, 0 si indisponible. Rare : au chargement, jamais par image. */
    int texture(String id, byte[] png);

    /**
     * Un seul appel de dessin : indexCount indices dans idx sur les sommets de pos (x, y, z), nrm (x, y, z) et uv (u, v) ; model est une
     * matrice 4x4 en colonnes, de l'espace du modèle à l'espace de la caméra ; flags : {@link #ADDITIVE}, {@link #UNLIT}.
     */
    void draw(float[] pos, float[] nrm, float[] uv, short[] idx, int indexCount, int texture, float[] model, int flags);

    /** Appels de dessin depuis le dernier {@link #resetCounters()} : le budget de 12 par avatar se mesure ici. */
    int drawCalls();

    void resetCounters();

    /** Le pont qui ne dessine rien : le module marche sans rendu (tests, version sans pont). */
    RenderBridge NONE = new RenderBridge() {
        @Override
        public void begin() {
        }

        @Override
        public void end() {
        }

        @Override
        public int texture(String id, byte[] png) {
            return 0;
        }

        @Override
        public void draw(float[] pos, float[] nrm, float[] uv, short[] idx, int indexCount, int texture, float[] model, int flags) {
        }

        @Override
        public int drawCalls() {
            return 0;
        }

        @Override
        public void resetCounters() {
        }
    };
}
