package dev.holostats.command;
import dev.holostats.config.ConfigManager;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.SessionManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
public final class StatsCommand extends Command {
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final SessionManager sessionManager;
    private final String fixedPresetId;
    public StatsCommand(
            String name,
            List<String> aliases,
            String fixedPresetId,
            ConfigManager config,
            PresetManager presetManager,
            SessionManager sessionManager
    ) {
        super(name, "Open 3D player stats hologram", "/" + name + " [player|preset|close]", aliases);
        this.fixedPresetId = fixedPresetId;
        this.config = config;
        this.presetManager = presetManager;
        this.sessionManager = sessionManager;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            config.sendMessage(sender, "player-only");
            return true;
        }
        if (!player.hasPermission("holostats.use")) {
            config.sendMessage(player, "no-permission");
            return true;
        }

        if (fixedPresetId != null) {
            if (args.length == 0) {
                sessionManager.openInFrontOfViewer(player, player, fixedPresetId, false);
                return true;
            }
            if (args[0].equalsIgnoreCase("close")) {
                if (sessionManager.closeAnimated(player)) {
                    config.sendMessage(player, "stats-closed");
                }
                return true;
            }
            if (!player.hasPermission("holostats.others")) {
                config.sendMessage(player, "no-permission");
                return true;
            }
            OfflinePlayer target = resolvePlayerTarget(args[0]);
            if (target == null) {
                config.sendMessage(player, "target-not-found", "%target%", args[0]);
                return true;
            }
            sessionManager.openInFrontOfViewer(player, target, fixedPresetId, false);
            return true;
        }

        if (args.length == 0) {
            sessionManager.openInFrontOfViewer(player, player, config.getDefaultPreset(), false);
            return true;
        }

        if (args[0].equalsIgnoreCase("close")) {
            if (sessionManager.closeAnimated(player)) {
                config.sendMessage(player, "stats-closed");
            }
            return true;
        }

        if (args.length == 1) {
            if (presetManager.get(args[0]) != null) {
                sessionManager.openInFrontOfViewer(player, player, args[0], false);
                return true;
            }
            if (!player.hasPermission("holostats.others")) {
                config.sendMessage(player, "no-permission");
                return true;
            }
            OfflinePlayer target = resolvePlayerTarget(args[0]);
            if (target == null) {
                config.sendMessage(player, "target-not-found", "%target%", args[0]);
                return true;
            }
            sessionManager.openInFrontOfViewer(player, target, config.getDefaultPreset(), false);
            return true;
        }

        if (!player.hasPermission("holostats.others")) {
            config.sendMessage(player, "no-permission");
            return true;
        }
        OfflinePlayer target = resolvePlayerTarget(args[0]);
        if (target == null) {
            config.sendMessage(player, "target-not-found", "%target%", args[0]);
            return true;
        }
        sessionManager.openInFrontOfViewer(player, target, args[1], false);
        return true;
    }

    private OfflinePlayer resolvePlayerTarget(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        if (cached != null && (cached.hasPlayedBefore() || cached.isOnline())) {
            return cached;
        }
        if (config.isDemoMode()) {
            return Bukkit.getOfflinePlayer(name);
        }
        return null;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String cur = args.length > 0 ? args[args.length - 1].toLowerCase(Locale.ROOT) : "";

        if (fixedPresetId != null) {
            if (args.length == 1) {
                if ("close".startsWith(cur)) out.add("close");
                if (sender.hasPermission("holostats.others")) {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (p.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(p.getName());
                    }
                }
            }
            return out;
        }

        if (args.length == 1) {
            if ("close".startsWith(cur)) out.add("close");
            for (String pid : presetManager.ids()) {
                if (pid.startsWith(cur)) out.add(pid);
            }
            if (sender.hasPermission("holostats.others")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(p.getName());
                }
            }
        } else if (args.length == 2) {
            for (String pid : presetManager.ids()) {
                if (pid.startsWith(cur)) out.add(pid);
            }
        }
        return out;
    }
}
