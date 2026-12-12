package skidded.core.render;

import skidded.core.math.Vec3;

/**
 * Dessin 3D dans le monde, en coordonnées du monde. Contrat seulement : aucun hôte ne l'implémente avant P4 (le moteur de rendu
 * 3D de chaque famille de versions), et aucun module n'en dépend. Un ESP, un tracé ou un nom d'entité passe par ici ou n'existe pas.
 */
public interface Renderer3D {
    void line(Vec3 from, Vec3 to, int argb);

    void box(Vec3 min, Vec3 max, int argb);
}
