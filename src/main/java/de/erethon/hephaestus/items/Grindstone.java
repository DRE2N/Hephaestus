package de.erethon.hephaestus.items;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.orbs.OrbColor;
import de.erethon.hephaestus.items.upgrades.HRolledUpgrade;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.utils.CharacterInventory;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.TychePlugin;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Smoker;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Level;

public class Grindstone {

    private static final NamespacedKey SUCCESS_CHANCE_KEY = new NamespacedKey(Hephaestus.INSTANCE, "grindstone_success_chance");
    private static final NamespacedKey PRICE_PER_ORB_KEY = new NamespacedKey(Hephaestus.INSTANCE, "grindstone_price_per_orb");
    private static final NamespacedKey FULL_REFUND_CHANCE_KEY = new NamespacedKey(Hephaestus.INSTANCE, "grindstone_full_refund_chance");

    private final Hephaestus plugin = Hephaestus.INSTANCE;
    private final EconomyService eco = TychePlugin.getEconomyService();
    private static final String RED_SHARDS_ID = "erethon:red_orb_shard";
    private static final String BLUE_SHARDS_ID = "erethon:blue_orb_shard";
    private static final String GREEN_SHARDS_ID = "erethon:green_orb_shard";

    private final Smoker block;
    private final PersistentDataContainer data;

    private static final String CURRENCY = "herone";
    private static final long CONFIRMATION_MILLIS = 15_000;

    private record Confirmation(ItemStack item, long until) {
    }

    private static final Map<UUID, Confirmation> waitingForConfirmation = new HashMap<>();
    private static final Set<UUID> paying = new HashSet<>();

    /** An open question is of no use once the player has left, and would stay here for good. */
    public static void forget(UUID playerId) {
        waitingForConfirmation.remove(playerId);
    }


    public Grindstone(final Smoker block) {
        this.block = block;
        this.data = block.getPersistentDataContainer();
    }

    public float getSuccessChance() {
        return data.getOrDefault(SUCCESS_CHANCE_KEY, PersistentDataType.FLOAT, 0.1f);
    }

    public void setSuccessChance(float chance) {
        data.set(SUCCESS_CHANCE_KEY, PersistentDataType.FLOAT, chance);
        block.update();
    }

    public int getPricePerOrb() {
        return data.getOrDefault(PRICE_PER_ORB_KEY, PersistentDataType.INTEGER, 10);
    }

    public void setPricePerOrb(int price) {
        data.set(PRICE_PER_ORB_KEY, PersistentDataType.INTEGER, price);
        block.update();
    }

    public float getFullRefundChance() {
        return data.getOrDefault(FULL_REFUND_CHANCE_KEY, PersistentDataType.FLOAT, 0.0f);
    }

    public void setFullRefundChance(float chance) {
        data.set(FULL_REFUND_CHANCE_KEY, PersistentDataType.FLOAT, chance);
        block.update();
    }

    public void onRightClick(Player player, ItemStack item) {
        if (!CharacterInventory.isReal(player)) {
            player.sendMessage(MenuStyle.message(player, "menu.not_own_items").color(MenuStyle.BAD_COLOR));
            return;
        }
        UUID playerId = player.getUniqueId();
        Confirmation asked = waitingForConfirmation.remove(playerId);
        if (asked != null && asked.item().equals(item) && System.currentTimeMillis() < asked.until()) {
            pay(player, item);
            return;
        }
        // First click, ask for confirmation
        waitingForConfirmation.put(playerId, new Confirmation(item.clone(), System.currentTimeMillis() + CONFIRMATION_MILLIS));
        player.sendMessage(MenuStyle.message(player, "grindstone.confirm").color(MenuStyle.BAD_COLOR));
        player.sendMessage(MenuStyle.message(player, "grindstone.cost", Component.text(getPricePerOrb()),
                Component.text((int) (getFullRefundChance() * 100)), Component.text((int) (getSuccessChance() * 100))).color(MenuStyle.TEXT_COLOR));
    }

