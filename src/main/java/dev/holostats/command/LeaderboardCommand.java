package dev.holostats.command;
import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.HoloStatsPlugin;
import dev.holostats.config.ConfigManager;
import dev.holostats.leaderboard.LaserWandManager;
import dev.holostats.leaderboard.LeaderboardDisplayRenderer;
import dev.holostats.leaderboard.LeaderboardManager;
import dev.holostats.leaderboard.LeaderboardModel;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.Math3D;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
public final class LeaderboardCommand extends Command {
    private static final List<String> DIRECTIONS = List.of("here", "forward", "back", "up", "down", "left", "right");
    private final HoloStatsPlugin plugin;
    private final ConfigManager config;
    private final LeaderboardManager manager;
    private final LeaderboardDisplayRenderer renderer;
    private final LaserWandManager wandManager;

    public LeaderboardCommand(
            String name,
            List<String> aliases,
            HoloStatsPlugin plugin,
            ConfigManager config,
            LeaderboardManager manager,
            LeaderboardDisplayRenderer renderer,
            LaserWandManager wandManager
    ) {
        super(name, "Manage 3D Top 10 Leaderboards", "/" + name + " <add|wand|create|inspect|remove|pull|move|rotate|scale|start|stop|skip|score|reset|list|reload>", aliases);
        this.plugin = plugin;
        this.config = config;
        this.manager = manager;
        this.renderer = renderer;
        this.wandManager = wandManager;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("holostats.admin")) {
            config.sendMessage(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "add" -> handleAdd(sender, label, args);
                case "wand" -> handleWand(sender, args);
                case "create" -> handleCreate(sender, label, args);
                case "inspect" -> handleInspect(sender, args);
                case "remove", "delete" -> handleRemove(sender, label, args);
                case "pull" -> handlePull(sender, args);
                case "move" -> handleMove(sender, label, args);
                case "rotate" -> handleRotate(sender, label, args);
                case "scale" -> handleScale(sender, label, args);
                case "start" -> handleToggle(sender, args, true);
                case "stop" -> handleToggle(sender, args, false);
                case "skip" -> handleSkip(sender, args);
                case "score" -> handleScore(sender, label, args);
                case "reset" -> handleReset(sender, label, args);
                case "list" -> handleList(sender);
                case "reload" -> {
                    long t0 = System.currentTimeMillis();
                    plugin.reloadAllConfigs();
                    config.sendMessage(sender, "reloaded", "%ms%", String.valueOf(System.currentTimeMillis() - t0));
                }
                default -> sendHelp(sender, label);
            }
        } catch (IOException e) {
            sender.sendMessage("Leaderboard IO error: " + e.getMessage());
        }
        return true;
    }

    private void handleAdd(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " add [id] <placeholder> [title...]");
            return;
        }
        String customId = null;
        String placeholder;
        int titleStart;
        if (args[1].startsWith("%")) {
            placeholder = args[1];
            titleStart = 2;
        } else {
            if (args.length < 3) {
                sender.sendMessage("Usage: /" + label + " add <id> <placeholder> [title...]");
                return;
            }
            customId = args[1];
            placeholder = args[2];
            titleStart = 3;
        }
        String title = args.length > titleStart
                ? String.join(" ", Arrays.copyOfRange(args, titleStart, args.length))
                : "";
        var def = manager.addPlaceholderBoard(customId, placeholder, title);
        renderer.forceRefreshAll();
        config.sendMessage(sender, "lb-board-added", "%id%", def.id(), "%placeholder%", def.placeholder());
    }

    private void handleWand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            config.sendMessage(sender, "player-only");
            return;
        }
        String dispId = args.length >= 2 ? args[1] : "main";
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        wandManager.giveWand(p, def.id());
        config.sendMessage(sender, "lb-wand-given", "%id%", def.id());
    }

    private void handleCreate(CommandSender sender, String label, String[] args) throws IOException {
        if (!(sender instanceof Player p)) {
            config.sendMessage(sender, "player-only");
            return;
        }
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " create <display-id> [board1,board2...]");
            return;
        }
        List<String> boards = args.length >= 3
                ? Arrays.stream(args[2].split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
                : List.of();
        var def = manager.createDisplay(args[1], p.getLocation(), boards);
        renderer.forceRefreshDisplay(def.id());
        config.sendMessage(sender, "lb-display-created", "%id%", def.id());
    }

    private void handleInspect(CommandSender sender, String[] args) throws IOException {
        if (!(sender instanceof Player p)) {
            config.sendMessage(sender, "player-only");
            return;
        }
        String dispId = args.length >= 2 ? args[1] : "main";
        var def = manager.pinInspectLocation(dispId, p);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        config.sendMessage(sender, "lb-inspect-pinned", "%id%", def.id());
    }

    private void handleRemove(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " remove <display|board>");
            return;
        }
        String target = args[1];
        String kind = manager.removeDisplayOrBoard(target);
        if (kind == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", target);
            return;
        }
        if (kind.equals("display")) {
            renderer.despawnDisplay(target);
        } else {
            renderer.forceRefreshAll();
        }
        config.sendMessage(sender, "lb-removed", "%id%", target);
    }

    private void handlePull(CommandSender sender, String[] args) throws IOException {
        if (!(sender instanceof Player p)) {
            config.sendMessage(sender, "player-only");
            return;
        }
        String dispId = "main";
        double dist = 4.2;
        if (args.length >= 2) {
            Double maybeNum = tryDouble(args[1]);
            if (maybeNum != null) {
                dist = maybeNum;
            } else {
                dispId = args[1];
                if (args.length >= 3) {
                    Double d2 = tryDouble(args[2]);
                    if (d2 != null) dist = d2;
                }
            }
        }
        var def = manager.pullDisplay(dispId, p, Math.max(1.5, Math.min(20.0, dist)));
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        renderer.forceRefreshDisplay(def.id());
        config.sendMessage(sender, "lb-pulled", "%id%", def.id());
    }

    private void handleMove(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " move [display] <here|forward|back|up|down|left|right> [blocks]");
            return;
        }
        String dispId;
        String dir;
        double blocks = 1.0;
        if (DIRECTIONS.contains(args[1].toLowerCase(Locale.ROOT))) {
            dispId = "main";
            dir = args[1].toLowerCase(Locale.ROOT);
            if (args.length >= 3) blocks = tryDouble(args[2]) != null ? tryDouble(args[2]) : 1.0;
        } else {
            if (args.length < 3) {
                sender.sendMessage("Usage: /" + label + " move [display] <here|forward|back|up|down|left|right> [blocks]");
                return;
            }
            dispId = args[1];
            dir = args[2].toLowerCase(Locale.ROOT);
            if (args.length >= 4) blocks = tryDouble(args[3]) != null ? tryDouble(args[3]) : 1.0;
        }

        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }

        Math3D.Frame f = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), def.pitch(), def.scale());
        switch (dir) {
            case "here" -> {
                if (!(sender instanceof Player p)) {
                    config.sendMessage(sender, "player-only");
                    return;
                }
                def.setPosition(p.getWorld().getName(), p.getLocation().getX(), p.getLocation().getY() + 1.5, p.getLocation().getZ());
            }
            case "forward" -> applyDelta(def, f.forward(), blocks);
            case "back" -> applyDelta(def, f.forward(), -blocks);
            case "left" -> applyDelta(def, f.right(), -blocks);
            case "right" -> applyDelta(def, f.right(), blocks);
            case "up" -> def.setPosition(def.world(), def.x(), def.y() + blocks, def.z());
            case "down" -> def.setPosition(def.world(), def.x(), def.y() - blocks, def.z());
            default -> {
                sender.sendMessage("Unknown direction: " + dir);
                return;
            }
        }
        manager.saveDisplaysToDisk();
        renderer.forceRefreshDisplay(def.id());
        config.sendMessage(sender, "lb-moved", "%id%", def.id());
    }

    private static void applyDelta(LeaderboardModel.DisplayDefinition def, Vector axis, double amount) {
        def.setPosition(def.world(),
                def.x() + axis.getX() * amount,
                def.y() + axis.getY() * amount,
                def.z() + axis.getZ() * amount);
    }

    private void handleRotate(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " rotate [display] <yaw> [pitch]");
            return;
        }
        String dispId;
        String yawTok;
        String pitchTok = null;
        if (isAngleToken(args[1])) {
            dispId = "main";
            yawTok = args[1];
            if (args.length >= 3) pitchTok = args[2];
        } else {
            if (args.length < 3) {
                sender.sendMessage("Usage: /" + label + " rotate [display] <yaw> [pitch]");
                return;
            }
            dispId = args[1];
            yawTok = args[2];
            if (args.length >= 4) pitchTok = args[3];
        }

        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }

        float newYaw = applyRelativeOrAbs(def.yaw(), yawTok);
        float newPitch = pitchTok != null ? applyRelativeOrAbs(def.pitch(), pitchTok) : def.pitch();
        def.setAngles(Math3D.normalizeYaw(newYaw), Math3D.clampPitch(newPitch));
        manager.saveDisplaysToDisk();
        renderer.forceRefreshDisplay(def.id());
        config.sendMessage(sender, "lb-rotated", "%id%", def.id(),
                "%yaw%", String.format(Locale.US, "%.1f", def.yaw()),
                "%pitch%", String.format(Locale.US, "%.1f", def.pitch()));
    }

    private void handleScale(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " scale [display] <multiplier>");
            return;
        }
        String dispId;
        String scaleTok;
        if (isAngleToken(args[1])) {
            dispId = "main";
            scaleTok = args[1];
        } else {
            if (args.length < 3) {
                sender.sendMessage("Usage: /" + label + " scale [display] <multiplier>");
                return;
            }
            dispId = args[1];
            scaleTok = args[2];
        }
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        def.setScale(applyRelativeOrAbs(def.scale(), scaleTok));
        manager.saveDisplaysToDisk();
        renderer.forceRefreshDisplay(def.id());
        config.sendMessage(sender, "lb-scaled", "%id%", def.id(), "%scale%", String.format(Locale.US, "%.2f", def.scale()));
    }

    private void handleToggle(CommandSender sender, String[] args, boolean start) throws IOException {
        String dispId = args.length >= 2 ? args[1] : "main";
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        def.setAutoStart(start);
        manager.saveDisplaysToDisk();
        if (start) {
            renderer.forceRefreshDisplay(def.id());
            config.sendMessage(sender, "lb-started", "%id%", def.id());
        } else {
            renderer.despawnDisplay(def.id());
            config.sendMessage(sender, "lb-stopped", "%id%", def.id());
        }
    }

    private void handleSkip(CommandSender sender, String[] args) {
        String dispId = args.length >= 2 ? args[1] : "main";
        String next = renderer.skipDisplay(dispId);
        if (next == null) {
            config.sendMessage(sender, "lb-not-found", "%id%", dispId);
            return;
        }
        config.sendMessage(sender, "lb-skipped", "%id%", dispId, "%board%", next);
    }

    private void handleScore(CommandSender sender, String label, String[] args) throws IOException {
        if (args.length < 5 || !args[1].equalsIgnoreCase("set")) {
            sender.sendMessage("Usage: /" + label + " score set <board-id> <player> <value>");
            return;
        }
        Double val = tryDouble(args[4]);
        if (val == null) {
            sender.sendMessage("Invalid numeric score: " + args[4]);
            return;
        }
        manager.setCustomScore(args[2], args[3], val);
        renderer.forceRefreshAll();
        config.sendMessage(sender, "lb-score-set", "%board%", args[2], "%player%", args[3], "%value%", ColorUtil.formatNumber(val));
    }

    private void handleReset(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("Usage: /" + label + " reset <board>");
            return;
        }
        if (!manager.resetBoardMemory(args[1])) {
            config.sendMessage(sender, "lb-not-found", "%id%", args[1]);
            return;
        }
        renderer.forceRefreshAll();
        config.sendMessage(sender, "lb-reset", "%board%", args[1]);
    }

    private void handleList(CommandSender sender) {
        sender.sendMessage(ColorUtil.parseMiniAndLegacy("<#55FFFF><bold>HoloStats Boards (" + manager.allBoards().size() + "):</bold></#55FFFF>"));
        for (LeaderboardModel.BoardDefinition b : manager.allBoards()) {
            sender.sendMessage(ColorUtil.parseMiniAndLegacy(" <#666666>•</#666666> <white>" + b.id()
                    + "</white> <#AAAAAA>(" + b.source().yamlName() + " | theme: " + b.themePreset() + " | " + b.title() + ")</#AAAAAA>"));
        }
        sender.sendMessage(ColorUtil.parseMiniAndLegacy("<#FFFF55><bold>3D Displays (" + manager.allDisplays().size() + "):</bold></#FFFF55>"));
        for (LeaderboardModel.DisplayDefinition d : manager.allDisplays()) {
            sender.sendMessage(ColorUtil.parseMiniAndLegacy(String.format(Locale.US,
                    " <#666666>•</#666666> <white>%s</white> <#AAAAAA>(%s %.1f, %.1f, %.1f | layout: %s | active: %s | boards: %d)</#AAAAAA>",
                    d.id(), d.world(), d.x(), d.y(), d.z(), d.layout().preset().yamlName(), d.autoStart(), d.rotation().size())));
        }
    }

    private void sendHelp(CommandSender sender, String label) {
        sender.sendMessage(ColorUtil.parseMiniAndLegacy("<#E62228><bold>HoloStats Leaderboards</bold></#E62228> <#AAAAAA>/" + label
                + " <add|wand|create|inspect|remove|pull|move|rotate|scale|start|stop|skip|score|reset|list|reload></#AAAAAA>"));
    }

    private static boolean isAngleToken(String tok) {
        if (tok == null || tok.isEmpty()) return false;
        String clean = (tok.startsWith("+") || tok.startsWith("-")) ? tok.substring(1) : tok;
        return tryDouble(clean) != null;
    }

    private static float applyRelativeOrAbs(float current, String token) {
        boolean rel = token.startsWith("+") || token.startsWith("-");
        double parsed = tryDouble(token) != null ? tryDouble(token) : 0.0;
        return rel ? (float) (current + parsed) : (float) parsed;
    }

    private static Double tryDouble(String s) {
        try { return Double.parseDouble(s); } catch (Exception ignored) { return null; }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String cur = args.length > 0 ? args[args.length - 1].toLowerCase(Locale.ROOT) : "";
        if (args.length == 1) {
            for (String s : List.of("add", "wand", "create", "inspect", "remove", "pull", "move",
                    "rotate", "scale", "start", "stop", "skip", "score", "reset", "list", "reload")) {
                if (s.startsWith(cur)) out.add(s);
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "wand", "inspect", "pull", "start", "stop", "skip", "rotate", "scale" ->
                        manager.allDisplays().forEach(d -> { if (d.id().startsWith(cur)) out.add(d.id()); });
                case "move" -> {
                    manager.allDisplays().forEach(d -> { if (d.id().startsWith(cur)) out.add(d.id()); });
                    DIRECTIONS.stream().filter(s -> s.startsWith(cur)).forEach(out::add);
                }
                case "remove" -> {
                    manager.allDisplays().forEach(d -> { if (d.id().startsWith(cur)) out.add(d.id()); });
                    manager.allBoards().forEach(b -> { if (b.id().startsWith(cur)) out.add(b.id()); });
                }
                case "reset" -> manager.allBoards().forEach(b -> { if (b.id().startsWith(cur)) out.add(b.id()); });
                case "score" -> { if ("set".startsWith(cur)) out.add("set"); }
                case "add" -> { if ("%statistic_player_kills%".startsWith(cur)) out.add("%statistic_player_kills%"); }
            }
        } else if (args.length == 3) {
            if (args[0].equalsIgnoreCase("move")) {
                DIRECTIONS.stream().filter(s -> s.startsWith(cur)).forEach(out::add);
            } else if (args[0].equalsIgnoreCase("score") && args[1].equalsIgnoreCase("set")) {
                manager.allBoards().forEach(b -> { if (b.id().startsWith(cur)) out.add(b.id()); });
            }
        } else if (args.length == 4 && args[0].equalsIgnoreCase("score") && args[1].equalsIgnoreCase("set")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(p.getName());
            }
        }
        return out;
    }
}
