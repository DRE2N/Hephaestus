package de.erethon.hephaestus.testgear;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.progression.GearSet;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.accessories.AccessorySlot;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.utils.HUpgradeResult;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTemplate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Gives the team complete equipment for the current discipline, to test combat with. */
public final class TestGear {

    public static final String PERMISSION = "hephaestus.testgear";

    private final Hephaestus plugin;
    private final NamespacedKey marker;
    private Rhea rhea;
    private RheaTemplate template;

    public TestGear(Hephaestus plugin) {
        this.plugin = plugin;
        this.marker = new NamespacedKey(plugin, "test_gear");
    }

    public void enable() {
        plugin.getServer().getCommandMap().register("hephaestus", new TestGearCommand(this));
        String gear = Hecate.getInstance().getCombatAlpha().gear();
        TestGearSet set = gear == null ? null : TestGearSet.byName(gear);
        if (set != null) {
            plugin.getServer().getPluginManager().registerEvents(new DisciplineGear(this, set), plugin);
        } else if (gear != null) {
            plugin.getLogger().warning("combatAlpha.gear in the environment.yml is not a set of equipment: " + gear);
        }
        try {
            rhea = new Rhea(plugin);
            template = RheaTemplate.read(plugin, "rhea/templates/wardrobe.json");
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("The menu for test equipment is not available: " + exception.getMessage());
        }
    }

    static Component message(CommandSender viewer, String key, Component... arguments) {
        Locale locale = viewer instanceof Player player && player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US;
        return GlobalTranslator.render(Component.translatable("hephaestus.testgear." + key, arguments), locale);
    }

    void open(Player player) {
        if (template == null) {
            player.sendMessage(message(player, "usage"));
            return;
        }
        var dialog = rhea.dialog(template, message(player, "title"), message(player, "close"))
                .slot("heading", message(player, "title"))
                .slot("equipped", message(player, "choose"))
                .slot("reset", message(player, "remove"))
                .action("nav:reset", clicked -> clear(clicked, clicked));
        for (TestGearSet set : TestGearSet.values()) {
            dialog.slot("appearance_" + set.ordinal(), message(player, "set." + set.key()))
                    .slot("status_" + set.ordinal(), message(player, "level", Component.text(set.level())))
                    .action("preview:" + set.ordinal(), clicked -> give(clicked, clicked, set));
        }
        dialog.route("testgear", this::open).show(player);
    }

    void give(CommandSender sender, Player player, TestGearSet set) {
        give(sender, player, set, GearSet.BALANCED, true);
    }

    /**
     * @param role    what the orbs are good for
     * @param confirm whether the sender hears about it if it worked
     */
    void give(CommandSender sender, Player player, TestGearSet set, GearSet role, boolean confirm) {
        HCharacter character = character(player);
        if (character == null || character.getTraitline() == null || character.getTraitline().getWeaponTags().isEmpty()) {
            deny(sender, "character_required");
            return;
        }
        if (character.isInCastMode()) {
            deny(sender, "combat_mode");
            return;
        }
        if (character.getLevel() < set.level()) {
            deny(sender, "too_low", Component.text(set.level()));
            return;
        }
        String weaponTag = character.getTraitline().getWeaponTags().stream().sorted().findFirst().orElseThrow();
        Set<String> armorTags = character.getTraitline().getArmorTags();
        RoleOrbs orbs = RoleOrbs.of(role);
        ItemStack weapon = item(set, set.weapon(weaponTag), orbs.weapon().subList(0, set.weaponSockets()), weaponTag);
        List<ItemStack> armor = items(set, set.armor(armorTags), orbs.armor(), weaponTag);
        List<ItemStack> jewellery = items(set, set.jewellery(), RoleOrbs.JEWELLERY, weaponTag);
        if (weapon == null || armor == null || jewellery == null) {
            deny(sender, "missing");
            return;
        }

        PlayerInventory inventory = player.getInventory();
        ItemStack[] worn = inventory.getArmorContents();
        Map<AccessorySlot, ItemStack> wornJewellery = plugin.getAccessories().worn(player);
        if (wornJewellery == null) {
            deny(sender, "character_required");
            return;
        }
        List<ItemStack> own = new ArrayList<>();
        for (ItemStack stack : worn) {
            keep(own, stack);
        }
        wornJewellery.values().forEach(stack -> keep(own, stack));
        removeFromInventory(inventory);
        int free = 0;
        for (ItemStack stack : inventory.getStorageContents()) {
            if (stack == null || stack.isEmpty()) {
                free++;
            }
        }
        if (free < own.size() + 1) {
            deny(sender, "no_space", Component.text(own.size() + 1));
            return;
        }

        inventory.setArmorContents(new ItemStack[]{armor.get(3), armor.get(2), armor.get(1), armor.get(0)});
        Map<AccessorySlot, ItemStack> next = new EnumMap<>(AccessorySlot.class);
        for (int i = 0; i < jewellery.size(); i++) {
            next.put(AccessorySlot.values()[i], jewellery.get(i));
        }
        plugin.getAccessories().wear(player, next);
        if (inventory.getItemInMainHand().isEmpty()) {
            inventory.setItemInMainHand(weapon);
        } else {
            inventory.addItem(weapon);
        }
        own.forEach(inventory::addItem);
        if (confirm) sender.sendMessage(message(sender, "given", message(sender, "set." + set.key()), player.displayName()).colorIfAbsent(NamedTextColor.GREEN));
    }

