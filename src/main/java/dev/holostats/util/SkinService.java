package dev.holostats.util;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import dev.holostats.scheduler.TaskScheduler;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.SkullMeta;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class SkinService {

    public record SkinData(UUID uuid, String name, String value, String signature) {
        public List<TextureProperty> toPacketEventsProperties() {
            if (value == null || value.isEmpty()) return List.of();
            return List.of(new TextureProperty("textures", value, signature));
        }
    }
// i liked doing this
    private static final Map<String, String> MOB_HEAD_ALIASES = Map.of(
            "skeleton", "MHF_Skeleton",
            "wither_skeleton", "MHF_WSkeleton",
            "wskeleton", "MHF_WSkeleton",
            "zombie", "MHF_Zombie",
            "creeper", "MHF_Creeper",
            "blaze", "MHF_Blaze",
            "enderman", "MHF_Enderman",
            "spider", "MHF_Spider",
            "pig", "MHF_Pig",
            "cow", "MHF_Cow"
    );
    private static final Map<String, String> FALLBACK_MOB_TEXTURES = Map.of(
            "mhf_skeleton", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzAxMjY4ZTljNDkyZGExZjBkODgyNzFjYjQ5MmE0YjMwMjM5NWY1MTVhN2JiZjc3ZjRhMjBiOTVmYzAyZWIyIn19fQ==",
            "mhf_wskeleton", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZjVlYzk2NDY0NWE4ZWY5NzZiZTI0NjMwMjM3YzQxYjNhYmIyMGRhOTFkY2U2ODQzZjYyZGFkM2Y5ZjAyIn19fQ==",
            "mhf_zombie", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNTZmYzg1NGIxODdkZjBhMTJjZGM2Mjc4MmI5Y2Y0YjVjYjNhMTViNGNmNjA4Nzc2MjVjZWZlM2EzZmUzNSJ9fX0=",
            "mhf_creeper", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZjQyNTQ4MzhjMzNlZjIyN2ZmNTMyMmY1OTBkNzM5MzhlOWM0ZmE3NmJmZGYyMjYzYTc1NmYzYmRlYTNkMiJ9fX0="
    );

    private final TaskScheduler scheduler;
    private final Map<String, SkinData> byName = new ConcurrentHashMap<>();
    private final Map<UUID, SkinData> byUuid = new ConcurrentHashMap<>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public SkinService(TaskScheduler scheduler) {
        this.scheduler = scheduler;
    }

    public void prewarmBuiltInMobHeads() {
        for (String name : List.of("MHF_Skeleton", "MHF_WSkeleton", "MHF_Zombie", "MHF_Creeper")) {
            resolveOrQueue(name);
        }
    }

    public String canonicalName(String rawName) {
        if (rawName == null) return "";
        String trimmed = rawName.trim();
        String alias = MOB_HEAD_ALIASES.get(trimmed.toLowerCase(Locale.ROOT));
        return alias != null ? alias : trimmed;
    }

    public SkinData getForOnlinePlayer(Player player) {
        if (player == null) return null;
        SkinData data = extractFromProfile(player.getPlayerProfile(), player.getUniqueId(), player.getName());
        if (data != null) {
            cache(data);
        }
        return data;
    }

    public SkinData getForTarget(OfflinePlayer target) {
        if (target == null) return null;
        if (target.isOnline() && target.getPlayer() != null) {
            return getForOnlinePlayer(target.getPlayer());
        }
        SkinData cached = byUuid.get(target.getUniqueId());
        if (cached != null) return cached;
        String name = target.getName();
        if (name != null) {
            return resolveOrQueue(name);
        }
        return null;
    }
    public SkinData resolveOrQueue(String rawName) {
        String name = canonicalName(rawName);
        if (name.isEmpty()) return null;
        String key = name.toLowerCase(Locale.ROOT);

        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            SkinData live = getForOnlinePlayer(online);
            if (live != null) return live;
        }

        SkinData cached = byName.get(key);
        if (cached != null && cached.signature() != null) {
            return cached;
        }

        if (inFlight.add(key)) {
            scheduler.runAsync(() -> {
                try {
                    PlayerProfile profile = Bukkit.createProfile(name);
                    if (profile.complete(true)) {
                        SkinData resolved = extractFromProfile(profile, profile.getId(), profile.getName());
                        if (resolved != null) {
                            cache(resolved);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    inFlight.remove(key);
                }
            });
        }

        if (cached != null) return cached;
        String fallbackTex = FALLBACK_MOB_TEXTURES.get(key);
        if (fallbackTex != null) {
            return new SkinData(UUID.nameUUIDFromBytes(("HoloStats:" + key).getBytes()), name, fallbackTex, null);
        }
        return null;
    }

    public void applyToSkullMeta(SkullMeta meta, String ownerName) {
        if (meta == null || ownerName == null || ownerName.isBlank()) return;
        String name = canonicalName(ownerName);
        SkinData skin = resolveOrQueue(name);
        if (skin != null && skin.value() != null && !skin.value().isEmpty()) {
            PlayerProfile profile = Bukkit.createProfile(skin.uuid() != null ? skin.uuid() : UUID.randomUUID(), skin.name());
            if (skin.signature() != null && !skin.signature().isEmpty()) {
                profile.setProperty(new ProfileProperty("textures", skin.value(), skin.signature()));
            } else {
                profile.setProperty(new ProfileProperty("textures", skin.value()));
            }
            meta.setPlayerProfile(profile);
        } else {
            Player online = Bukkit.getPlayerExact(name);
            if (online != null) {
                meta.setOwningPlayer(online);
            } else {
                meta.setPlayerProfile(Bukkit.createProfile(name));
            }
        }
    }

    public void cache(SkinData data) {
        if (data == null) return;
        if (data.name() != null && !data.name().isEmpty()) {
            byName.put(data.name().toLowerCase(Locale.ROOT), data);
        }
        if (data.uuid() != null) {
            byUuid.put(data.uuid(), data);
        }
    }

    private static SkinData extractFromProfile(PlayerProfile profile, UUID fallbackUuid, String fallbackName) {
        if (profile == null) return null;
        for (ProfileProperty prop : profile.getProperties()) {
            if ("textures".equals(prop.getName())) {
                UUID id = profile.getId() != null ? profile.getId() : fallbackUuid;
                String n = profile.getName() != null ? profile.getName() : fallbackName;
                return new SkinData(id, n, prop.getValue(), prop.getSignature());
            }
        }
        return null;
    }
}
