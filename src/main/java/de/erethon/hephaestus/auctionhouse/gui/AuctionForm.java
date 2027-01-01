package de.erethon.hephaestus.auctionhouse.gui;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.auctionhouse.AuctionGoods;
import de.erethon.hephaestus.auctionhouse.AuctionHouseManager;
import de.erethon.hephaestus.auctionhouse.BuyOrder;
import de.erethon.hephaestus.auctionhouse.CollectableItem;
import de.erethon.hephaestus.auctionhouse.GearFilter;
import de.erethon.hephaestus.auctionhouse.SellOrder;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.rhea.Rhea;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.logging.Level;

/**
 * The auction house as text and buttons, for players who do not see the painted menu: Bedrock players and those without
 * the resource pack. Trades go through the same menus, which are never opened here.
 */
public final class AuctionForm {

    /** Forms with more buttons than this are hard to scroll on a phone. */
    private static final int SHOWN = 40;
    private static final int WIDTH = 300;

    /** A button, grey without an action. */
    private record Choice(Component label, Runnable action) {
    }

    private interface Answers {
        String get(String key);
    }

    private final Hephaestus plugin;
    private final Player player;
    private final boolean atTradingPost;
    private final AuctionHouseManager auctionHouse;
    private final Rhea rhea;
    private GearFilter filter = GearFilter.ALL;

    public AuctionForm(Hephaestus plugin, Player player, boolean atTradingPost) {
        this.plugin = plugin;
        this.player = player;
        this.atTradingPost = atTradingPost;
        this.auctionHouse = plugin.getAuctionHouseManager();
        this.rhea = new Rhea(plugin);
    }

    public void open() {
        show(text("title"), List.of(), List.of(
                page(text("gear.title"), this::gear),
                page(text("gear.goods"), this::goods),
                page(text("tab.sell"), this::sell),
                page(text("tab.orders"), this::orders),
                page(text("tab.collection"), this::collection)), this::open);
    }

    /* Gear */

    private void gear() {
        load(auctionHouse.getGear(filter), offers -> {
            List<Choice> choices = new ArrayList<>();
            choices.add(page(text("gear.filter"), this::filters));
            for (SellOrder offer : offers.subList(0, Math.min(SHOWN, offers.size()))) {
                ItemStack item = AuctionMenu.visible(AuctionMenu.item(offer.itemData()), offer.itemId());
                Component label = name(item);
                if (offer.itemLevel() > 0) {
                    label = label.append(Component.text(" · ")).append(MenuStyle.message(player, "tooltip.level", Component.text(offer.itemLevel())));
                }
                choices.add(page(label.append(Component.text(" · ")).append(text("price", Component.text(offer.pricePerUnit()))), () -> offer(offer, item)));
            }
            List<Component> body = new ArrayList<>(List.of(AuctionMenu.kind(player, filter), AuctionMenu.levels(player, filter),
                    AuctionMenu.rarity(player, filter), AuctionMenu.price(player, filter), AuctionMenu.sort(player, filter)));
            if (offers.isEmpty()) {
                body.add(text("gear.empty"));
            } else if (offers.size() > SHOWN) {
                body.add(text("gear.more"));
            }
            show(text("gear.title"), body, choices, this::gear);
        });
    }

    private void filters() {
        show(text("gear.filter"), List.of(text("gear.filter_hint")), List.of(
                change(AuctionMenu.kind(player, filter), old -> AuctionMenu.nextKind(old, 1)),
                change(AuctionMenu.levels(player, filter), old -> AuctionMenu.nextLevels(old, 1)),
                change(AuctionMenu.rarity(player, filter), old -> AuctionMenu.nextRarity(old, 1)),
                change(AuctionMenu.price(player, filter), old -> AuctionMenu.nextPrice(old, 1)),
                change(AuctionMenu.sort(player, filter), old -> AuctionMenu.nextSort(old, 1)),
                page(text("gear.show"), this::gear)), this::filters);
    }

    private Choice change(Component label, UnaryOperator<GearFilter> change) {
        return page(label, () -> {
            filter = change.apply(filter);
            filters();
        });
    }

    /** Everything about one piece or one sell order, and the button to buy it. */
    private void offer(SellOrder order, ItemStack item) {
        List<Component> body = new ArrayList<>(description(item));
        body.add(text("price", Component.text(order.pricePerUnit())));
        if (order.quantity() > 1) {
            body.add(text("quantity", Component.text(order.quantity())));
        }
        if (order.sellerUuid().equals(player.getUniqueId())) {
            body.add(text("offers.own"));
            show(name(item), body, List.of(), () -> offer(order, item));
            return;
        }
        Choice buy = order.quantity() == 1
                ? new Choice(text("confirm.buy"), () -> TradeMenu.buy(plugin, player, order).confirm())
                : page(text("confirm.buy"), () -> ask(name(item), body, text("confirm.buy"), 1,
                        amount -> TradeMenu.buy(plugin, player, order).amount(amount).confirm()));
        show(name(item), body, List.of(buy), () -> offer(order, item));
    }

    /* Goods that are all the same */

