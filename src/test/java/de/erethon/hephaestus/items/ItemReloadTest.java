package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ItemReloadTest {

    @TempDir
    Path folder;

    private HItemLibrary library;

    @BeforeEach
    void createLibrary() throws Exception {
        Hephaestus plugin = TestPlugin.create();
        library = new HItemLibrary(folder.resolve("items").toFile(), folder.resolve("upgrades").toFile());
        TestPlugin.set(plugin, "itemLibrary", library);
        Files.createDirectories(folder.resolve("items/erethon"));
        write("sword", "tags: [equipment.weapon]\n");
        write("shield", "tags: [equipment.armor]\n");
        // The first time, the files are completed with the components of this Minecraft version
        library.load();
        library.reload();
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(folder.resolve("items/erethon/" + name + ".yml"), "key: erethon:" + name + "\nbaseItem: minecraft:iron_sword\n" + content);
    }

    /** Changes a complete file, so it does not have to be saved again. */
    private void change(String name, String path, Object value) throws Exception {
        File file = folder.resolve("items/erethon/" + name + ".yml").toFile();
        YamlConfiguration config = new YamlConfiguration();
        config.load(file);
        config.set(path, value);
        config.save(file);
    }

    private HItem item(String name) {
        return library.get(Identifier.parse("erethon:" + name));
    }

    @Test
    void unchangedItemsStayTheSame() {
        HItem sword = item("sword");
        library.reload();
        assertSame(sword, item("sword"));
        assertEquals(2, library.getItems().size());
    }

    @Test
    void changedNewAndDeletedFilesAreNoticed() throws Exception {
        HItem sword = item("sword");
        HItem shield = item("shield");
        change("sword", "tags", java.util.List.of("equipment.changed"));
        write("bow", "");
        library.reload();
        assertNotSame(sword, item("sword"));
        assertEquals(Set.of("equipment.changed"), item("sword").getTags());
        assertSame(shield, item("shield"));
        assertNotNull(item("bow"));
        Files.delete(folder.resolve("items/erethon/bow.yml"));
        library.reload();
        assertNull(item("bow"));
    }

    @Test
    void changesWithTheSameSizeAndTimeAreNoticed() throws Exception {
        HItem sword = item("sword");
        File file = folder.resolve("items/erethon/sword.yml").toFile();
        long modified = file.lastModified();
        String content = Files.readString(file.toPath());
        // Same size and same time, as after copying with preserved times
        Files.writeString(file.toPath(), content.replace("equipment.weapon", "equipment.weapom"));
        file.setLastModified(modified);
        library.reload();
        assertNotSame(sword, item("sword"));
        assertEquals(Set.of("equipment.weapom"), item("sword").getTags());
    }

    @Test
    void reusedItemsEqualFreshlyLoadedOnes() {
        library.reload();
        HItem reused = item("sword");
        HItem fresh = new HItem(folder.resolve("items/erethon/sword.yml").toFile());
        assertEquals(fresh.getTags(), reused.getTags());
        assertEquals(fresh.getPatch(), reused.getPatch());
        assertEquals(fresh.getBaseItem(), reused.getBaseItem());
    }

    @Test
    void savingLaterKeepsEverythingInTheFile() throws Exception {
        change("sword", "somethingUnknown", "stays");
        library.reload();
        item("sword").save(item("sword").getOriginalFile());
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(item("sword").getOriginalFile());
        assertEquals("stays", saved.getString("somethingUnknown"));
        assertEquals("erethon:sword", saved.getString("key"));
        assertEquals(java.util.List.of("equipment.weapon"), saved.getStringList("tags"));
    }

    @Test
    void anUnreadableFileIsNotOverwritten() throws Exception {
        HItem sword = item("sword");
        Path file = folder.resolve("items/erethon/sword.yml");
        Files.writeString(file, "key: [broken");
        sword.save(file.toFile());
        assertEquals("key: [broken", Files.readString(file));
    }

    @Test
    void registeredItemsSurviveLoading() {
        library.register(new net.minecraft.world.item.ItemStack(Items.STONE), Identifier.parse("erethon:registered"));
        library.load();
        assertNotNull(item("registered"));
        assertEquals(DataComponentPatch.EMPTY, item("registered").getPatch());
    }
}
