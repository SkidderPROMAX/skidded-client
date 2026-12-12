package skidded.core.render;

/** Pixels lus à l'écran, origine en haut à gauche. Sert à vérifier ce qu'un moteur de rendu a réellement dessiné. */
public interface PixelGrid {
    int width();

    int height();

    /** Couleur du pixel (x, y) ; seuls les 24 bits RVB comptent. */
    int rgb(int x, int y);
}
