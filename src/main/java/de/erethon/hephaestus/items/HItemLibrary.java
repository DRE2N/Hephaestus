package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.upgrades.HItemUpgrade;
import de.erethon.hephaestus.tooltip.TooltipCache;
import de.erethon.hephaestus.utils.HLibraryAction;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class HItemLibrary {

    private static final long SAVE_LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final File itemDataDirectory;
    private final File upgradeDataDirectory;
    // Replaced as a whole on reload, as network threads read them
    private volatile Map<Identifier, HItem> items = new HashMap<>();
    private volatile Map<String, HItemUpgrade> upgrades = new HashMap<>();
    private Map<File, Source> sources = new HashMap<>();

    /** An item and the content of the file it was read from. */
    private record Source(byte[] digest, HItem item) {
    }

    public HItemLibrary(File itemFile, File upgradeFile) {
        itemDataDirectory = itemFile;
        upgradeDataDirectory = upgradeFile;
    }

    // Items

    public HItem get(NamespacedKey key) {
        return items.get(Identifier.fromNamespaceAndPath(key.getNamespace(), key.getKey()));
    }

    public HItem get(Identifier key) {
        return items.get(key);
    }

    public HItem get(String key) {
        return items.get(Identifier.parse(key));
    }

    public HItemStack get(net.minecraft.world.item.ItemStack stack) {
        if (!stack.has(DataComponents.CUSTOM_DATA)) {
            HItem item = items.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            if (item == null) {
                return null;
            }
            return new HItemStack(item, stack);
        }
        Optional<String> id = stack.get(DataComponents.CUSTOM_DATA).getUnsafe().getString("hephaestus-id");
        if (id.isEmpty()) {
            return null;
        }
        HItem item = items.get(Identifier.parse(id.get()));
        return new HItemStack(item, stack);
    }

    public HItemStack get(ItemStack stack) {
        return get(org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack));
    }

    /**
     * What kind of item this is, without reading or updating the data on it. Finds the same item as
     * {@code get(stack).getItem()} and leaves the stack alone.
     *
     * @return null for items with data of other plugins and for items whose file is gone
     */
    public HItem getItem(net.minecraft.world.item.ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) {
            return items.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }
        Optional<String> id = custom.getUnsafe().getString("hephaestus-id");
        return id.isEmpty() ? null : items.get(Identifier.parse(id.get()));
    }

    /** @see #getItem(net.minecraft.world.item.ItemStack) */
    public HItem getItem(ItemStack stack) {
        return getItem(stack == null ? net.minecraft.world.item.ItemStack.EMPTY : org.bukkit.craftbukkit.inventory.CraftItemStack.unwrap(stack));
    }

    public void runIfPresent(NamespacedKey key, HLibraryAction action) {
        Identifier loc = Identifier.fromNamespaceAndPath(key.getNamespace(), key.getKey());
        HItem item = items.get(loc);
        if (item != null) {
            action.execute(item);
        }
    }

    public void runIfPresent(Identifier key, HLibraryAction action) {
        HItem item = items.get(key);
        if (item != null) {
            action.execute(item);
        }
    }

    public boolean has(NamespacedKey key) {
        return items.containsKey(Identifier.fromNamespaceAndPath(key.getNamespace(), key.getKey()));
    }

    public boolean has(Identifier key) {
        return items.containsKey(key);
    }

    public List<Identifier> getKeys() {
        return new ArrayList<>(items.keySet());
    }

    public List<HItem> getItems() {
        return new ArrayList<>(items.values());
    }

    // Upgrades

    public HItemUpgrade getUpgrade(String id) {
        return upgrades.get(id);
    }

    public void registerUpgrade(HItemUpgrade upgrade) {
        upgrades.put(upgrade.getId(), upgrade);
        TooltipCache.invalidate();
    }

    public List<String> getUpgradeKeys() {
        return new ArrayList<>(upgrades.keySet());
    }

    // Registration

    public HItem register(ItemStack item, NamespacedKey key){
        net.minecraft.world.item.ItemStack nmsItem = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(item);
        return register(nmsItem, Identifier.fromNamespaceAndPath(key.getNamespace(), key.getKey()));
    }

    public HItem register(net.minecraft.world.item.ItemStack item, Identifier key) {
        HItem hItem = new HItem(key, item.getItem(), sanitizePatch(item.getComponentsPatch()));
        items.put(key, hItem);
        TooltipCache.invalidate();
        return hItem;
    }

    // Save/Load

    /**
     * Reads all files again. Items whose file has not changed stay the same objects. Until everything is read, the
     * network threads that paint tooltips still see the old items, never half of the new ones.
     */
    public void reload() {
        load(new HashMap<>(), new HashMap<>());
    }

    public void load() {
        load(new HashMap<>(items), new HashMap<>(upgrades));
    }

    private void load(Map<Identifier, HItem> newItems, Map<String, HItemUpgrade> newUpgrades) {
        Hephaestus.INSTANCE.getLogger().info("Loading items...");
        Map<File, Source> newSources = new HashMap<>();
        int unchanged = loadFilesForDirectory(itemDataDirectory, newItems, newUpgrades, newSources);
        Hephaestus.INSTANCE.getLogger().info("Loaded " + newItems.size() + " items, " + unchanged + " of them unchanged.");
        loadFilesForDirectory(upgradeDataDirectory, newItems, newUpgrades, newSources);
        Hephaestus.INSTANCE.getLogger().info("Loaded " + newUpgrades.size() + " upgrades.");
        items = newItems;
        upgrades = newUpgrades;
        sources = newSources;
        TooltipCache.invalidate();
        save();
    }

    public void save() {
        List<HItem> outdated = items.values().stream().filter(HItem::needsSave).toList();
        if (outdated.isEmpty()) {
            return;
        }
        Hephaestus.INSTANCE.getLogger().info("Saving " + outdated.size() + " new or outdated item files. After a Minecraft update this includes every item and can take a minute...");
        long lastLog = System.nanoTime();
        int saved = 0;
        for (HItem item : outdated) {
            File target = item.getOriginalFile();
            if (target == null) {
                File namespace = new File(itemDataDirectory, item.getKey().getNamespace());
                target = new File(namespace, item.getKey().getPath() + ".yml");
            }
            item.save(target);
            saved++;
            if (System.nanoTime() - lastLog >= SAVE_LOG_INTERVAL_NANOS) {
                lastLog = System.nanoTime();
                Hephaestus.INSTANCE.getLogger().info("Saved " + saved + "/" + outdated.size() + " item files...");
            }
        }
    }

    /** @return how many items did not have to be loaded again */
    private int loadFilesForDirectory(File directory, Map<Identifier, HItem> newItems, Map<String, HItemUpgrade> newUpgrades, Map<File, Source> newSources) {
        File[] files = directory == null ? null : directory.listFiles();
        if (files == null) {
            return 0;
        }
        int unchanged = 0;
        boolean isUpgradeDirectory = directory.equals(upgradeDataDirectory);
        Hephaestus.INSTANCE.getLogger().fine("Loading namespace: " + directory.getName());
        for (File file : files) {
            if (file.isDirectory()) {
                unchanged += loadFilesForDirectory(file, newItems, newUpgrades, newSources);
                continue;
            }
            if (file.getName().endsWith(".yml") && !isUpgradeDirectory) {
                try {
                    // Read before the item, so a change in between is found by the next reload
                    byte[] digest = digest(file);
                    Source source = sources.get(file);
                    HItem item;
                    if (source != null && source.item().canBeReused() && Arrays.equals(source.digest(), digest)) {
                        item = source.item();
                        if (item.getBlockData() != null) {
                            // Items can share a block, then the last one counts
                            Hephaestus.INSTANCE.getBlockLibrary().register(item, item.getBlockData());
                        }
                        unchanged++;
                    } else {
                        item = new HItem(file);
                    }
                    newItems.put(item.getKey(), item);
                    newSources.put(file, new Source(digest, item));
                    continue;
                } catch (Exception e) {
                    Hephaestus.INSTANCE.getLogger().warning("Failed to load item " + file.getName());
                    e.printStackTrace();
                    continue;
                }
            }
            if (file.getName().endsWith(".yml") && isUpgradeDirectory) {
                HItemUpgrade upgrade = HItemUpgrade.createInstance(file);
                if (upgrade == null) {
                    Hephaestus.INSTANCE.getLogger().warning("Failed to load upgrade " + file.getName());
                    continue;
                }
                try {
                    upgrade.load(file);
                    newUpgrades.put(upgrade.getId(), upgrade);
                } catch (Exception e) {
                    Hephaestus.INSTANCE.getLogger().warning("Failed to load upgrade " + file.getName());
                    e.printStackTrace();
                }
            }
        }
        return unchanged;
    }

    private static byte[] digest(File file) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private DataComponentPatch sanitizePatch(DataComponentPatch original) {
        if (original == null || original == DataComponentPatch.EMPTY) {
            return original;
        }
        boolean hasCustom = original.map.containsKey(DataComponents.CUSTOM_DATA);
        if (!hasCustom) {
            return original;
        }
        DataComponentPatch sanitized = original.forget(type -> type == DataComponents.CUSTOM_DATA);
        Hephaestus.INSTANCE.getLogger().fine("Removed CUSTOM_DATA from registered patch (size=" + original.size() + ")");
        return sanitized;
    }
}
