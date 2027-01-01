package de.erethon.hephaestus.listeners;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Enters and leaves combat mode like the key for swapping hands does. Bedrock Edition has no such key. */
public final class CombatModeCommand extends Command {

    private final EquipmentListener equipment;

    public CombatModeCommand(EquipmentListener equipment) {
        super("combat");
        this.equipment = equipment;
        setAliases(List.of("kampf"));
        setDescription("Enter or leave combat mode");
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
        if (sender instanceof Player player) {
            equipment.switchCombatMode(player);
        }
        return true;
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, String @NotNull [] args) {
        return List.of();
    }
}
