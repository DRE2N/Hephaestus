package de.erethon.hephaestus.testgear;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /testgear [strength|clear] [player] */
final class TestGearCommand extends Command {

    private static final String CLEAR = "clear";

    private final TestGear testGear;

    TestGearCommand(TestGear testGear) {
        super("testgear");
        this.testGear = testGear;
        setPermission(TestGear.PERMISSION);
        setDescription("Equipment for combat tests");
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
        if (!testPermission(sender)) {
            return true;
        }
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player player ? player : null;
        TestGearSet set = args.length == 0 ? null : TestGearSet.byName(args[0]);
        if (args.length == 0 && target != null) {
            testGear.open(target);
        } else if (target == null || (set == null && !args[0].equalsIgnoreCase(CLEAR))) {
            sender.sendMessage(TestGear.message(sender, "usage"));
        } else if (set == null) {
            testGear.clear(sender, target);
        } else {
            testGear.give(sender, target, set);
        }
        return true;
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, String @NotNull [] args) {
        if (!testPermissionSilent(sender)) {
            return List.of();
        }
        List<String> choices = new ArrayList<>();
        if (args.length == 1) {
            Arrays.stream(TestGearSet.values()).map(TestGearSet::key).forEach(choices::add);
            choices.add(CLEAR);
        } else if (args.length == 2) {
            Bukkit.getOnlinePlayers().forEach(player -> choices.add(player.getName()));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return choices.stream().filter(choice -> choice.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
