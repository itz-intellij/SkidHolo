package dev.holostats.editor;

import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.HoloStatsPlugin;
import dev.holostats.config.ConfigManager;
import dev.holostats.config.YamlStorage;
import dev.holostats.leaderboard.LeaderboardDisplayRenderer;
import dev.holostats.leaderboard.LeaderboardManager;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.preset.HologramSession;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.PresetModel;
import dev.holostats.preset.SceneManager;
import dev.holostats.preset.SessionManager;
import dev.holostats.preset.StationManager;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.Math3D;
import dev.holostats.util.SkinService;
import dev.holostats.util.TextProcessor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class EditorManager implements Listener {
    private final HoloStatsPlugin plugin;
    private final YamlStorage storage;
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final LeaderboardManager leaderboardManager;
    private final LeaderboardDisplayRenderer leaderboardRenderer;
    private final StationManager stationManager;
    private final SceneManager sceneManager;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final SkinService skins;
    private final CustomItemResolver items;
    private final TaskScheduler scheduler;
    private final NamespacedKey grabWandKey;
    private final Map<UUID, EditorSession> sessions = new ConcurrentHashMap<>();
    private final DialogEditorBridge dialogBridge;
    private final boolean dialogSupported;

    public EditorManager(
            HoloStatsPlugin plugin,
            YamlStorage storage,
            ConfigManager config,
            PresetManager presetManager,
            LeaderboardManager leaderboardManager,
            LeaderboardDisplayRenderer leaderboardRenderer,
            StationManager stationManager,
            SceneManager sceneManager,
            PacketDisplayEngine display,
            TextProcessor text,
            SkinService skins,
            CustomItemResolver items,
            TaskScheduler scheduler
    ) {
        this.plugin = plugin;
        this.storage = storage;
        this.config = config;
        this.presetManager = presetManager;
        this.leaderboardManager = leaderboardManager;
        this.leaderboardRenderer = leaderboardRenderer;
        this.stationManager = stationManager;
        this.sceneManager = sceneManager;
        this.display = display;
        this.text = text;
        this.skins = skins;
        this.items = items;
        this.scheduler = scheduler;
        this.grabWandKey = new NamespacedKey(plugin, "editor_grab_wand");

        DialogEditorBridge bridge = null;
        boolean supported = false;
        try {
            Class.forName("io.papermc.paper.dialog.Dialog");
            bridge = new PaperDialogEditor(this);
            supported = true;
        } catch (Throwable ignored) {
        }
        this.dialogBridge = bridge;
        this.dialogSupported = supported;
    }

    public boolean isDialogSupported() { return dialogSupported; }
    public HoloStatsPlugin getPlugin() { return plugin; }
    public YamlStorage getStorage() { return storage; }
    public ConfigManager getConfig() { return config; }
    public PresetManager getPresetManager() { return presetManager; }
    public LeaderboardManager getLeaderboardManager() { return leaderboardManager; }
    public LeaderboardDisplayRenderer getLeaderboardRenderer() { return leaderboardRenderer; }
    public StationManager getStationManager() { return stationManager; }
    public SceneManager getSceneManager() { return sceneManager; }
    public TextProcessor getText() { return text; }

    public EditorSession getOrCreateSession(Player player) {
        return sessions.computeIfAbsent(player.getUniqueId(), id -> new EditorSession(id, player.getName()));
    }

    public EditorSession getSession(UUID uuid) {
        return sessions.get(uuid);
    }

    public void open(Player player, String section, String extraArg) {
        if (!dialogSupported || dialogBridge == null) {
            config.sendMessage(player, "editor-unsupported");
            return;
        }
        if (section == null || section.isBlank()) {
            if (!player.hasPermission("holostats.editor")) {
                config.sendMessage(player, "no-permission");
                return;
            }
            dialogBridge.openHub(player);
            return;
        }
        String sec = section.toLowerCase(Locale.ROOT);
        if (sec.equals("confirm")) {
            confirmGrabWand(player);
            return;
        }
        if (sec.equals("cancel")) {
            cancelGrabWand(player);
            return;
        }
        String perm = sec.equals("restore") ? "holostats.editor" : "holostats.editor." + sec;
        if (!player.hasPermission("holostats.editor") && !player.hasPermission(perm)) {
            config.sendMessage(player, "no-permission");
            return;
        }
        dialogBridge.openSection(player, sec, extraArg);
    }

    public EditorSession.DraftFile openDraftLocked(Player admin, String relativePath) {
        YamlStorage.EditLock conflict = storage.tryAcquireLock(relativePath, admin.getUniqueId(), admin.getName());
        if (conflict != null) {
            config.sendMessage(admin, "editor-locked", "%file%", relativePath, "%holder%", conflict.ownerName());
            return null;
        }
        return getOrCreateSession(admin).getOrLoadDraft(storage, relativePath);
    }

    public void schedulePreviewUpdate(Player player, String presetId) {
        EditorSession session = getOrCreateSession(player);
        session.setPreviewPresetId(presetId);
        if (!session.isPreviewEnabled()) {
            session.destroyPreview();
            return;
        }

        session.setPendingPreviewRefresh(scheduler.runAtEntityLater(player, () -> {
            if (player.isOnline()) {
                refreshPreviewNow(player, presetId);
            }
        }, 5L));
    }

    public void refreshPreviewNow(Player player, String presetId) {
        EditorSession session = getOrCreateSession(player);
        if (!session.isPreviewEnabled()) {
            session.destroyPreview();
            return;
        }
        session.setPreviewPresetId(presetId);
        String relPath = presetManager.getRelativePath(presetId);
        EditorSession.DraftFile draft = session.drafts().get(YamlStorage.normalizeRel(relPath));
        PresetModel.Preset model = draft != null
                ? presetManager.parseDraft(presetId, draft.yaml())
                : presetManager.get(presetId);
        if (model == null) return;

        if (session.getPreviewAnchor() == null) {
            session.setPreviewAnchor(SessionManager.computeFrontAnchor(player, config.getSpawnDistance(), config.getSpawnHeightOffset(), true));
        }

        HologramSession existing = session.getPreviewSession();
        if (existing != null && !existing.isDestroyed()) {
            existing.updateAnchor(session.getPreviewAnchor());
            existing.updatePresetLive(model);
        } else {
            HologramSession preview = new HologramSession(
                    player, player, model, player.getWorld(), session.getPreviewAnchor(),
                    false, true,
                    config, display, text, skins, items, scheduler,
                    null,
                    () -> session.setPreviewSession(null)
            );
            session.setPreviewSession(preview);
            preview.spawn();
        }
    }

    public void movePreviewHere(Player player) {
        EditorSession session = getOrCreateSession(player);
        session.setPreviewAnchor(SessionManager.computeFrontAnchor(player, config.getSpawnDistance(), config.getSpawnHeightOffset(), true));
        if (session.isPreviewEnabled()) {
            refreshPreviewNow(player, session.getPreviewPresetId());
        }
    }

    public void togglePreview(Player player, String presetId) {
        EditorSession session = getOrCreateSession(player);
        session.setPreviewEnabled(!session.isPreviewEnabled());
        if (session.isPreviewEnabled()) {
            refreshPreviewNow(player, presetId != null ? presetId : session.getPreviewPresetId());
        } else {
            session.destroyPreview();
        }
    }

    public void saveAllDrafts(Player player) {
        EditorSession session = getSession(player.getUniqueId());
        if (session == null) return;
        int saved = 0;
        for (EditorSession.DraftFile draft : session.drafts().values()) {
            if (draft.isDirty()) {
                try {
                    draft.save(storage);
                    saved++;
                } catch (IOException e) {
                    plugin.getLogger().warning("Failed saving draft " + draft.relativePath() + ": " + e.getMessage());
                }
            }
        }
        if (saved > 0) {
            plugin.reloadAllConfigs();
            session.setStatusBanner("Saved " + saved + " file(s) with timestamped backup.");
        } else {
            session.setStatusBanner("No unsaved changes.");
        }
    }

    public void closeEditor(Player player) {
        EditorSession session = sessions.remove(player.getUniqueId());
        if (session != null) {
            restoreGrabWandItem(player, session);
            session.destroyPreview();
        }
        storage.releaseAllLocks(player.getUniqueId());
    }

    public void startGrabWand(Player player, String relativeFile, String basePath, boolean localOffsetMode, Runnable reopenDialog) {
        EditorSession session = getOrCreateSession(player);
        EditorSession.DraftFile draft = openDraftLocked(player, relativeFile);
        if (draft == null) return;

        double ox, oy, oz;
        float oyaw;
        if (localOffsetMode) {
            ox = draft.yaml().getDouble(basePath + "/offset/x", 0.0);
            oy = draft.yaml().getDouble(basePath + "/offset/y", 1.2);
            oz = draft.yaml().getDouble(basePath + "/offset/z", 0.0);
            oyaw = (float) draft.yaml().getDouble(basePath + "/yaw-angle", 0.0);
        } else {
            ox = draft.yaml().getDouble(basePath + "/x", player.getLocation().getX());
            oy = draft.yaml().getDouble(basePath + "/y", player.getLocation().getY() + 1.5);
            oz = draft.yaml().getDouble(basePath + "/z", player.getLocation().getZ());
            oyaw = (float) draft.yaml().getDouble(basePath + "/yaw", 0.0);
        }

        int slot = player.getInventory().getHeldItemSlot();
        ItemStack prev = player.getInventory().getItem(slot);
        EditorSession.GrabWandState state = new EditorSession.GrabWandState(
                relativeFile, basePath, localOffsetMode, ox, oy, oz, oyaw,
                prev != null ? prev.clone() : null, slot, reopenDialog
        );
        session.setGrabState(state);

        ItemStack wand = new ItemStack(Material.BLAZE_ROD);
        ItemMeta meta = wand.getItemMeta();
        if (meta != null) {
            meta.displayName(ColorUtil.parseMiniAndLegacy("<#FFAA00><bold>✦ HoloStats Grab Wand</bold></#FFAA00>"));
            meta.lore(List.of(
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Scroll Wheel: <white>Distance (1.2m - 12.0m)</white>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Left-Click: <white>Yaw +15° (Sneak: reset 0°)</white>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Right-Click / Q / /holo editor confirm: <green>Commit</green>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>/holo editor cancel: <red>Revert</red>")
            ));
            meta.setEnchantmentGlintOverride(true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(grabWandKey, PersistentDataType.BYTE, (byte) 1);
            wand.setItemMeta(meta);
        }
        player.getInventory().setItem(slot, wand);
        if (localOffsetMode) {
            session.setPreviewEnabled(true);
            refreshPreviewNow(player, session.getPreviewPresetId());
        }
    }

    public void confirmGrabWand(Player player) {
        EditorSession session = getSession(player.getUniqueId());
        if (session == null || session.getGrabState() == null) return;
        EditorSession.GrabWandState st = session.getGrabState();
        EditorSession.DraftFile draft = session.getOrLoadDraft(storage, st.relativeFile);

        double finalX = st.localOffsetMode ? draft.yaml().getDouble(st.basePath + "/offset/x") : draft.yaml().getDouble(st.basePath + "/x");
        double finalY = st.localOffsetMode ? draft.yaml().getDouble(st.basePath + "/offset/y") : draft.yaml().getDouble(st.basePath + "/y");
        double finalZ = st.localOffsetMode ? draft.yaml().getDouble(st.basePath + "/offset/z") : draft.yaml().getDouble(st.basePath + "/z");
        float finalYaw = st.currentYaw;

        writeGrabCoords(draft, st, st.origX, st.origY, st.origZ, st.origYaw);
        draft.recordSnapshotBeforeEdit();
        writeGrabCoords(draft, st, finalX, finalY, finalZ, finalYaw);

        restoreGrabWandItem(player, session);
        session.setGrabState(null);
        config.playSound(player, "button-click");
        if (st.reopenDialog != null) {
            st.reopenDialog.run();
        }
    }

    public void cancelGrabWand(Player player) {
        EditorSession session = getSession(player.getUniqueId());
        if (session == null || session.getGrabState() == null) return;
        EditorSession.GrabWandState st = session.getGrabState();
        EditorSession.DraftFile draft = session.getOrLoadDraft(storage, st.relativeFile);
        writeGrabCoords(draft, st, st.origX, st.origY, st.origZ, st.origYaw);
        if (st.localOffsetMode) {
            refreshPreviewNow(player, session.getPreviewPresetId());
        }
        restoreGrabWandItem(player, session);
        session.setGrabState(null);
        config.playSound(player, "close");
        if (st.reopenDialog != null) {
            st.reopenDialog.run();
        }
    }

    private void restoreGrabWandItem(Player player, EditorSession session) {
        EditorSession.GrabWandState st = session.getGrabState();
        if (st == null) return;
        if (player.isOnline()) {
            player.getInventory().setItem(st.savedSlot, st.savedHandItem);
        }
    }

    private void writeGrabCoords(EditorSession.DraftFile draft, EditorSession.GrabWandState st,
                                 double x, double y, double z, float yaw) {
        double rx = Math.round(x * 100.0) / 100.0;
        double ry = Math.round(y * 100.0) / 100.0;
        double rz = Math.round(z * 100.0) / 100.0;
        float ryaw = Math.round(yaw * 10.0f) / 10.0f;
        if (st.localOffsetMode) {
            draft.yaml().set(st.basePath + "/offset/x", rx);
            draft.yaml().set(st.basePath + "/offset/y", ry);
            draft.yaml().set(st.basePath + "/offset/z", rz);
            draft.yaml().set(st.basePath + "/yaw-angle", ryaw);
        } else {
            draft.yaml().set(st.basePath + "/x", rx);
            draft.yaml().set(st.basePath + "/y", ry);
            draft.yaml().set(st.basePath + "/z", rz);
            draft.yaml().set(st.basePath + "/yaw", ryaw);
        }
    }

    public void tick(int deltaTicks) {
        for (EditorSession session : sessions.values()) {
            Player p = plugin.getServer().getPlayer(session.adminId());
            if (p == null || !p.isOnline()) continue;
            if (session.getPreviewSession() != null && !session.getPreviewSession().isDestroyed()) {
                session.getPreviewSession().tick(deltaTicks);
            }
            EditorSession.GrabWandState grab = session.getGrabState();
            if (grab != null) {
                tickGrabWand(p, session, grab);
            }
        }
    }

    private void tickGrabWand(Player p, EditorSession session, EditorSession.GrabWandState grab) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Vector aimPt = eye.toVector().add(dir.clone().multiply(grab.distance));

        Particle.DustOptions beam = new Particle.DustOptions(Color.fromRGB(255, 170, 0), 0.7f);
        int steps = Math.max(6, (int) (grab.distance * 4));
        for (int i = 2; i <= steps; i++) {
            double t = (double) i / steps;
            Vector pt = eye.toVector().add(dir.clone().multiply(grab.distance * t));
            p.spawnParticle(Particle.DUST, pt.getX(), pt.getY(), pt.getZ(), 1, 0, 0, 0, 0, beam);
        }

        EditorSession.DraftFile draft = session.getOrLoadDraft(storage, grab.relativeFile);
        if (grab.localOffsetMode && session.getPreviewAnchor() != null) {
            Math3D.Frame anchor = session.getPreviewAnchor();
            Vector rel = new Vector(aimPt.getX() - anchor.origin().x, aimPt.getY() - anchor.origin().y, aimPt.getZ() - anchor.origin().z);
            double lx = rel.dot(anchor.right()) / anchor.scale();
            double ly = rel.dot(anchor.up()) / anchor.scale();
            double lz = rel.dot(anchor.forward()) / anchor.scale();
            writeGrabCoords(draft, grab, lx, ly, lz, grab.currentYaw);
            refreshPreviewNow(p, session.getPreviewPresetId());
            p.sendActionBar(ColorUtil.parseMiniAndLegacy(String.format(Locale.US,
                    "<#FFAA00>Grab</#FFAA00> <#FFFFFF>(%.2f, %.2f, %.2f) Yaw %.0f°</#FFFFFF> <#AAAAAA>| Scroll: Dist %.1fm | R-Click/Q: Commit</#AAAAAA>",
                    lx, ly, lz, grab.currentYaw, grab.distance)));
        } else {
            writeGrabCoords(draft, grab, aimPt.getX(), aimPt.getY(), aimPt.getZ(), grab.currentYaw);
            p.sendActionBar(ColorUtil.parseMiniAndLegacy(String.format(Locale.US,
                    "<#FFAA00>Grab</#FFAA00> <#FFFFFF>(%.2f, %.2f, %.2f) Yaw %.0f°</#FFFFFF> <#AAAAAA>| Scroll: Dist %.1fm | R-Click/Q: Commit</#AAAAAA>",
                    aimPt.getX(), aimPt.getY(), aimPt.getZ(), grab.currentYaw, grab.distance)));
        }
    }

    private boolean isGrabWand(ItemStack item) {
        return item != null && item.getType() == Material.BLAZE_ROD && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(grabWandKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onGrabScroll(PlayerItemHeldEvent event) {
        Player p = event.getPlayer();
        EditorSession session = getSession(p.getUniqueId());
        if (session == null || session.getGrabState() == null) return;
        event.setCancelled(true);
        int diff = event.getNewSlot() - event.getPreviousSlot();
        if (diff > 4) diff -= 9;
        if (diff < -4) diff += 9;
        EditorSession.GrabWandState st = session.getGrabState();
        st.distance = Math.max(1.2, Math.min(12.0, st.distance + (diff > 0 ? -0.35 : 0.35)));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onGrabClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        EditorSession session = getSession(p.getUniqueId());
        if (session == null || session.getGrabState() == null) return;
        if (!isGrabWand(p.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);
        Action act = event.getAction();
        if (act == Action.LEFT_CLICK_AIR || act == Action.LEFT_CLICK_BLOCK) {
            EditorSession.GrabWandState st = session.getGrabState();
            st.currentYaw = p.isSneaking() ? 0.0f : Math3D.normalizeYaw(st.currentYaw + 15.0f);
            config.playSound(p, "hover");
        } else if (act == Action.RIGHT_CLICK_AIR || act == Action.RIGHT_CLICK_BLOCK) {
            confirmGrabWand(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onGrabDrop(PlayerDropItemEvent event) {
        Player p = event.getPlayer();
        EditorSession session = getSession(p.getUniqueId());
        if (session == null || session.getGrabState() == null) return;
        if (!isGrabWand(event.getItemDrop().getItemStack())) return;
        event.setCancelled(true);
        confirmGrabWand(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        closeEditor(event.getPlayer());
    }

    public void shutdown() {
        for (UUID id : List.copyOf(sessions.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                closeEditor(p);
            } else {
                EditorSession s = sessions.remove(id);
                if (s != null) s.destroyPreview();
                storage.releaseAllLocks(id);
            }
        }
    }
}
