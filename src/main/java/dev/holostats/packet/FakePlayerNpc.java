package dev.holostats.packet;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.Math3D;
import dev.holostats.util.SkinService;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class FakePlayerNpc {

    private final int entityId;
    private final UUID npcUuid;
    private final String hiddenName;
    private final SkinService.SkinData skin;
    private final Map<EquipmentSlot, ItemStack> equipment;
    private Vector3d position;
    private float yaw;
    private float pitch;
    private boolean spawned;

    public FakePlayerNpc(SkinService.SkinData skin, Vector3d position, float yaw, Map<EquipmentSlot, ItemStack> equipment) {
        this.entityId = EntityIdAllocator.next();
        this.npcUuid = UUID.randomUUID();
        this.hiddenName = "HS_" + this.npcUuid.toString().substring(0, 8);
        this.skin = skin;
        this.position = position;
        this.yaw = yaw;
        this.pitch = 0.0f;
        this.equipment = equipment != null ? equipment : Map.of();
    }

    public int getEntityId() { return entityId; }
    public UUID getNpcUuid() { return npcUuid; }
    public Vector3d getPosition() { return position; }

    public void spawn(Player viewer, PacketDisplayEngine engine, TaskScheduler scheduler) {
        if (viewer == null || !viewer.isOnline() || spawned) return;
        spawned = true;

        UserProfile profile = new UserProfile(
                npcUuid,
                hiddenName,
                skin != null ? skin.toPacketEventsProperties() : List.of()
        );

        WrapperPlayServerPlayerInfoUpdate.PlayerInfo info = new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                profile,
                false,
                0,
                GameMode.SURVIVAL,
                Component.empty(),
                null
        );
        engine.send(viewer, new WrapperPlayServerPlayerInfoUpdate(
                EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER),
                List.of(info)
        ));

        engine.send(viewer, new WrapperPlayServerSpawnEntity(
                entityId,
                Optional.of(npcUuid),
                EntityTypes.PLAYER,
                position,
                pitch,
                yaw,
                yaw,
                0,
                Optional.empty()
        ));

        int skinMaskIndex = resolveSkinPartsMetadataIndex(viewer);
        List<EntityData<?>> meta = List.of(
                new EntityData<>(skinMaskIndex, EntityDataTypes.BYTE, (byte) 0x7F)
        );
        engine.send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));

        if (!equipment.isEmpty()) {
            List<Equipment> list = new ArrayList<>();
            for (var e : equipment.entrySet()) {
                if (e.getValue() != null) {
                    list.add(new Equipment(e.getKey(), SpigotConversionUtil.fromBukkitItemStack(e.getValue())));
                }
            }
            if (!list.isEmpty()) {
                engine.send(viewer, new WrapperPlayServerEntityEquipment(entityId, list));
            }
        }

        engine.send(viewer, new WrapperPlayServerEntityHeadLook(entityId, yaw));

        scheduler.runAtEntityLater(viewer, () -> {
            if (viewer.isOnline() && spawned) {
                engine.send(viewer, new WrapperPlayServerPlayerInfoRemove(npcUuid));
            }
        }, 40L);
    }

    public void lookAt(Player viewer, PacketDisplayEngine engine) {
        if (!spawned || viewer == null || !viewer.isOnline()) return;
        float[] angles = Math3D.lookAtAngles(position, viewer.getLocation());
        setRotation(viewer, engine, angles[0], angles[1]);
    }

    public void setRotation(Player viewer, PacketDisplayEngine engine, float newYaw, float newPitch) {
        if (!spawned || viewer == null || !viewer.isOnline()) return;
        this.yaw = Math3D.normalizeYaw(newYaw);
        this.pitch = Math3D.clampPitch(newPitch);
        engine.send(viewer, new WrapperPlayServerEntityRotation(entityId, this.yaw, this.pitch, true));
        engine.send(viewer, new WrapperPlayServerEntityHeadLook(entityId, this.yaw));
    }

    public void teleport(Player viewer, PacketDisplayEngine engine, Vector3d newPos, float newYaw) {
        this.position = newPos;
        this.yaw = Math3D.normalizeYaw(newYaw);
        if (!spawned || viewer == null || !viewer.isOnline()) return;
        engine.send(viewer, new WrapperPlayServerEntityTeleport(entityId, newPos, this.yaw, this.pitch, true));
        engine.send(viewer, new WrapperPlayServerEntityHeadLook(entityId, this.yaw));
    }

    public void destroy(Player viewer, PacketDisplayEngine engine) {
        if (!spawned) return;
        spawned = false;
        if (viewer != null && viewer.isOnline()) {
            engine.send(viewer, new WrapperPlayServerDestroyEntities(entityId));
            engine.send(viewer, new WrapperPlayServerPlayerInfoRemove(npcUuid));
        }
    }

    private static int resolveSkinPartsMetadataIndex(Player viewer) {
        try {
            ClientVersion ver = PacketEvents.getAPI().getPlayerManager().getClientVersion(viewer);
            if (ver != null && ver.isNewerThanOrEquals(ClientVersion.V_1_21_9)) {
                return 16;
            }
        } catch (Throwable ignored) {
        }
        return 17;
    }
}
