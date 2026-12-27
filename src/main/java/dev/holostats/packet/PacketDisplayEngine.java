package dev.holostats.packet;








import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import dev.holostats.config.ConfigManager;
import dev.holostats.util.Math3D;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

























// hmmmmmmm why did i make space here :D ? REMINDED ME OF THE SKIDDERS WHO VIBE CODE AND REMOVE COMMENTS


















import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public final class PacketDisplayEngine {
    public static final byte BILLBOARD_FIXED = 0;
    public static final byte BILLBOARD_VERTICAL = 1;
    public static final byte BILLBOARD_HORIZONTAL = 2;
    public static final byte BILLBOARD_CENTER = 3;
    public static final byte ALIGN_CENTER = 0x00;
    public static final byte ALIGN_LEFT = 0x08;
    public static final byte ALIGN_RIGHT = 0x10;
    private final ConfigManager config;

    public PacketDisplayEngine(ConfigManager config) {
        this.config = config;
    }

    public void send(Player viewer, PacketWrapper<?> packet) {
        if (viewer == null || !viewer.isOnline() || packet == null) return;
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        } catch (Throwable ignored) {
        }
    }

    public int spawnTextDisplay(
            Player viewer,
            Vector3d position,
            float yaw,
            float pitch,
            Component text,
            int lineWidth,
            int backgroundArgb,
            byte textOpacity,
            boolean shadow,
            boolean seeThrough,
            byte alignFlag,
            byte billboard,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        int id = EntityIdAllocator.next();
        WrapperPlayServerSpawnEntity spawn = new WrapperPlayServerSpawnEntity(
                id,
                Optional.of(UUID.randomUUID()),
                EntityTypes.TEXT_DISPLAY,
                position,
                pitch,
                yaw,
                yaw,
                0,
                Optional.empty()
        );
        send(viewer, spawn);
        updateTextDisplay(viewer, id, text, lineWidth, backgroundArgb, textOpacity,
                shadow, seeThrough, alignFlag, billboard, translation, scale, leftRotation, interpolationTicks);
        return id;
    }

    public void updateTextDisplay(
            Player viewer,
            int entityId,
            Component text,
            int lineWidth,
            int backgroundArgb,
            byte textOpacity,
            boolean shadow,
            boolean seeThrough,
            byte alignFlag,
            byte billboard,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        byte flags = alignFlag;
        if (shadow) flags |= 0x01;
        if (seeThrough) flags |= 0x02;

        List<EntityData<?>> meta = new ArrayList<>(14);
        meta.add(new EntityData<>(8, EntityDataTypes.INT, 0));
        meta.add(new EntityData<>(9, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(10, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(11, EntityDataTypes.VECTOR3F, translation != null ? translation : new Vector3f(0, 0, 0)));
        meta.add(new EntityData<>(12, EntityDataTypes.VECTOR3F, scale != null ? scale : new Vector3f(1, 1, 1)));
        meta.add(new EntityData<>(13, EntityDataTypes.QUATERNION, leftRotation != null ? leftRotation : Math3D.identityQuat()));
        meta.add(new EntityData<>(14, EntityDataTypes.QUATERNION, Math3D.identityQuat()));
        meta.add(new EntityData<>(15, EntityDataTypes.BYTE, billboard));
        meta.add(new EntityData<>(16, EntityDataTypes.INT, config.getPackedBrightness()));
        meta.add(new EntityData<>(17, EntityDataTypes.FLOAT, 2.0f));
        meta.add(new EntityData<>(23, EntityDataTypes.ADV_COMPONENT, text != null ? text : Component.empty()));
        meta.add(new EntityData<>(24, EntityDataTypes.INT, lineWidth));
        meta.add(new EntityData<>(25, EntityDataTypes.INT, backgroundArgb));
        meta.add(new EntityData<>(26, EntityDataTypes.BYTE, textOpacity));
        meta.add(new EntityData<>(27, EntityDataTypes.BYTE, flags));

        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public void updateTextOnly(Player viewer, int entityId, Component text, int backgroundArgb) {
        List<EntityData<?>> meta = List.of(
                new EntityData<>(23, EntityDataTypes.ADV_COMPONENT, text != null ? text : Component.empty()),
                new EntityData<>(25, EntityDataTypes.INT, backgroundArgb)
        );
        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public int spawnQuad(
            Player viewer,
            Vector3d position,
            float yaw,
            float pitch,
            float width,
            float height,
            int argb,
            int interpolationTicks
    ) {
        Vector3f scale = new Vector3f(Math.max(0.001f, width * 4.0f), Math.max(0.001f, height * 4.0f), 1.0f);
        Vector3f translation = new Vector3f(0.0f, -height * 0.5f, 0.0f);
        return spawnTextDisplay(
                viewer,
                position,
                yaw,
                pitch,
                Component.text("  "),
                200,
                argb,
                (byte) 26,
                false,
                false,
                ALIGN_CENTER,
                BILLBOARD_FIXED,
                translation,
                scale,
                Math3D.identityQuat(),
                interpolationTicks
        );
    }

    public void updateQuad(Player viewer, int entityId, float width, float height, int argb, int interpolationTicks) {
        updateQuadShifted(viewer, entityId, width, height, 0.0f, argb, interpolationTicks);
    }

    public void updateQuadShifted(Player viewer, int entityId, float width, float height, float shiftX, int argb, int interpolationTicks) {
        Vector3f scale = new Vector3f(Math.max(0.001f, width * 4.0f), Math.max(0.001f, height * 4.0f), 1.0f);
        Vector3f translation = new Vector3f(shiftX, -height * 0.5f, 0.0f);
        List<EntityData<?>> meta = List.of(
                new EntityData<>(8, EntityDataTypes.INT, 0),
                new EntityData<>(9, EntityDataTypes.INT, Math.max(0, interpolationTicks)),
                new EntityData<>(11, EntityDataTypes.VECTOR3F, translation),
                new EntityData<>(12, EntityDataTypes.VECTOR3F, scale),
                new EntityData<>(25, EntityDataTypes.INT, argb)
        );
        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public int spawnItemDisplay(
            Player viewer,
            Vector3d position,
            float yaw,
            float pitch,
            ItemStack item,
            byte displayTransform,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        int id = EntityIdAllocator.next();
        WrapperPlayServerSpawnEntity spawn = new WrapperPlayServerSpawnEntity(
                id,
                Optional.of(UUID.randomUUID()),
                EntityTypes.ITEM_DISPLAY,
                position,
                pitch,
                yaw,
                yaw,
                0,
                Optional.empty()
        );
        send(viewer, spawn);
        updateItemDisplay(viewer, id, item, displayTransform, translation, scale, leftRotation, interpolationTicks);
        return id;
    }

    public void updateItemDisplay(
            Player viewer,
            int entityId,
            ItemStack item,
            byte displayTransform,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        ItemStack safe = item != null ? item : new ItemStack(Material.BARRIER);
        com.github.retrooper.packetevents.protocol.item.ItemStack peItem = SpigotConversionUtil.fromBukkitItemStack(safe);
        List<EntityData<?>> meta = new ArrayList<>(12);
        meta.add(new EntityData<>(8, EntityDataTypes.INT, 0));
        meta.add(new EntityData<>(9, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(10, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(11, EntityDataTypes.VECTOR3F, translation != null ? translation : new Vector3f(0, 0, 0)));
        meta.add(new EntityData<>(12, EntityDataTypes.VECTOR3F, scale != null ? scale : new Vector3f(1, 1, 1)));
        meta.add(new EntityData<>(13, EntityDataTypes.QUATERNION, leftRotation != null ? leftRotation : Math3D.identityQuat()));
        meta.add(new EntityData<>(14, EntityDataTypes.QUATERNION, Math3D.identityQuat()));
        meta.add(new EntityData<>(15, EntityDataTypes.BYTE, BILLBOARD_FIXED));
        meta.add(new EntityData<>(16, EntityDataTypes.INT, config.getPackedBrightness()));
        meta.add(new EntityData<>(17, EntityDataTypes.FLOAT, 2.0f));
        meta.add(new EntityData<>(23, EntityDataTypes.ITEMSTACK, peItem));
        meta.add(new EntityData<>(24, EntityDataTypes.BYTE, displayTransform));

        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public int spawnBlockDisplay(
            Player viewer,
            Vector3d position,
            float yaw,
            float pitch,
            BlockData blockData,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        int id = EntityIdAllocator.next();
        WrapperPlayServerSpawnEntity spawn = new WrapperPlayServerSpawnEntity(
                id,
                Optional.of(UUID.randomUUID()),
                EntityTypes.BLOCK_DISPLAY,
                position,
                pitch,
                yaw,
                yaw,
                0,
                Optional.empty()
        );
        send(viewer, spawn);
        updateBlockDisplay(viewer, id, blockData, translation, scale, leftRotation, interpolationTicks);
        return id;
    }

    public void updateBlockDisplay(
            Player viewer,
            int entityId,
            BlockData blockData,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        BlockData safe = blockData != null ? blockData : Material.BLACK_CONCRETE.createBlockData();
        int globalId = SpigotConversionUtil.fromBukkitBlockData(safe).getGlobalId();
        List<EntityData<?>> meta = new ArrayList<>(11);
        meta.add(new EntityData<>(8, EntityDataTypes.INT, 0));
        meta.add(new EntityData<>(9, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(10, EntityDataTypes.INT, Math.max(0, interpolationTicks)));
        meta.add(new EntityData<>(11, EntityDataTypes.VECTOR3F, translation != null ? translation : new Vector3f(0, 0, 0)));
        meta.add(new EntityData<>(12, EntityDataTypes.VECTOR3F, scale != null ? scale : new Vector3f(1, 1, 1)));
        meta.add(new EntityData<>(13, EntityDataTypes.QUATERNION, leftRotation != null ? leftRotation : Math3D.identityQuat()));
        meta.add(new EntityData<>(14, EntityDataTypes.QUATERNION, Math3D.identityQuat()));
        meta.add(new EntityData<>(15, EntityDataTypes.BYTE, BILLBOARD_FIXED));
        meta.add(new EntityData<>(16, EntityDataTypes.INT, config.getPackedBrightness()));
        meta.add(new EntityData<>(17, EntityDataTypes.FLOAT, 2.0f));
        meta.add(new EntityData<>(23, EntityDataTypes.BLOCK_STATE, globalId));

        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public void updateTransform(
            Player viewer,
            int entityId,
            Vector3f translation,
            Vector3f scale,
            Quaternion4f leftRotation,
            int interpolationTicks
    ) {
        List<EntityData<?>> meta = List.of(
                new EntityData<>(8, EntityDataTypes.INT, 0),
                new EntityData<>(9, EntityDataTypes.INT, Math.max(0, interpolationTicks)),
                new EntityData<>(11, EntityDataTypes.VECTOR3F, translation),
                new EntityData<>(12, EntityDataTypes.VECTOR3F, scale),
                new EntityData<>(13, EntityDataTypes.QUATERNION, leftRotation != null ? leftRotation : Math3D.identityQuat())
        );
        send(viewer, new WrapperPlayServerEntityMetadata(entityId, meta));
    }

    public void teleport(Player viewer, int entityId, Vector3d pos, float yaw, float pitch) {
        WrapperPlayServerEntityTeleport tp = new WrapperPlayServerEntityTeleport(entityId, pos, yaw, pitch, false);
        send(viewer, tp);
    }

    public void destroy(Player viewer, int... entityIds) {
        if (entityIds == null || entityIds.length == 0) return;
        send(viewer, new WrapperPlayServerDestroyEntities(entityIds));
    }

    public void destroy(Player viewer, Collection<Integer> entityIds) {
        if (entityIds == null || entityIds.isEmpty()) return;
        int[] arr = new int[entityIds.size()];
        int i = 0;
        for (int id : entityIds) {
            arr[i++] = id;
        }
        send(viewer, new WrapperPlayServerDestroyEntities(arr));
    }

    public static byte parseDisplayTransform(String name) {
        if (name == null) return 8;
        return switch (name.trim().toUpperCase()) {
            case "NONE" -> 0;
            case "THIRD_PERSON_LEFT_HAND" -> 1;
            case "THIRD_PERSON_RIGHT_HAND" -> 2;
            case "FIRST_PERSON_LEFT_HAND" -> 3;
            case "FIRST_PERSON_RIGHT_HAND" -> 4;
            case "HEAD" -> 5;
            case "GUI" -> 6;
            case "GROUND" -> 7;
            default -> 8;
        };
    }

    public static byte parseBillboard(String name) {
        if (name == null) return BILLBOARD_FIXED;
        return switch (name.trim().toUpperCase()) {
            case "VERTICAL" -> BILLBOARD_VERTICAL;
            case "HORIZONTAL" -> BILLBOARD_HORIZONTAL;
            case "CENTER" -> BILLBOARD_CENTER;
            default -> BILLBOARD_FIXED;
        };
    }
}
