package dev.holostats.config;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import java.util.Locale;
public record SoundEffect(boolean enabled, String soundName, float volume, float pitch) {
    public void play(Player player) {
        if (!enabled || player == null || !player.isOnline() || soundName == null || soundName.isBlank()) {
            return;
        }
        Sound resolved = resolveSound(soundName);
        if (resolved != null) {
            player.playSound(player.getLocation(), resolved, volume, pitch);
        } else {
            String key = toResourceKey(soundName);
            player.playSound(player.getLocation(), key, volume, pitch);
        }
    }

    public static Sound resolveSound(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String keyStr = toResourceKey(raw);
        NamespacedKey key = NamespacedKey.fromString(keyStr);
        if (key != null) {
            Sound byReg = Registry.SOUNDS.get(key);
            if (byReg != null) return byReg;
        }
        String dotted = raw.trim().toLowerCase(Locale.ROOT).replace('_', '.');
        NamespacedKey dottedKey = NamespacedKey.minecraft(dotted);
        Sound byDot = Registry.SOUNDS.get(dottedKey);
        if (byDot != null) return byDot;
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").replace('.', '_');
        for (Sound s : Registry.SOUNDS) {
            NamespacedKey k = Registry.SOUNDS.getKey(s);
            if (k != null && k.getKey().replace('.', '_').equals(normalized)) {
                return s;
            }
        }
        return null;
    }

    private static String toResourceKey(String raw) {
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.contains(":")) {
            return trimmed;
        }
        if (trimmed.contains(".")) {
            return "minecraft:" + trimmed;
        }
        return "minecraft:" + trimmed.replace('_', '.');
    }
}
