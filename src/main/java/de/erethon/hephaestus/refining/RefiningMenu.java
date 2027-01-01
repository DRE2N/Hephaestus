package de.erethon.hephaestus.refining;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.jobs.CharacterJob;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import de.erethon.hephaestus.utils.Carried;
import de.erethon.hephaestus.utils.Payments;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * The workbench of smiths and goldsmiths: players put an item in and see what they can do with it. The item leaves
 * their inventory meanwhile. The menu keeps it and gives it back when the window closes.
 */
public final class RefiningMenu extends PaintedMenu {

    private static final int COLUMNS = 9;
    private static final int LARGEST_STACK = 99;
    private static final int STEP_ROW = 9;
    private static final int INPUT_SLOT = 28;
    private static final int GEAR_RESULT_SLOT = 30;
    private static final int MATERIAL_SLOT = 32;
    private static final int REINFORCE_SLOT = 34;
    private static final int MERGE_ROW = 18;
    private static final int REROLL_ROW = 36;
    private static final int SHARD_COLUMN = 3;
    private static final int RESULT_COLUMN = 5;
    private static final int ACTION_COLUMN = 7;
    private static final String GEAR_PANEL = "reinforcing";
    private static final String ORB_PANEL = "orb_work";

    private record Worker(CharacterJob job, int level) {
    }

    private final RefiningConfig config = plugin.getRefining().config();
    private Worker worker;
    private String shownPanel;
    private ItemStack held;
    private HItemStack stack;

    public RefiningMenu(Hephaestus plugin, Player player) {
        super(plugin, player, "refining");
    }

    @Override
    public void open() {
        window(GEAR_PANEL);
        load(JobCharacterBridgeUtil.getCharacterJobRecord(player).thenCompose(job -> job == null
                ? CompletableFuture.completedFuture(new Worker(null, 0))
                : JobCharacterBridgeUtil.getJobLevel(job).thenApply(level -> new Worker(job, level))), loaded -> {
            worker = loaded;
            draw();
        });
    }

    /** The panel belongs to the title, so another one needs a new window. */
    private void window(String panel) {
        shownPanel = panel;
        show(panel, text(panel.equals(ORB_PANEL) ? "title_orbs" : "title"), -1);
        if (!isOpen()) {
            giveBack();
        }
    }

