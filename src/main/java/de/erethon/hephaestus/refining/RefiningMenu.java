package de.erethon.hephaestus.refining;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HItemUtil;
import de.erethon.hephaestus.jobs.CharacterJob;
import de.erethon.hephaestus.jobs.JobCharacterBridgeUtil;
import de.erethon.hephaestus.menu.MenuStyle;
import de.erethon.hephaestus.menu.PaintedMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/** Everything in the inventory that the player's job can improve. */
public final class RefiningMenu extends PaintedMenu {

    private record Worker(CharacterJob job, int level) {
    }

    private final RefiningConfig config = plugin.getRefining().config();
    private Worker worker;

    public RefiningMenu(Hephaestus plugin, Player player) {
        super(plugin, player, "refining");
    }

    @Override
    public void open() {
        show("offers", text("title"), -1);
        load(JobCharacterBridgeUtil.getCharacterJobRecord(player).thenCompose(job -> job == null
                ? CompletableFuture.completedFuture(new Worker(null, 0))
                : JobCharacterBridgeUtil.getJobLevel(job).thenApply(level -> new Worker(job, level))), loaded -> {
            worker = loaded;
            refresh();
        });
    }

    private Component text(String key, Component... arguments) {
        return MenuStyle.message(player, "refining." + key, arguments);
    }

    private static Component number(Number value) {
        return Component.text(String.valueOf(value));
    }

    @Override
    protected void decorate(Inventory inventory) {
        inventory.setItem(INFO_SLOT, MenuStyle.icon("crafting/unknown", text("title"), List.of(text("info.gear"), text("info.orbs"))));
    }

    @Override
    protected void click(int slot, ClickType type) {
    }

