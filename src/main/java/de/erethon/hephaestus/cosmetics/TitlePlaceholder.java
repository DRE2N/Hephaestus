package de.erethon.hephaestus.cosmetics;

import de.erethon.aergia.placeholder.ChatPlaceholder;
import de.erethon.aergia.placeholder.ChatPlaceholders;
import net.kyori.adventure.text.Component;

/** {@code <player-title>} in the chat of Aergia. Only loaded if Aergia is there. */
final class TitlePlaceholder {

    private static final String NAME = "player-title";

    private TitlePlaceholder() {
    }

    static void register(CosmeticWardrobe wardrobe) {
        ChatPlaceholders.register(ChatPlaceholder.builder().placeholder(NAME).baseBuilder((sender, recipient, argument) -> {
            Component title = wardrobe.title(sender.getUniqueId());
            return title == null ? Component.empty() : title.append(Component.space());
        }).sameForEveryRecipient(true).build());
    }

    static void unregister() {
        ChatPlaceholders.unregister(NAME);
    }
}
