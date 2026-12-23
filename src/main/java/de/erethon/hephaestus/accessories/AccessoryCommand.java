package de.erethon.hephaestus.accessories;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Opens the jewellery slots. The player menu uses it too. */
final class AccessoryCommand extends Command {

    private final Accessories accessories;

    AccessoryCommand(Accessories accessories) {
        super("accessories");
        this.accessories = accessories;
        setAliases(List.of("jewellery", "schmuck"));
        setDescription("Wear rings and necklaces");
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
        if (sender instanceof Player player) {
            accessories.open(player);
        }
        return true;
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, String @NotNull [] args) {
        return List.of();
    }
}
