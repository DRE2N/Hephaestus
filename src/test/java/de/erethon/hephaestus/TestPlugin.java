package de.erethon.hephaestus;

import de.erethon.hephaestus.blocks.HBlockLibrary;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemLibrary;
import de.erethon.hephaestus.refining.Refining;
import de.erethon.hephaestus.translations.TranslationManager;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.bukkit.craftbukkit.CraftRegistry;
import org.bukkit.plugin.java.JavaPlugin;
import sun.misc.Unsafe;

import java.io.File;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/** Enough of the plugin and the server to work with items, as the plugin class only starts inside a server. */
public final class TestPlugin {

    private static boolean started;
    private static Translator source;

    private TestPlugin() {
    }

    /** Replaces {@link Hephaestus#INSTANCE} with one that has no items yet. */
    public static Hephaestus create() throws Exception {
        if (!started) {
            started = true;
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            // Servers fill in the default components of all items while they load their data packs
            BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                    .forEach(DataComponentInitializers.PendingComponents::apply);
            CraftRegistry.setMinecraftRegistry(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        }
        Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Hephaestus plugin = (Hephaestus) ((Unsafe) unsafe.get(null)).allocateInstance(Hephaestus.class);
        Hephaestus.INSTANCE = plugin;
        Field logger = JavaPlugin.class.getDeclaredField("logger");
        logger.setAccessible(true);
        logger.set(plugin, Logger.getLogger("Hephaestus test"));
        set(plugin, "blockLibrary", new HBlockLibrary());
        set(plugin, "itemLibrary", new HItemLibrary(new File("none"), new File("none")));
        set(plugin, "refining", new Refining(plugin));
        TranslationManager translations = new TranslationManager(plugin);
        set(plugin, "translationManager", translations);
        if (source != null) {
            // Sources with the same name replace nothing
            GlobalTranslator.translator().removeSource(source);
        }
        source = translations.getTranslationRegistry();
        GlobalTranslator.translator().addSource(source);
        return plugin;
    }

    public static void items(Hephaestus plugin, HItem... items) throws Exception {
        Map<Identifier, HItem> byKey = new HashMap<>();
        for (HItem item : items) {
            byKey.put(item.getKey(), item);
        }
        set(plugin.getLibrary(), "items", byKey);
    }

    public static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
