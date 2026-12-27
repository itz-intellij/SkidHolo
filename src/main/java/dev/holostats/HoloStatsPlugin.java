package dev.holostats;
import com.github.retrooper.packetevents.PacketEvents;
import dev.holostats.command.AdminCommand;
import dev.holostats.command.LeaderboardCommand;
import dev.holostats.command.StatsCommand;
import dev.holostats.config.ConfigManager;
import dev.holostats.config.YamlStorage;
import dev.holostats.editor.EditorManager;
import dev.holostats.editor.PresetStudioManager;
import dev.holostats.leaderboard.LaserWandManager;
import dev.holostats.leaderboard.LeaderboardDisplayRenderer;
import dev.holostats.leaderboard.LeaderboardManager;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.packet.PacketInputListener;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.SceneManager;
import dev.holostats.preset.SessionManager;
import dev.holostats.preset.StationManager;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.SkinService;
import dev.holostats.util.TextProcessor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.List;
public final class HoloStatsPlugin extends JavaPlugin implements Listener {
    private TaskScheduler scheduler;
    private YamlStorage storage;
    private ConfigManager configManager;
    private SkinService skinService;
    private CustomItemResolver itemResolver;
    private TextProcessor textProcessor;
    private PacketDisplayEngine displayEngine;
    private PacketInputListener inputListener;
    private PresetManager presetManager;
    private SessionManager sessionManager;
    private StationManager stationManager;
    private SceneManager sceneManager;
    private LeaderboardManager leaderboardManager;
    private LeaderboardDisplayRenderer leaderboardRenderer;
    private LaserWandManager laserWandManager;
    private EditorManager editorManager;
    private PresetStudioManager presetStudioManager;
    private TaskScheduler.CancellableHandle mainTickTask;
    private TaskScheduler.CancellableHandle boardValuesSaveTask;
    @Override
    public void onEnable() {
        this.scheduler = new TaskScheduler(this);
        this.storage = new YamlStorage(this);
        this.configManager = new ConfigManager(this, storage);
        this.configManager.reload();
        this.skinService = new SkinService(scheduler);
        this.skinService.prewarmBuiltInMobHeads();
        this.itemResolver = new CustomItemResolver(this, skinService);
        this.textProcessor = new TextProcessor(configManager, skinService);
        this.displayEngine = new PacketDisplayEngine(configManager);
        this.presetManager = new PresetManager(this, storage);
        this.presetManager.reload();
        this.sessionManager = new SessionManager(
                configManager, presetManager, displayEngine, textProcessor, skinService, itemResolver, scheduler);
        this.stationManager = new StationManager(
                this, storage, configManager, presetManager, displayEngine, textProcessor, skinService, itemResolver, scheduler);
        this.stationManager.reload();
        this.sceneManager = new SceneManager(
                this, storage, configManager, presetManager, displayEngine, textProcessor, skinService, itemResolver, scheduler);
        this.sceneManager.reload();

        this.leaderboardManager = new LeaderboardManager(this, storage, textProcessor, scheduler);
        this.leaderboardManager.reload();
        this.leaderboardRenderer = new LeaderboardDisplayRenderer(
                configManager, leaderboardManager, displayEngine, textProcessor, itemResolver, sessionManager);
        this.laserWandManager = new LaserWandManager(this, configManager, leaderboardManager, leaderboardRenderer);

        this.editorManager = new EditorManager(
                this, storage, configManager, presetManager, leaderboardManager, leaderboardRenderer,
                stationManager, sceneManager, displayEngine, textProcessor, skinService, itemResolver, scheduler);
        this.presetStudioManager = new PresetStudioManager(this, configManager, presetManager, editorManager);

        this.inputListener = new PacketInputListener(scheduler, this::routeHologramClick);
        PacketEvents.getAPI().getEventManager().registerListener(inputListener);

        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(laserWandManager, this);
        Bukkit.getPluginManager().registerEvents(editorManager, this);
        Bukkit.getPluginManager().registerEvents(presetStudioManager, this);

        registerDynamicCommands();

        startTickLoops();

        getLogger().info("HoloStats v" + getPluginMeta().getVersion() + " enabled ("
                + (scheduler.isFolia() ? "Folia" : "Paper/Purpur")
                + ", Dialog Editor: " + (editorManager.isDialogSupported() ? "enabled" : "requires 1.21.7+")
                + ", Object Sprites: " + (textProcessor.supportsObjectComponents() ? "native 1.21.9+" : "compat fallback")
                + ").");
    }

