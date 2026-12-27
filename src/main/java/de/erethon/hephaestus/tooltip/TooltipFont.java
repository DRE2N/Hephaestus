package de.erethon.hephaestus.tooltip;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.key.Key;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A font of the item tooltips with its letter widths. Both come from tools/tooltip_art.py. */
enum TooltipFont {
    TITLE("item_title"), CAPS("item_caps"), BODY("item_body");

    private static final double UNKNOWN_WIDTH = 6;

    private final Key key;
    private final Map<Character, Double> widths = new HashMap<>();

    TooltipFont(String name) {
        key = Key.key("hephaestus", name);
        try (InputStream input = TooltipFont.class.getResourceAsStream("/tooltip-widths.json")) {
            if (input == null) {
                throw new IOException("Missing bundled tooltip-widths.json");
            }
            JsonObject letters = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject(name);
            letters.entrySet().forEach(entry -> widths.put(entry.getKey().charAt(0), entry.getValue().getAsDouble()));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    Key key() {
        return key;
    }

    double width(String text) {
        double width = 0;
        for (int index = 0; index < text.length(); index++) {
            width += widths.getOrDefault(text.charAt(index), UNKNOWN_WIDTH);
        }
        return width;
    }

    List<String> wrap(String text, double limit) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.strip().split("\\R")) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.strip().split("\\s+")) {
                if (!line.isEmpty() && width(line + " " + word) > limit) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                line.append(line.isEmpty() ? "" : " ").append(word);
            }
            lines.add(line.toString());
        }
        return lines;
    }
}
