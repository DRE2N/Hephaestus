package de.erethon.hephaestus.blocks;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.BlockDropEntry;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public class HBlockLibrary implements Listener {

    private static final double DEFAULT_SAPLING_CHANCE = 0.5;

    private final Map<HItem, BlockData> itemToBlock = new HashMap<>();
    private final Map<BlockData, HItem> blockToItem = new HashMap<>();
    private Map<Material, SilkDrop> silkDrops = Map.of();
    private double saplingChance = DEFAULT_SAPLING_CHANCE;
    private Block decayingLeaves;
    private int decayTick;

    private record SilkDrop(String itemId, double chance) {}

    public void loadSilkDrops(Hephaestus plugin) {
        File file = new File(plugin.getDataFolder(), "silk_drops.yml");
        if (!file.exists()) {
            plugin.saveResource("silk_drops.yml", false);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        silkDrops = parseSilkDrops(config, plugin);
        try {
            saplingChance = readSaplingChance(config);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning(exception.getMessage());
        }
        plugin.getLogger().info("Loaded " + silkDrops.size() + " silk drop rules.");
    }

    public void reloadSilkDrops(Hephaestus plugin) throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), "silk_drops.yml");
        if (!file.exists()) {
            plugin.saveResource("silk_drops.yml", false);
        }
        YamlConfiguration config = new YamlConfiguration();
        config.load(file);
        double newSaplingChance = readSaplingChance(config);
        silkDrops = parseSilkDrops(config, null);
        saplingChance = newSaplingChance;
        plugin.getLogger().info("Loaded " + silkDrops.size() + " silk drop rules.");
    }

    public static void validateSilkDrops(ConfigurationSection config) {
        parseSilkDrops(config, null);
        readSaplingChance(config);
    }

    private static double readSaplingChance(ConfigurationSection config) {
        return BlockDropEntry.readChance(config, "saplingChance", DEFAULT_SAPLING_CHANCE, "Sapling chance");
    }

    private static Map<Material, SilkDrop> parseSilkDrops(ConfigurationSection config, Hephaestus startupPlugin) {
        double defaultChance = startupPlugin == null
                ? BlockDropEntry.readChance(config, "defaultChance", 0.05, "Default chance")
                : config.getDouble("defaultChance", 0.05);
        Map<Material, SilkDrop> rules = new HashMap<>();
        ConfigurationSection blocks = config.getConfigurationSection("blocks");
        if (blocks == null) {
            if (startupPlugin == null && config.contains("blocks")) {
                throw new IllegalArgumentException("Blocks must be a mapping.");
            }
            return rules;
        }
        for (String blockId : blocks.getKeys(false)) {
            try {
                Material material = minecraftMaterial(NamespacedKey.fromString(blockId));
                if (material == null || !material.isBlock()) {
                    throw new IllegalArgumentException("Invalid silk drop block: " + blockId);
                }
                ConfigurationSection entry = blocks.getConfigurationSection(blockId);
                if (entry == null) {
                    throw new IllegalArgumentException("Invalid silk drop entry: " + blockId);
                }
                String itemId = entry.getString("item", blockId);
                double chance = BlockDropEntry.readChance(entry, "chance", defaultChance, blockId);
                if (startupPlugin == null) {
                    BlockDropEntry.validateItemId(itemId, blockId);
                }
                rules.put(material, new SilkDrop(itemId, chance));
            } catch (IllegalArgumentException exception) {
                if (startupPlugin == null) {
                    throw exception;
                }
                startupPlugin.getLogger().warning(exception.getMessage());
            }
        }
        return rules;
    }

    private static Material minecraftMaterial(NamespacedKey key) {
        return key == null || !key.getNamespace().equals("minecraft")
                ? null : Material.getMaterial(key.getKey().toUpperCase(Locale.ROOT));
    }

    public void register(HItem item, BlockData blockData) {
        itemToBlock.put(item, blockData);
        blockToItem.put(blockData, item);
    }

    public BlockData getBlockData(HItem item) {
        return itemToBlock.get(item);
    }

    public HItem getItem(BlockData blockData) {
        return blockToItem.get(blockData);
    }

    @EventHandler
    private void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }

        if (event.hasItem()) {
            ItemStack item = event.getItem();
            if (item != null && !item.getType().isItem()) {
                return;
            }
            HItem hItem = Hephaestus.getStack(item).getItem();
            if (event.getClickedBlock() == null || hItem.getBlockData() == null) {
                return;
            }
            BlockFace face = event.getBlockFace();
            Block clickedBlock = event.getClickedBlock();
            Player player = event.getPlayer();
            if (!clickedBlock.getType().isSolid()) { // Allow placing blocks in grass and so on
                clickedBlock.getDrops(event.getItem(), player).forEach(drop -> clickedBlock.getWorld().dropItemNaturally(clickedBlock.getLocation(), drop));
                clickedBlock.setBlockData(hItem.getBlockData());
            } else {
                Block newBlock = clickedBlock.getWorld().getBlockAt(event.getClickedBlock().getLocation().add(face.getDirection()));
                // TODO: Need to make up-stacking less laggy and suffocating
                if (!newBlock.getType().isAir() || player.getWorld().hasCollisionsIn(player.getBoundingBox())) {
                    return;
                }
                // Would collide using the block
                BoundingBox box = newBlock.getBoundingBox();
                if (box.overlaps(player.getBoundingBox())) {
                    return;
                }
                newBlock.setType(hItem.getBlockData().getMaterial());
                newBlock.setBlockData(getBlockData(hItem));
            }
            player.swingHand(event.getHand());
            player.playSound(clickedBlock.getLocation(), hItem.getPlacementSound(), 1, 1);
            if (player.getGameMode() != GameMode.CREATIVE) {
                item.setAmount(item.getAmount() - 1);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onBlockBreak(BlockDropItemEvent event) {
        HItem hItem = Hephaestus.getItem(event.getBlockState().getType().getKey());
        if (event.getPlayer().getGameMode() == GameMode.CREATIVE) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack toolItem = player.getInventory().getItemInMainHand();
        Set<String> toolTags = new HashSet<>();

        if (toolItem != null && !toolItem.getType().isAir()) {
            HItemStack hToolStack = Hephaestus.getStack(toolItem);
            if (hToolStack != null && hToolStack.getItem() != null) {
                toolTags.addAll(hToolStack.getItem().getTags());
            }
        }

        List<BlockDropEntry> applicableDrops = hItem == null ? List.of() : hItem.getApplicableDrops(toolTags);

        if (applicableDrops.isEmpty()) {
            if (Tag.LEAVES.isTagged(event.getBlockState().getType())) {
                event.getItems().removeIf(item -> rejectSapling(item.getItemStack()));
            }
            SilkDrop silkDrop = silkDrops.get(event.getBlockState().getType());
            if (silkDrop != null && !toolItem.containsEnchantment(Enchantment.SILK_TOUCH)
                    && java.util.concurrent.ThreadLocalRandom.current().nextDouble() < silkDrop.chance()) {
                ItemStack drop = createDrop(silkDrop.itemId(), 1);
                if (drop != null) {
                    event.getItems().clear();
                    event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(), drop);
                }
            }
            return;
        }

        Random random = new Random();
        Location dropLocation = event.getBlock().getLocation();
        // Only clear default drops if we have custom ones
        event.getItems().clear();

        for (BlockDropEntry dropEntry : applicableDrops) {
            double roll = random.nextDouble();
            if (roll > dropEntry.chance()) {
                continue;
            }

            int amount = dropEntry.minAmount();
            if (dropEntry.maxAmount() > dropEntry.minAmount()) {
                amount = random.nextInt(dropEntry.maxAmount() - dropEntry.minAmount() + 1) + dropEntry.minAmount();
            }

            ItemStack drop = createDrop(dropEntry.itemId(), amount);
            if (drop != null) {
                event.getBlock().getWorld().dropItemNaturally(dropLocation, drop);
            }
        }
    }

    private boolean rejectSapling(ItemStack stack) {
        return Tag.SAPLINGS.isTagged(stack.getType()) && ThreadLocalRandom.current().nextDouble() >= saplingChance;
    }

    /** Decaying leaves have no drop event. Their items spawn right after this one, in the same block. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onLeavesDecay(LeavesDecayEvent event) {
        decayingLeaves = event.getBlock();
        decayTick = Bukkit.getCurrentTick();
    }

    @EventHandler(ignoreCancelled = true)
    private void onItemSpawn(ItemSpawnEvent event) {
        if (decayingLeaves == null || decayTick != Bukkit.getCurrentTick() || event.getEntity().getThrower() != null
                || !event.getLocation().getBlock().equals(decayingLeaves)) {
            return;
        }
        if (rejectSapling(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** Copper keeps its look, builders pick the oxidation stage themselves. */
    @EventHandler(ignoreCancelled = true)
    private void onCopperOxidize(BlockFormEvent event) {
        if (isCopper(event.getBlock().getType()) && isCopper(event.getNewState().getType())) {
            event.setCancelled(true);
        }
    }

    private static boolean isCopper(Material material) {
        return material.getKey().getKey().contains("copper") || material.getKey().getKey().contains("lightning_rod");
    }

    private ItemStack createDrop(String itemId, int amount) {
        HItem hItem = Hephaestus.INSTANCE.getLibrary().get(itemId);
        if (hItem != null) {
            return hItem.createStack(amount).getBukkitStack();
        }
        NamespacedKey key = NamespacedKey.fromString(itemId);
        Material material = minecraftMaterial(key);
        if (material != null && material.isItem()) {
            return new ItemStack(material, amount);
        }
        Hephaestus.INSTANCE.getLogger().warning("Unknown item ID in block drops: " + itemId);
        return null;
    }

    @EventHandler
    private void onBreakStart(BlockDamageEvent event) {
        Player player = event.getPlayer();
        HItem hItem = getItem(event.getBlock().getBlockData());
        if (hItem == null) {
            return;
        }
        AttributeModifier modifier = new AttributeModifier(NamespacedKey.fromString("hephaestus:break_speed"), hItem.getBreakSpeedModifier(), AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        if (!player.getAttribute(Attribute.BLOCK_BREAK_SPEED).getModifiers().contains(modifier)) {
            player.getAttribute(Attribute.BLOCK_BREAK_SPEED).addTransientModifier(modifier);
        } else {
            // Can't directly modify the existing modifier sadly
            player.getAttribute(Attribute.BLOCK_BREAK_SPEED).removeModifier(modifier);
            player.getAttribute(Attribute.BLOCK_BREAK_SPEED).addTransientModifier(modifier);
        }
    }

    @EventHandler
    private void onBreakAbort(BlockDamageAbortEvent event) {
        Player player = event.getPlayer();
        HItem hItem = getItem(event.getBlock().getBlockData());
        if (hItem == null) {
            return;
        }
        // Amount does not matter, remove only cares about the key
        AttributeModifier modifier = new AttributeModifier(NamespacedKey.fromString("hephaestus:break_speed"), 0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        player.getAttribute(Attribute.BLOCK_BREAK_SPEED).removeModifier(modifier);

    }

}
