package skidded.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import skidded.core.cosmetics.CosmeticsConfig;
import skidded.core.cosmetics.Schema;

/**
 * Writes the two generated files of the cosmetics module into the given folder: config.json (the shipped defaults and presets) and
 * config.schema.json (the documentation of the parameters). To be run when the Schema catalog changes; CosmeticsCheck then checks
 * that the files shipped in resources/skidded/cosmetics/config are identical to what the code produces.
 */
public final class CosmeticsGen {
    private CosmeticsGen() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("usage: CosmeticsGen <folder>");
        Path dir = Paths.get(args[0]);
        Files.createDirectories(dir);
        Files.write(dir.resolve("config.json"), CosmeticsConfig.defaultJson().getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("config.schema.json"), Schema.v1().describe().getBytes(StandardCharsets.UTF_8));
    }
}