    private void goods() {
        load(auctionHouse.getDistinctListedItemIds(), ids -> {
            List<Choice> choices = new ArrayList<>();
            for (String id : ids) {
                HItem item = plugin.getLibrary().get(id);
                if (item != null) {
                    choices.add(page(name(item.createStack().getBukkitStack()), () -> offers(item)));
                }
            }
            show(text("gear.goods"), List.of(text(choices.isEmpty() ? "browse.empty" : "browse.info")), choices, this::goods);
        });
    }

    private void offers(HItem item) {
        String id = item.getKey().toString();
        load(auctionHouse.getListings(id).thenCombine(auctionHouse.getBuyOrders(id, ""), Orders::new), orders -> {
            ItemStack icon = item.createStack().getBukkitStack();
            List<Component> body = new ArrayList<>(description(icon));
            for (BuyOrder order : orders.buying().subList(0, Math.min(5, orders.buying().size()))) {
                body.add(text("offers.wants", Component.text(order.quantity())).append(Component.text(" · "))
                        .append(text("price", Component.text(order.pricePerUnit()))));
            }
            List<Choice> choices = new ArrayList<>();
            choices.add(page(text("offers.order"), () -> askForBoth(name(icon), text("offers.order"), 1,
                    (amount, price) -> TradeMenu.order(plugin, player, item).amount(amount).at(price).confirm())));
            for (SellOrder order : orders.selling().subList(0, Math.min(SHOWN, orders.selling().size()))) {
                choices.add(page(text("quantity", Component.text(order.quantity())).append(Component.text(" · "))
                        .append(text("price", Component.text(order.pricePerUnit()))), () -> offer(order, icon)));
            }
            show(name(icon), body, choices, () -> offers(item));
        });
    }

    private record Orders(List<SellOrder> selling, List<BuyOrder> buying) {
    }

    /* Own things */

