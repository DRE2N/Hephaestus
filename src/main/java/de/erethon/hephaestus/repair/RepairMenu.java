package de.erethon.hephaestus.repair;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.repair.Repairs.Worn;
import de.erethon.hephaestus.utils.Carried;
import de.erethon.hephaestus.utils.Payments;
import de.erethon.tyche.TychePlugin;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Shows all worn gear with its price. A click repairs one item, a button everything in use. */
public final class RepairMenu extends PaintedMenu {

    private static final int USED_SLOT = 47;
    private static final int MATERIAL_SLOT = 51;
    private static final String CURRENCY = "herone";

    private final Repairs repairs;
    private List<Worn> gear = List.of();
    private boolean withMaterial;
    private long balance;

    RepairMenu(Hephaestus plugin, Player player) {
        super(plugin, player, "repair");
        this.repairs = plugin.getRepairs();
    }

    @Override
    public void open() {
        show("shop", text("title"), -1);
        refresh();
    }

    private void refresh() {
        update();
        load(Payments.isAvailable() ? TychePlugin.getEconomyService().getBalance(player.getUniqueId(), OwnerType.PLAYER, CURRENCY)
                : CompletableFuture.completedFuture(0L), money -> {
            balance = money;
            update();
        });
    }

    private void update() {
        gear = repairs.find(player);
        list(gear.stream().map(worn -> new Entry(icon(worn), type -> repair(List.of(worn)))).toList());
        draw();
    }

    private Component text(String key, Component... arguments) {
        return Repairs.text(player, key, arguments);
    }

    private ItemStack icon(Worn worn) {
        List<Component> lines = new ArrayList<>();
        lines.add(worn.wear() >= 1 ? text("worn_out").color(MenuStyle.BAD_COLOR) : text("durability", Repairs.left(worn)));
        lines.addAll(cost(List.of(worn)));
        return MenuStyle.described(worn.item(), lines);
    }

    private List<Component> cost(List<Worn> chosen) {
        List<Component> lines = new ArrayList<>();
        long price = Repairs.price(chosen, withMaterial);
        lines.add(text("price", Component.text(price)).color(balance >= price ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
        if (withMaterial) {
            Repairs.materials(chosen).forEach((id, amount) -> lines.add(text("material", Component.text(amount), Repairs.name(player, id))
                    .color(Carried.count(player, id) >= amount ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR)));
        }
        return lines;
    }

    private List<Worn> used() {
        return gear.stream().filter(Worn::used).toList();
    }

    @Override
    protected void decorate(Inventory inventory) {
        List<Worn> used = used();
        inventory.setItem(USED_SLOT, used.isEmpty() ? MenuStyle.icon("crafting/craft_off", text("nothing_used"), List.of())
                : MenuStyle.icon("crafting/craft", text("used"), cost(used)));
        inventory.setItem(INFO_SLOT, MenuStyle.icon("menu/coin", text("balance", Component.text(balance)), List.of()));
        if (repairs.config().amount() > 0 && repairs.config().discount() > 0) {
            inventory.setItem(MATERIAL_SLOT, MenuStyle.icon(withMaterial ? "menu/step_done" : "menu/step_off", text("with_material"),
                    List.of(text("discount", Component.text(Math.round(repairs.config().discount() * 100))),
                            withMaterial ? text("on").color(MenuStyle.GOOD_COLOR) : text("off"))));
        }
    }

    @Override
    protected void click(int slot, ClickType type) {
        if (slot == USED_SLOT && !used().isEmpty()) {
            repair(used());
        } else if (slot == MATERIAL_SLOT && repairs.config().amount() > 0 && repairs.config().discount() > 0) {
            withMaterial = !withMaterial;
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.4f);
            update();
        }
    }

    private void repair(List<Worn> chosen) {
        boolean material = withMaterial;
        if (!repairs.ready(player, chosen, material)) {
            update();
            return;
        }
        trade(() -> Repairs.price(chosen, material) + " herone to repair " + chosen.size() + " items", repairs.pay(player, chosen, material), paid -> {
            if (paid != null) {
                repairs.finish(player, chosen, material, paid);
            }
            if (isOpen()) {
                refresh();
            }
        });
    }
}
