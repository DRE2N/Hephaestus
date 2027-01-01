package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.repair.Repairs.Worn;
import de.erethon.hephaestus.utils.UnknownOutcomeException;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/** The repair menu as plain text with buttons, for players who cannot see the painted one. */
final class RepairForm {

    private static final int WIDTH = 300;

    private final Hephaestus plugin;
    private final Repairs repairs;
    private final Player player;
    private boolean withMaterial;

    RepairForm(Hephaestus plugin, Player player) {
        this.plugin = plugin;
        this.repairs = plugin.getRepairs();
        this.player = player;
    }

    void open() {
        List<Worn> gear = repairs.find(player);
        List<Worn> used = gear.stream().filter(Worn::used).toList();
        List<ActionButton> buttons = new ArrayList<>();
        if (!used.isEmpty()) {
            buttons.add(button(line(text("used"), used), () -> repair(used)));
        }
        for (Worn worn : gear) {
            Component name = Repairs.name(player, worn.kind().getKey().toString()).append(Component.text(" (")).append(Repairs.left(worn)).append(Component.text(" %)"));
            buttons.add(button(line(name, List.of(worn)), () -> repair(List.of(worn))));
        }
        if (!gear.isEmpty() && repairs.config().amount() > 0 && repairs.config().discount() > 0) {
            buttons.add(button(text("with_material").append(Component.text(": ")).append(text(withMaterial ? "on" : "off")), () -> {
                withMaterial = !withMaterial;
                open();
            }));
        }
        ActionButton close = ActionButton.builder(text("close")).width(WIDTH / 2).build();
        DialogType type = buttons.isEmpty() ? DialogType.notice(close) : DialogType.multiAction(buttons, close, 1);
        player.showDialog(Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(text("title")).pause(false).afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(gear.isEmpty() ? List.of(DialogBody.plainMessage(text("nothing"), WIDTH)) : List.of()).build())
                .type(type)));
    }

    private Component text(String key, Component... arguments) {
        return Repairs.text(player, key, arguments);
    }

    /** What it is and what it costs. */
    private Component line(Component name, List<Worn> gear) {
        List<Component> parts = new ArrayList<>();
        parts.add(text("price", Component.text(Repairs.price(gear, withMaterial))));
        if (withMaterial) {
            Repairs.materials(gear).forEach((id, amount) -> parts.add(text("material", Component.text(amount), Repairs.name(player, id))));
        }
        return name.append(Component.text(" - ")).append(Component.join(JoinConfiguration.commas(true), parts));
    }

    private ActionButton button(Component label, Runnable action) {
        return ActionButton.builder(label).width(WIDTH).action(DialogAction.customClick((response, audience) -> {
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isConnected()) {
                        action.run();
                    }
                });
            }
        }, ClickCallback.Options.builder().build())).build();
    }

    private void repair(List<Worn> gear) {
        if (!repairs.ready(player, gear, withMaterial)) {
            return;
        }
        boolean material = withMaterial;
        plugin.getPendingTrades().add(() -> player.getName() + " (" + player.getUniqueId() + "): " + Repairs.price(gear, material) + " herone to repair "
                + gear.size() + " items", repairs.pay(player, gear, material), (paid, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Repair of " + player.getName() + " (" + player.getUniqueId() + ") failed", error);
                player.sendMessage(MenuStyle.message(player, UnknownOutcomeException.is(error) ? "menu.unknown" : "menu.failed").color(MenuStyle.BAD_COLOR));
                return;
            }
            repairs.finish(player, gear, material, paid);
        });
    }
}
