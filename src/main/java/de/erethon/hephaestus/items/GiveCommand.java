package de.erethon.hephaestus.items;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionGoods;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.jobs.crafting.RecipeManager;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** What /give does. Gear has the level of the player and the orb slots of its file or recipe, unless the command says otherwise. */
public final class GiveCommand {

    /** How many arguments the command was given, in this order. */
    public enum Given {KEY, PLAYER, COUNT, LEVEL, RARITY, SOCKETS}

    private GiveCommand() {
    }

    public static int run(HItemLibrary library, CommandContext<CommandSourceStack> ctx, Given given) throws CommandSyntaxException {
        var sender = ctx.getSource().getSender();
        Player player = has(given, Given.PLAYER)
                ? ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst() : (Player) sender;
        NamespacedKey key = ctx.getArgument("key", NamespacedKey.class);
        HItem item = library.get(key.toString());
        if (item == null) {
            sender.sendRichMessage("<red>Unknown item: " + key);
            return -1;
        }
        HRarity rarity = null;
        if (has(given, Given.RARITY)) {
            String name = ctx.getArgument("rarity", String.class).toUpperCase(Locale.ROOT);
            try {
                rarity = HRarity.valueOf(name);
            } catch (IllegalArgumentException e) {
                sender.sendRichMessage("<red>Invalid rarity: " + name);
                return -1;
            }
        }
        HItemStack stack = has(given, Given.LEVEL)
                ? item.createStack(1, ctx.getArgument("level", Integer.class), has(given, Given.SOCKETS) ? ctx.getArgument("socketPattern", String.class) : null,
                        rarity == null ? HRarity.COMMON : rarity)
                : atLevelOf(player, item);
        if (!has(given, Given.SOCKETS)) addSockets(library, stack);
        ItemStack result = stack.getBukkitStack();
        int count = has(given, Given.COUNT) ? Math.min(result.getMaxStackSize(), ctx.getArgument("count", Integer.class)) : 1;
        result.setAmount(count);
        player.getInventory().addItem(result);
        sender.sendRichMessage("<green>Gave " + count + " of item <gray>" + key + "<green>"
                + (stack.getItemLevel() > 0 ? " (level " + stack.getItemLevel() + ", rarity " + stack.getRarity() + ", orb slots " + stack.getSockets().size() + ")" : "")
                + " to " + player.getName() + ".");
        return Command.SINGLE_SUCCESS;
    }

    private static boolean has(Given given, Given argument) {
        return given.compareTo(argument) >= 0;
    }

    private static HItemStack atLevelOf(Player player, HItem item) {
        HCharacter character = JobCharacterBridgeUtil.getCharacter(player);
        int level = character == null ? 1 : Math.max(1, character.getLevel());
        HItemStack stack = item.rollRandomStack(level, level);
        // Materials stay without a level, or they would not stack with others
        if (!item.hasLevels() && AuctionGoods.isGear(item)) stack.setItemLevel(level);
        return stack;
    }

    private static void addSockets(HItemLibrary library, HItemStack stack) {
        if (stack.hasSockets()) return;
        HItem item = stack.getItem();
        @Nullable String pattern = item.closestSocketPattern(stack.getRarity(), stack.getItemLevel());
        RecipeManager recipes = Hephaestus.INSTANCE.getRecipeManager();
        if (pattern == null) pattern = recipes.getSocketPattern(item.getKey().toString(), stack.getItemLevel());
        // Gear that nobody can craft yet gets the slots of its kind
        if (pattern == null && !item.getTags().isEmpty()) {
            pattern = recipes.getSocketPattern(id -> library.get(id) instanceof HItem other && other.getTags().equals(item.getTags()), stack.getItemLevel());
        }
        if (pattern == null) return;
        stack.applySocketPattern(pattern);
        stack.setMaxUpgrades(stack.getSockets().size());
    }
}
