package dev.holostats.preset;

import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import dev.holostats.config.ConfigManager;
import dev.holostats.packet.FakePlayerNpc;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.packet.PacketInputListener;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.Math3D;
import dev.holostats.util.SkinService;
import dev.holostats.util.TextProcessor;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
public final class HologramSession {
    private final Player viewer;
    private OfflinePlayer target;
    private PresetModel.Preset preset;
    private final World world;
    private Math3D.Frame anchorFrame;
    private final boolean animateSummon;
    private final boolean stationOrScene;
    private final ConfigManager config;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final SkinService skins;
    private final CustomItemResolver items;
    private final TaskScheduler scheduler;
    private final Consumer<String> presetSwitchCallback;
    private final Runnable closeCallback;

    private String selectedCategoryId = "";
    private String selectedCategoryName = "";
    private int currentPage = 1;
    private int maxPage = 1;
    private String selectedTimeframeId = "daily";
    private String selectedTimeframeLabel = "DAILY";
    private String selectedTimeframeSubtitle = "Today";

    private int ageTicks = 0;
    private int lastRefreshTick = 0;
    private int lastClickTick = -100;
    private boolean closing = false;
    private int closeStartTick = 0;
    private boolean destroyed = false;

    private String hoveredHitboxId = null;

    private final Map<String, RenderedElement> rendered = new LinkedHashMap<>();
    private final List<String> spawnOrder = new ArrayList<>();
    private final List<Math3D.Hitbox3D> activeHitboxes = new ArrayList<>();
    private final Map<String, Runnable> clickActions = new HashMap<>();
    private final Map<String, HoverVisual> hoverVisuals = new HashMap<>();

    private record HoverVisual(int bgEntityId, int textEntityId, int itemEntityId,
                               int normalBg, int hoverBg,
                               Component normalText, Component hoverText,
                               float normalScale, float hoverScale,
                               ItemStack normalItem, ItemStack hoverItem,
                               byte itemTransform, Quaternion4f itemRot, Vector3f itemTranslation) {}

    private static final class RenderedElement {
        final PresetModel.ElementSpec spec;
        final List<Integer> entityIds = new ArrayList<>();
        FakePlayerNpc npc;
        int spawnTick;
        boolean entered;

        final Map<Integer, BaseEntityTransform> baseTransforms = new LinkedHashMap<>();

        RenderedElement(PresetModel.ElementSpec spec, int spawnTick) {
            this.spec = spec;
            this.spawnTick = spawnTick;
        }
    }

    private record BaseEntityTransform(Vector3d basePos, float yaw, float pitch,
                                       Vector3f baseTranslation, Vector3f baseScale,
                                       Quaternion4f baseRot, int baseBgArgb, boolean isText) {}

    public HologramSession(
            Player viewer,
            OfflinePlayer target,
            PresetModel.Preset preset,
            World world,
            Math3D.Frame anchorFrame,
            boolean animateSummon,
            boolean stationOrScene,
            ConfigManager config,
            PacketDisplayEngine display,
            TextProcessor text,
            SkinService skins,
            CustomItemResolver items,
            TaskScheduler scheduler,
            Consumer<String> presetSwitchCallback,
            Runnable closeCallback
    ) {
        this.viewer = viewer;
        this.target = target;
        this.preset = preset;
        this.world = world;
        this.anchorFrame = anchorFrame;
        this.animateSummon = animateSummon;
        this.stationOrScene = stationOrScene;
        this.config = config;
        this.display = display;
        this.text = text;
        this.skins = skins;
        this.items = items;
        this.scheduler = scheduler;
        this.presetSwitchCallback = presetSwitchCallback;
        this.closeCallback = closeCallback;

        initDefaultsFromPreset();
    }

    private void initDefaultsFromPreset() {
        maxPage = 1;
        for (PresetModel.ElementSpec el : preset.elements().values()) {
            if (el.type() == PresetModel.ElementType.CAROUSEL) {
                maxPage = Math.max(maxPage, el.maxPages());
            } else if (el.type() == PresetModel.ElementType.TABS) {
                selectedTimeframeId = el.defaultTab();
                for (PresetModel.TabEntry tab : el.tabs()) {
                    if (tab.id().equalsIgnoreCase(selectedTimeframeId)) {
                        selectedTimeframeLabel = tab.label();
                        selectedTimeframeSubtitle = tab.subtitle();
                        break;
                    }
                }
            }
        }
    }

    public Player getViewer() { return viewer; }
    public OfflinePlayer getTarget() { return target; }
    public PresetModel.Preset getPreset() { return preset; }
    public World getWorld() { return world; }
    public Math3D.Frame getAnchorFrame() { return anchorFrame; }
    public boolean isDestroyed() { return destroyed; }
    public boolean isClosing() { return closing; }
    public boolean isStationOrScene() { return stationOrScene; }

    public void setTarget(OfflinePlayer newTarget) {
        this.target = newTarget;
        rebuildAllImmediate();
    }

    public void updateAnchor(Math3D.Frame newFrame) {
        this.anchorFrame = newFrame;
        rebuildAllImmediate();
    }

    public void updatePresetLive(PresetModel.Preset newPreset) {
        this.preset = newPreset;
        initDefaultsFromPreset();
        rebuildAllImmediate();
    }

    public void spawn() {
        if (destroyed || !viewer.isOnline()) return;
        if (!stationOrScene) {
            config.playSound(viewer, "open");
        }

        List<PresetModel.ElementSpec> capturedElements = new ArrayList<>(preset.elements().values());

        if (!animateSummon || !config.isSummonEnabled()) {
            for (PresetModel.ElementSpec el : capturedElements) {
                spawnElement(el, false);
            }
            return;
        }

        for (int wave = 1; wave <= 4; wave++) {
            final int w = wave;
            List<PresetModel.ElementSpec> waveCopy = new ArrayList<>(capturedElements);
            waveCopy.removeIf(e -> e.wave() != w);
            if (waveCopy.isEmpty()) continue;

            long waveDelay = switch (w) {
                case 1 -> 0L;
                case 2 -> config.getCenterDelayTicks();
                case 3 -> config.getPanelsDelayTicks();
                default -> config.getCarouselDelayTicks();
            };

            if (waveDelay <= 0L) {
                spawnWave(waveCopy, w);
            } else {
                scheduler.runAtEntityLater(viewer, () -> {
                    if (!destroyed && !closing && viewer.isOnline()) {
                        spawnWave(waveCopy, w);
                    }
                }, waveDelay);
            }
        }

        if (config.isParticlesEnabled()) {
            spawnSummonRingParticles();
        }
    }

    private void spawnWave(List<PresetModel.ElementSpec> elements, int wave) {
        for (PresetModel.ElementSpec el : elements) {
            int elDelay = el.animation().enterDelay();
            if (elDelay > 0 && el.type() != PresetModel.ElementType.STATUE) {
                scheduler.runAtEntityLater(viewer, () -> {
                    if (!destroyed && !closing && viewer.isOnline()) {
                        spawnElement(el, true);
                    }
                }, elDelay);
            } else {
                spawnElement(el, true);
            }
        }
        if (!stationOrScene) {
            config.playSound(viewer, wave >= 3 ? "summon-finish" : "summon-step");
        }
    }

