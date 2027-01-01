package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.TestPlugin;
import de.erethon.hephaestus.items.upgrades.HItemUpgrade;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemReloadTest {

    @TempDir
    Path folder;

    private final List<String> opened = new ArrayList<>();
    private long passed = 60_000;
    private HItemLibrary library;

    @BeforeEach
    void createLibrary() throws Exception {
        Hephaestus plugin = TestPlugin.create();
        library = library();
        TestPlugin.set(plugin, "itemLibrary", library);
        Files.createDirectories(folder.resolve("items/erethon"));
        write("sword", "tags: [equipment.weapon]\n");
        write("shield", "tags: [equipment.armor]\n");
        write("axe", "tags: [equipment.weapon]\n");
        Files.createDirectories(folder.resolve("upgrades"));
        Files.writeString(folder.resolve("upgrades/sharp.yml"), "id: sharp\ntype: attribute_modifying\nminimumLevel: 5\n");
        // The first time, the files are completed with the components of this Minecraft version
        library.load();
        library.reload();
    }

    /** Counts the files it opens. For it, a minute has passed since the last change. */
    private HItemLibrary library() {
        return new HItemLibrary(folder.resolve("items").toFile(), folder.resolve("upgrades").toFile()) {
            @Override
            byte[] read(File file) throws IOException {
                opened.add(file.getName());
                return super.read(file);
            }

            @Override
            long currentTimeMillis() {
                return System.currentTimeMillis() + passed;
            }
        };
    }

    private List<String> openedBy(Runnable action) {
        opened.clear();
        action.run();
        return opened.stream().sorted().toList();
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
        assertEquals(3, library.getItems().size());
    }

    @Test
    void changedNewAndDeletedFilesAreNoticed() throws Exception {
        HItem sword = item("sword");
        HItem shield = item("shield");
        change("sword", "tags", List.of("equipment.changed"));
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
    void theFirstLoadOpensEachFileOnce() {
        library = library();
        assertEquals(List.of("axe.yml", "sharp.yml", "shield.yml", "sword.yml"), openedBy(library::load));
    }

    @Test
    void anUnchangedReloadOpensNoFile() {
        HItemUpgrade sharp = library.getUpgrade("sharp");
        assertEquals(List.of(), openedBy(library::reload));
        assertEquals(List.of(), openedBy(library::load));
        assertEquals(3, library.getItems().size());
        assertSame(sharp, library.getUpgrade("sharp"));
        assertEquals(5, sharp.getMinimumLevel());
    }

    @Test
    void onlyChangedFilesAreOpened() throws Exception {
        change("sword", "tags", List.of("equipment.changed"));
        write("bow", "");
        Files.delete(folder.resolve("items/erethon/axe.yml"));
        Files.writeString(folder.resolve("upgrades/sharp.yml"), "id: sharp\ntype: attribute_modifying\nminimumLevel: 12\n");
        assertEquals(List.of("bow.yml", "sharp.yml", "sword.yml"), openedBy(library::reload));
        assertEquals(12, library.getUpgrade("sharp").getMinimumLevel());
        assertSameAsAFullLoad();
    }

    @Test
    void renamedAndSwappedFilesEqualAFullLoad() throws Exception {
        Path items = folder.resolve("items/erethon");
        Files.move(items.resolve("shield.yml"), items.resolve("buckler.yml"));
        Files.move(items.resolve("sword.yml"), items.resolve("swapped"));
        Files.move(items.resolve("axe.yml"), items.resolve("sword.yml"));
        Files.move(items.resolve("swapped"), items.resolve("axe.yml"));
        library.reload();
        assertSameAsAFullLoad();
        assertEquals("axe.yml", item("sword").getOriginalFile().getName());
    }

    @Test
    void filesWrittenAgainWithTheSameContentStayTheSame() throws Exception {
        HItem sword = item("sword");
        Path file = folder.resolve("items/erethon/sword.yml");
        byte[] content = Files.readAllBytes(file);
        Files.delete(file);
        Files.write(file, content);
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000));
        assertEquals(List.of("sword.yml"), openedBy(library::reload));
        assertSame(sword, item("sword"));
        assertEquals(List.of(), openedBy(library::reload));
    }

    @Test
    void filesChangedAMomentAgoAreOpenedOnceMore() throws Exception {
        passed = 0;
        change("sword", "tags", List.of("equipment.changed"));
        library.reload();
        // Another change within the same tick of the clock could look the same
        assertTrue(openedBy(library::reload).contains("sword.yml"));
        passed = 60_000;
        library.reload();
        assertEquals(List.of(), openedBy(library::reload));
    }

    @Test
    void existingStacksKeepWhatWasRolledAndEarned() throws Exception {
        change("sword", "baseAttributes.armor.1", List.of(Map.of("min", 1, "max", 9, "weight", 1)));
        library.reload();
        HItemStack rolled = item("sword").createStack(1, 12, "red", HRarity.RARE);
        rolled.setReinforcement(2);
        ItemStack old = CraftItemStack.unwrap(rolled.getBukkitStack());
        old.setDamageValue(50);
        assertFalse(HItemStack.isOutdated(item("sword"), old));

        change("sword", "baseAttributes.armor.1", List.of(Map.of("min", 20, "max", 30, "weight", 1)));
        change("sword", "baseAttributes.armor_toughness.1", List.of(Map.of("min", 2, "max", 3, "weight", 1)));
        library.reload();
        assertTrue(HItemStack.isOutdated(item("sword"), old));
        ItemStack updated = HItemStack.refreshed(item("sword"), old);
        HItemStack data = HItemStack.read(item("sword"), updated);
        assertFalse(HItemStack.isOutdated(item("sword"), updated));
        assertEquals(12, data.getItemLevel());
        assertEquals(HRarity.RARE, data.getRarity());
        assertEquals(2, data.getReinforcement());
        assertEquals(1, data.getSockets().size());
        assertEquals(50, updated.getDamageValue());
        assertEquals(rolled.getRolledBaseAttributes().get("minecraft:armor"), data.getRolledBaseAttributes().get("minecraft:armor"));
        assertTrue(data.getRolledBaseAttributes().get("minecraft:armor_toughness") >= 2);
        assertEquals(20, Wear.scale(10, 100, 200));
        assertEquals(99, Wear.scale(200, 200, 100));
    }

    private void assertSameAsAFullLoad() {
        HItemLibrary fresh = library();
        fresh.load();
        assertEquals(Set.copyOf(fresh.getKeys()), Set.copyOf(library.getKeys()));
        assertEquals(Set.copyOf(fresh.getUpgradeKeys()), Set.copyOf(library.getUpgradeKeys()));
        for (HItem expected : fresh.getItems()) {
            HItem item = library.get(expected.getKey());
            assertEquals(expected.getTags(), item.getTags());
            assertEquals(expected.getPatch(), item.getPatch());
            assertEquals(expected.getBaseItem(), item.getBaseItem());
            assertEquals(expected.getOriginalFile(), item.getOriginalFile());
        }
    }

    /** Windows has no time that shows this. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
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
        assertEquals(List.of("equipment.weapon"), saved.getStringList("tags"));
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
