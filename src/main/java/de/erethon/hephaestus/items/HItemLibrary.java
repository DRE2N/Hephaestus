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
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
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
import java.util.function.Function;
import java.util.logging.Level;

public class HItemLibrary {

    private static final long SAVE_LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final File itemDataDirectory;
    private final File upgradeDataDirectory;
    // Replaced as a whole on reload, as network threads read them
    private volatile Map<Identifier, HItem> items = new HashMap<>();
    private volatile Map<String, HItemUpgrade> upgrades = new HashMap<>();
    private volatile Map<String, Integer> upgradeVersions = Map.of();
    private Map<File, Source<HItem>> itemSources = new HashMap<>();
    private Map<File, Source<HItemUpgrade>> upgradeSources = new HashMap<>();

    /** What a file contained when it was last read. The stamp is from before that, so later changes are never missed. */
    private record Source<T>(FileStamp stamp, byte[] digest, T value) {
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

    /** Changes with the content of the file. */
    int getUpgradeVersion(String id) {
        return upgradeVersions.getOrDefault(id, 0);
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
     * Reads the files that changed. Items and upgrades of all others stay the same objects. Until everything is read, the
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
        Loading loading = new Loading(newItems, newUpgrades);
        loading.directory(itemDataDirectory);
        Hephaestus.INSTANCE.getLogger().info("Loaded " + newItems.size() + " items, " + loading.unchanged + " of them unchanged.");
        loading.directory(upgradeDataDirectory);
        Hephaestus.INSTANCE.getLogger().info("Loaded " + newUpgrades.size() + " upgrades.");
        items = newItems;
        upgrades = newUpgrades;
        upgradeVersions = loading.upgradeVersions;
        itemSources = loading.itemSources;
        upgradeSources = loading.upgradeSources;
        TooltipCache.invalidate();
        save();
        Hephaestus.INSTANCE.itemsReloaded();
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

    private final class Loading {

        private final Map<Identifier, HItem> items;
        private final Map<String, HItemUpgrade> upgrades;
        private final Map<String, Integer> upgradeVersions = new HashMap<>();
        private final Map<File, Source<HItem>> itemSources = new HashMap<>();
        private final Map<File, Source<HItemUpgrade>> upgradeSources = new HashMap<>();
        /** How many items did not have to be loaded again. */
        private int unchanged;

        private Loading(Map<Identifier, HItem> items, Map<String, HItemUpgrade> upgrades) {
            this.items = items;
            this.upgrades = upgrades;
        }

        private void directory(File directory) {
            File[] files = directory == null ? null : directory.listFiles();
            if (files == null) {
                return;
            }
            boolean isUpgradeDirectory = directory.equals(upgradeDataDirectory);
            Hephaestus.INSTANCE.getLogger().fine("Loading namespace: " + directory.getName());
            // Only these lookups run side by side, as they are most of the work for unchanged files on a slow disk
            long now = currentTimeMillis();
            FileStamp[] stamps = Arrays.stream(files).parallel().map(file -> FileStamp.of(file, now)).toArray(FileStamp[]::new);
            for (int i = 0; i < files.length; i++) {
                File file = files[i];
                if (stamps[i] != null && stamps[i].directory()) {
                    directory(file);
                } else if (file.getName().endsWith(".yml")) {
                    try {
                        if (isUpgradeDirectory) {
                            upgrade(file, stamps[i]);
                        } else {
                            item(file, stamps[i]);
                        }
                    } catch (Exception e) {
                        Hephaestus.INSTANCE.getLogger().warning("Failed to load " + (isUpgradeDirectory ? "upgrade " : "item ") + file.getName());
                        e.printStackTrace();
                    }
                }
            }
        }

        private void item(File file, FileStamp stamp) throws IOException {
            Source<HItem> known = HItemLibrary.this.itemSources.get(file);
            if (known != null && !known.value().canBeReused()) {
                known = null;
            }
            Source<HItem> source = source(file, stamp, known, config -> new HItem(file, config));
            HItem item = source.value();
            if (known != null && item == known.value()) {
                unchanged++;
                if (item.getBlockData() != null) {
                    // Items can share a block, then the last one counts
                    Hephaestus.INSTANCE.getBlockLibrary().register(item, item.getBlockData());
                }
            }
            item.setVersion(Arrays.hashCode(source.digest()));
            items.put(item.getKey(), item);
            itemSources.put(file, source);
        }

        private void upgrade(File file, FileStamp stamp) throws IOException {
            Source<HItemUpgrade> source = source(file, stamp, HItemLibrary.this.upgradeSources.get(file), config -> {
                HItemUpgrade upgrade = HItemUpgrade.createInstance(config);
                if (upgrade != null) {
                    upgrade.load(file, config);
                }
                return upgrade;
            });
            if (source.value() == null) {
                Hephaestus.INSTANCE.getLogger().warning("Failed to load upgrade " + file.getName());
                return;
            }
            upgrades.put(source.value().getId(), source.value());
            upgradeVersions.put(source.value().getId(), Arrays.hashCode(source.digest()));
            upgradeSources.put(file, source);
        }

        /** Opens the file only if it may have changed, and then once. */
        private <T> Source<T> source(File file, FileStamp stamp, Source<T> known, Function<YamlConfiguration, T> load) throws IOException {
            if (known != null && stamp != null && stamp.provesUnchangedSince(known.stamp())) {
                return known;
            }
            byte[] content = read(file);
            byte[] digest = digest(content);
            // Files that were only written again, like by a deployment, stay the same items
            T value = known != null && Arrays.equals(known.digest(), digest) ? known.value() : load.apply(parse(file, content));
            return new Source<>(stamp, digest, value);
        }
    }

    // Tests count the first and move the second
    byte[] read(File file) throws IOException {
        return Files.readAllBytes(file.toPath());
    }

    long currentTimeMillis() {
        return System.currentTimeMillis();
    }

    /** Like {@link YamlConfiguration#loadConfiguration(File)}, which would read the file again. */
    private static YamlConfiguration parse(File file, byte[] content) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            Hephaestus.INSTANCE.getLogger().log(Level.SEVERE, "Cannot load " + file, e);
        }
        return config;
    }

    private static byte[] digest(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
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
