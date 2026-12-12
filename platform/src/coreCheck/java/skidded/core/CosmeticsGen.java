package skidded.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import skidded.core.cosmetics.CosmeticsConfig;
import skidded.core.cosmetics.Schema;

/**
 * Écrit les deux fichiers générés du module cosmétique dans le dossier donné : config.json (les défauts et les presets livrés) et
 * config.schema.json (la documentation des paramètres). À lancer quand le catalogue de Schema change ; CosmeticsCheck vérifie ensuite
 * que les fichiers livrés dans resources/skidded/cosmetics/config sont identiques à ce que le code produit.
 */
public final class CosmeticsGen {
    private CosmeticsGen() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("usage : CosmeticsGen <dossier>");
        Path dir = Paths.get(args[0]);
        Files.createDirectories(dir);
        Files.write(dir.resolve("config.json"), CosmeticsConfig.defaultJson().getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("config.schema.json"), Schema.v1().describe().getBytes(StandardCharsets.UTF_8));
    }
}
