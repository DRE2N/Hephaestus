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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class HItemLibrary {

    private static final long SAVE_LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final File itemDataDirectory;
    private final File upgradeDataDirectory;
    private final Map<Identifier, HItem> items = new HashMap<>();
    private final HashMap<String, HItemUpgrade> upgrades = new HashMap<>();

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

    public void reload() {
        items.clear();
        upgrades.clear();
        load();
    }

    public void load() {
        Hephaestus.INSTANCE.getLogger().info("Loading items...");
        loadFilesForDirectory(itemDataDirectory);
        save();
        Hephaestus.INSTANCE.getLogger().info("Loaded " + items.size() + " items.");
        loadFilesForDirectory(upgradeDataDirectory);
        Hephaestus.INSTANCE.getLogger().info("Loaded " + upgrades.size() + " upgrades.");
        TooltipCache.invalidate();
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

    private void loadFilesForDirectory(File directory) {
        if (directory == null || directory.listFiles() == null) {
            return;
        }
        boolean isUpgradeDirectory = directory.equals(upgradeDataDirectory);
        Hephaestus.INSTANCE.getLogger().fine("Loading namespace: " + directory.getName());
        for (File file : directory.listFiles()) {
            if (file.isDirectory()) {
                loadFilesForDirectory(file);
                continue;
            }
            if (file.getName().endsWith(".yml") && !isUpgradeDirectory) {
                try {
                    HItem item = new HItem(file);
                    items.put(item.getKey(), item);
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
                    upgrades.put(upgrade.getId(), upgrade);
                } catch (Exception e) {
                    Hephaestus.INSTANCE.getLogger().warning("Failed to load upgrade " + file.getName());
                    e.printStackTrace();
                }
            }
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