    private static List<HRolledUpgrade> orbs(HItemStack stack) {
        return stack.getUpgrades().stream().filter(upgrade -> upgrade.getSourceItemId() != null).toList();
    }

    /** Takes the money for as many orbs as the player can afford, and only then touches the item. */
    private void pay(Player player, ItemStack item) {
        HItemStack stack = Hephaestus.getStack(item);
        if (stack == null) {
            return;
        }
        int orbs = orbs(stack).size();
        if (orbs == 0) {
            player.sendMessage(MenuStyle.message(player, "grindstone.no_orbs").color(MenuStyle.BAD_COLOR));
            return;
        }
        UUID playerId = player.getUniqueId();
        int price = getPricePerOrb();
        if (price <= 0) {
            removeOrbs(player, orbs, 0);
            return;
        }
        if (!paying.add(playerId)) {
            return;
        }
        ItemStack paidFor = item.clone();
        Supplier<String> what = () -> player.getName() + " (" + playerId + ") pays up to " + (long) orbs * price + " herone to remove "
                + orbs + " orbs from " + stack.getItem().getKey();
        plugin.getPendingTrades().add(what, eco.getBalance(playerId, OwnerType.PLAYER, CURRENCY).thenCompose(money -> {
            int affordable = (int) Math.min(orbs, money / price);
            return affordable <= 0 ? CompletableFuture.completedFuture(0)
                    : Payments.withdraw(playerId, (long) affordable * price, "Grindstone orb removal", plugin.getLogger()).thenCompose(charged -> charged
                    ? CompletableFuture.completedFuture(affordable)
                    : CompletableFuture.failedFuture(new IllegalStateException("The money could not be taken")));
        }), (paid, error) -> {
            paying.remove(playerId);
            if (UnknownOutcomeException.is(error)) {
                plugin.getLogger().log(Level.SEVERE, "This may have been paid, but nothing was removed. " + what.get(), error);
                player.sendMessage(MenuStyle.message(player, "menu.unknown").color(MenuStyle.BAD_COLOR));
            } else if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not charge " + player.getName() + " for the grindstone", error);
                player.sendMessage(MenuStyle.message(player, "grindstone.payment_failed").color(MenuStyle.BAD_COLOR));
            } else if (!plugin.isEnabled()) {
                // The server stops, nobody could pick up the orbs
                refund(playerId, (long) paid * price);
            } else if (paid > 0 && (!player.isConnected() || !CharacterInventory.isReal(player)
                    || !player.getInventory().getItemInMainHand().equals(paidFor))) {
                refund(playerId, (long) paid * price);
                player.sendMessage(MenuStyle.message(player, "grindstone.keep_in_hand").color(MenuStyle.BAD_COLOR));
            } else {
                if (paid < orbs) {
                    player.sendMessage(MenuStyle.message(player, "grindstone.no_money").color(MenuStyle.BAD_COLOR));
                }
                if (paid > 0) {
                    removeOrbs(player, paid, price);
                }
            }
        });
    }

    private void refund(UUID playerId, long amount) {
        if (amount <= 0) {
            return;
        }
        eco.deposit(playerId, OwnerType.PLAYER, CURRENCY, amount, "Grindstone refund", playerId).exceptionally(error -> {
            plugin.getLogger().log(Level.SEVERE, "Could not give " + amount + " back to " + playerId, error);
            return null;
        });
    }

    private void removeOrbs(Player player, int count, int pricePerOrb) {
        HItemStack stack = Hephaestus.getStack(player.getInventory().getItemInMainHand());
        if (stack == null) {
            return;
        }
        UUID playerId = player.getUniqueId();
        float successChance = getSuccessChance();
        float fullRefundChance = getFullRefundChance();
        Location dropLocation = block.getLocation().add(0.5, 1, 0.5);

        int orbsRemoved = 0;
        int shardsDropped = 0;
        int orbsRefunded = 0;

        for (HRolledUpgrade upgrade : orbs(stack).subList(0, count)) {
            String sourceItemId = upgrade.getSourceItemId();
            stack.removeUpgrade(upgrade);
            orbsRemoved++;

            // First check for full refund (gives the actual orb back)
            if (Math.random() < fullRefundChance) {
                // Give back the actual orb item with its original level and rarity
                HItem orbItem = plugin.getLibrary().get(sourceItemId);
                if (orbItem != null) {
                    int orbLevel = upgrade.getSourceItemLevel();
                    String rarityStr = upgrade.getSourceItemRarity();
                    HRarity orbRarity = HRarity.COMMON;
                    if (rarityStr != null) {
                        try {
                            orbRarity = HRarity.valueOf(rarityStr);
                        } catch (IllegalArgumentException ignored) {}
                    }
                    ItemStack orb = orbItem.createStack(1, orbLevel, null, orbRarity).getBukkitStack();
                    Item droppedItem = dropLocation.getWorld().dropItemNaturally(dropLocation, orb, i -> {
                        i.setVelocity(i.getVelocity().multiply(0.2));
                        i.setCanMobPickup(false);
                        i.setVisibleByDefault(false);
                        i.setOwner(playerId);
                    });
                    player.showEntity(Hephaestus.INSTANCE, droppedItem);
                    orbsRefunded++;
                }
            }
            // If no full refund, check for shard drop
            else if (Math.random() < successChance) {
                // Determine shard color based on source orb
                String shardId = getShardIdFromOrbId(sourceItemId);
                if (shardId != null) {
                    HItem shardItem = plugin.getLibrary().get(shardId);
                    if (shardItem != null) {
                        ItemStack shard = shardItem.createStack(1, stack.getItemLevel()).getBukkitStack();
                        Item droppedItem = dropLocation.getWorld().dropItemNaturally(dropLocation, shard, i -> {
                            i.setVelocity(i.getVelocity().multiply(0.2));
                            i.setCanMobPickup(false);
                            i.setVisibleByDefault(false);
                            i.setOwner(playerId);
                        });
                        player.showEntity(Hephaestus.INSTANCE, droppedItem);
                        shardsDropped++;
                    }
                }
            }
        }

        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 1.0f, 0.5f);

        // Update the player's item in hand with the modified stack
        player.getInventory().setItemInMainHand(stack.getBukkitStack());
        // The orbs already lie in the world
        CharacterInventory.save(player);

        player.sendMessage(MenuStyle.message(player, "grindstone.removed", Component.text(orbsRemoved), Component.text(orbsRefunded),
                Component.text(shardsDropped), Component.text(orbsRemoved * pricePerOrb)).color(MenuStyle.GOOD_COLOR));
    }

    private String getShardIdFromOrbId(String orbId) {
        HItem orbItem = plugin.getLibrary().get(orbId);
        if (orbItem == null || !orbItem.isOrbItem()) {
            return null;
        }

        OrbColor color = orbItem.getOrbColor();
        if (color == null) {
            return null;
        }

        return switch (color) {
            case RED -> RED_SHARDS_ID;
            case BLUE -> BLUE_SHARDS_ID;
            case GREEN -> GREEN_SHARDS_ID;
            case PRISMATIC -> {
                // Randomly select one of the three shard colors
                OrbColor[] shardColors = {OrbColor.RED, OrbColor.BLUE, OrbColor.GREEN};
                OrbColor randomColor = shardColors[(int) (Math.random() * shardColors.length)];
                yield switch (randomColor) {
                    case RED -> RED_SHARDS_ID;
                    case BLUE -> BLUE_SHARDS_ID;
                    case GREEN -> GREEN_SHARDS_ID;
                    default -> null;
                };
            }
        };
    }

    public static boolean isGrindstone(org.bukkit.block.Block block) {
        if (block.getType() != Material.SMOKER) {
            return false;
        }
        Smoker smoker = (Smoker) block.getState();
        return smoker.getPersistentDataContainer().has(SUCCESS_CHANCE_KEY);
    }

    public static Grindstone fromBlock(org.bukkit.block.Block block) {
        if (!isGrindstone(block)) {
            return null;
        }
        return new Grindstone((Smoker) block.getState());
    }

}

