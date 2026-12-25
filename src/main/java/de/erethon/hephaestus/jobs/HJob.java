package de.erethon.hephaestus.jobs;

import de.erethon.hephaestus.items.HItemUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HJob {

    private final String id;
    private final String description;
    private final Material craftingBlock; // Optional: the block used for crafting in this job, can be bedrock for no specific block
    private final int maxLevel;
    private final Map<String, Object> properties;
    private final Map<String, String> nameTranslations;
    private final Map<String, String> descriptionTranslations;

    public HJob(String id, String description, int maxLevel,
                Map<String, Object> properties, Map<String, String> nameTranslations, Map<String, String> descriptionTranslations, Material craftingBlock) {
        this.id = id;
        this.description = description;
        this.maxLevel = maxLevel;
        this.properties = properties != null ? new HashMap<>(properties) : new HashMap<>();
        this.nameTranslations = nameTranslations != null ? new HashMap<>(nameTranslations) : new HashMap<>();
        this.descriptionTranslations = descriptionTranslations != null ? new HashMap<>(descriptionTranslations) : new HashMap<>();
        this.craftingBlock = craftingBlock != null ? craftingBlock : Material.BEDROCK; // Default to bedrock if not specified
    }

    public String getId() {
        return id;
    }

    public String getDescription() {
        return description;
    }

    public Component getTranslatableName() {
        return Component.translatable("hephaestus.job." + id + ".name");
    }

    public Component getTranslatableDescription() {
        return Component.translatable("hephaestus.job." + id + ".description");
    }

    public int getMaxLevel() {
        return maxLevel;
    }

    public Material getCraftingBlock() {
        return craftingBlock;
    }

    /** Whether this job crafts at a certain block instead of anywhere. */
    public boolean hasCraftingBlock() {
        return craftingBlock != Material.BEDROCK;
    }

    public Object getProperty(String key) {
        return properties.get(key);
    }

    public Map<String, String> getNameTranslations() {
        return new HashMap<>(nameTranslations);
    }

    public Map<String, String> getDescriptionTranslations() {
        return new HashMap<>(descriptionTranslations);
    }

    public void serialize(ConfigurationSection section) {
        section.set("id", id);
        section.set("description", description);
        section.set("maxLevel", maxLevel);
        section.set("block", craftingBlock.getKey().toString());

        if (!properties.isEmpty()) {
            ConfigurationSection propertiesSection = section.createSection("properties");
            for (Map.Entry<String, Object> entry : properties.entrySet()) {
                propertiesSection.set(entry.getKey(), entry.getValue());
            }
        }

        if (!nameTranslations.isEmpty()) {
            ConfigurationSection translationsSection = section.createSection("translations");
            for (Map.Entry<String, String> entry : nameTranslations.entrySet()) {
                translationsSection.set("name." + entry.getKey(), entry.getValue());
            }
        }

        if (!descriptionTranslations.isEmpty()) {
            ConfigurationSection translationsSection = section.createSection("translations");
            for (Map.Entry<String, String> entry : descriptionTranslations.entrySet()) {
                translationsSection.set("description." + entry.getKey(), entry.getValue());
            }
        }
    }

    public static HJob deserialize(ConfigurationSection section) {
        String id = section.getString("id");
        String description = section.getString("description");
        List<String> allowedItems = section.getStringList("allowedItems");
        int maxLevel = section.getInt("maxLevel", 100);
        Material configuredBlock = HItemUtil.materialFromId(section.getString("block", "minecraft:bedrock"));
        Material craftingBlock = configuredBlock != null && configuredBlock.isBlock()
                ? configuredBlock
                : Material.BEDROCK;

        Map<String, Object> properties = new HashMap<>();
        ConfigurationSection propertiesSection = section.getConfigurationSection("properties");
        if (propertiesSection != null) {
            for (String key : propertiesSection.getKeys(false)) {
                properties.put(key, propertiesSection.get(key));
            }
        }

        Map<String, String> nameTranslations = readTranslations(section, "name");
        Map<String, String> descriptionTranslations = readTranslations(section, "description");

        return new HJob(id, description, maxLevel, properties, nameTranslations, descriptionTranslations, craftingBlock);
    }

    /** Reads keys like "name.en", which Bukkit turns into a section "name" with the key "en". */
    static Map<String, String> readTranslations(ConfigurationSection section, String kind) {
        Map<String, String> translations = new HashMap<>();
        ConfigurationSection kindSection = section.getConfigurationSection("translations." + kind);
        if (kindSection != null) {
            for (String locale : kindSection.getKeys(false)) {
                translations.put(locale, kindSection.getString(locale));
            }
        }
        return translations;
    }

    @Override
    public String toString() {
        return "HJob{id='" + id + "'}";
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        HJob hJob = (HJob) obj;
        return id.equals(hJob.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
