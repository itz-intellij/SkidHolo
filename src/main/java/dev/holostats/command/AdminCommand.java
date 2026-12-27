package dev.holostats.command;
import dev.holostats.HoloStatsPlugin;
import dev.holostats.config.ConfigManager;
import dev.holostats.editor.EditorManager;
import dev.holostats.editor.PresetStudioManager;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.SceneManager;
import dev.holostats.preset.SessionManager;
import dev.holostats.preset.StationManager;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
public final class AdminCommand extends Command {
    private static final List<String> EDITOR_SECTIONS = List.of(
            "presets", "themes", "leaderboards", "stations", "scenes",
            "settings", "messages", "sounds", "raw", "restore", "confirm", "cancel"
    );
    private final HoloStatsPlugin plugin;
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final SessionManager sessionManager;
    private final StationManager stationManager;
    private final SceneManager sceneManager;
    private final EditorManager editorManager;
    private final PresetStudioManager studioManager;

    public AdminCommand(
            String name,
            List<String> aliases,
            HoloStatsPlugin plugin,
            ConfigManager config,
            PresetManager presetManager,
            SessionManager sessionManager,
            StationManager stationManager,
            SceneManager sceneManager,
            EditorManager editorManager,
            PresetStudioManager studioManager
    ) {
        super(name, "HoloStats administrative commands", "/" + name + " <editor|studio|reload|spawn|close|station|scene>", aliases);
        this.plugin = plugin;
        this.config = config;
        this.presetManager = presetManager;
        this.sessionManager = sessionManager;
        this.stationManager = stationManager;
        this.sceneManager = sceneManager;
        this.editorManager = editorManager;
        this.studioManager = studioManager;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p && (p.hasPermission("holostats.editor") || p.hasPermission("holostats.admin"))) {
                editorManager.open(p, null, null);
                return true;
            }
            sendUsage(sender, label);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("editor")) {
            if (!(sender instanceof Player p)) {
                config.sendMessage(sender, "player-only");
                return true;
            }
            String section = args.length >= 2 ? args[1] : null;
            String extra = args.length >= 3 ? args[2] : null;
            editorManager.open(p, section, extra);
            return true;
        }

        if (!sender.hasPermission("holostats.admin")) {
            config.sendMessage(sender, "no-permission");
            return true;
        }

        switch (sub) {
            case "reload" -> {
                long start = System.currentTimeMillis();
                plugin.reloadAllConfigs();
                long elapsed = System.currentTimeMillis() - start;
                config.sendMessage(sender, "reloaded", "%ms%", String.valueOf(elapsed));
            }
            case "studio" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return true;
                }
                String preset = args.length >= 2 ? args[1] : config.getDefaultPreset();
                String element = args.length >= 3 ? args[2] : null;
                studioManager.startStudio(p, preset, element);
            }
            case "spawn" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return true;
                }
                String preset = args.length >= 2 ? args[1] : config.getDefaultPreset();
                sessionManager.openInFrontOfViewer(p, p, preset, true);
            }
            case "close" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return true;
                }
                if (sessionManager.closeAnimated(p)) {
                    config.sendMessage(p, "stats-closed");
                }
            }
            case "station" -> handleStation(sender, label, args);
            case "scene" -> handleScene(sender, label, args);
            default -> sendUsage(sender, label);
        }
        return true;
    }

    private void handleStation(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            config.sendMessage(sender, "usage-station", "%cmd%", label);
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "create" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return;
                }
                if (args.length < 3) {
                    config.sendMessage(sender, "usage-station", "%cmd%", label);
                    return;
                }
                String id = args[2];
                String preset = args.length >= 4 ? args[3] : config.getDefaultPreset();
                String target = args.length >= 5 ? args[4] : "viewer";
                if (presetManager.get(preset) == null) {
                    config.sendMessage(sender, "preset-not-found", "%preset%", preset);
                    return;
                }
                try {
                    var def = stationManager.createStation(id, p.getLocation(), preset, target);
                    config.sendMessage(sender, "station-created",
                            "%id%", def.id(), "%preset%", def.presetId(), "%target%", def.targetSpec());
                } catch (IOException e) {
                    sender.sendMessage("Failed to create station: " + e.getMessage());
                }
            }
            case "remove", "delete" -> {
                if (args.length < 3) {
                    config.sendMessage(sender, "usage-station", "%cmd%", label);
                    return;
                }
                try {
                    if (stationManager.removeStation(args[2])) {
                        config.sendMessage(sender, "station-deleted", "%id%", args[2]);
                    } else {
                        config.sendMessage(sender, "station-not-found", "%id%", args[2]);
                    }
                } catch (IOException e) {
                    sender.sendMessage("Failed to remove station: " + e.getMessage());
                }
            }
            case "list" -> {
                var all = stationManager.all();
                config.sendMessage(sender, "station-list-header", "%count%", String.valueOf(all.size()));
                for (StationManager.StationDef st : all) {
                    config.sendMessage(sender, "station-list-entry",
                            "%id%", st.id(),
                            "%world%", st.worldName(),
                            "%x%", String.format(Locale.US, "%.1f", st.x()),
                            "%y%", String.format(Locale.US, "%.1f", st.y()),
                            "%z%", String.format(Locale.US, "%.1f", st.z()),
                            "%preset%", st.presetId(),
                            "%target%", st.targetSpec());
                }
            }
            default -> config.sendMessage(sender, "usage-station", "%cmd%", label);
        }
    }

    private void handleScene(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " scene <create|remove|list|goto> [id] [preset]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "create" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return;
                }
                if (args.length < 3) {
                    sender.sendMessage("Usage: /" + label + " scene create <id> [preset]");
                    return;
                }
                String preset = args.length >= 4 ? args[3] : config.getDefaultPreset();
                try {
                    var sc = sceneManager.createScene(args[2], p.getLocation(), preset);
                    config.sendMessage(sender, "scene-created", "%id%", sc.id(), "%preset%", preset);
                } catch (IOException e) {
                    sender.sendMessage("Failed to create scene: " + e.getMessage());
                }
            }
            case "remove", "delete" -> {
                if (args.length < 3) {
                    sender.sendMessage("Usage: /" + label + " scene remove <id>");
                    return;
                }
                try {
                    if (sceneManager.removeScene(args[2])) {
                        config.sendMessage(sender, "scene-deleted", "%id%", args[2]);
                    } else {
                        config.sendMessage(sender, "scene-not-found", "%id%", args[2]);
                    }
                } catch (IOException e) {
                    sender.sendMessage("Failed to remove scene: " + e.getMessage());
                }
            }
            case "list" -> {
                var all = sceneManager.all();
                config.sendMessage(sender, "scene-list-header", "%count%", String.valueOf(all.size()));
                for (SceneManager.SceneDef sc : all) {
                    config.sendMessage(sender, "scene-list-entry",
                            "%id%", sc.id(),
                            "%world%", sc.worldName(),
                            "%x%", String.format(Locale.US, "%.1f", sc.x()),
                            "%y%", String.format(Locale.US, "%.1f", sc.y()),
                            "%z%", String.format(Locale.US, "%.1f", sc.z()),
                            "%slides%", String.valueOf(sc.slides().size()));
                }
            }
            case "goto" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return;
                }
                if (args.length < 3) {
                    sender.sendMessage("Usage: /" + label + " scene goto <id>");
                    return;
                }
                SceneManager.SceneDef sc = sceneManager.get(args[2]);
                Location loc = sceneManager.getAnchorLocation(sc);
                if (loc == null) {
                    config.sendMessage(sender, "scene-not-found", "%id%", args[2]);
                    return;
                }
                p.teleportAsync(loc);
                config.sendMessage(sender, "scene-teleported", "%id%", sc.id());
            }
            default -> sender.sendMessage("Usage: /" + label + " scene <create|remove|list|goto> [id] [preset]");
        }
    }

    private void sendUsage(CommandSender sender, String label) {
        sender.sendMessage("HoloStats v3.4 Commands: /" + label + " <editor|studio|reload|spawn|close|station|scene>");
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String cur = args.length > 0 ? args[args.length - 1].toLowerCase(Locale.ROOT) : "";

        if (args.length == 1) {
            for (String s : List.of("editor", "studio", "reload", "spawn", "close", "station", "scene")) {
                if (s.startsWith(cur)) out.add(s);
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "editor" -> EDITOR_SECTIONS.stream().filter(s -> s.startsWith(cur)).forEach(out::add);
                case "studio", "spawn" -> presetManager.ids().stream().filter(s -> s.startsWith(cur)).forEach(out::add);
                case "station" -> List.of("create", "remove", "list").stream().filter(s -> s.startsWith(cur)).forEach(out::add);
                case "scene" -> List.of("create", "remove", "list", "goto").stream().filter(s -> s.startsWith(cur)).forEach(out::add);
            }
        } else if (args.length == 3) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("editor") && args[1].equalsIgnoreCase("presets")) {
                presetManager.ids().stream().filter(s -> s.startsWith(cur)).forEach(out::add);
            } else if (sub.equals("studio")) {
                var p = presetManager.get(args[1]);
                if (p != null) {
                    p.elements().keySet().stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(cur)).forEach(out::add);
                }
            } else if (sub.equals("station") && args[1].equalsIgnoreCase("remove")) {
                stationManager.all().forEach(st -> { if (st.id().startsWith(cur)) out.add(st.id()); });
            } else if (sub.equals("scene") && (args[1].equalsIgnoreCase("remove") || args[1].equalsIgnoreCase("goto"))) {
                sceneManager.all().forEach(sc -> { if (sc.id().startsWith(cur)) out.add(sc.id()); });
            }
        } else if (args.length == 4) {
            if (args[0].equalsIgnoreCase("station") && args[1].equalsIgnoreCase("create")) {
                presetManager.ids().stream().filter(s -> s.startsWith(cur)).forEach(out::add);
            } else if (args[0].equalsIgnoreCase("scene") && args[1].equalsIgnoreCase("create")) {
                presetManager.ids().stream().filter(s -> s.startsWith(cur)).forEach(out::add);
            }
        } else if (args.length == 5 && args[0].equalsIgnoreCase("station") && args[1].equalsIgnoreCase("create")) {
            for (String t : List.of("viewer", "player:", "placeholder:")) {
                if (t.startsWith(cur)) out.add(t);
            }
        }
        return out;
    }
}
