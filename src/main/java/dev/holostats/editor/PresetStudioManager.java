package dev.holostats.editor;

import dev.holostats.config.ConfigManager;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.PresetModel;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.Math3D;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PresetStudioManager implements Listener {

    private static final class StudioState {
        final String presetId;
        final String relativePath;
        final List<String> elementIds;
        int selectedIndex;
        final String preStudioYaml;
        final ItemStack[] savedContents;
        final ItemStack[] savedArmor;
        final ItemStack savedOffhand;
        final int savedHeldSlot;

        StudioState(String presetId, String relativePath, List<String> elementIds, int selectedIndex,
                    String preStudioYaml, Player player) {
            this.presetId = presetId;
            this.relativePath = relativePath;
            this.elementIds = elementIds;
            this.selectedIndex = selectedIndex;
            this.preStudioYaml = preStudioYaml;
            this.savedContents = cloneArray(player.getInventory().getStorageContents());
            this.savedArmor = cloneArray(player.getInventory().getArmorContents());
            ItemStack off = player.getInventory().getItemInOffHand();
            this.savedOffhand = off != null ? off.clone() : null;
            this.savedHeldSlot = player.getInventory().getHeldItemSlot();
        }

        String currentElementId() {
            return elementIds.get(Math.floorMod(selectedIndex, elementIds.size()));
        }

        private static ItemStack[] cloneArray(ItemStack[] src) {
            ItemStack[] out = new ItemStack[src.length];
            for (int i = 0; i < src.length; i++) {
                out[i] = src[i] != null ? src[i].clone() : null;
            }
            return out;
        }
    }

    private final Plugin plugin;
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final EditorManager editorManager;
    private final NamespacedKey studioSlotKey;
    private final Map<UUID, StudioState> activeStudios = new ConcurrentHashMap<>();

    public PresetStudioManager(Plugin plugin, ConfigManager config, PresetManager presetManager, EditorManager editorManager) {
        this.plugin = plugin;
        this.config = config;
        this.presetManager = presetManager;
        this.editorManager = editorManager;
        this.studioSlotKey = new NamespacedKey(plugin, "studio_slot");
    }

    public boolean isInStudio(UUID uuid) {
        return activeStudios.containsKey(uuid);
    }

    public boolean startStudio(Player player, String presetId, String initialElement) {
        if (isInStudio(player.getUniqueId())) {
            discardStudio(player);
        }
        String pid = (presetId == null || presetId.isBlank()) ? config.getDefaultPreset() : presetId.toLowerCase(Locale.ROOT);
        PresetModel.Preset preset = presetManager.get(pid);
        if (preset == null) {
            config.sendMessage(player, "preset-not-found", "%preset%", pid);
            return false;
        }

        String relPath = presetManager.getRelativePath(pid);
        EditorSession.DraftFile draft = editorManager.openDraftLocked(player, relPath);
        if (draft == null) return false;

        ConfigurationSection elSec = draft.yaml().getConfigurationSection("elements");
        List<String> ids = elSec != null ? new ArrayList<>(elSec.getKeys(false)) : List.of();
        if (ids.isEmpty()) {
            config.sendMessage(player, "studio-empty", "%preset%", pid);
            return false;
        }

        int selIdx = 0;
        if (initialElement != null && !initialElement.isBlank()) {
            for (int i = 0; i < ids.size(); i++) {
                if (ids.get(i).equalsIgnoreCase(initialElement)) {
                    selIdx = i;
                    break;
                }
            }
        }

        StudioState state = new StudioState(pid, relPath, ids, selIdx, draft.yaml().saveToString(), player);
        activeStudios.put(player.getUniqueId(), state);

        player.getInventory().clear();
        equipStudioHotbar(player, state);
        player.getInventory().setHeldItemSlot(0);

        EditorSession ed = editorManager.getOrCreateSession(player);
        ed.setPreviewEnabled(true);
        editorManager.movePreviewHere(player);
        editorManager.refreshPreviewNow(player, pid);

        config.sendMessage(player, "studio-started", "%preset%", pid, "%element%", state.currentElementId());
        sendStudioHud(player, state, draft);
        return true;
    }

    private void equipStudioHotbar(Player player, StudioState state) {
        player.getInventory().setItem(0, makeTool(1, Material.COMPASS, "<#FFAA00><bold>1. Switch Element</bold></#FFAA00>",
                "<#AAAAAA>L: Previous | R: Next (" + state.currentElementId() + ")"));
        player.getInventory().setItem(1, makeTool(2, Material.RED_DYE, "<#FF5555><bold>2. Move X</bold></#FF5555>",
                "<#AAAAAA>L: -0.05 | R: +0.05 (Sneak: x5)"));
        player.getInventory().setItem(2, makeTool(3, Material.LIME_DYE, "<#55FF55><bold>3. Move Y</bold></#55FF55>",
                "<#AAAAAA>L: -0.05 | R: +0.05 (Sneak: x5)"));
        player.getInventory().setItem(3, makeTool(4, Material.LIGHT_BLUE_DYE, "<#55FFFF><bold>4. Move Z</bold></#55FFFF>",
                "<#AAAAAA>L: -0.05 | R: +0.05 (Sneak: x5)"));
        player.getInventory().setItem(4, makeTool(5, Material.CLOCK, "<#FFFF55><bold>5. Rotate Yaw</bold></#FFFF55>",
                "<#AAAAAA>L: -15° | R: +15° (Sneak: Reset 0°)"));
        player.getInventory().setItem(5, makeTool(6, Material.SPYGLASS, "<#FF55FF><bold>6. Scale</bold></#FF55FF>",
                "<#AAAAAA>L: Shrink | R: Grow (Sneak: Reset 1.0)"));
        player.getInventory().setItem(6, makeTool(7, Material.ENDER_PEARL, "<#55FFFF><bold>7. Re-Anchor Here</bold></#55FFFF>",
                "<#AAAAAA>Right-Click: Move preview to your position"));
        player.getInventory().setItem(7, makeTool(8, Material.BARRIER, "<#FF5555><bold>8. Discard</bold></#FF5555>",
                "<#AAAAAA>Click: Revert all studio changes"));
        player.getInventory().setItem(8, makeTool(9, Material.EMERALD, "<#55FF55><bold>9. Save (or Q)</bold></#55FF55>",
                "<#AAAAAA>Click or Drop (Q): Commit as 1 undo step"));
    }

    private ItemStack makeTool(int slotNum, Material mat, String name, String loreLine) {
        ItemStack is = new ItemStack(mat);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            meta.displayName(ColorUtil.parseMiniAndLegacy(name));
            meta.lore(List.of(ColorUtil.parseMiniAndLegacy(loreLine)));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(studioSlotKey, PersistentDataType.INTEGER, slotNum);
            is.setItemMeta(meta);
        }
        return is;
    }

    private int getToolSlot(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return -1;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(studioSlotKey, PersistentDataType.INTEGER);
        return v != null ? v : -1;
    }

    public void saveStudio(Player player) {
        StudioState state = activeStudios.remove(player.getUniqueId());
        if (state == null) return;

        EditorSession session = editorManager.getOrCreateSession(player);
        EditorSession.DraftFile draft = session.getOrLoadDraft(editorManager.getStorage(), state.relativePath);
        String finalYaml = draft.yaml().saveToString();

        if (!finalYaml.equals(state.preStudioYaml)) {
            try {

                var pre = editorManager.getStorage().parseFromString(state.preStudioYaml);
                copyAllValues(pre, draft.yaml());
                draft.recordSnapshotBeforeEdit();
                var fin = editorManager.getStorage().parseFromString(finalYaml);
                copyAllValues(fin, draft.yaml());
            } catch (Exception ignored) {
            }
        }

        restoreInventory(player, state);
        config.playSound(player, "button-click");
        config.sendMessage(player, "studio-saved");
    }

    public void discardStudio(Player player) {
        StudioState state = activeStudios.remove(player.getUniqueId());
        if (state == null) return;

        EditorSession session = editorManager.getSession(player.getUniqueId());
        if (session != null) {
            EditorSession.DraftFile draft = session.drafts().get(state.relativePath);
            if (draft != null) {
                try {
                    var pre = editorManager.getStorage().parseFromString(state.preStudioYaml);
                    copyAllValues(pre, draft.yaml());
                } catch (Exception ignored) {
                }
            }
            editorManager.refreshPreviewNow(player, state.presetId);
        }
        restoreInventory(player, state);
        config.playSound(player, "close");
        config.sendMessage(player, "studio-discarded");
    }

    private static void copyAllValues(org.bukkit.configuration.file.YamlConfiguration src,
                                      org.bukkit.configuration.file.YamlConfiguration dst) {
        for (String key : List.copyOf(dst.getKeys(false))) {
            dst.set(key, null);
        }
        for (String key : src.getKeys(true)) {
            if (!src.isConfigurationSection(key)) {
                dst.set(key, src.get(key));
            }
        }
    }

    private void restoreInventory(Player player, StudioState state) {
        if (!player.isOnline()) return;
        player.getInventory().clear();
        player.getInventory().setStorageContents(state.savedContents);
        player.getInventory().setArmorContents(state.savedArmor);
        player.getInventory().setItemInOffHand(state.savedOffhand);
        player.getInventory().setHeldItemSlot(state.savedHeldSlot);
    }

    private void sendStudioHud(Player player, StudioState state, EditorSession.DraftFile draft) {
        String el = state.currentElementId();
        String base = "elements/" + el;
        double x = draft.yaml().getDouble(base + "/offset/x", 0.0);
        double y = draft.yaml().getDouble(base + "/offset/y", 0.0);
        double z = draft.yaml().getDouble(base + "/offset/z", 0.0);
        double yaw = draft.yaml().getDouble(base + "/yaw-angle", 0.0);
        double scale = draft.yaml().getDouble(base + "/scale", 1.0);
        player.sendActionBar(ColorUtil.parseMiniAndLegacy(String.format(Locale.US,
                "<#FFAA00>Studio [%s]</#FFAA00> <white>%s</white> <#777777>»</#777777> <#55FFFF>X:%.2f</#55FFFF> <#55FF55>Y:%.2f</#55FF55> <#FFFF55>Z:%.2f</#FFFF55> <#AAAAAA>Yaw:%.0f° Sc:%.2f</#AAAAAA>",
                state.presetId, el, x, y, z, yaw, scale)));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStudioInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        StudioState state = activeStudios.get(player.getUniqueId());
        if (state == null) return;

        int slot = getToolSlot(player.getInventory().getItemInMainHand());
        if (slot < 1) return;

        Action act = event.getAction();
        boolean isRight = act == Action.RIGHT_CLICK_AIR || act == Action.RIGHT_CLICK_BLOCK;
        boolean isLeft = act == Action.LEFT_CLICK_AIR || act == Action.LEFT_CLICK_BLOCK;
        if (!isRight && !isLeft) return;

        event.setCancelled(true);

        if (slot == 8) {
            discardStudio(player);
            return;
        }
        if (slot == 9) {
            saveStudio(player);
            return;
        }
        if (slot == 7) {
            editorManager.movePreviewHere(player);
            config.playSound(player, "button-click");
            return;
        }

        EditorSession session = editorManager.getOrCreateSession(player);
        EditorSession.DraftFile draft = session.getOrLoadDraft(editorManager.getStorage(), state.relativePath);
        String el = state.currentElementId();
        String base = "elements/" + el;
        double step = player.isSneaking() ? 0.25 : 0.05;
        double sign = isRight ? 1.0 : -1.0;

        switch (slot) {
            case 1 -> {
                state.selectedIndex = Math.floorMod(state.selectedIndex + (isRight ? 1 : -1), state.elementIds.size());
                equipStudioHotbar(player, state);
                config.playSound(player, "hover");
            }
            case 2 -> {
                double v = round2(draft.yaml().getDouble(base + "/offset/x", 0.0) + sign * step);
                draft.yaml().set(base + "/offset/x", v);
                config.playSound(player, "select-category");
            }
            case 3 -> {
                double v = round2(draft.yaml().getDouble(base + "/offset/y", 0.0) + sign * step);
                draft.yaml().set(base + "/offset/y", v);
                config.playSound(player, "select-category");
            }
            case 4 -> {
                double v = round2(draft.yaml().getDouble(base + "/offset/z", 0.0) + sign * step);
                draft.yaml().set(base + "/offset/z", v);
                config.playSound(player, "select-category");
            }
            case 5 -> {
                float yaw = player.isSneaking() ? 0.0f
                        : Math3D.normalizeYaw((float) draft.yaml().getDouble(base + "/yaw-angle", 0.0) + (isRight ? 15.0f : -15.0f));
                draft.yaml().set(base + "/yaw-angle", yaw);
                config.playSound(player, "select-category");
            }
            case 6 -> {
                double sc = player.isSneaking() ? 1.0
                        : Math.max(0.15, Math.min(4.0, round2(draft.yaml().getDouble(base + "/scale", 1.0) + sign * 0.05)));
                draft.yaml().set(base + "/scale", sc);
                config.playSound(player, "select-category");
            }
            default -> {}
        }

        editorManager.refreshPreviewNow(player, state.presetId);
        sendStudioHud(player, state, draft);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStudioDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        StudioState state = activeStudios.get(player.getUniqueId());
        if (state == null) return;
        event.setCancelled(true);

        int toolSlot = getToolSlot(event.getItemDrop().getItemStack());
        if (toolSlot == 9) {
            saveStudio(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStudioInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && isInStudio(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (isInStudio(event.getPlayer().getUniqueId())) {
            discardStudio(event.getPlayer());
        }
    }

    public void shutdown() {
        for (UUID id : List.copyOf(activeStudios.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                discardStudio(p);
            } else {
                activeStudios.remove(id);
            }
        }
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}
