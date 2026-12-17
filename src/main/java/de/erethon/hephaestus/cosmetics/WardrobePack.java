package de.erethon.hephaestus.cosmetics;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class WardrobePack {

    private static final String FILE_NAME = "hephaestus-wardrobe-pack.zip";

    private WardrobePack() {
    }

    // Paper bootstraps plugins before Hecate starts composing the server pack.
    public static void install(BootstrapContext context) {
        Path fragments = context.getDataDirectory().resolveSibling("Hecate").resolve("pack-fragments");
        try (InputStream resource = WardrobePack.class.getResourceAsStream("/rhea/" + FILE_NAME)) {
            if (resource == null) {
                throw new IOException("Missing bundled " + FILE_NAME);
            }
            Files.createDirectories(fragments);
            Path temporary = Files.createTempFile(fragments, "wardrobe-", ".tmp");
            try {
                Files.copy(resource, temporary, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temporary, fragments.resolve(FILE_NAME),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException exception) {
            context.getLogger().warn("Could not install the wardrobe pack", exception);
        }
    }
}
