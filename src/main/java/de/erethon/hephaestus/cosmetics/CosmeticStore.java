package de.erethon.hephaestus.cosmetics;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;

final class CosmeticStore {

    private final Path directory;

    CosmeticStore(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
    }

    YamlConfiguration load(UUID account) throws IOException {
        YamlConfiguration data = new YamlConfiguration();
        Path file = path(account);
        if (Files.notExists(file)) {
            return data;
        }
        try {
            data.load(file.toFile());
        } catch (InvalidConfigurationException exception) {
            throw new IOException("Invalid wardrobe data for " + account, exception);
        }
        return data;
    }

    void save(UUID account, YamlConfiguration data) throws IOException {
        Path temp = Files.createTempFile(directory, "wardrobe-", ".tmp");
        try {
            data.save(temp.toFile());
            Files.move(temp, path(account), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static List<String> sources(YamlConfiguration data, String cosmeticId) {
        return data.getStringList("unlocks." + cosmeticId);
    }

    static boolean changeGrant(YamlConfiguration data, String cosmeticId, String source, boolean grant) {
        List<String> sources = sources(data, cosmeticId);
        if (grant == sources.contains(source)) {
            return false;
        }
        if (grant) {
            sources.add(source);
        } else {
            sources.remove(source);
        }
        data.set("unlocks." + cosmeticId, sources.isEmpty() ? null : sources);
        return true;
    }

    private Path path(UUID account) {
        return directory.resolve(account + ".yml");
    }
}
