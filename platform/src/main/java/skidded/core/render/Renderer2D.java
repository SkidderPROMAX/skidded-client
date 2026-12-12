package skidded.core.render;

/**
 * Dessin 2D en pixels GUI (l'unité de l'interface du jeu : un pixel GUI vaut {@link #guiScale()} pixels d'écran), tel que les
 * modules le voient. Une implémentation par moteur de rendu : fonction fixe sous 1.8.9, pile de matrices (PoseStack) de 1.16 à
 * 1.19, GuiGraphics à partir de 1.20. Aucun module ne dessine sans passer par cette interface.
 */
public interface Renderer2D {
    /** Rectangle plein de coin haut-gauche (x, y) ; argb vaut 0xAARRGGBB. */
    void fillRect(int x, int y, int width, int height, int argb);

    /** Texte, police par défaut du jeu, coin haut-gauche en (x, y), avec ou sans ombre. */
    void drawText(String text, int x, int y, int argb, boolean shadow);

    /** Largeur du texte en pixels GUI. */
    int textWidth(String text);

    /** Hauteur de la police en pixels GUI. */
    int fontHeight();

    int guiWidth();

    int guiHeight();

    /** Pixels d'écran par pixel GUI. */
    int guiScale();
}