    @Override
    public void onDisable() {
        if (mainTickTask != null) mainTickTask.cancel();
        if (boardValuesSaveTask != null) boardValuesSaveTask.cancel();
        if (scheduler != null) scheduler.cancelAll();

        if (inputListener != null) {
            try {
                PacketEvents.getAPI().getEventManager().unregisterListener(inputListener);
            } catch (Throwable ignored) {
            }
        }
        if (presetStudioManager != null) presetStudioManager.shutdown();
        if (editorManager != null) editorManager.shutdown();
        if (sessionManager != null) sessionManager.closeAll();
        if (stationManager != null) stationManager.despawnAll();
        if (sceneManager != null) sceneManager.despawnAll();
        if (leaderboardRenderer != null) leaderboardRenderer.despawnAll();
        if (leaderboardManager != null) leaderboardManager.saveRememberedScoresIfDirty();
    }

    public void reloadAllConfigs() {
        configManager.reload();
        presetManager.reload();
        stationManager.reload();
        sceneManager.reload();
        leaderboardManager.reload();
        leaderboardRenderer.forceRefreshAll();
        startTickLoops();
    }

    private void startTickLoops() {
        if (mainTickTask != null) mainTickTask.cancel();
        if (boardValuesSaveTask != null) boardValuesSaveTask.cancel();

        int interval = Math.max(1, configManager.getTickInterval());
        mainTickTask = scheduler.runGlobalTimer(() -> {
            sessionManager.tick(interval);
            stationManager.tick(interval);
            sceneManager.tick(interval);
            leaderboardRenderer.tick();
            laserWandManager.tick();
            editorManager.tick(interval);
        }, 2L, interval);

        boardValuesSaveTask = scheduler.runAsyncTimer(() -> leaderboardManager.saveRememberedScoresIfDirty(), 30_000L, 30_000L);
    }

    private void registerDynamicCommands() {
        var map = Bukkit.getCommandMap();

        Command statsCmd = new StatsCommand(
                configManager.getStatsCommandName(),
                configManager.getStatsAliases(),
                null,
                configManager, presetManager, sessionManager
        );
        map.register("holostats", statsCmd);

        for (var entry : configManager.getPresetShortcuts().entrySet()) {
            Command shortcut = new StatsCommand(
                    entry.getKey(),
                    List.of(),
                    entry.getValue(),
                    configManager, presetManager, sessionManager
            );
            map.register("holostats", shortcut);
        }

        Command adminCmd = new AdminCommand(
                configManager.getAdminCommandName(),
                configManager.getAdminAliases(),
                this, configManager, presetManager, sessionManager,
                stationManager, sceneManager, editorManager, presetStudioManager
        );
        map.register("holostats", adminCmd);

        Command lbCmd = new LeaderboardCommand(
                configManager.getLeaderboardCommandName(),
                configManager.getLeaderboardAliases(),
                this, configManager, leaderboardManager, leaderboardRenderer, laserWandManager
        );
        map.register("holostats", lbCmd);
    }

    private void routeHologramClick(Player player, PacketInputListener.ClickButton button) {
        if (presetStudioManager.isInStudio(player.getUniqueId())) return;
        if (laserWandManager.getWandDisplayId(player.getInventory().getItemInMainHand()) != null) return;
        var edSession = editorManager.getSession(player.getUniqueId());
        if (edSession != null && edSession.getGrabState() != null) return;

        if (sessionManager.handleClick(player, button)) return;
        if (stationManager.handleClick(player, button)) return;
        if (sceneManager.handleClick(player, button)) return;
        leaderboardRenderer.handleClick(player, button);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        skinService.getForOnlinePlayer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        var id = event.getPlayer().getUniqueId();
        sessionManager.onPlayerQuit(id);
        stationManager.onPlayerQuit(id);
        sceneManager.onPlayerQuit(id);
        leaderboardRenderer.onPlayerQuit(id);
        inputListener.clearPlayer(id);
    }

    @EventHandler
    public void onBukkitInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        if (presetStudioManager.isInStudio(p.getUniqueId())) return;
        if (laserWandManager.getWandDisplayId(p.getInventory().getItemInMainHand()) != null) return;

        Action a = event.getAction();
        if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
            inputListener.notifyBukkitClick(p, PacketInputListener.ClickButton.LEFT);
        } else if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            inputListener.notifyBukkitClick(p, PacketInputListener.ClickButton.RIGHT);
        }
    }

    public LaserWandManager getLaserWandManager() { return laserWandManager; }
    public PresetStudioManager getPresetStudioManager() { return presetStudioManager; }
    public EditorManager getEditorManager() { return editorManager; }
}