    private void refresh() {
        String panel = held == null ? shownPanel : isOrb() ? ORB_PANEL : GEAR_PANEL;
        if (panel.equals(shownPanel)) {
            draw();
        } else {
            window(panel);
        }
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "refining." + key, arguments);
    }

    private static Component number(Number value) {
        return Component.text(String.valueOf(value));
    }

    /* The item on the workbench */

    private boolean isOrb() {
        return stack.getItem().isOrbItem();
    }

    private void hold(ItemStack item) {
        held = item == null || item.isEmpty() ? null : item;
        stack = held == null ? null : Hephaestus.getStack(held.clone());
    }

    /** Gives the item back to the player, wherever the menu goes. */
    public void giveBack() {
        ItemStack item = held;
        hold(null);
        if (item == null) {
            return;
        }
        if (player.isDead()) {
            player.getWorld().dropItem(player.getLocation(), item);
            return;
        }
        // Also right for players who leave, as their inventory is saved after the window closes
        player.getInventory().addItem(item).values().forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest));
    }

    @Override
    protected void closed() {
        giveBack();
    }

    @Override
    protected boolean inventoryUsable() {
        return true;
    }

    private boolean fits(ItemStack item) {
        HItem found = Hephaestus.getItem(item);
        if (worker.job() == null || found == null) {
            return false;
        }
        String job = worker.job().job().getId();
        return found.isOrbItem() ? job.equals(config.orbJob())
                : found.hasBaseAttributes() && config.canReinforce(job, found.getTags());
    }

    /** Puts an item on the workbench. @return what goes back to where it came from */
    private ItemStack put(ItemStack item) {
        if (!fits(item)) {
            refuse("wrong_item", workable());
            return item;
        }
        ItemStack before = held;
        if (Hephaestus.getItem(item).isOrbItem() || item.getAmount() == 1) {
            hold(item.clone());
            return before;
        }
        if (before != null) {
            return item;
        }
        hold(item.asOne());
        return item.asQuantity(item.getAmount() - 1);
    }

    private void clickInput(ClickType type) {
        if (!carriesOwnItems()) {
            return;
        }
        ItemStack cursor = player.getItemOnCursor();
        if (type.isShiftClick()) {
            giveBack();
        } else if (cursor.isEmpty()) {
            player.setItemOnCursor(held);
            hold(null);
        } else {
            player.setItemOnCursor(put(cursor));
        }
        moved();
    }

    @Override
    protected void shiftOwn(int slot) {
        ItemStack item = player.getInventory().getItem(slot);
        if (worker != null && item != null && !item.isEmpty() && carriesOwnItems()) {
            player.getInventory().setItem(slot, put(item));
            moved();
        }
    }

    private void moved() {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.4f);
        refresh();
    }

    private Component workable() {
        String job = worker.job() == null ? "" : worker.job().job().getId();
        List<Component> kinds = new ArrayList<>();
        for (String kind : List.of("weapon", "armor", "accessories")) {
            if (config.canReinforce(job, Set.of(kind.equals("accessories") ? kind : "equipment." + kind))) {
                kinds.add(text("kind." + kind));
            }
        }
        if (job.equals(config.orbJob())) {
            kinds.add(text("kind.orbs"));
        }
        return Component.join(JoinConfiguration.commas(true), kinds);
    }

    /* Window */

    @Override
    protected void decorate(Inventory inventory) {
        if (worker == null) {
            return;
        }
        inventory.setItem(INFO_SLOT, MenuStyle.icon("crafting/unknown", text("info.title"), List.of(workable(), text("info.material"))));
        if (held == null) {
            return;
        }
        inventory.setItem(INPUT_SLOT, held.clone());
        if (isOrb()) {
            decorateOrb(inventory);
        } else {
            decorateGear(inventory);
        }
    }

    @Override
    protected void click(int slot, ClickType type) {
        if (worker == null) {
            return;
        }
        if (slot == INPUT_SLOT) {
            clickInput(type);
        } else if (held != null && isOrb()) {
            if (slot == MERGE_ROW + ACTION_COLUMN) {
                merge();
            } else if (slot == REROLL_ROW + ACTION_COLUMN) {
                reroll();
            }
        } else if (held != null && slot == REINFORCE_SLOT) {
            reinforce();
        }
    }

    private ItemStack action(String icon, String key, List<Component> problems) {
        return action(icon, key, List.of(), problems);
    }

    private ItemStack action(String icon, String key, List<Component> details, List<Component> problems) {
        return MenuStyle.icon(problems.isEmpty() ? icon : "crafting/craft_off", text(key),
                Stream.concat(details.stream(), problems.stream().map(problem -> problem.color(MenuStyle.BAD_COLOR))).toList());
    }

    /** A material with the needed amount as the size of the stack. */
    private ItemStack needed(String id, int amount) {
        Component line = share(count(id), amount, name(id));
        ItemStack item = HItemUtil.createItemStack(id, 1);
        if (item == null) {
            return MenuStyle.icon("crafting/unknown", name(id), List.of(line));
        }
        ItemStack shown = MenuStyle.described(item, List.of(line));
        int size = Math.clamp(amount, 1, LARGEST_STACK);
        shown.setData(DataComponentTypes.MAX_STACK_SIZE, size);
        shown.setAmount(size);
        return shown;
    }

    /* Gear */

    private void decorateGear(Inventory inventory) {
        int done = stack.getReinforcement();
        int steps = config.steps().size();
        int shown = Math.min(COLUMNS, steps);
        int first = Math.clamp(done - shown / 2, 0, steps - shown);
        for (int i = 0; i < shown; i++) {
            inventory.setItem(STEP_ROW + (COLUMNS - shown) / 2 + i, step(first + i + 1));
        }
        int ingots = config.ingots(done);
        String material = config.material(stack.getItemLevel());
        if (ingots == 0 || material == null) {
            inventory.setItem(GEAR_RESULT_SLOT, MenuStyle.icon("menu/confirm", text("finished"), List.of()));
            return;
        }
        HItemStack after = Hephaestus.getStack(held.clone());
        after.setReinforcement(done + 1);
        inventory.setItem(GEAR_RESULT_SLOT, MenuStyle.described(after.getBukkitStack(), List.of(text("after").color(MenuStyle.GOOD_COLOR))));
        inventory.setItem(MATERIAL_SLOT, needed(material, ingots));
        List<Component> problems = new ArrayList<>();
        if (worker.level() < stack.getItemLevel()) {
            problems.add(text("job_level", number(stack.getItemLevel())));
        }
        if (count(material) < ingots) {
            problems.add(text("missing", name(material)));
        }
        long price = config.price(stack.getItemLevel(), done);
        inventory.setItem(REINFORCE_SLOT, action("crafting/craft", "reinforce", price > 0 ? List.of(text("price", number(price))) : List.of(), problems));
    }

    private ItemStack step(int step) {
        int done = stack.getReinforcement();
        List<Component> lines = new ArrayList<>();
        lines.add(text("bonus", number(Math.round(config.factor(step) * 100 - 100))));
        if (stack.hasSockets() && config.orbLevelsPerStep() > 0) {
            lines.add(text("orb_limit", number(config.orbLimit(stack.getItemLevel(), step))));
        }
        String material = config.material(stack.getItemLevel());
        if (step <= done) {
            lines.add(text("step_done").color(MenuStyle.GOOD_COLOR));
        } else if (material != null) {
            lines.add(text("cost", number(config.ingots(step - 1)), name(material)));
            long price = config.price(stack.getItemLevel(), step - 1);
            if (price > 0) {
                lines.add(text("price", number(price)));
            }
        }
        String icon = step <= done ? "menu/step_done" : step == done + 1 ? "menu/step" : "menu/step_off";
        return MenuStyle.icon(icon, text("step", number(step)), lines);
    }

    private void reinforce() {
        int ingots = config.ingots(stack.getReinforcement());
        String material = config.material(stack.getItemLevel());
        if (ingots == 0 || material == null) {
            return;
        }
        if (worker.level() < stack.getItemLevel()) {
            refuse("job_level", number(stack.getItemLevel()));
            return;
        }
        if (count(material) < ingots) {
            refuse("missing", name(material));
            return;
        }
        long price = config.price(stack.getItemLevel(), stack.getReinforcement());
        if (price <= 0) {
            take(material, ingots);
            improve(ingots);
            return;
        }
        if (!Payments.isAvailable()) {
            refuse("no_economy");
            return;
        }
        HItemStack paidFor = stack;
        trade(() -> price + " herone to reinforce " + paidFor.getItem().getKey(),
                Payments.withdraw(player.getUniqueId(), price, "Reinforcing gear", plugin.getLogger()), paid -> {
            if (paid == null) {
                refresh();
            } else if (!paid) {
                refuse("no_money", number(price));
            } else if (stack != paidFor || !isOpen() || !take(material, ingots)) {
                // The menu was closed meanwhile or the ingots are gone
                Payments.refund(plugin, player.getUniqueId(), price, "Reinforcing refund");
                refuse("returned");
            } else {
                improve(ingots);
            }
        });
    }

    private void improve(int ingots) {
        stack.setReinforcement(stack.getReinforcement() + 1);
        hold(stack.getBukkitStack().clone());
        done(Sound.BLOCK_ANVIL_USE, (long) config.experience() * ingots);
    }

    /* Orbs */

    private void decorateOrb(Inventory inventory) {
        String shard = config.shards().get(stack.getItem().getOrbColor());
        int level = config.mergedLevel(stack.getItemLevel());
        if (level > stack.getItemLevel()) {
            int orbs = config.merge().orbs();
            List<Component> problems = shardProblems(shard, config.merge().shards());
            if (held.getAmount() < orbs) {
                problems.addFirst(text("too_few", number(orbs)));
            }
            ItemStack result = stack.getItem().createStack(1, level, null, stack.getRarity()).getBukkitStack();
            inventory.setItem(MERGE_ROW + RESULT_COLUMN, MenuStyle.described(result, List.of(share(held.getAmount(), orbs, text("kind.orbs")))));
            inventory.setItem(MERGE_ROW + ACTION_COLUMN, action("menu/confirm", "merge", problems));
            if (shard != null && config.merge().shards() > 0) {
                inventory.setItem(MERGE_ROW + SHARD_COLUMN, needed(shard, config.merge().shards()));
            }
        } else {
            inventory.setItem(MERGE_ROW + RESULT_COLUMN, MenuStyle.icon("menu/confirm", text("merge_highest"), List.of()));
        }
        if (shard != null && config.reroll().shards() > 0) {
            inventory.setItem(REROLL_ROW + SHARD_COLUMN, needed(shard, config.reroll().shards()));
        }
        inventory.setItem(REROLL_ROW + RESULT_COLUMN, MenuStyle.icon("crafting/unknown", text("reroll"),
                List.of(text("reroll_result", number(stack.getItemLevel())))));
        inventory.setItem(REROLL_ROW + ACTION_COLUMN, action("menu/swap", "reroll", shardProblems(shard, config.reroll().shards())));
    }

    private List<Component> shardProblems(String shard, int amount) {
        List<Component> problems = new ArrayList<>();
        if (shard != null && count(shard) < amount) {
            problems.add(text("missing", name(shard)));
        }
        return problems;
    }

    private void merge() {
        int level = config.mergedLevel(stack.getItemLevel());
        if (level <= stack.getItemLevel()) {
            return;
        }
        if (held.getAmount() < config.merge().orbs()) {
            refuse("too_few", number(config.merge().orbs()));
            return;
        }
        turnInto(stack.getItem(), level, config.merge().orbs(), config.merge().shards(), config.merge().experience());
    }

    private void reroll() {
        HItem other = another(stack.getItem());
        if (other == null) {
            refuse("no_other");
            return;
        }
        turnInto(other, stack.getItemLevel(), 1, config.reroll().shards(), config.reroll().experience());
    }

    private void turnInto(HItem result, int level, int orbs, int shards, int experience) {
        String shard = config.shards().get(stack.getItem().getOrbColor());
        if (shard != null && shards > 0 && !take(shard, shards)) {
            refuse("missing", name(shard));
            return;
        }
        ItemStack orb = result.createStack(1, level, null, stack.getRarity()).getBukkitStack();
        if (held.getAmount() > orbs) {
            hold(held.asQuantity(held.getAmount() - orbs));
            MenuStyle.give(player, orb);
        } else {
            hold(orb.clone());
        }
        done(Sound.BLOCK_AMETHYST_BLOCK_CHIME, experience);
    }

    /** A random other orb of the same color. */
    private HItem another(HItem orb) {
        List<HItem> others = plugin.getLibrary().getItems().stream()
                .filter(item -> item.isOrbItem() && item != orb && item.getOrbColor() == orb.getOrbColor() && !item.getTags().contains("orb.special"))
                .toList();
        return others.isEmpty() ? null : others.get(ThreadLocalRandom.current().nextInt(others.size()));
    }

    /* Materials come straight from the inventory */

    private Component share(int available, int amount, Component name) {
        return text("cost", Component.text(Math.min(available, amount) + "/" + amount), name)
                .color(available >= amount ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR);
    }

    private Component name(String item) {
        return MenuStyle.message(player, "item." + item.replace(':', '.') + ".name");
    }

    private int count(String id) {
        return Carried.count(player, id);
    }

    private boolean take(String id, int amount) {
        return Carried.take(player, id, amount);
    }

    private void refuse(String key, Component... arguments) {
        player.sendMessage(text(key, arguments).color(MenuStyle.BAD_COLOR));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
        refresh();
    }

    private void done(Sound sound, long experience) {
        if (experience > 0) {
            JobCharacterBridgeUtil.grantJobExperience(worker.job(), experience);
        }
        player.playSound(player.getLocation(), sound, 0.6f, 1.1f);
        refresh();
    }
}
