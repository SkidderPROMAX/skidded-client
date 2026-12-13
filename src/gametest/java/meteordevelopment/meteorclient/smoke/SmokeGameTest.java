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
import meteordevelopment.meteorclient.systems.modules.cosmetics.CustomModel;
import meteordevelopment.meteorclient.utils.misc.input.KeyBinds;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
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
 * Smoke test: launch, opening the GUI from the title screen, connection to a local dedicated server, opening the GUI in game through the keybind.
 * Run by `./gradlew runClientGameTest`, screenshots in run/screenshots.
 * Third-party mods at runtime: -Psmoke.sodium, -Psmoke.vfp, -Psmoke.baritone. Without them, none of the three is loaded.
 */
public class SmokeGameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 30;
    // The mixin configs of third-party mods are required:false: a failure does not crash there, only the log says so.
    // Linkage errors are what a third-party API that changed under a bridge compiled against another version produces.
    private static final Pattern LOG_FAILURE = Pattern.compile(
        "Mixin apply for mod meteor-client failed|Critical injection failure|NullPointerException|NoClassDefFoundError|NoSuchMethodError|AbstractMethodError");

    @Override
    public void runTest(ClientGameTestContext context) {
        // 1. Launch: the mod is loaded and the client reaches the title screen
        context.waitForScreen(TitleScreen.class);
        check(FabricLoader.getInstance().isModLoaded("meteor-client"), "the meteor-client mod is not loaded");
        check(MeteorClient.INSTANCE != null, "MeteorClient.INSTANCE is null after initialization");
        check(Modules.get().getAll().size() > 100, "the module registry is empty or incomplete");
        context.takeScreenshot("01-title");
        checkPathing();
        checkSodium();

        // GUI from the title screen: its icons must not need item components, which are only bound in a world.
        openAndCloseGui(context, "01a-gui-title");

        // No world with VFP: it intercepts Connection.setupCompression, which breaks the in-process dedicated server of
        // the gametest (via-encoder missing). No world with Baritone: its non-daemon thread pool is created when joining a
        // world and keeps the JVM from exiting, so the client's shutdown watchdog then crashes the process.
        // In these two modes we validate startup, mixin filtering and the bridges.
        boolean vfp = FabricLoader.getInstance().isModLoaded("viafabricplus");
        if (vfp) Vfp.checkMixinBridge();
        if (!vfp && !FabricLoader.getInstance().isModLoaded("baritone-meteor")) joinWorldAndOpenGui(context);
        auditLog();
    }

    private static void joinWorldAndOpenGui(ClientGameTestContext context) {
        // 2. Connection to a local dedicated server
        try (TestDedicatedServerContext server = context.worldBuilder().createServer()) {
            try (AutoCloseable connection = server.connect()) {
                context.waitFor(mc -> mc.player != null && mc.level != null, TIMEOUT);
                context.waitTicks(100);
                check(server.computeOnServer(s -> s.getPlayerList().getPlayerCount()) == 1, "the server does not see exactly one player");
                context.takeScreenshot("01b-in-game");

                // 3. GUI in game, through the real keybind
                openAndCloseGui(context, "02-gui-in-game");
                context.waitTicks(20);

                // 4. Custom model: the avatar loads from the jar and replaces the local player's body (third person, front)
                context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
                context.waitTicks(5);
                context.takeScreenshot("03a-vanilla-model");
                context.runOnClient(mc -> Modules.get().get(CustomModel.class).enable());
                check(context.computeOnClient(mc -> Modules.get().get(CustomModel.class).isActive()), "custom-model did not load its avatar");
                context.runOnClient(mc -> Modules.get().get(CustomModel.class).play(CustomModel.Emote.Wave));
                // The emote runs on the wall clock and a gametest renders a frame only for a screenshot: wait real time between them
                // (each frame moves the emote on by at most 0.25 s).
                for (int i = 1; i <= 4; i++) {
                    Thread.sleep(300);
                    context.takeScreenshot("03b-custom-model-" + i);
                }
                context.runOnClient(mc -> {
                    Modules.get().get(CustomModel.class).disable();
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                });
            } catch (Exception e) {
                throw new AssertionError("Smoke test: closing the connection: " + e, e);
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

    /** Baritone absent: manager "none". Present: Baritone manager, and ComeCommandMixin applied (its method is merged into ComeCommand). */
    private static void checkPathing() {
        boolean present = FabricLoader.getInstance().isModLoaded("baritone-meteor");
        String name = PathManagers.get().getName();
        check(name.equals(present ? "Baritone" : "none"), "Path Manager = " + name + ", expected " + (present ? "Baritone" : "none"));
        if (!present) return;
        try {
            boolean merged = Arrays.stream(Class.forName("baritone.command.defaults.ComeCommand").getDeclaredMethods())
                .anyMatch(m -> m.getName().contains("getComeCommandTarget"));
            check(merged, "Baritone is present but ComeCommandMixin is not applied: the Baritone config is filtered out by mistake");
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Smoke test: ComeCommand not found although Baritone is present: " + e, e);
        }
    }

    /**
     * SodiumDefaultFluidRendererMixin is applied if and only if its isFluidSideExposed target exists in the loaded Sodium.
     * Applied without the target, it leaves an invalid method (VerifyError when joining a world); dropped while the target
     * exists, Xray fluid rendering disappears for no reason. MixinPlugin decides, this check verifies it decides correctly.
     */
    private static void checkSodium() {
        if (!FabricLoader.getInstance().isModLoaded("sodium")) return;
        try {
            Class<?> renderer = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", false, SmokeGameTest.class.getClassLoader());
            boolean target = Arrays.stream(renderer.getDeclaredMethods()).anyMatch(m ->
                m.getName().equals("isFluidSideExposed") && Arrays.equals(m.getParameterTypes(), new Class<?>[]{BlockState.class, BlockState.class, Direction.class, float.class}));
            boolean merged = Arrays.stream(renderer.getDeclaredMethods()).anyMatch(m -> m.getName().contains("onIsFluidSideExposed"));
            System.out.println("[smoke] Sodium " + FabricLoader.getInstance().getModContainer("sodium").orElseThrow().getMetadata().getVersion().getFriendlyString()
                + ": isFluidSideExposed target " + (target ? "present" : "absent") + ", mixin " + (merged ? "applied" : "not applied"));
            check(merged == target, "Sodium: isFluidSideExposed target " + (target ? "present" : "absent") + " but SodiumDefaultFluidRendererMixin " + (merged ? "applied" : "not applied"));
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Smoke test: DefaultFluidRenderer not found although Sodium is present: " + e, e);
        }
    }

    private static void auditLog() {
        Path log = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("latest.log");
        try {
            List<String> hits = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines()
                .filter(line -> LOG_FAILURE.matcher(line).find()).toList();
            check(hits.isEmpty(), "mixin failures or linkage errors in latest.log:\n" + String.join("\n", hits));
        } catch (IOException e) {
            throw new AssertionError("Smoke test: latest.log unreadable: " + e, e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Smoke test: " + message);
    }

    /** Separate class: the VFP types are only loaded if VFP is present. */
    private static final class Vfp {
        static void checkMixinBridge() {
            Orientation def = ViaFabricPlus.api().settings().general().multiplayerScreenButtonOrientation().defaultValue();
            System.out.println("[smoke] VFP multiplayerScreenButtonOrientation, observed default = " + def);
            check(def == Orientation.RIGHT_BOTTOM, "VFP default orientation = " + def + ", expected RIGHT_BOTTOM (GeneralSettingsMixin not applied)");
        }
    }
}
