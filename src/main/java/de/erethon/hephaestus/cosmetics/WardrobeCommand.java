package de.erethon.hephaestus.cosmetics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static de.erethon.hephaestus.cosmetics.CosmeticWardrobe.message;

final class WardrobeCommand extends Command {

    private final CosmeticWardrobe wardrobe;

    WardrobeCommand(CosmeticWardrobe wardrobe) {
        super("wardrobe");
        this.wardrobe = wardrobe;
        setDescription("Preview and change held-item appearances");
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
        String action = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        if (sender instanceof ConsoleCommandSender) {
            changeGrant(sender, action, args);
            return true;
        }
        if (!(sender instanceof Player player)) {
            return true;
        }
        try {
            if (args.length == 2 && action.equals("preview")) {
                wardrobe.preview(player, args[1]);
            } else if (args.length == 2 && action.equals("apply")) {
                wardrobe.apply(player, args[1], null);
            } else if (args.length == 1 && action.equals("reset")) {
                wardrobe.reset(player);
            } else if (args.length <= 1 && action.equals("list")) {
                showList(player);
            } else {
                player.sendMessage(message("usage"));
            }
        } catch (IOException exception) {
            wardrobe.reportFailure(player, exception);
        }
        return true;
    }

    private void showList(Player player) throws IOException {
        var available = wardrobe.available(player);
        player.sendMessage(message("usage"));
        if (available.isEmpty()) {
            player.sendMessage(message("empty"));
        }
        for (CosmeticDefinition cosmetic : available) {
            player.sendMessage(message("entry", Component.translatable(cosmetic.nameKey()))
                    .clickEvent(ClickEvent.runCommand("/wardrobe preview " + cosmetic.id())));
        }
    }

    private void changeGrant(CommandSender sender, String action, String[] args) {
        if (args.length != 4 || (!action.equals("grant") && !action.equals("revoke"))) {
            sender.sendMessage("Usage: /wardrobe <grant|revoke> <account UUID> <appearance ID> <source>");
            return;
        }
        try {
            UUID account = UUID.fromString(args[1]);
            if (!account.toString().equalsIgnoreCase(args[1])) {
                throw new IllegalArgumentException("Expected a full Minecraft account UUID");
            }
            boolean changed = action.equals("grant")
                    ? wardrobe.grant(account, args[2], args[3])
                    : wardrobe.revoke(account, args[2], args[3]);
            sender.sendMessage(changed ? "Wardrobe grant updated." : "Wardrobe grant already in that state.");
        } catch (IllegalArgumentException | IOException exception) {
            sender.sendMessage("Wardrobe grant failed: " + exception.getMessage());
        }
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, String @NotNull [] args) {
        boolean console = sender instanceof ConsoleCommandSender;
        if (args.length == 1) {
            List<String> actions = console ? List.of("grant", "revoke") : List.of("list", "preview", "apply", "reset");
            return matching(actions, args[0]);
        }
        if (!console && args.length == 2 && (args[0].equals("preview") || args[0].equals("apply"))
                || console && args.length == 3 && (args[0].equals("grant") || args[0].equals("revoke"))) {
            return matching(wardrobe.ids(), args[args.length - 1]);
        }
        return List.of();
    }

    private List<String> matching(List<String> choices, String prefix) {
        String normalized = prefix.toLowerCase(Locale.ROOT);
        return choices.stream().filter(choice -> choice.startsWith(normalized)).toList();
    }
}