    void clear(CommandSender sender, Player player) {
        PlayerInventory inventory = player.getInventory();
        removeFromInventory(inventory);
        ItemStack[] worn = inventory.getArmorContents();
        for (int i = 0; i < worn.length; i++) {
            if (isTestGear(worn[i])) {
                worn[i] = null;
            }
        }
        inventory.setArmorContents(worn);
        if (isTestGear(inventory.getItemInOffHand())) {
            inventory.setItemInOffHand(null);
        }
        Map<AccessorySlot, ItemStack> jewellery = plugin.getAccessories().worn(player);
        if (jewellery != null && jewellery.values().removeIf(this::isTestGear)) {
            plugin.getAccessories().wear(player, jewellery);
        }
        sender.sendMessage(message(sender, "removed", player.displayName()).colorIfAbsent(NamedTextColor.GREEN));
    }

    private void removeFromInventory(PlayerInventory inventory) {
        ItemStack[] storage = inventory.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            if (isTestGear(storage[i])) {
                storage[i] = null;
            }
        }
        inventory.setStorageContents(storage);
    }

    private void keep(List<ItemStack> own, ItemStack stack) {
        if (stack != null && !stack.isEmpty() && !isTestGear(stack)) {
            own.add(stack);
        }
    }

    private boolean isTestGear(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getPersistentDataContainer().has(marker);
    }

    /** @return null if an item does not exist */
    private List<ItemStack> items(TestGearSet set, List<String> keys, List<RoleOrbs.Orb> orbs, String weaponTag) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            ItemStack stack = item(set, keys.get(i), set.orbLevel() == 0 ? List.of() : List.of(orbs.get(i)), weaponTag);
            if (stack == null) {
                return null;
            }
            items.add(stack);
        }
        return items;
    }

    private ItemStack item(TestGearSet set, String key, List<RoleOrbs.Orb> orbs, String weaponTag) {
        HItem item = plugin.getLibrary().get(key);
        if (item == null) {
            plugin.getLogger().warning("Test equipment needs the missing item " + key);
            return null;
        }
        HItemStack stack = new HItemStack(item);
        stack.setItemLevel(set.level());
        stack.setRarity(set == TestGearSet.STARTER || set == TestGearSet.COPPER ? HRarity.COMMON : HRarity.UNCOMMON);
        stack.rollBaseAttributes();
        stack.setReinforcement(set.reinforcement());
        if (!orbs.isEmpty()) {
            stack.applySocketPattern(orbs.stream().map(RoleOrbs.Orb::socket).collect(Collectors.joining()));
            for (RoleOrbs.Orb kind : orbs) {
                String orbKey = kind.item(weaponTag);
                HItem orbItem = plugin.getLibrary().get(orbKey);
                if (orbItem == null) {
                    plugin.getLogger().warning("Test equipment needs the missing orb " + orbKey);
                    continue;
                }
                HItemStack orb = new HItemStack(orbItem);
                orb.setItemLevel(set.orbLevel());
                HUpgradeResult result = stack.insertOrb(orb);
                if (result != HUpgradeResult.SUCCESS) {
                    plugin.getLogger().warning("Could not put " + orbKey + " into " + key + ": " + result);
                }
            }
        }
        stack.saveChanges();
        stack.updateVisuals();
        ItemStack result = stack.getBukkitStack();
        result.editPersistentDataContainer(data -> data.set(marker, PersistentDataType.BYTE, (byte) 1));
        return result;
    }

    private static HCharacter character(Player player) {
        return Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
    }

    private static void deny(CommandSender sender, String key, Component... arguments) {
        sender.sendMessage(message(sender, key, arguments).colorIfAbsent(NamedTextColor.RED));
    }
}
