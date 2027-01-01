package de.erethon.hephaestus.auctionhouse.commands;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.BuyOrder;
import de.erethon.hephaestus.auctionhouse.CollectableItem;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.auctionhouse.gui.AuctionForm;
import de.erethon.hephaestus.auctionhouse.gui.AuctionMenu;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.rhea.Rhea;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * Opens the auction house: {@code /ah} for players, {@code ah <player>} from the console at a trading post,
 * where goods and money can be collected.
 */
public class AuctionHouseCommand extends Command {

    private final Hephaestus plugin;

    public AuctionHouseCommand(Hephaestus plugin, AuctionHouseManager auctionHouse) {
        super("ah");
        this.plugin = plugin;
        setDescription("Auction house command");
        setUsage("/ah");
        setAliases(List.of("auctionhouse", "market"));
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String commandLabel, @NotNull String[] args) {
        // Player or self
        if (!(sender instanceof Player p)) {
            Player player = args.length == 0 ? null : Bukkit.getPlayerExact(args[0]);
            if (player == null) {
                sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
                return true;
            }
            // Console opened for a player - open with collection access
            open(player, true);
            return true;
        }
        else {
            // Player opened for self - open without collection access
            open(p, false);
        }
        return true;
    }

    private void open(Player player, boolean atTradingPost) {
        if (Rhea.isPainted(player)) {
            new AuctionMenu(plugin, player, atTradingPost).open();
        } else {
            new AuctionForm(plugin, player, atTradingPost).open();
        }
    }
}

