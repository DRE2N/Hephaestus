package de.erethon.hephaestus.cosmetics;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What an account owns and its characters wear. Never changes, so any thread can read it.
 *
 * @param owned where the account got each cosmetic from, by its ID
 * @param worn  the cosmetic in each slot, by character
 */
record CosmeticData(Map<String, Set<String>> owned, Map<UUID, Map<String, String>> worn) {

    static final CosmeticData EMPTY = new CosmeticData(Map.of(), Map.of());

    Set<String> sources(String cosmeticId) {
        return owned.getOrDefault(cosmeticId, Set.of());
    }

    boolean owns(CosmeticDefinition definition) {
        return definition.free() || owned.containsKey(definition.id());
    }

    String worn(UUID character, String slot) {
        return worn.getOrDefault(character, Map.of()).get(slot);
    }

    CosmeticData with(String cosmeticId, String source, boolean has) {
        Map<String, Set<String>> changed = new HashMap<>(owned);
        Set<String> sources = new HashSet<>(sources(cosmeticId));
        if (has) {
            sources.add(source);
        } else {
            sources.remove(source);
        }
        if (sources.isEmpty()) {
            changed.remove(cosmeticId);
        } else {
            changed.put(cosmeticId, sources);
        }
        return new CosmeticData(changed, worn);
    }

    /** @param cosmeticId null for nothing */
    CosmeticData wearing(UUID character, String slot, String cosmeticId) {
        Map<UUID, Map<String, String>> changed = new HashMap<>(worn);
        Map<String, String> slots = new HashMap<>(worn.getOrDefault(character, Map.of()));
        if (cosmeticId == null) {
            slots.remove(slot);
        } else {
            slots.put(slot, cosmeticId);
        }
        changed.put(character, slots);
        return new CosmeticData(owned, changed);
    }
}
