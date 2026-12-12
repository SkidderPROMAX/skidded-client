package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.Targets;

/**
 * Attaque la cible que le regard touche au-delà de la portée du jeu (3 blocs), jusqu'à reach.distance. Au clic, si le réticule n'a rien
 * (le jeu n'attaque donc pas), le module cherche sur le rayon du regard une cible dont la boîte est à moins de reach.distance, sans bloc plein
 * entre elle et l'oeil, et l'attaque. La portée est bornée à 6 blocs : c'est ce que le serveur d'origine de 1.8.9 et de 1.16.5 accepte
 * (distance au carré 36 ; 9 sans ligne de vue en 1.8.9, relevé dans le bytecode) ; 1.20.4 et 1.21.11 n'ont pas été chiffrées.
 *
 * <p>shortcut : un serveur avec anti-triche refuse ou signale les coups au-delà de 3 blocs ; ce module ne cache rien. Un clic par appui, pas de
 * répétition tant que le bouton reste enfoncé (utiliser AutoClicker pour cela).
 */
@Supported(from = "1.8.9")
public final class Reach extends Module {
    private Setting<Double> distance;
    private boolean wasDown;

    public Reach() {
        super(Category.PVP, "Attaque la cible visee jusqu'a reach.distance blocs (6 au plus)", Capability.PLAYER, Capability.ENTITIES, Capability.BLOCKS,
                Capability.ATTACK, Capability.INPUT);
    }

    @Override
    protected void init() {
        distance = setting(Setting.decimal("reach.distance", 4.0, 3.0, 6.0));
    }

    @Override
    protected void onEnable() {
        wasDown = host().isDown(Key.ATTACK);
    }

    @Override
    protected void tick() {
        boolean down = host().isDown(Key.ATTACK);
        boolean pressed = down && !wasDown;
        wasDown = down;
        PlayerView me = host().player();
        if (!pressed || me == null || host().crosshairEntity() != null) return;
        EntityView target = Targets.onRay(host(), me, LagCompensation.view(manager(), host().entities()), distance.get().doubleValue());
        if (target != null) host().attack(target.id);
    }
}
