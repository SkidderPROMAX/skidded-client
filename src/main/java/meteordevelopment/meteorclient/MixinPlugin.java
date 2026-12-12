/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class MixinPlugin implements IMixinConfigPlugin {
    private static final String mixinPackage = "meteordevelopment.meteorclient.mixin";

    private static boolean loaded;

    private static boolean isOriginsPresent;
    private static boolean isIndigoPresent;
    public static boolean isSodiumPresent;
    private static boolean isLithiumPresent;
    public static boolean isIrisPresent;
    private static boolean isVFPPresent;
    private static boolean isBaritonePresent;
    private static boolean isSodiumFluidTargetPresent;

    @Override
    public void onLoad(String mixinPackage) {
        if (loaded) return;

        isIndigoPresent = FabricLoader.getInstance().isModLoaded("fabric-renderer-indigo");
        isOriginsPresent = FabricLoader.getInstance().isModLoaded("origins");
        isSodiumPresent = FabricLoader.getInstance().isModLoaded("sodium");
        isLithiumPresent = FabricLoader.getInstance().isModLoaded("lithium");
        isIrisPresent = FabricLoader.getInstance().isModLoaded("iris");
        isVFPPresent = FabricLoader.getInstance().isModLoaded("viafabricplus");
        // Meme critere que PathManagers (presence de la classe, pas l'id du mod : Baritone existe sous plusieurs ids),
        // mais sans la charger : on est encore dans le bootstrap de Mixin.
        isBaritonePresent = MixinPlugin.class.getClassLoader().getResource("baritone/api/BaritoneAPI.class") != null;

        if (isSodiumPresent) isSodiumFluidTargetPresent = checkSodium();

        loaded = true;
    }

    // Sodium 0.9.4 n'a plus isFluidSideExposed(BlockState, BlockState, Direction, float), cible de SodiumDefaultFluidRendererMixin.
    // Applique sans cette cible, le mixin echoue a moitie et la classe garde un handler fusionne invalide : VerifyError, plantage
    // a la jonction d'un monde (observe avec 0.9.4). Sonde plutot que comparaison de versions : la cible decide, pas le numero.
    // shortcut: descripteur en noms Mojang, valable sans remappage au runtime (26.2) ; le shim par version de Sodium le remplace.
    private static boolean checkSodium() {
        var loader = FabricLoader.getInstance();
        var log = LoggerFactory.getLogger(loader.getModContainer(MeteorClient.MOD_ID).orElseThrow().getMetadata().getName());
        String version = loader.getModContainer("sodium").orElseThrow().getMetadata().getVersion().getFriendlyString();

        boolean present = hasMethod("net/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/DefaultFluidRenderer",
            "isFluidSideExposed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;F)Z");

        if (present) log.info("Sodium {}: Xray fluid rendering available", version);
        else log.warn("Sodium {}: DefaultFluidRenderer.isFluidSideExposed(BlockState, BlockState, Direction, float) not found, SodiumDefaultFluidRendererMixin disabled: Xray fluid rendering is lost", version);

        return present;
    }

    // Lit le .class sans le charger : on est encore dans le bootstrap de Mixin.
    private static boolean hasMethod(String internalName, String nameAndDesc) {
        try (InputStream in = MixinPlugin.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            if (in == null) return false;
            var node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
            return node.methods.stream().anyMatch(m -> (m.name + m.desc).equals(nameAndDesc));
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(mixinPackage)) {
            throw new RuntimeException("Mixin " + mixinClassName + " is not in the mixin package");
        } else if (mixinClassName.endsWith("PlayerEntityRendererMixin")) {
            return !isOriginsPresent;
        } else if (mixinClassName.endsWith("SodiumDefaultFluidRendererMixin")) {
            return isSodiumPresent && isSodiumFluidTargetPresent;
        } else if (mixinClassName.startsWith(mixinPackage + ".sodium")) {
            return isSodiumPresent;
        } else if (mixinClassName.startsWith(mixinPackage + ".indigo")) {
            return isIndigoPresent;
        } else if (mixinClassName.startsWith(mixinPackage + ".lithium")) {
            return isLithiumPresent;
        } else if (mixinClassName.startsWith(mixinPackage + ".viafabricplus")) {
            return isVFPPresent;
        } else if (mixinClassName.startsWith(mixinPackage + ".baritone")) {
            return isBaritonePresent;
        }


        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