    private void sell() {
        List<Choice> choices = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.isEmpty() || plugin.getLibrary().getItem(item) == null) {
                continue;
            }
            int slot = i;
            choices.add(page(Component.text(item.getAmount() + "× ").append(name(item)), () -> {
                ItemStack carried = player.getInventory().getItem(slot);
                HItemStack stack = AuctionMenu.sellable(plugin, carried);
                if (stack == null || !carried.isSimilar(item)) {
                    player.sendMessage(text("moved").color(MenuStyle.BAD_COLOR));
                    sell();
                    return;
                }
                askForBoth(name(item), text(AuctionGoods.isIndividual(stack) ? "gear.sell" : "confirm.sell"), carried.getAmount(), (amount, price) -> {
                    ItemStack still = player.getInventory().getItem(slot);
                    if (still == null || !still.isSimilar(item)) {
                        player.sendMessage(text("moved").color(MenuStyle.BAD_COLOR));
                        return;
                    }
                    TradeMenu.sell(plugin, player, slot).amount(amount).at(price).confirm();
                });
            }));
        }
        show(text("tab.sell"), List.of(text("sell.info")), choices, this::sell);
    }

    private void orders() {
        load(auctionHouse.getPlayerSellOrders(player.getUniqueId())
                .thenCombine(auctionHouse.getPlayerBuyOrders(player.getUniqueId()), Orders::new), orders -> {
            AuctionMenu actions = new AuctionMenu(plugin, player, atTradingPost).after(this::orders);
            List<Choice> choices = new ArrayList<>();
            for (SellOrder order : orders.selling()) {
                ItemStack item = AuctionMenu.visible(AuctionMenu.item(order.itemData()), order.itemId());
                choices.add(page(line(text("orders.sells"), item, order.quantity(), order.pricePerUnit()),
                        () -> cancel(item, () -> actions.cancel(order))));
            }
            for (BuyOrder order : orders.buying()) {
                ItemStack item = AuctionMenu.visible(HItemUtil.createItemStack(order.itemId(), 1), order.itemId());
                choices.add(page(line(text("orders.buys"), item, order.quantity(), order.pricePerUnit()),
                        () -> cancel(item, () -> actions.cancel(order))));
            }
            show(text("tab.orders"), List.of(text("orders.info")), choices, this::orders);
        });
    }

    private void cancel(ItemStack item, Runnable cancel) {
        show(name(item), description(item), List.of(new Choice(text("orders.cancel_button"), cancel)),
                () -> cancel(item, cancel));
    }

    private Component line(Component kind, ItemStack item, int quantity, int price) {
        return kind.append(Component.text(" " + quantity + "× ")).append(name(item)).append(Component.text(" · ")).append(text("price", Component.text(price)));
    }

    private void collection() {
        load(auctionHouse.getCollectableItems(player.getUniqueId())
                .thenCombine(auctionHouse.getCollectableMoney(player.getUniqueId()), Waiting::new), waiting -> {
            AuctionMenu actions = new AuctionMenu(plugin, player, atTradingPost).after(this::collection);
            List<Choice> choices = new ArrayList<>();
            if (waiting.money() > 0) {
                choices.add(collect(text("collection.money", Component.text(waiting.money())), () -> actions.collectMoney(waiting.money())));
            }
            for (CollectableItem goods : waiting.goods()) {
                ItemStack item = AuctionMenu.visible(AuctionMenu.item(goods.itemData()), goods.itemId());
                choices.add(collect(Component.text(goods.quantity() + "× ").append(name(item)), () -> actions.collect(goods)));
            }
            show(text("tab.collection"), List.of(text(choices.isEmpty() ? "collection.empty" : atTradingPost ? "collection.info" : "collection.elsewhere")),
                    choices, this::collection);
        });
    }

    private record Waiting(List<CollectableItem> goods, long money) {
    }

    private Choice collect(Component label, Runnable collect) {
        return new Choice(label, atTradingPost ? collect : null);
    }

    /* Forms */

    private interface Trade {
        void run(int amount, int price);
    }

    private void askForBoth(Component title, Component submit, int amount, Trade trade) {
        input(title, List.of(), List.of(field("amount", text("ask_amount"), amount), field("price", text("ask_price"), 1)), submit,
                answers -> trade.run(answers[0], answers[1]));
    }

    private void ask(Component title, List<Component> body, Component submit, int amount, IntConsumer use) {
        input(title, body, List.of(field("amount", text("ask_amount"), amount)), submit, answers -> use.accept(answers[0]));
    }

    private void input(Component title, List<Component> body, List<DialogInput> fields, Component submit, Consumer<int[]> use) {
        rhea.enter(player, "auction-form-input", clicked -> input(title, body, fields, submit, use));
        send(title, body, fields, List.of(button(submit, response -> {
            int[] answers = new int[fields.size()];
            for (int i = 0; i < answers.length; i++) {
                answers[i] = number(response.get(i == 0 ? "amount" : "price"));
                if (answers[i] < 1) {
                    player.sendMessage(text("result.invalid").color(MenuStyle.BAD_COLOR));
                    return;
                }
            }
            use.accept(answers);
        }), button(MenuStyle.message(player, "accessories.back"), response -> rhea.back(player))));
    }

    private static DialogInput field(String key, Component label, int value) {
        return DialogInput.text(key, label).initial(String.valueOf(value)).maxLength(7).build();
    }

    /** @return 0 for anything that is not a number */
    private static int number(String text) {
        try {
            return text == null ? 0 : Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void show(Component title, List<Component> body, List<Choice> choices, Runnable reopen) {
        rhea.enter(player, "auction-form:" + PlainTextComponentSerializer.plainText().serialize(title), clicked -> reopen.run());
        List<ActionButton> buttons = new ArrayList<>();
        for (Choice choice : choices) {
            buttons.add(choice.action() == null ? ActionButton.builder(choice.label().color(NamedTextColor.GRAY)).width(WIDTH).build()
                    : button(choice.label(), response -> choice.action().run()));
        }
        buttons.add(button(MenuStyle.message(player, "accessories.back"), response -> rhea.back(player)));
        send(title, body, List.of(), buttons);
    }

    private void send(Component title, List<Component> body, List<DialogInput> fields, List<ActionButton> buttons) {
        player.showDialog(Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(title)
                        .pause(false)
                        // Otherwise Bedrock shows the old form again before the next one arrives
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body.isEmpty() ? List.of() : List.of(DialogBody.plainMessage(Component.join(JoinConfiguration.newlines(), body), 400)))
                        .inputs(fields)
                        .build())
                .type(DialogType.multiAction(buttons, ActionButton.builder(MenuStyle.message(player, "wardrobe.close")).width(150).build(), 1))));
    }

    /** Works once, so a second click cannot buy again. */
    private ActionButton button(Component label, Consumer<Answers> action) {
        return ActionButton.builder(label).width(WIDTH).action(DialogAction.customClick((response, audience) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isConnected()) {
                        rhea.clicked(player);
                        action.accept(response::getText);
                    }
                }), ClickCallback.Options.builder().build())).build();
    }

    /** A button that opens another form. */
    private static Choice page(Component label, Runnable open) {
        return new Choice(label, open);
    }

    private <T> void load(CompletableFuture<T> future, Consumer<T> use) {
        future.whenComplete((value, error) -> {
            if (!plugin.isEnabled()) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (error != null) {
                    plugin.getLogger().log(Level.WARNING, "The auction house of " + player.getName() + " failed", error);
                    player.sendMessage(MenuStyle.message(player, "menu.failed").color(MenuStyle.BAD_COLOR));
                } else if (player.isConnected()) {
                    use.accept(value);
                }
            });
        });
    }

    private Component name(ItemStack item) {
        return readable(item.effectiveName()).colorIfAbsent(NamedTextColor.WHITE);
    }

    private List<Component> description(ItemStack item) {
        ItemLore lore = item.getData(DataComponentTypes.LORE);
        return lore == null ? List.of() : lore.lines().stream().map(this::readable).toList();
    }

    private Component readable(Component text) {
        return GlobalTranslator.render(text, player.locale().getLanguage().equals("de") ? Locale.GERMANY : Locale.US);
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "auction." + key, arguments);
    }
}
