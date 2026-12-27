package dev.holostats.util;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
public final class CustomItemResolver {

    private final Plugin plugin;
    private final SkinService skinService;
    private final Set<String> warnedKeys = ConcurrentHashMap.newKeySet();

    public CustomItemResolver(Plugin plugin, SkinService skinService) {
        this.plugin = plugin;
        this.skinService = skinService;
    }

    @SuppressWarnings("deprecation")
    public ItemStack resolve(String spec, String fallbackMaterial, int customModelData, boolean enchanted, String skullOwner) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        String trimmed = spec.trim();
        ItemStack stack = null;

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("nexo:")) {
            stack = resolveNexo(trimmed.substring(5));
        } else if (lower.startsWith("itemsadder:")) {
            stack = resolveItemsAdder(trimmed.substring(11));
        } else if (lower.startsWith("craftengine:")) {
            stack = resolveCraftEngine(trimmed.substring(12));
        } else {
            Material mat = Material.matchMaterial(trimmed);
            if (mat == null && fallbackMaterial != null && !fallbackMaterial.isBlank()) {
                mat = Material.matchMaterial(fallbackMaterial.trim());
            }
            if (mat != null && mat.isItem()) {
                stack = new ItemStack(mat);
            }
        }

        if (stack == null) {
            Material fb = fallbackMaterial != null ? Material.matchMaterial(fallbackMaterial.trim()) : null;
            if (fb == null || !fb.isItem()) fb = Material.PAPER;
            warnOnce("unknown:" + trimmed, "Unknown material or custom item '" + trimmed + "', falling back to " + fb.name());
            stack = new ItemStack(fb);
        } else {
            stack = stack.clone();
        }

        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (customModelData > 0) {
                meta.setCustomModelData(customModelData);
            }
            if (enchanted) {
                meta.setEnchantmentGlintOverride(true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
            if (meta instanceof PotionMeta potionMeta && stack.getType() == Material.SPLASH_POTION) {
                try {
                    potionMeta.setBasePotionType(PotionType.HEALING);
                } catch (Throwable ignored) {
                }
            }
            if (meta instanceof SkullMeta skullMeta && skullOwner != null && !skullOwner.isBlank()) {
                skinService.applyToSkullMeta(skullMeta, skullOwner);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack resolveSimple(String spec, Material defaultMat) {
        if (spec == null || spec.isBlank()) return null;
        return resolve(spec, defaultMat != null ? defaultMat.name() : "PAPER", 0, false, null);
    }

    private ItemStack resolveNexo(String id) {
        if (Bukkit.getPluginManager().getPlugin("Nexo") == null) {
            warnOnce("provider:nexo", "Custom item 'nexo:" + id + "' requested, but Nexo plugin is not installed.");
            return null;
        }
        try {
            Class<?> api = Class.forName("com.nexomc.nexo.api.NexoItems");
            Method itemFromId = api.getMethod("itemFromId", String.class);
            Object builder = itemFromId.invoke(null, id);
            if (builder != null) {
                Method build = builder.getClass().getMethod("build");
                Object result = build.invoke(builder);
                if (result instanceof ItemStack is) return is;
            }
            warnOnce("nexo:" + id, "Nexo item ID '" + id + "' was not found.");
        } catch (Throwable t) {
            warnOnce("nexo_err:" + id, "Failed to resolve Nexo item '" + id + "': " + t.getMessage());
        }
        return null;
    }

    private ItemStack resolveItemsAdder(String namespacedId) {
        if (Bukkit.getPluginManager().getPlugin("ItemsAdder") == null) {
            warnOnce("provider:itemsadder", "Custom item 'itemsadder:" + namespacedId + "' requested, but ItemsAdder plugin is not installed.");
            return null;
        }
        try {
            Class<?> customStack = Class.forName("dev.lone.itemsadder.api.CustomStack");
            Method getInstance = customStack.getMethod("getInstance", String.class);
            Object instance = getInstance.invoke(null, namespacedId);
            if (instance != null) {
                Method getItemStack = instance.getClass().getMethod("getItemStack");
                Object result = getItemStack.invoke(instance);
                if (result instanceof ItemStack is) return is;
            }
            warnOnce("ia:" + namespacedId, "ItemsAdder item '" + namespacedId + "' was not found.");
        } catch (Throwable t) {
            warnOnce("ia_err:" + namespacedId, "Failed to resolve ItemsAdder item '" + namespacedId + "': " + t.getMessage());
        }
        return null;
    }

    private ItemStack resolveCraftEngine(String id) {
        if (Bukkit.getPluginManager().getPlugin("CraftEngine") == null) {
            warnOnce("provider:craftengine", "Custom item 'craftengine:" + id + "' requested, but CraftEngine plugin is not installed.");
            return null;
        }
        try {
            Class<?> keyClass = Class.forName("net.momirealms.craftengine.core.util.Key");
            Method of = keyClass.getMethod("of", String.class);
            Object key = of.invoke(null, id.contains(":") ? id : "minecraft:" + id);
            Class<?> itemsApi = Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineItems");
            Method byId = itemsApi.getMethod("byId", keyClass);
            Object customItem = byId.invoke(null, key);
            if (customItem != null) {
                Method buildItemStack = customItem.getClass().getMethod("buildItemStack");
                Object result = buildItemStack.invoke(customItem);
                if (result instanceof ItemStack is) return is;
            }
            warnOnce("ce:" + id, "CraftEngine item '" + id + "' was not found.");
        } catch (Throwable t) {
            warnOnce("ce_err:" + id, "Failed to resolve CraftEngine item '" + id + "': " + t.getMessage());
        }
        return null;
    }

    public static boolean isTextSpriteSpec(String spec) {
        if (spec == null) return false;
        String s = spec.trim();
        return s.contains("<head:") || s.contains("<sprite:") || s.startsWith("<");
    }

    private void warnOnce(String key, String message) {
        if (warnedKeys.add(key)) {
            plugin.getLogger().warning("[CustomItemResolver] " + message);
        }
    }
}