    private void refresh() {
        List<Entry> entries = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length && worker.job() != null; slot++) {
            ItemStack item = contents[slot];
            if (item == null || item.isEmpty()) {
                continue;
            }
            HItemStack stack = Hephaestus.getStack(item);
            if (stack == null || stack.getItem() == null) {
                continue;
            }
            int from = slot;
            if (stack.getItem().isOrbItem()) {
                if (worker.job().job().getId().equals(config.orbJob())) {
                    entries.add(new Entry(MenuStyle.described(item, describeOrb(stack, item.getAmount())), type -> workOrb(from, item, type)));
                }
            } else if (stack.getItem().hasBaseAttributes() && config.canReinforce(worker.job().job().getId(), stack.getItem().getTags())) {
                entries.add(new Entry(MenuStyle.described(item, describeGear(stack)), type -> reinforce(from, item)));
            }
        }
        list(entries);
        draw();
    }

    /* Gear */

    private List<Component> describeGear(HItemStack stack) {
        int ingots = config.ingots(stack.getReinforcement());
        String material = config.material(stack.getItemLevel());
        if (ingots == 0 || material == null) {
            return List.of(text("finished").color(MenuStyle.GOOD_COLOR));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(text("next", number(stack.getReinforcement() + 1), number(Math.round(config.factor(stack.getReinforcement() + 1) * 100 - 100))));
        lines.add(cost(material, ingots));
        if (worker.level() < stack.getItemLevel()) {
            lines.add(text("job_level", number(stack.getItemLevel())).color(MenuStyle.BAD_COLOR));
        }
        return lines;
    }

    private void reinforce(int slot, ItemStack shown) {
        HItemStack stack = current(slot, shown);
        if (stack == null) {
            return;
        }
        int ingots = config.ingots(stack.getReinforcement());
        String material = config.material(stack.getItemLevel());
        if (ingots == 0 || material == null) {
            return;
        }
        if (worker.level() < stack.getItemLevel()) {
            refuse("job_level", number(stack.getItemLevel()));
            return;
        }
        if (!take(material, ingots, -1)) {
            refuse("missing", name(material));
            return;
        }
        stack.setReinforcement(stack.getReinforcement() + 1);
        player.getInventory().setItem(slot, stack.getBukkitStack());
        done(Sound.BLOCK_ANVIL_USE, (long) config.experience() * ingots);
    }

    /* Orbs */

    private List<Component> describeOrb(HItemStack stack, int amount) {
        String shards = config.shards().get(stack.getItem().getOrbColor());
        List<Component> lines = new ArrayList<>();
        int level = config.mergedLevel(stack.getItemLevel());
        if (level > stack.getItemLevel()) {
            lines.add(text("merge", number(config.merge().orbs()), number(level)).color(MenuStyle.TITLE_COLOR));
            lines.add(text("cost", Component.text(Math.min(amount, config.merge().orbs()) + "/" + config.merge().orbs()), Component.text("Orbs"))
                    .color(amount >= config.merge().orbs() ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR));
            if (shards != null && config.merge().shards() > 0) {
                lines.add(cost(shards, config.merge().shards()));
            }
        }
        lines.add(text("reroll").color(MenuStyle.TITLE_COLOR));
        if (shards != null && config.reroll().shards() > 0) {
            lines.add(cost(shards, config.reroll().shards()));
        }
        return lines;
    }

    private void workOrb(int slot, ItemStack shown, ClickType type) {
        HItemStack stack = current(slot, shown);
        if (stack == null) {
            return;
        }
        boolean merge = type.isLeftClick();
        int level = merge ? config.mergedLevel(stack.getItemLevel()) : stack.getItemLevel();
        int orbs = merge ? config.merge().orbs() : 1;
        int shards = merge ? config.merge().shards() : config.reroll().shards();
        String shard = config.shards().get(stack.getItem().getOrbColor());
        if (merge && level <= stack.getItemLevel()) {
            return;
        }
        HItem result = merge ? stack.getItem() : another(stack.getItem());
        if (result == null || shown.getAmount() < orbs) {
            refuse(result == null ? "no_other" : "too_few", number(orbs));
            return;
        }
        if (shard != null && shards > 0 && !take(shard, shards, slot)) {
            refuse("missing", name(shard));
            return;
        }
        ItemStack left = shown.clone();
        left.setAmount(shown.getAmount() - orbs);
        player.getInventory().setItem(slot, left.getAmount() == 0 ? null : left);
        MenuStyle.give(player, result.createStack(1, level, null, stack.getRarity()).getBukkitStack());
        done(Sound.BLOCK_AMETHYST_BLOCK_CHIME, merge ? config.merge().experience() : config.reroll().experience());
    }

    /** A random other orb of the same color. */
    private HItem another(HItem orb) {
        List<HItem> others = plugin.getLibrary().getItems().stream()
                .filter(item -> item.isOrbItem() && item != orb && item.getOrbColor() == orb.getOrbColor() && !item.getTags().contains("orb.special"))
                .toList();
        return others.isEmpty() ? null : others.get(ThreadLocalRandom.current().nextInt(others.size()));
    }

    /* Shared */

    /** The item in the slot, or null if it is no longer the one that was clicked. */
    private HItemStack current(int slot, ItemStack shown) {
        if (shown.equals(player.getInventory().getItem(slot))) {
            return Hephaestus.getStack(shown.clone());
        }
        refresh();
        return null;
    }

    private Component cost(String item, int amount) {
        int available = count(item, -1);
        return text("cost", Component.text(Math.min(available, amount) + "/" + amount), name(item))
                .color(available >= amount ? MenuStyle.GOOD_COLOR : MenuStyle.BAD_COLOR);
    }

    private Component name(String item) {
        return MenuStyle.message(player, "item." + item.replace(':', '.') + ".name");
    }

    private int count(String id, int except) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        int count = 0;
        for (int slot = 0; slot < contents.length; slot++) {
            if (slot != except && contents[slot] != null && id.equals(HItemUtil.getItemId(contents[slot]))) {
                count += contents[slot].getAmount();
            }
        }
        return count;
    }

    private boolean take(String id, int amount, int except) {
        if (count(id, except) < amount) {
            return false;
        }
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length && amount > 0; slot++) {
            if (slot == except || contents[slot] == null || !id.equals(HItemUtil.getItemId(contents[slot]))) {
                continue;
            }
            int taken = Math.min(amount, contents[slot].getAmount());
            amount -= taken;
            ItemStack left = contents[slot].clone();
            left.setAmount(left.getAmount() - taken);
            player.getInventory().setItem(slot, left.getAmount() == 0 ? null : left);
        }
        return true;
    }

    private void refuse(String key, Component argument) {
        player.sendMessage(text(key, argument).color(MenuStyle.BAD_COLOR));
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
