package dev.holostats.packet;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAnimation;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;
import dev.holostats.scheduler.TaskScheduler;
import org.bukkit.entity.Player;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

public final class PacketInputListener extends PacketListenerAbstract {
    public enum ClickButton {
        LEFT, RIGHT
    }
    private final TaskScheduler scheduler;
    private final BiConsumer<Player, ClickButton> clickHandler;
    private final Map<UUID, Long> lastPacketClickMs = new ConcurrentHashMap<>();

    public PacketInputListener(TaskScheduler scheduler, BiConsumer<Player, ClickButton> clickHandler) {
        super(PacketListenerPriority.NORMAL);
        this.scheduler = scheduler;
        this.clickHandler = clickHandler;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        Object playerObj = event.getPlayer();
        if (!(playerObj instanceof Player player)) return;

        var type = event.getPacketType();
        if (type == PacketType.Play.Client.ANIMATION) {
            WrapperPlayClientAnimation anim = new WrapperPlayClientAnimation(event);
            if (anim.getHand() == InteractionHand.MAIN_HAND) {
                dispatchDebounced(player, ClickButton.LEFT);
            }
        } else if (type == PacketType.Play.Client.USE_ITEM) {
            WrapperPlayClientUseItem use = new WrapperPlayClientUseItem(event);
            if (use.getHand() == InteractionHand.MAIN_HAND) {
                dispatchDebounced(player, ClickButton.RIGHT);
            }
        } else if (type == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity interact = new WrapperPlayClientInteractEntity(event);
            if (interact.getEntityId() >= 1_500_000_000) {
                event.setCancelled(true);
                ClickButton btn = interact.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK
                        ? ClickButton.LEFT : ClickButton.RIGHT;
                dispatchDebounced(player, btn);
            }
        }
    }

    public void notifyBukkitClick(Player player, ClickButton button) {
        dispatchDebounced(player, button);
    }

    private void dispatchDebounced(Player player, ClickButton button) {
        long now = System.currentTimeMillis();
        Long prev = lastPacketClickMs.put(player.getUniqueId(), now);
        if (prev != null && (now - prev) < 60L) {
            return;
        }
        scheduler.runAtEntity(player, () -> {
            if (player.isOnline()) {
                clickHandler.accept(player, button);
            }
        });
    }

    public void clearPlayer(UUID uuid) {
        lastPacketClickMs.remove(uuid);
    }
}
