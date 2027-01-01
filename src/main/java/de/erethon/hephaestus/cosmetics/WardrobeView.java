package de.erethon.hephaestus.cosmetics;

import de.erethon.hephaestus.Hephaestus;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTemplate;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.List;

import static de.erethon.hephaestus.cosmetics.CosmeticWardrobe.message;
import static de.erethon.hephaestus.cosmetics.CosmeticWardrobe.readable;

final class WardrobeView {

    private static final int PAGE_SIZE = 5;

    private final CosmeticWardrobe wardrobe;
    private final Rhea rhea;
    private final RheaTemplate template;

    WardrobeView(Hephaestus plugin, CosmeticWardrobe wardrobe) {
        this.wardrobe = wardrobe;
        rhea = new Rhea(plugin);
        template = RheaTemplate.read(plugin, "rhea/templates/wardrobe.json");
    }

    void show(Player player, CosmeticWardrobe.Type type, int requestedPage) throws IOException {
        boolean titles = type == CosmeticWardrobe.Type.TITLE;
        List<CosmeticWardrobe.Entry> entries = wardrobe.entries(player, type);
        int pageCount = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
        Component title = message(player, titles ? "titles" : "title");
        var dialog = rhea.dialog(template, title, message(player, "close"))
                .slot("heading", title)
                .slot("equipped", message(player, titles ? entries.isEmpty() ? "titles_empty" : "titles_choose"
                        : entries.isEmpty() ? "empty_compatible" : "choose"))
                .slot("reset", message(player, titles ? "titles_reset" : "reset_button"))
                .slot("page", Component.text((page + 1) + " / " + pageCount))
                .action("nav:reset", clicked -> run(clicked, () -> {
                    wardrobe.reset(clicked, type);
                    show(clicked, type, page);
                }));

        for (int row = 0; row < PAGE_SIZE && page * PAGE_SIZE + row < entries.size(); row++) {
            CosmeticWardrobe.Entry entry = entries.get(page * PAGE_SIZE + row);
            dialog.slot("appearance_" + row, readable(player, Component.translatable(entry.definition().nameKey())))
                    .slot("status_" + row, status(player, entry))
                    .action("preview:" + row, clicked -> run(clicked, () -> wardrobe.preview(clicked, entry.definition().id(), page)));
        }
        if (page > 0) {
            dialog.slot("prev", message(player, "previous"))
                    .action("nav:prev", clicked -> run(clicked, () -> show(clicked, type, page - 1)));
        }
        if (page + 1 < pageCount) {
            dialog.slot("next", message(player, "next"))
                    .action("nav:next", clicked -> run(clicked, () -> show(clicked, type, page + 1)));
        }
        dialog.route(titles ? "titles" : "wardrobe", clicked -> run(clicked, () -> show(clicked, type, page))).show(player);
    }

    private static Component status(Player player, CosmeticWardrobe.Entry entry) {
        CosmeticDefinition definition = entry.definition();
        if (entry.unlocked()) {
            return message(player, entry.equipped() ? "active_label" : "preview_button");
        }
        if (definition.price() > 0) {
            return message(player, "price_label", Component.text(definition.price()));
        }
        return definition.marks() > 0 ? message(player, "marks_label", Component.text(definition.marks())) : message(player, "locked_label");
    }

    private void run(Player player, ViewAction action) {
        if (player.isOnline()) {
            try {
                action.run();
            } catch (IOException exception) {
                wardrobe.reportFailure(player, exception);
            }
        }
    }

    @FunctionalInterface
    private interface ViewAction {
        void run() throws IOException;
    }
}