    private void spawnSummonRingParticles() {
        int points = config.getRingPoints();
        Particle.DustOptions dust = new Particle.DustOptions(
                ColorUtil.toBukkitColor(config.resolveThemeTokens(config.getDustColor(), preset.themeOverrides()), org.bukkit.Color.RED),
                config.getDustSize()
        );
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            double rx = Math.cos(angle) * 1.4;
            double rz = Math.sin(angle) * 1.4;
            Vector3d wp = anchorFrame.toWorld(rx, 0.25, rz);
            viewer.spawnParticle(Particle.DUST, wp.x, wp.y, wp.z, 1, 0, 0, 0, 0, dust);
        }
    }

    public void tick(int deltaTicks) {
        if (destroyed || !viewer.isOnline()) return;
        ageTicks += deltaTicks;

        if (closing) {
            int elapsed = ageTicks - closeStartTick;
            if (elapsed >= 12) {
                destroy();
            }
            return;
        }

        for (RenderedElement re : rendered.values()) {
            if (re.npc != null) {
                if (re.spec.lookAtViewer()) {
                    re.npc.lookAt(viewer, display);
                } else if (Math.abs(re.spec.spinSpeed()) > 1e-4f) {
                    float spinYaw = Math3D.normalizeYaw(anchorFrame.yaw() + ageTicks * re.spec.spinSpeed());
                    re.npc.setRotation(viewer, display, spinYaw, 0.0f);
                }
            }
            tickElementMotion(re);
        }

        updateHover();

        int refreshInterval = config.getPlaceholderRefreshTicks();
        if (refreshInterval > 0 && (ageTicks - lastRefreshTick) >= refreshInterval) {
            lastRefreshTick = ageTicks;
            refreshDynamicText();
        }
    }

    private void tickElementMotion(RenderedElement re) {
        PresetModel.AnimationSpec anim = re.spec.animation();
        if (re.spec.type() == PresetModel.ElementType.STATUE) return;
        boolean hasPreset = anim.motionPreset() != null && !anim.motionPreset().equalsIgnoreCase("none") && anim.motionAmount() > 0.0;
        boolean hasKeyframes = anim.keyframes() != null && anim.keyframes().size() >= 2;
        if (!hasPreset && !hasKeyframes) return;

        double tSec = (ageTicks - re.spawnTick) * 0.05 * anim.motionSpeed();
        float amt = (float) anim.motionAmount();
        float dx = 0, dy = 0, dz = 0;
        float scaleMul = 1.0f;
        float rotYaw = 0, rotPitch = 0, rotRoll = 0;

        if (hasKeyframes) {
            List<PresetModel.KeyframeSpec> kfs = anim.keyframes();
            int totalLen = Math.max(1, kfs.get(kfs.size() - 1).tick());
            int localTick = Math.floorMod((int) Math.round((ageTicks - re.spawnTick) * anim.motionSpeed()), totalLen);
            PresetModel.KeyframeSpec prev = kfs.get(0);
            PresetModel.KeyframeSpec next = kfs.get(kfs.size() - 1);
            for (int i = 0; i < kfs.size() - 1; i++) {
                if (localTick >= kfs.get(i).tick() && localTick <= kfs.get(i + 1).tick()) {
                    prev = kfs.get(i);
                    next = kfs.get(i + 1);
                    break;
                }
            }
            double span = Math.max(1, next.tick() - prev.tick());
            double u = Math3D.ease(next.easing(), (localTick - prev.tick()) / span);
            dx = (float) lerp(prev.offset().x(), next.offset().x(), u);
            dy = (float) lerp(prev.offset().y(), next.offset().y(), u);
            dz = (float) lerp(prev.offset().z(), next.offset().z(), u);
            rotYaw = (float) lerp(prev.rotation().y(), next.rotation().y(), u);
            rotPitch = (float) lerp(prev.rotation().x(), next.rotation().x(), u);
            rotRoll = (float) lerp(prev.rotation().z(), next.rotation().z(), u);
            scaleMul = (float) lerp(prev.scale(), next.scale(), u);
        } else {
            switch (anim.motionPreset().toLowerCase(Locale.ROOT)) {
                case "float" -> dy = (float) (Math.sin(tSec * 2.2) * 0.045 * amt);
                case "sway" -> dx = (float) (Math.sin(tSec * 1.8) * 0.055 * amt);
                case "spin" -> rotYaw = (float) ((tSec * 75.0 * amt) % 360.0);
                case "pulse" -> scaleMul = 1.0f + (float) (Math.sin(tSec * 3.0) * 0.06 * amt);
                case "bounce" -> dy = (float) (Math.abs(Math.sin(tSec * 2.8)) * 0.06 * amt);
                case "drift" -> {
                    dx = (float) (Math.sin(tSec * 1.4) * 0.04 * amt);
                    dy = (float) (Math.cos(tSec * 1.9) * 0.035 * amt);
                    dz = (float) (Math.sin(tSec * 1.1) * 0.025 * amt);
                }
                default -> {}
            }
        }

        for (var entry : re.baseTransforms.entrySet()) {
            int eid = entry.getKey();
            BaseEntityTransform bt = entry.getValue();
            Vector3f tr = new Vector3f(bt.baseTranslation().x + dx, bt.baseTranslation().y + dy, bt.baseTranslation().z + dz);
            Vector3f sc = new Vector3f(bt.baseScale().x * scaleMul, bt.baseScale().y * scaleMul, bt.baseScale().z * scaleMul);
            Quaternion4f rot = (rotYaw != 0 || rotPitch != 0 || rotRoll != 0)
                    ? Math3D.eulerDegreesToQuaternion(rotYaw, rotPitch, rotRoll)
                    : bt.baseRot();
            display.updateTransform(viewer, eid, tr, sc, rot, config.getInterpolationTicks());
        }
    }

    private void updateHover() {
        Location eye = viewer.getEyeLocation();
        Vector rayOrigin = eye.toVector();
        Vector rayDir = eye.getDirection().normalize();
        double maxDist = config.getRaycastMaxDistance();

        String bestId = null;
        double bestDist = Double.MAX_VALUE;
        for (Math3D.Hitbox3D hb : activeHitboxes) {
            double t = hb.intersect(rayOrigin, rayDir, maxDist);
            if (t >= 0.0 && t < bestDist) {
                bestDist = t;
                bestId = hb.id();
            }
        }

        if (java.util.Objects.equals(bestId, hoveredHitboxId)) {
            return;
        }
        String prevId = hoveredHitboxId;
        hoveredHitboxId = bestId;

        if (prevId != null) {
            applyHoverVisual(prevId, false);
        }
        if (bestId != null) {
            applyHoverVisual(bestId, true);
            config.playSound(viewer, "hover");
        }
    }

    private void applyHoverVisual(String id, boolean hovered) {
        HoverVisual hv = hoverVisuals.get(id);
        if (hv == null) return;
        if (hv.bgEntityId() > 0 && hv.normalBg() != hv.hoverBg()) {
            display.updateTextOnly(viewer, hv.bgEntityId(), Component.text("  "), hovered ? hv.hoverBg() : hv.normalBg());
        }
        if (hv.textEntityId() > 0 && hv.hoverText() != null) {
            display.updateTextOnly(viewer, hv.textEntityId(), hovered ? hv.hoverText() : hv.normalText(), 0x00000000);
        }
        if (hv.itemEntityId() > 0 && hv.hoverScale() != hv.normalScale()) {
            float sc = hovered ? hv.hoverScale() : hv.normalScale();
            ItemStack item = hovered && hv.hoverItem() != null ? hv.hoverItem() : hv.normalItem();
            display.updateItemDisplay(viewer, hv.itemEntityId(), item, hv.itemTransform(),
                    hv.itemTranslation(), new Vector3f(sc, sc, sc), hv.itemRot(), config.getInterpolationTicks());
        }
    }

    public boolean handleClick(PacketInputListener.ClickButton button) {
        if (destroyed || closing || !viewer.isOnline()) return false;
        if (button == PacketInputListener.ClickButton.LEFT && !config.isLeftClickActivates()) return false;
        if (button == PacketInputListener.ClickButton.RIGHT && !config.isRightClickActivates()) return false;
        if ((ageTicks - lastClickTick) < config.getClickCooldownTicks()) return false;

        updateHover();
        if (hoveredHitboxId == null) return false;
        Runnable action = clickActions.get(hoveredHitboxId);
        if (action == null) return false;

        lastClickTick = ageTicks;
        action.run();
        return true;
    }

    public void closeAnimated() {
        if (destroyed || closing) return;
        closing = true;
        closeStartTick = ageTicks;
        if (!stationOrScene) {
            config.playSound(viewer, "close");
        }

        List<String> lifo = new ArrayList<>(spawnOrder);
        java.util.Collections.reverse(lifo);
        int delayStep = 0;
        for (String elId : lifo) {
            RenderedElement re = rendered.get(elId);
            if (re == null || re.spec.type() == PresetModel.ElementType.STATUE) continue;
            String exitMode = resolveExitMode(re.spec.animation());
            if ("none".equalsIgnoreCase(exitMode)) continue;
            int ticks = Math.min(10, re.spec.animation().enterTicks());
            int d = delayStep;
            delayStep += 1;
            scheduler.runAtEntityLater(viewer, () -> {
                if (destroyed || !viewer.isOnline()) return;
                playExitGlide(re, exitMode, ticks);
            }, Math.max(1, d));
        }

        scheduler.runAtEntityLater(viewer, this::destroy, 12L);
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        List<Integer> allIds = new ArrayList<>();
        for (RenderedElement re : rendered.values()) {
            allIds.addAll(re.entityIds);
            if (re.npc != null) {
                re.npc.destroy(viewer, display);
            }
        }
        display.destroy(viewer, allIds);
        rendered.clear();
        spawnOrder.clear();
        activeHitboxes.clear();
        clickActions.clear();
        hoverVisuals.clear();
        hoveredHitboxId = null;
        if (closeCallback != null) {
            closeCallback.run();
        }
    }

    private void rebuildAllImmediate() {
        if (destroyed || !viewer.isOnline()) return;
        List<Integer> oldIds = new ArrayList<>();
        for (RenderedElement re : rendered.values()) {
            oldIds.addAll(re.entityIds);
            if (re.npc != null) re.npc.destroy(viewer, display);
        }
        display.destroy(viewer, oldIds);
        rendered.clear();
        spawnOrder.clear();
        activeHitboxes.clear();
        clickActions.clear();
        hoverVisuals.clear();
        hoveredHitboxId = null;

        for (PresetModel.ElementSpec el : preset.elements().values()) {
            spawnElement(el, false);
        }
    }

    private void rebuildElement(String elementId, boolean playSwitch) {
        if (destroyed || !viewer.isOnline()) return;
        PresetModel.ElementSpec spec = preset.elements().get(elementId);
        if (spec == null) return;
        RenderedElement old = rendered.remove(elementId);
        if (old != null) {
            display.destroy(viewer, old.entityIds);
            if (old.npc != null) old.npc.destroy(viewer, display);
        }
        activeHitboxes.removeIf(hb -> hb.id().equals(elementId) || hb.id().startsWith(elementId + ":"));
        clickActions.keySet().removeIf(k -> k.equals(elementId) || k.startsWith(elementId + ":"));
        hoverVisuals.keySet().removeIf(k -> k.equals(elementId) || k.startsWith(elementId + ":"));
        spawnElement(spec, playSwitch);
    }

    private void refreshDynamicText() {
        for (PresetModel.ElementSpec el : preset.elements().values()) {
            if (el.type() == PresetModel.ElementType.PANEL
                    || el.type() == PresetModel.ElementType.CARD
                    || el.type() == PresetModel.ElementType.TEXT) {
                rebuildElement(el.id(), false);
            }
        }
    }

    private TextProcessor.Context currentContext() {
        return new TextProcessor.Context(
                target,
                selectedCategoryId,
                selectedCategoryName,
                currentPage,
                maxPage,
                selectedTimeframeId,
                selectedTimeframeLabel,
                selectedTimeframeSubtitle,
                preset.themeOverrides()
        );
    }

    private void spawnElement(PresetModel.ElementSpec el, boolean playEnter) {
        RenderedElement re = new RenderedElement(el, ageTicks);
        Math3D.Frame elFrame = anchorFrame.child(
                el.offset().x(), el.offset().y(), el.offset().z(),
                el.yawAngle(), el.pitchAngle()
        );
        TextProcessor.Context ctx = currentContext();

        switch (el.type()) {
            case PANEL -> renderPanel(re, elFrame, ctx);
            case TEXT -> renderText(re, elFrame, ctx);
            case BUTTON -> renderButton(re, elFrame, ctx);
            case ITEM -> renderItem(re, elFrame, ctx);
            case STATUE -> renderStatue(re, elFrame);
            case PEDESTAL -> renderPedestal(re, elFrame, ctx);
            case CARD -> renderCard(re, elFrame, ctx);
            case CAROUSEL -> renderCarousel(re, elFrame, ctx);
            case TABS -> renderTabs(re, elFrame, ctx);
        }

        rendered.put(el.id(), re);
        if (!spawnOrder.contains(el.id())) {
            spawnOrder.add(el.id());
        }

        if (playEnter && el.type() != PresetModel.ElementType.STATUE) {
            String enterMode = el.animation().enter();
            if (enterMode != null && !enterMode.equalsIgnoreCase("none")) {
                applyEnterGlide(re, enterMode, el.animation().enterTicks());
            }
        }
    }

    private void renderPanel(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        float w = el.width() * f.scale();
        float h = el.height() * f.scale();
        int outerArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.outerColor(), preset.themeOverrides()), 0xEE08080C);
        int innerArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.innerColor(), preset.themeOverrides()), 0xEE101117);
        int stripeArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.stripeColor(), preset.themeOverrides()), 0xFFE62228);

        int outerId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), w, h, outerArgb, config.getInterpolationTicks());
        track(re, outerId, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(w * 4f, h * 4f, 1f), outerArgb, false);

        float iw = Math.max(0.05f, w - 0.03f * f.scale());
        float ih = Math.max(0.05f, h - 0.03f * f.scale());
        Vector3d innerPos = f.toWorld(0, 0, 0.004);
        int innerId = display.spawnQuad(viewer, innerPos, f.yaw(), f.pitch(), iw, ih, innerArgb, config.getInterpolationTicks());
        track(re, innerId, innerPos, f.yaw(), f.pitch(), new Vector3f(0, -ih * 0.5f, 0), new Vector3f(iw * 4f, ih * 4f, 1f), innerArgb, false);

        if (el.topStripe()) {
            float sw = w * 0.92f;
            float sh = 0.032f * f.scale();
            Vector3d stripePos = f.toWorld(0, (el.height() * 0.5) - 0.04, 0.009);
            int stripeId = display.spawnQuad(viewer, stripePos, f.yaw(), f.pitch(), sw, sh, stripeArgb, config.getInterpolationTicks());
            track(re, stripeId, stripePos, f.yaw(), f.pitch(), new Vector3f(0, -sh * 0.5f, 0), new Vector3f(sw * 4f, sh * 4f, 1f), stripeArgb, false);
        }

        if (el.checkerboard()) {
            int ca = ColorUtil.parseArgb(config.resolveThemeTokens("{checker-a}", preset.themeOverrides()), 0xFF1B1826);
            int cb = ColorUtil.parseArgb(config.resolveThemeTokens("{checker-b}", preset.themeOverrides()), 0xFF131019);
            int rows = 4, cols = 4;
            float tw = iw / cols, th = ih / rows;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    double lx = -el.width() * 0.5 + (c + 0.5) * (el.width() / cols);
                    double ly = -el.height() * 0.5 + (r + 0.5) * (el.height() / rows);
                    int col = ((r + c) % 2 == 0) ? ca : cb;
                    Vector3d tp = f.toWorld(lx, ly, 0.006);
                    int tid = display.spawnQuad(viewer, tp, f.yaw(), f.pitch(), tw * 0.96f, th * 0.96f, col, config.getInterpolationTicks());
                    track(re, tid, tp, f.yaw(), f.pitch(), new Vector3f(0, -th * 0.48f, 0), new Vector3f(tw * 3.84f, th * 3.84f, 1f), col, false);
                }
            }
        }

        List<PresetModel.LineSpec> linesToShow = (!selectedCategoryId.isEmpty() && !el.selectedViewLines().isEmpty())
                ? el.selectedViewLines()
                : el.lines();

        for (PresetModel.LineSpec line : linesToShow) {
            if (line.progressBar()) {
                double val = text.evaluateNumericPlaceholder(line.progressPlaceholder(), target);
                double frac = Math.max(0.02, Math.min(1.0, val / Math.max(1.0, line.progressMax())));
                float barW = w * 0.80f;
                float barH = 0.045f * f.scale();
                int trackCol = ColorUtil.parseArgb(config.resolveThemeTokens("{track}", preset.themeOverrides()), 0xFF34323E);
                Vector3d bp = f.toWorld(0, line.yOffset(), line.zOffset());
                int trId = display.spawnQuad(viewer, bp, f.yaw(), f.pitch(), barW, barH, trackCol, config.getInterpolationTicks());
                track(re, trId, bp, f.yaw(), f.pitch(), new Vector3f(0, -barH * 0.5f, 0), new Vector3f(barW * 4f, barH * 4f, 1f), trackCol, false);
                float fillW = (float) (barW * frac);
                float shiftX = -(barW - fillW) * 0.5f;
                Vector3d fp = f.toWorld(0, line.yOffset(), line.zOffset() + 0.004);
                int flId = display.spawnQuad(viewer, fp, f.yaw(), f.pitch(), fillW, barH, stripeArgb, config.getInterpolationTicks());
                display.updateQuadShifted(viewer, flId, fillW, barH, shiftX, stripeArgb, config.getInterpolationTicks());
                track(re, flId, fp, f.yaw(), f.pitch(), new Vector3f(shiftX, -barH * 0.5f, 0), new Vector3f(fillW * 4f, barH * 4f, 1f), stripeArgb, false);
                continue;
            }
            String resolved = text.resolveString(line.text(), ctx);

            if (!selectedCategoryId.isEmpty() && !el.panelStats().isEmpty()) {
                for (PresetModel.PanelStatSpec st : el.panelStats()) {
                    if (!st.valuePattern().isEmpty() && line.text().contains(st.valuePattern())) {
                        String pageOverride = st.resolvePattern(selectedCategoryId, currentPage);
                        resolved = text.resolveString(line.text().replace(st.valuePattern(), pageOverride), ctx);
                    }
                }
            }
            float fitted = ColorUtil.computeFittedScale(resolved, line.scale() * f.scale(), w * 0.90f);
            Component comp = text.parseRich(resolved);
            Vector3d lp = f.toWorld(0, line.yOffset(), line.zOffset());
            int lid = display.spawnTextDisplay(
                    viewer, lp, f.yaw(), f.pitch(), comp, 260, 0x00000000, (byte) -1,
                    true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * fitted, 0), new Vector3f(fitted, fitted, fitted),
                    Math3D.identityQuat(), config.getInterpolationTicks()
            );
            track(re, lid, lp, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * fitted, 0), new Vector3f(fitted, fitted, fitted), 0, true);
        }

        if (!el.action().isBlank()) {
            activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.02, el.width(), el.height()));
            clickActions.put(el.id(), () -> executeAction(el.action()));
        }
    }

    private void renderText(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        String resolved = text.resolveString(el.text(), ctx);
        Component comp = text.parseRich(resolved);
        int bg = ColorUtil.parseArgb(config.resolveThemeTokens(el.background(), preset.themeOverrides()), 0x00000000);
        float sc = el.scale() * f.scale();
        int eid = display.spawnTextDisplay(
                viewer, f.origin(), f.yaw(), f.pitch(), comp, el.lineWidth(), bg, (byte) -1,
                el.shadow(), false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, eid, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc), bg, true);

        if (!el.action().isBlank()) {
            double estW = Math.max(0.6, ColorUtil.measureVisiblePixelWidth(resolved) * 0.025 * el.scale());
            activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.02, estW, 0.35 * el.scale()));
            clickActions.put(el.id(), () -> executeAction(el.action()));
        }
    }

    private void renderButton(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        int normalBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.background(), preset.themeOverrides()), 0x00000000);
        int hoverBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.hoverBackground(), preset.themeOverrides()), 0x44E62228);
        float w = el.width() * f.scale();
        float h = el.height() * f.scale();

        int bgId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), w, h, normalBg, config.getInterpolationTicks());
        track(re, bgId, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(w * 4f, h * 4f, 1f), normalBg, false);

        Component normalText = text.render(el.label(), ctx);
        Component hoverText = el.hoverLabel().isBlank() ? normalText : text.render(el.hoverLabel(), ctx);
        float sc = el.scale() * f.scale();
        Vector3d tp = f.toWorld(0, 0, 0.01);
        int tid = display.spawnTextDisplay(
                viewer, tp, f.yaw(), f.pitch(), normalText, 180, 0x00000000, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, tid, tp, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc), 0, true);

        activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.02, Math.max(0.4, el.width()), Math.max(0.35, el.height())));
        hoverVisuals.put(el.id(), new HoverVisual(bgId, tid, -1, normalBg, hoverBg, normalText, hoverText, sc, sc, null, null, (byte) 8, Math3D.identityQuat(), new Vector3f(0, 0, 0)));
        clickActions.put(el.id(), () -> {
            config.playSound(viewer, "button-click");
            executeAction(el.action());
        });
    }

    private void renderItem(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        String owner = text.resolveString(el.skullOwner(), ctx);
        ItemStack stack = items.resolve(el.material(), "DIAMOND_SWORD", el.customModelData(), el.enchanted(), owner);
        float sc = el.scale() * f.scale();
        Quaternion4f rot = Math3D.eulerDegreesToQuaternion(180f, el.pitchAngle(), el.rollAngle());
        int id = display.spawnItemDisplay(
                viewer, f.origin(), f.yaw(), f.pitch(), stack,
                PacketDisplayEngine.parseDisplayTransform(el.displayTransform()),
                new Vector3f(0, 0, 0), new Vector3f(sc, sc, sc), rot, config.getInterpolationTicks()
        );
        track(re, id, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, 0, 0), new Vector3f(sc, sc, sc), rot, 0, false);

        if (!el.action().isBlank()) {
            activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.02, Math.max(0.45, sc), Math.max(0.45, sc)));
            clickActions.put(el.id(), () -> executeAction(el.action()));
        }
    }

    private void renderStatue(RenderedElement re, Math3D.Frame f) {
        PresetModel.ElementSpec el = re.spec;
        SkinService.SkinData skin = skins.getForTarget(target);
        Map<EquipmentSlot, ItemStack> eq = new EnumMap<>(EquipmentSlot.class);
        for (var entry : el.equipment().entrySet()) {
            ItemStack item = items.resolveSimple(entry.getValue(), null);
            if (item == null) continue;
            EquipmentSlot slot = switch (entry.getKey()) {
                case "helmet" -> EquipmentSlot.HELMET;
                case "chestplate" -> EquipmentSlot.CHEST_PLATE;
                case "leggings" -> EquipmentSlot.LEGGINGS;
                case "boots" -> EquipmentSlot.BOOTS;
                case "main-hand", "mainhand" -> EquipmentSlot.MAIN_HAND;
                case "off-hand", "offhand" -> EquipmentSlot.OFF_HAND;
                default -> null;
            };
            if (slot != null) eq.put(slot, item);
        }
        FakePlayerNpc npc = new FakePlayerNpc(skin, f.origin(), f.yaw(), eq);
        npc.spawn(viewer, display, scheduler);
        re.npc = npc;
    }

    private void renderPedestal(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        float w = el.width() * f.scale();
        float h = el.height() * f.scale();
        int stripeArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.stripeColor(), preset.themeOverrides()), 0xFFE62228);

        if (el.flatBar()) {

            int bgArgb = 0xEE0D0D14;
            int barId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), w, h, bgArgb, config.getInterpolationTicks());
            track(re, barId, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(w * 4f, h * 4f, 1f), bgArgb, false);

            float sh = 0.026f * f.scale();
            Vector3d sp = f.toWorld(0, (el.height() * 0.5) - 0.013, 0.008);
            int sid = display.spawnQuad(viewer, sp, f.yaw(), f.pitch(), w, sh, stripeArgb, config.getInterpolationTicks());
            track(re, sid, sp, f.yaw(), f.pitch(), new Vector3f(0, -sh * 0.5f, 0), new Vector3f(w * 4f, sh * 4f, 1f), stripeArgb, false);

            if (!el.label().isBlank()) {
                Component normalTxt = text.render(el.label(), ctx);
                Component hoverTxt = el.hoverLabel().isBlank() ? normalTxt : text.render(el.hoverLabel(), ctx);
                float sc = 0.74f * f.scale();
                Vector3d tp = f.toWorld(0, -0.01, 0.018);
                int tid = display.spawnTextDisplay(
                        viewer, tp, f.yaw(), f.pitch(), normalTxt, 180, 0x00000000, (byte) -1,
                        true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                        new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc),
                        Math3D.identityQuat(), config.getInterpolationTicks()
                );
                track(re, tid, tp, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc), 0, true);

                if (!el.action().isBlank()) {
                    activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.02, el.width(), Math.max(0.32, el.height())));
                    hoverVisuals.put(el.id(), new HoverVisual(barId, tid, -1, bgArgb, 0xEE1A131A, normalTxt, hoverTxt, sc, sc, null, null, (byte) 8, Math3D.identityQuat(), new Vector3f(0, 0, 0)));
                    clickActions.put(el.id(), () -> executeAction(el.action()));
                }
            }
        } else {

            spawnPedestalRing(re, f, el.baseBlock(), 1.10f, 0.14f, 0.0f);
            spawnPedestalRing(re, f, el.innerBlock(), 0.88f, 0.18f, 0.04f);
            spawnPedestalRing(re, f, el.trimBlock(), 1.16f, 0.04f, 0.13f);
            spawnPedestalRing(re, f, el.glowBlock(), 0.55f, 0.05f, 0.17f);
        }
    }

    private void spawnPedestalRing(RenderedElement re, Math3D.Frame f, String matName, float size, float height, float yOff) {
        Material m = Material.matchMaterial(matName != null ? matName : "BLACK_CONCRETE");
        if (m == null || !m.isBlock()) m = Material.BLACK_CONCRETE;
        float s = size * f.scale();
        float h = height * f.scale();
        Vector3d pos = f.toWorld(0, yOff - 0.10, 0);
        int bid = display.spawnBlockDisplay(
                viewer, pos, f.yaw(), 0f, m.createBlockData(),
                new Vector3f(-s * 0.5f, 0f, -s * 0.5f),
                new Vector3f(s, h, s),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, bid, pos, f.yaw(), 0f, new Vector3f(-s * 0.5f, 0f, -s * 0.5f), new Vector3f(s, h, s), 0, false);
    }

    private void renderCard(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        float w = el.width() * f.scale();
        float h = el.height() * f.scale();
        int bg = ColorUtil.parseArgb(config.resolveThemeTokens(el.background(), preset.themeOverrides()), 0xEE0B0B10);
        int hoverBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.hoverBackground(), preset.themeOverrides()), 0xEE191522);

        int bgId;
        if (el.borderEnabled()) {
            int borderArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.borderColor(), preset.themeOverrides()), 0xFF2D9CFF);
            int borderId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), w, h, borderArgb, config.getInterpolationTicks());
            track(re, borderId, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(w * 4f, h * 4f, 1f), borderArgb, false);

            float t = Math.max(0.015f, el.borderThickness()) * f.scale();
            float iw = Math.max(0.08f, w - t * 2.0f);
            float ih = Math.max(0.08f, h - t * 2.0f);
            Vector3d innerPos = f.toWorld(0, 0, 0.005);
            bgId = display.spawnQuad(viewer, innerPos, f.yaw(), f.pitch(), iw, ih, bg, config.getInterpolationTicks());
            track(re, bgId, innerPos, f.yaw(), f.pitch(), new Vector3f(0, -ih * 0.5f, 0), new Vector3f(iw * 4f, ih * 4f, 1f), bg, false);
        } else {
            bgId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), w, h, bg, config.getInterpolationTicks());
            track(re, bgId, f.origin(), f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(w * 4f, h * 4f, 1f), bg, false);
        }

        if (el.sideBarEnabled()) {
            int sideArgb = ColorUtil.parseArgb(config.resolveThemeTokens(el.sideBarColor(), preset.themeOverrides()), 0xFF2D9CFF);
            float sw = Math.max(0.02f, el.sideBarWidth()) * f.scale();
            double barX = "right".equalsIgnoreCase(el.sideBarSide())
                    ? (el.width() * 0.5 + el.sideBarGap())
                    : -(el.width() * 0.5 + el.sideBarGap());
            Vector3d barPos = f.toWorld(barX, 0, 0.002);
            int barId = display.spawnQuad(viewer, barPos, f.yaw(), f.pitch(), sw, h, sideArgb, config.getInterpolationTicks());
            track(re, barId, barPos, f.yaw(), f.pitch(), new Vector3f(0, -h * 0.5f, 0), new Vector3f(sw * 4f, h * 4f, 1f), sideArgb, false);
        }

        PresetModel.IconSpec ic = el.icon();
        int itemId = -1;
        ItemStack iconStack = null;
        float iconScale = ic.scale() * f.scale();
        Quaternion4f iconRot = Math3D.eulerDegreesToQuaternion(180f + ic.rotYaw(), ic.rotPitch(), ic.rotRoll());
        byte iconTransform = PacketDisplayEngine.parseDisplayTransform(ic.displayTransform());

        if (ic.enabled() && ic.material() != null && !ic.material().isBlank()) {
            Vector3d ip = f.toWorld(ic.offset().x(), ic.offset().y(), ic.offset().z());
            if (CustomItemResolver.isTextSpriteSpec(ic.material())) {
                Component spriteComp = text.render(ic.material(), ctx);
                float spScale = Math.max(0.8f, ic.scale() * 3.0f) * f.scale();
                int sid = display.spawnTextDisplay(
                        viewer, ip, f.yaw(), f.pitch(), spriteComp, 100, 0x00000000, (byte) -1,
                        false, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                        new Vector3f(0, -0.10f * spScale, 0), new Vector3f(spScale, spScale, spScale),
                        Math3D.identityQuat(), config.getInterpolationTicks()
                );
                track(re, sid, ip, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * spScale, 0), new Vector3f(spScale, spScale, spScale), 0, true);
            } else {
                iconStack = items.resolve(ic.material(), "DIAMOND_SWORD", ic.customModelData(), ic.enchanted(), null);
                itemId = display.spawnItemDisplay(
                        viewer, ip, f.yaw(), f.pitch(), iconStack, iconTransform,
                        new Vector3f(0, 0, 0), new Vector3f(iconScale, iconScale, iconScale),
                        iconRot, config.getInterpolationTicks()
                );
                track(re, itemId, ip, f.yaw(), f.pitch(), new Vector3f(0, 0, 0), new Vector3f(iconScale, iconScale, iconScale), iconRot, 0, false);
            }
        }

        String rawValTemplate = el.values().get(selectedTimeframeId);
        if (rawValTemplate == null || rawValTemplate.isBlank()) {
            rawValTemplate = !el.valuePattern().isBlank() ? el.valuePattern() : el.value();
        }
        String resolvedVal = text.resolveString(rawValTemplate, ctx);
        String accentHex = config.resolveThemeTokens(el.accentColor(), preset.themeOverrides());
        String resolvedTitle = text.resolveString(el.title(), ctx);
        String displayTitle = (el.titleIcon() != null && !el.titleIcon().isEmpty())
                ? el.titleIcon() + resolvedTitle
                : resolvedTitle;

        double textX = ic.enabled() ? 0.14 : 0.0;
        float fitRatio = ic.enabled() ? 0.62f : 0.84f;
        Vector3d titlePos = f.toWorld(textX, 0.13, 0.022);
        float titleScale = ColorUtil.computeFittedScale(displayTitle, 0.70f * f.scale(), w * fitRatio);
        Component titleComp = text.parseRich("<" + accentHex + ">" + displayTitle + "</" + accentHex + ">");
        int titleId = display.spawnTextDisplay(
                viewer, titlePos, f.yaw(), f.pitch(), titleComp, 200, 0x00000000, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * titleScale, 0), new Vector3f(titleScale, titleScale, titleScale),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, titleId, titlePos, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * titleScale, 0), new Vector3f(titleScale, titleScale, titleScale), 0, true);

        Vector3d valPos = f.toWorld(textX, -0.11, 0.022);
        float valScale = ColorUtil.computeFittedScale(resolvedVal, 1.18f * f.scale(), w * fitRatio);
        Component valComp = text.parseRich("<white><bold>" + resolvedVal + "</bold></white>");
        int valId = display.spawnTextDisplay(
                viewer, valPos, f.yaw(), f.pitch(), valComp, 200, 0x00000000, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * valScale, 0), new Vector3f(valScale, valScale, valScale),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, valId, valPos, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * valScale, 0), new Vector3f(valScale, valScale, valScale), 0, true);

        if (!el.footer().isBlank()) {
            Vector3d fp = f.toWorld(textX, -0.22, 0.022);
            float fsc = 0.56f * f.scale();
            int fid = display.spawnTextDisplay(
                    viewer, fp, f.yaw(), f.pitch(), text.render("<#AAAAAA>" + el.footer() + "</#AAAAAA>", ctx),
                    200, 0x00000000, (byte) -1, true, false,
                    PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * fsc, 0), new Vector3f(fsc, fsc, fsc),
                    Math3D.identityQuat(), config.getInterpolationTicks()
            );
            track(re, fid, fp, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * fsc, 0), new Vector3f(fsc, fsc, fsc), 0, true);
        }

        activeHitboxes.add(Math3D.Hitbox3D.onFrame(el.id(), f, 0, 0, 0.025, el.width(), el.height()));
        hoverVisuals.put(el.id(), new HoverVisual(bgId, -1, itemId, bg, hoverBg, null, null,
                iconScale, iconScale * 1.15f, iconStack, iconStack, iconTransform, iconRot, new Vector3f(0, 0, 0)));
        if (!el.action().isBlank()) {
            clickActions.put(el.id(), () -> executeAction(el.action()));
        }
    }

    private void renderCarousel(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        List<PresetModel.CarouselEntry> pageItems = new ArrayList<>();
        for (PresetModel.CarouselEntry entry : el.categories()) {
            if (entry.page() == currentPage) {
                pageItems.add(entry);
            }
        }
        if (pageItems.isEmpty() && !el.categories().isEmpty()) {
            int start = (currentPage - 1) * el.itemsPerPage();
            for (int i = start; i < Math.min(el.categories().size(), start + el.itemsPerPage()); i++) {
                pageItems.add(el.categories().get(i));
            }
        }

        int count = pageItems.size();
        int leftCount = count / 2;
        String accent = config.resolveThemeTokens("{accent}", preset.themeOverrides());

        for (int i = 0; i < count; i++) {
            PresetModel.CarouselEntry entry = pageItems.get(i);
            boolean isSelected = entry.id().equalsIgnoreCase(selectedCategoryId);

            double lx;
            if (i < leftCount) {
                int idxFromCenter = leftCount - i;
                lx = -(el.splitGap() * 0.5) - (idxFromCenter - 0.5) * el.itemSpacing();
            } else {
                int idxFromCenter = (i - leftCount) + 1;
                lx = (el.splitGap() * 0.5) + (idxFromCenter - 0.5) * el.itemSpacing();
            }
            double normX = lx / Math.max(1.0, (el.splitGap() * 0.5 + leftCount * el.itemSpacing()));
            double lz = Math.abs(normX) * el.arcDepth();
            double ly = isSelected ? 0.08 : 0.0;

            float baseSc = (isSelected ? el.selectedScale() : el.itemScale()) * f.scale();
            float hoverSc = el.selectedScale() * f.scale();
            ItemStack stack = items.resolve(entry.material(), entry.fallbackMaterial(), entry.customModelData(), isSelected, null);
            ItemStack hoverStack = items.resolve(entry.material(), entry.fallbackMaterial(), entry.customModelData(), true, null);

            Vector3d itemPos = f.toWorld(lx, ly + 0.14, lz);
            Quaternion4f rot = Math3D.eulerDegreesToQuaternion(180f, 0f, 0f);
            int iid = display.spawnItemDisplay(
                    viewer, itemPos, f.yaw(), f.pitch(), stack,
                    PacketDisplayEngine.parseDisplayTransform("FIXED"),
                    new Vector3f(0, 0, 0), new Vector3f(baseSc, baseSc, baseSc),
                    rot, config.getInterpolationTicks()
            );
            track(re, iid, itemPos, f.yaw(), f.pitch(), new Vector3f(0, 0, 0), new Vector3f(baseSc, baseSc, baseSc), rot, 0, false);

            String normalLabelStr = isSelected
                    ? "<" + accent + "><bold>" + entry.name() + "</bold></" + accent + ">"
                    : "<#CCCCCC>" + entry.name() + "</#CCCCCC>";
            String hoverLabelStr = "<" + accent + "><bold>" + entry.name() + "</bold></" + accent + ">";
            Component normalLbl = text.parseRich(normalLabelStr);
            Component hoverLbl = text.parseRich(hoverLabelStr);
            float lblSc = (isSelected ? 0.72f : 0.62f) * f.scale();

            Vector3d lblPos = f.toWorld(lx, -0.18, lz + 0.02);
            int tid = display.spawnTextDisplay(
                    viewer, lblPos, f.yaw(), f.pitch(), normalLbl, 140, 0x00000000, (byte) -1,
                    true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc),
                    Math3D.identityQuat(), config.getInterpolationTicks()
            );
            track(re, tid, lblPos, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc), 0, true);

            String hbId = el.id() + ":" + entry.id();
            activeHitboxes.add(Math3D.Hitbox3D.onFrame(hbId, f, lx, 0.04, lz + 0.02, 0.56, 0.66));
            hoverVisuals.put(hbId, new HoverVisual(-1, tid, iid, 0, 0, normalLbl, hoverLbl,
                    baseSc, hoverSc, stack, hoverStack, (byte) 8, rot, new Vector3f(0, 0, 0)));
            clickActions.put(hbId, () -> onCarouselSelect(el.id(), entry));
        }

        if (el.showArrows() && el.maxPages() > 1) {
            spawnCarouselArrow(re, f, el, true);
            spawnCarouselArrow(re, f, el, false);
        }
    }

    private void spawnCarouselArrow(RenderedElement re, Math3D.Frame f, PresetModel.ElementSpec el, boolean prev) {
        PresetModel.Vec3 off = prev ? el.prevArrowOffset() : el.nextArrowOffset();
        String sym = prev ? "<" : ">";
        String accent = config.resolveThemeTokens("{accent}", preset.themeOverrides());
        Component normal = text.parseRich("<#CCCCCC><bold>" + sym + "</bold></#CCCCCC>");
        Component hover = text.parseRich("<" + accent + "><bold>" + sym + "</bold></" + accent + ">");
        float sc = el.arrowScale() * f.scale();
        Vector3d pos = f.toWorld(off.x(), off.y(), off.z());
        int tid = display.spawnTextDisplay(
                viewer, pos, f.yaw(), f.pitch(), normal, 80, 0xCC0D0D14, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc),
                Math3D.identityQuat(), config.getInterpolationTicks()
        );
        track(re, tid, pos, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc), 0xCC0D0D14, true);
        String hbId = el.id() + ":" + (prev ? "prev" : "next");
        activeHitboxes.add(Math3D.Hitbox3D.onFrame(hbId, f, off.x(), off.y(), off.z() + 0.02, 0.42, 0.42));
        hoverVisuals.put(hbId, new HoverVisual(-1, tid, -1, 0, 0, normal, hover, sc, sc, null, null, (byte) 8, Math3D.identityQuat(), new Vector3f(0, 0, 0)));
        clickActions.put(hbId, () -> changePage(el.id(), prev ? -1 : 1));
    }

    private void renderTabs(RenderedElement re, Math3D.Frame f, TextProcessor.Context ctx) {
        PresetModel.ElementSpec el = re.spec;
        List<PresetModel.TabEntry> tabs = el.tabs();
        if (tabs.isEmpty()) return;
        int n = tabs.size();
        double totalWidth = (n - 1) * el.tabSpacing();
        double halfSpan = Math.max(0.01, totalWidth * 0.5);

        if ("pill".equalsIgnoreCase(el.tabStyle())) {
            int activeBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.tabActiveBg(), preset.themeOverrides()), 0xF22D9CFF);
            int inactiveBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.tabInactiveBg(), preset.themeOverrides()), 0xEE131922);
            int hoverBg = ColorUtil.parseArgb(config.resolveThemeTokens(el.tabHoverBg(), preset.themeOverrides()), 0xEE1D2A3A);
            String activeTxtCol = config.resolveThemeTokens(el.tabActiveTextColor(), preset.themeOverrides());
            String inactiveTxtCol = config.resolveThemeTokens(el.tabInactiveTextColor(), preset.themeOverrides());

            for (int i = 0; i < n; i++) {
                PresetModel.TabEntry tab = tabs.get(i);
                boolean active = tab.id().equalsIgnoreCase(selectedTimeframeId);
                double lx = -totalWidth * 0.5 + i * el.tabSpacing();
                double signedNorm = lx / halfSpan;
                double lz = Math.abs(signedNorm) * el.arcDepth();
                double ly = active ? 0.025 : 0.0;
                float localYaw = (float) (-signedNorm * el.tabCurveYaw());

                Math3D.Frame tf = f.child(lx, ly, lz, localYaw, 0.0f);
                float pw = (active ? el.tabPillWidth() * 1.05f : el.tabPillWidth()) * tf.scale();
                float ph = (active ? el.tabPillHeight() * 1.08f : el.tabPillHeight()) * tf.scale();
                int bg = active ? activeBg : inactiveBg;
                int hbg = active ? activeBg : hoverBg;

                int bgId = display.spawnQuad(viewer, tf.origin(), tf.yaw(), tf.pitch(), pw, ph, bg, config.getInterpolationTicks());
                track(re, bgId, tf.origin(), tf.yaw(), tf.pitch(), new Vector3f(0, -ph * 0.5f, 0), new Vector3f(pw * 4f, ph * 4f, 1f), bg, false);

                String prefix = active ? el.tabActivePrefix() : el.tabInactivePrefix();
                String normalStr = active
                        ? "<" + activeTxtCol + "><bold>" + prefix + tab.label() + "</bold></" + activeTxtCol + ">"
                        : "<" + inactiveTxtCol + ">" + prefix + tab.label() + "</" + inactiveTxtCol + ">";
                String hoverStr = active
                        ? normalStr
                        : "<white><bold>" + prefix + tab.label() + "</bold></white>";
                Component normalComp = text.parseRich(normalStr);
                Component hoverComp = text.parseRich(hoverStr);
                float lblSc = ColorUtil.computeFittedScale(normalStr, 0.68f * tf.scale(), pw * 0.86f);

                Vector3d tp = tf.toWorld(0, 0, 0.015);
                int tid = display.spawnTextDisplay(
                        viewer, tp, tf.yaw(), tf.pitch(), normalComp, 180, 0x00000000, (byte) -1,
                        !active, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                        new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc),
                        Math3D.identityQuat(), config.getInterpolationTicks()
                );
                track(re, tid, tp, tf.yaw(), tf.pitch(), new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc), 0, true);

                String hbId = el.id() + ":" + tab.id();
                activeHitboxes.add(Math3D.Hitbox3D.onFrame(hbId, tf, 0, 0, 0.02, el.tabPillWidth() * 1.05, el.tabPillHeight() * 1.15));
                hoverVisuals.put(hbId, new HoverVisual(bgId, tid, -1, bg, hbg, normalComp, hoverComp,
                        lblSc, lblSc, null, null, (byte) 8, Math3D.identityQuat(), new Vector3f(0, 0, 0)));
                final int tabIdx = i;
                clickActions.put(hbId, () -> selectTab(el.id(), tabIdx));
            }
            return;
        }

        String accent = config.resolveThemeTokens("{accent}", preset.themeOverrides());
        for (int i = 0; i < n; i++) {
            PresetModel.TabEntry tab = tabs.get(i);
            boolean active = tab.id().equalsIgnoreCase(selectedTimeframeId);
            double lx = -totalWidth * 0.5 + i * el.tabSpacing();
            double norm = totalWidth > 0 ? Math.abs(lx) / (totalWidth * 0.5) : 0.0;
            double lz = norm * el.arcDepth();
            double ly = active ? 0.07 : 0.0;

            float baseSc = (active ? el.selectedScale() : el.itemScale()) * f.scale();
            float hoverSc = el.selectedScale() * f.scale();
            ItemStack normalStack = items.resolve(tab.material(), "NETHER_STAR", tab.customModelData(), active, null);
            ItemStack hoverStack = items.resolve(tab.material(), "NETHER_STAR", tab.customModelData(), true, null);

            Vector3d itemPos = f.toWorld(lx, ly + 0.14, lz);
            Quaternion4f rot = Math3D.eulerDegreesToQuaternion(180f, 0f, 0f);
            int iid = display.spawnItemDisplay(
                    viewer, itemPos, f.yaw(), f.pitch(), normalStack,
                    PacketDisplayEngine.parseDisplayTransform("FIXED"),
                    new Vector3f(0, 0, 0), new Vector3f(baseSc, baseSc, baseSc),
                    rot, config.getInterpolationTicks()
            );
            track(re, iid, itemPos, f.yaw(), f.pitch(), new Vector3f(0, 0, 0), new Vector3f(baseSc, baseSc, baseSc), rot, 0, false);

            Component normalLbl = text.parseRich(active
                    ? "<" + accent + "><bold>" + tab.label() + "</bold></" + accent + ">"
                    : "<#AAAAAA>" + tab.label() + "</#AAAAAA>");
            Component hoverLbl = text.parseRich("<" + accent + "><bold>" + tab.label() + "</bold></" + accent + ">");
            float lblSc = (active ? 0.72f : 0.62f) * f.scale();

            Vector3d lblPos = f.toWorld(lx, -0.18, lz + 0.02);
            int tid = display.spawnTextDisplay(
                    viewer, lblPos, f.yaw(), f.pitch(), normalLbl, 140, 0x00000000, (byte) -1,
                    true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc),
                    Math3D.identityQuat(), config.getInterpolationTicks()
            );
            track(re, tid, lblPos, f.yaw(), f.pitch(), new Vector3f(0, -0.10f * lblSc, 0), new Vector3f(lblSc, lblSc, lblSc), 0, true);

            String hbId = el.id() + ":" + tab.id();
            activeHitboxes.add(Math3D.Hitbox3D.onFrame(hbId, f, lx, 0.04, lz + 0.02, 0.60, 0.64));
            hoverVisuals.put(hbId, new HoverVisual(-1, tid, iid, 0, 0, normalLbl, hoverLbl,
                    baseSc, hoverSc, normalStack, hoverStack, (byte) 8, rot, new Vector3f(0, 0, 0)));
            final int tabIdx = i;
            clickActions.put(hbId, () -> selectTab(el.id(), tabIdx));
        }
    }

    private void onCarouselSelect(String carouselId, PresetModel.CarouselEntry entry) {
        if (entry.id().equalsIgnoreCase(selectedCategoryId)) {
            selectedCategoryId = "";
            selectedCategoryName = "";
            config.playSound(viewer, "deselect-category");
        } else {
            selectedCategoryId = entry.id();
            selectedCategoryName = entry.name();
            config.playSound(viewer, "select-category");
        }
        PresetModel.ElementSpec carousel = preset.elements().get(carouselId);
        boolean animateSwitch = carousel != null && !"none".equalsIgnoreCase(carousel.animation().switchAnim());
        rebuildElement(carouselId, false);
        for (PresetModel.ElementSpec el : preset.elements().values()) {
            if (el.type() == PresetModel.ElementType.PANEL && !el.selectedViewLines().isEmpty()) {
                rebuildElement(el.id(), animateSwitch);
            }
        }
    }

    private void changePage(String carouselId, int delta) {
        if (maxPage <= 1) return;
        currentPage += delta;
        if (currentPage > maxPage) currentPage = 1;
        if (currentPage < 1) currentPage = maxPage;
        config.playSound(viewer, "page-turn");
        PresetModel.ElementSpec carousel = preset.elements().get(carouselId);
        boolean animateSwitch = carousel != null && !"none".equalsIgnoreCase(carousel.animation().switchAnim());
        if (carousel != null) {
            rebuildElement(carouselId, animateSwitch);
        }

        for (PresetModel.ElementSpec el : preset.elements().values()) {
            if (el.type() == PresetModel.ElementType.PEDESTAL || el.type() == PresetModel.ElementType.PANEL) {
                rebuildElement(el.id(), false);
            }
        }
    }

    private void selectTab(String tabElementId, int index) {
        PresetModel.ElementSpec el = preset.elements().get(tabElementId);
        if (el == null || index < 0 || index >= el.tabs().size()) return;
        PresetModel.TabEntry chosen = el.tabs().get(index);
        if (chosen.id().equalsIgnoreCase(selectedTimeframeId)) return;
        selectedTimeframeId = chosen.id();
        selectedTimeframeLabel = chosen.label();
        selectedTimeframeSubtitle = chosen.subtitle();
        config.playSound(viewer, "select-category");

        boolean animateSwitch = !"none".equalsIgnoreCase(el.animation().switchAnim());
        rebuildElement(tabElementId, false);
        for (PresetModel.ElementSpec other : preset.elements().values()) {
            if (other.type() == PresetModel.ElementType.CARD || other.type() == PresetModel.ElementType.TEXT) {
                rebuildElement(other.id(), animateSwitch);
            }
        }
    }

    public void executeAction(String rawAction) {
        if (rawAction == null || rawAction.isBlank()) return;
        String trimmed = rawAction.trim();
        if (trimmed.equalsIgnoreCase("[close]")) {
            closeAnimated();
            if (!stationOrScene) {
                config.sendMessage(viewer, "stats-closed");
            }
            return;
        }
        if (trimmed.startsWith("[preset:") && trimmed.endsWith("]")) {
            String targetPreset = trimmed.substring(8, trimmed.length() - 1).trim();
            if (presetSwitchCallback != null) presetSwitchCallback.accept(targetPreset);
            return;
        }
        if (trimmed.startsWith("[page:next:") && trimmed.endsWith("]")) {
            String cid = trimmed.substring(11, trimmed.length() - 1).trim();
            changePage(cid, 1);
            return;
        }
        if (trimmed.startsWith("[page:prev:") && trimmed.endsWith("]")) {
            String cid = trimmed.substring(11, trimmed.length() - 1).trim();
            changePage(cid, -1);
            return;
        }
        if (trimmed.startsWith("[tab:") && trimmed.endsWith("]")) {
            String inner = trimmed.substring(5, trimmed.length() - 1);
            String[] parts = inner.split(":");
            if (parts.length == 2) {
                try {
                    selectTab(parts[0].trim(), Integer.parseInt(parts[1].trim()));
                } catch (NumberFormatException ignored) {
                }
            }
            return;
        }
        if (trimmed.startsWith("[sound:") && trimmed.endsWith("]")) {
            String key = trimmed.substring(7, trimmed.length() - 1).trim();
            config.playSound(viewer, key);
            return;
        }
        if (trimmed.startsWith("[command:") && trimmed.endsWith("]")) {
            String cmd = text.resolveString(trimmed.substring(9, trimmed.length() - 1).trim(), currentContext());
            viewer.performCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
            return;
        }
        if (trimmed.startsWith("[console:") && trimmed.endsWith("]")) {
            String cmd = text.resolveString(trimmed.substring(9, trimmed.length() - 1).trim(), currentContext());
            scheduler.runGlobal(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd));
            return;
        }
        if (trimmed.startsWith("[message:") && trimmed.endsWith("]")) {
            String msg = text.resolveString(trimmed.substring(9, trimmed.length() - 1).trim(), currentContext());
            viewer.sendMessage(text.parseRich(msg));
        }
    }

    private void applyEnterGlide(RenderedElement re, String mode, int durationTicks) {
        int ticks = Math.max(2, durationTicks);
        for (var entry : re.baseTransforms.entrySet()) {
            int eid = entry.getKey();
            BaseEntityTransform bt = entry.getValue();
            Vector3f startTr = bt.baseTranslation();
            Vector3f startSc = bt.baseScale();
            switch (mode.toLowerCase(Locale.ROOT)) {
                case "rise" -> startTr = new Vector3f(startTr.x, startTr.y - 0.35f, startTr.z);
                case "sink" -> startTr = new Vector3f(startTr.x, startTr.y + 0.35f, startTr.z);
                case "slide-left" -> startTr = new Vector3f(startTr.x - 0.55f, startTr.y, startTr.z);
                case "slide-right" -> startTr = new Vector3f(startTr.x + 0.55f, startTr.y, startTr.z);
                case "pop", "fade", "slide" -> startSc = new Vector3f(startSc.x * 0.05f, startSc.y * 0.05f, startSc.z * 0.05f);
                default -> {}
            }

            display.updateTransform(viewer, eid, startTr, startSc, bt.baseRot(), 0);
        }

        scheduler.runAtEntityLater(viewer, () -> {
            if (destroyed || closing || !viewer.isOnline()) return;
            for (var entry : re.baseTransforms.entrySet()) {
                BaseEntityTransform bt = entry.getValue();
                display.updateTransform(viewer, entry.getKey(), bt.baseTranslation(), bt.baseScale(), bt.baseRot(), ticks);
            }
            re.entered = true;
        }, 1L);
    }

    private void playExitGlide(RenderedElement re, String mode, int ticks) {
        for (var entry : re.baseTransforms.entrySet()) {
            int eid = entry.getKey();
            BaseEntityTransform bt = entry.getValue();
            Vector3f endTr = bt.baseTranslation();
            Vector3f endSc = bt.baseScale();
            switch (mode.toLowerCase(Locale.ROOT)) {
                case "rise" -> endTr = new Vector3f(endTr.x, endTr.y + 0.35f, endTr.z);
                case "sink" -> endTr = new Vector3f(endTr.x, endTr.y - 0.35f, endTr.z);
                case "slide-left" -> endTr = new Vector3f(endTr.x - 0.55f, endTr.y, endTr.z);
                case "slide-right" -> endTr = new Vector3f(endTr.x + 0.55f, endTr.y, endTr.z);
                case "pop", "shrink", "fade" -> endSc = new Vector3f(0.01f, 0.01f, 0.01f);
                default -> endSc = new Vector3f(0.01f, 0.01f, 0.01f);
            }
            display.updateTransform(viewer, eid, endTr, endSc, bt.baseRot(), ticks);
        }
    }

    private static String resolveExitMode(PresetModel.AnimationSpec anim) {
        String exit = anim.exit();
        if (exit == null || exit.equalsIgnoreCase("mirror")) {
            return switch (anim.enter().toLowerCase(Locale.ROOT)) {
                case "rise" -> "sink";
                case "slide-left" -> "slide-left";
                case "slide-right" -> "slide-right";
                case "pop" -> "shrink";
                case "fade" -> "fade";
                default -> "none";
            };
        }
        return exit;
    }

    private void track(RenderedElement re, int entityId, Vector3d pos, float yaw, float pitch,
                       Vector3f tr, Vector3f sc, int bgArgb, boolean isText) {
        track(re, entityId, pos, yaw, pitch, tr, sc, Math3D.identityQuat(), bgArgb, isText);
    }

    private void track(RenderedElement re, int entityId, Vector3d pos, float yaw, float pitch,
                       Vector3f tr, Vector3f sc, Quaternion4f rot, int bgArgb, boolean isText) {
        re.entityIds.add(entityId);
        re.baseTransforms.put(entityId, new BaseEntityTransform(pos, yaw, pitch, tr, sc, rot, bgArgb, isText));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
