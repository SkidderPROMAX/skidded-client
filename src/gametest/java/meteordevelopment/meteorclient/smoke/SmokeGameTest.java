/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.smoke;

import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viafabricplus.api.settings.impl.Orientation;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.input.KeyBinds;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Smoke test : lancement, connexion a un serveur dedicated local, ouverture du GUI en jeu par le keybind.
 * Lance par `./gradlew runClientGameTest`, captures dans run/screenshots.
 * Mods tiers au runtime : -Psmoke.sodium, -Psmoke.vfp, -Psmoke.baritone. Sans eux, aucun des trois n'est charge.
 */
public class SmokeGameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 30;
    // Les configs de mixins des mods tiers sont required:false : un echec n'y plante pas, seul le log le dit.
    // Les erreurs de liaison sont ce que donne une API tierce qui a change sous un pont compile contre une autre version.
    private static final Pattern LOG_FAILURE = Pattern.compile(
        "Mixin apply for mod meteor-client failed|Critical injection failure|NullPointerException|NoClassDefFoundError|NoSuchMethodError|AbstractMethodError");

    @Override
    public void runTest(ClientGameTestContext context) {
        // 1. Lancement : le mod est charge et le client atteint l'ecran titre
        context.waitForScreen(TitleScreen.class);
        check(FabricLoader.getInstance().isModLoaded("meteor-client"), "le mod meteor-client n'est pas charge");
        check(MeteorClient.INSTANCE != null, "MeteorClient.INSTANCE est null apres l'initialisation");
        check(Modules.get().getAll().size() > 100, "le registre de modules est vide ou incomplet");
        context.takeScreenshot("01-titre");
        checkPathing();
        checkSodium();

        // Connu : ouvrir EmberClickGui depuis l'ecran titre plante (ItemStack avant liaison des composants,
        // EmberClickGui.buildPanels). Defaut herite d'Ember, hors perimetre du refactor : le GUI est teste en jeu.

        // Sans monde avec VFP : il intercepte Connection.setupCompression, ce qui casse le serveur dedicated en processus
        // du gametest (via-encoder absent). Sans monde avec Baritone : son pool de threads, non daemon, est cree a la
        // jonction d'un monde et empeche la JVM de sortir, le watchdog de fermeture du client plante alors le process.
        // Dans ces deux modes on valide le demarrage, le filtrage des mixins et les ponts.
        boolean vfp = FabricLoader.getInstance().isModLoaded("viafabricplus");
        if (vfp) Vfp.checkMixinBridge();
        if (!vfp && !FabricLoader.getInstance().isModLoaded("baritone-meteor")) joinWorldAndOpenGui(context);
        auditLog();
    }

    private static void joinWorldAndOpenGui(ClientGameTestContext context) {
        // 2. Connexion a un serveur dedicated local
        try (TestDedicatedServerContext server = context.worldBuilder().createServer()) {
            try (AutoCloseable connection = server.connect()) {
                context.waitFor(mc -> mc.player != null && mc.level != null, TIMEOUT);
                context.waitTicks(100);
                check(server.computeOnServer(s -> s.getPlayerList().getPlayerCount()) == 1, "le serveur ne voit pas exactement un joueur");
                context.takeScreenshot("01b-en-jeu");

                // 3. GUI en jeu, par le vrai keybind
                openAndCloseGui(context, "02-gui-en-jeu");
                context.waitTicks(20);
            } catch (Exception e) {
                throw new AssertionError("Smoke test : fermeture de la connexion : " + e, e);
            }
        }
    }

    private static void openAndCloseGui(ClientGameTestContext context, String screenshot) {
        context.getInput().pressKey(KeyBinds.OPEN_GUI);
        context.waitFor(mc -> mc.gui.screen() instanceof TabScreen, TIMEOUT);
        context.waitTicks(10);
        context.takeScreenshot(screenshot);
        context.runOnClient(mc -> mc.gui.screen().onClose());
        context.waitFor(mc -> !(mc.gui.screen() instanceof TabScreen), TIMEOUT);
    }

    /** Baritone absent : manager "none". Present : manager Baritone, et ComeCommandMixin applique (sa methode est fusionnee dans ComeCommand). */
    private static void checkPathing() {
        boolean present = FabricLoader.getInstance().isModLoaded("baritone-meteor");
        String name = PathManagers.get().getName();
        check(name.equals(present ? "Baritone" : "none"), "Path Manager = " + name + ", attendu " + (present ? "Baritone" : "none"));
        if (!present) return;
        try {
            boolean merged = Arrays.stream(Class.forName("baritone.command.defaults.ComeCommand").getDeclaredMethods())
                .anyMatch(m -> m.getName().contains("getComeCommandTarget"));
            check(merged, "Baritone est present mais ComeCommandMixin n'est pas applique : la config Baritone est filtree a tort");
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Smoke test : ComeCommand introuvable alors que Baritone est present : " + e, e);
        }
    }

    /**
     * SodiumDefaultFluidRendererMixin est applique si et seulement si sa cible isFluidSideExposed existe dans le Sodium charge.
     * Applique sans cible, il laisse une methode invalide (VerifyError a la jonction d'un monde) ; ecarte avec sa cible, le rendu
     * Xray des fluides disparait sans raison. MixinPlugin tranche, ce controle verifie qu'il tranche juste.
     */
    private static void checkSodium() {
        if (!FabricLoader.getInstance().isModLoaded("sodium")) return;
        try {
            Class<?> renderer = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", false, SmokeGameTest.class.getClassLoader());
            boolean target = Arrays.stream(renderer.getDeclaredMethods()).anyMatch(m ->
                m.getName().equals("isFluidSideExposed") && Arrays.equals(m.getParameterTypes(), new Class<?>[]{BlockState.class, BlockState.class, Direction.class, float.class}));
            boolean merged = Arrays.stream(renderer.getDeclaredMethods()).anyMatch(m -> m.getName().contains("onIsFluidSideExposed"));
            System.out.println("[smoke] Sodium " + FabricLoader.getInstance().getModContainer("sodium").orElseThrow().getMetadata().getVersion().getFriendlyString()
                + " : cible isFluidSideExposed " + (target ? "presente" : "absente") + ", mixin " + (merged ? "applique" : "non applique"));
            check(merged == target, "Sodium : cible isFluidSideExposed " + (target ? "presente" : "absente") + " mais SodiumDefaultFluidRendererMixin " + (merged ? "applique" : "non applique"));
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Smoke test : DefaultFluidRenderer introuvable alors que Sodium est present : " + e, e);
        }
    }

    private static void auditLog() {
        Path log = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("latest.log");
        try {
            List<String> hits = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines()
                .filter(line -> LOG_FAILURE.matcher(line).find()).toList();
            check(hits.isEmpty(), "echecs de mixin ou erreurs de liaison dans latest.log :\n" + String.join("\n", hits));
        } catch (IOException e) {
            throw new AssertionError("Smoke test : latest.log illisible : " + e, e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Smoke test : " + message);
    }

    /** Classe a part : les types VFP ne sont charges que si VFP est present. */
    private static final class Vfp {
        static void checkMixinBridge() {
            Orientation def = ViaFabricPlus.api().settings().general().multiplayerScreenButtonOrientation().defaultValue();
            System.out.println("[smoke] VFP multiplayerScreenButtonOrientation, defaut observe = " + def);
            check(def == Orientation.RIGHT_BOTTOM, "orientation VFP par defaut = " + def + ", attendu RIGHT_BOTTOM (GeneralSettingsMixin non applique)");
        }
    }
}
