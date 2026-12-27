package dev.holostats.leaderboard;

import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import dev.holostats.config.ConfigManager;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.packet.PacketInputListener;
import dev.holostats.preset.SessionManager;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.Math3D;
import dev.holostats.util.TextProcessor;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LeaderboardDisplayRenderer {

    private static final class ViewerBoardView {
        final List<Integer> entityIds = new ArrayList<>();
        final Map<Integer, RowRenderSlot> rowSlots = new HashMap<>();
        int progressFillEntityId = -1;
        float progressMaxWidth = 2.6f;
        float progressHeight = 0.06f;
        int fillColor = 0xFFE62228;
        int hoveredRow = -1;
        boolean transitioning = false;
        String activeBoardId = "";
        int boardIndex = 0;
        long boardStartedMs = 0L;
        List<LeaderboardModel.RankedEntry> lastRenderedEntries = List.of();
    }

    private record RowRenderSlot(int rowIndex, int highlightEntityId, int normalBg, int hoverBg,
                                 Math3D.Hitbox3D hitbox, LeaderboardModel.RankedEntry entry) {}

    private final ConfigManager config;
    private final LeaderboardManager manager;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final CustomItemResolver items;
    private final SessionManager sessionManager;

    private final Map<String, Map<UUID, ViewerBoardView>> activeViews = new ConcurrentHashMap<>();

    private final Map<String, Map<UUID, Integer>> rememberedBoardIdx = new ConcurrentHashMap<>();
    private final Map<String, Long> lastClickMs = new ConcurrentHashMap<>();

    public LeaderboardDisplayRenderer(
            ConfigManager config,
            LeaderboardManager manager,
            PacketDisplayEngine display,
            TextProcessor text,
            CustomItemResolver items,
            SessionManager sessionManager
    ) {
        this.config = config;
        this.manager = manager;
        this.display = display;
        this.text = text;
        this.items = items;
        this.sessionManager = sessionManager;
    }

    public void tick() {
        long now = System.currentTimeMillis();
        manager.refreshAllBoards(false);

        for (LeaderboardModel.DisplayDefinition def : manager.allDisplays()) {
            String dispKey = def.id().toLowerCase(Locale.ROOT);
            if (!def.autoStart() || def.rotation().isEmpty()) {
                despawnDisplay(dispKey);
                continue;
            }
            World world = Bukkit.getWorld(def.world());
            if (world == null) continue;

            double maxDistSq = def.viewDistance() * def.viewDistance();
            Map<UUID, ViewerBoardView> views = activeViews.computeIfAbsent(dispKey, k -> new ConcurrentHashMap<>());

            for (Player viewer : world.getPlayers()) {
                Location pl = viewer.getLocation();
                double dx = pl.getX() - def.x();
                double dy = pl.getY() - def.y();
                double dz = pl.getZ() - def.z();
                boolean inRange = (dx * dx + dy * dy + dz * dz) <= maxDistSq;

                ViewerBoardView view = views.get(viewer.getUniqueId());
                if (!inRange) {
                    if (view != null) {
                        rememberedBoardIdx.computeIfAbsent(dispKey, k -> new ConcurrentHashMap<>())
                                .put(viewer.getUniqueId(), view.boardIndex);
                        destroyView(viewer, view);
                        views.remove(viewer.getUniqueId());
                    }
                    continue;
                }

                if (view == null) {
                    view = new ViewerBoardView();

                    int savedIdx = rememberedBoardIdx.getOrDefault(dispKey, Map.of())
                            .getOrDefault(viewer.getUniqueId(), 0);
                    view.boardIndex = savedIdx % def.rotation().size();
                    view.boardStartedMs = now;
                    views.put(viewer.getUniqueId(), view);
                    renderBoardForViewer(def, viewer, view, now);
                } else {
                    LeaderboardModel.BoardDefinition activeBoard = resolveBoardAt(def, view.boardIndex);
                    if (activeBoard == null) continue;

                    long durationMs = activeBoard.durationSeconds() * 1000L;
                    long elapsed = now - view.boardStartedMs;

                    if (def.rotation().size() > 1 && elapsed >= durationMs) {

                        clearHoverHighlight(viewer, view);
                        view.transitioning = true;
                        view.boardIndex = (view.boardIndex + 1) % def.rotation().size();
                        view.boardStartedMs = now;
                        renderBoardForViewer(def, viewer, view, now);
                        continue;
                    }

                    List<LeaderboardModel.RankedEntry> fresh = manager.getRankedEntries(activeBoard.id());
                    if (!fresh.equals(view.lastRenderedEntries) && !fresh.isEmpty()) {
                        clearHoverHighlight(viewer, view);
                        renderBoardForViewer(def, viewer, view, now);
                        continue;
                    }

                    if (view.progressFillEntityId > 0) {
                        float frac = Math.max(0.02f, Math.min(1.0f, (float) elapsed / Math.max(1000f, durationMs)));
                        float curW = view.progressMaxWidth * frac;
                        float shiftX = -(view.progressMaxWidth - curW) * 0.5f;
                        display.updateQuadShifted(viewer, view.progressFillEntityId, curW, view.progressHeight, shiftX, view.fillColor, config.getInterpolationTicks());
                    }

                    updateRowHover(viewer, view);
                }
            }

            views.entrySet().removeIf(e -> {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p == null || !p.isOnline() || !p.getWorld().equals(world)) {
                    if (p != null) destroyView(p, e.getValue());
                    return true;
                }
                return false;
            });
        }
    }

    public void forceRefreshDisplay(String displayId) {
        String key = displayId.toLowerCase(Locale.ROOT);
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(key);
        if (def == null) return;
        Map<UUID, ViewerBoardView> views = activeViews.get(key);
        if (views == null) return;
        long now = System.currentTimeMillis();
        for (var entry : views.entrySet()) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null && p.isOnline()) {
                renderBoardForViewer(def, p, entry.getValue(), now);
            }
        }
    }

    public void forceRefreshAll() {
        for (LeaderboardModel.DisplayDefinition def : manager.allDisplays()) {
            forceRefreshDisplay(def.id());
        }
    }

    public String skipDisplay(String displayId) {
        String key = displayId.toLowerCase(Locale.ROOT);
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(key);
        if (def == null || def.rotation().isEmpty()) return null;
        Map<UUID, ViewerBoardView> views = activeViews.get(key);
        String nextBoard = def.rotation().get(0);
        long now = System.currentTimeMillis();
        if (views != null) {
            for (var entry : views.entrySet()) {
                Player p = Bukkit.getPlayer(entry.getKey());
                ViewerBoardView view = entry.getValue();
                if (p != null && p.isOnline()) {
                    clearHoverHighlight(p, view);
                    view.boardIndex = (view.boardIndex + 1) % def.rotation().size();
                    view.boardStartedMs = now;
                    nextBoard = def.rotation().get(view.boardIndex);
                    renderBoardForViewer(def, p, view, now);
                }
            }
        }
        return nextBoard;
    }

    public boolean handleClick(Player viewer, PacketInputListener.ClickButton button) {
        if (button == PacketInputListener.ClickButton.LEFT && !config.isLeftClickActivates()) return false;
        if (button == PacketInputListener.ClickButton.RIGHT && !config.isRightClickActivates()) return false;

        long now = System.currentTimeMillis();
        String key = viewer.getUniqueId().toString();
        if (now - lastClickMs.getOrDefault(key, 0L) < config.getClickCooldownTicks() * 50L) {
            return false;
        }

        for (var dispEntry : activeViews.entrySet()) {
            ViewerBoardView view = dispEntry.getValue().get(viewer.getUniqueId());
            if (view == null || view.transitioning) continue;
            updateRowHover(viewer, view);
            if (view.hoveredRow < 0) continue;

            RowRenderSlot slot = view.rowSlots.get(view.hoveredRow);
            if (slot == null || slot.entry() == null) continue;

            LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispEntry.getKey());
            if (def == null || def.inspect().mode() == LeaderboardModel.InspectMode.OFF) continue;

            if (!viewer.hasPermission("holostats.use") || !viewer.hasPermission("holostats.others")) {
                config.sendMessage(viewer, "no-permission");
                return true;
            }

            lastClickMs.put(key, now);
            config.playSound(viewer, "button-click");

            OfflinePlayer target = slot.entry().uuid() != null
                    ? Bukkit.getOfflinePlayer(slot.entry().uuid())
                    : Bukkit.getOfflinePlayer(slot.entry().playerName());

            if (def.inspect().mode() == LeaderboardModel.InspectMode.FIXED) {
                World w = Bukkit.getWorld(def.inspect().world());
                if (w != null && w.equals(viewer.getWorld())) {
                    Location fixed = new Location(w, def.inspect().x(), def.inspect().y(), def.inspect().z(),
                            def.inspect().yaw(), def.inspect().pitch());
                    sessionManager.openAtFixedPose(viewer, target, config.getDefaultPreset(), fixed);
                    return true;
                }
            }
            sessionManager.openInFrontOfViewer(viewer, target, config.getDefaultPreset(), true);
            return true;
        }
        return false;
    }

    private void updateRowHover(Player viewer, ViewerBoardView view) {
        if (view.transitioning || view.rowSlots.isEmpty()) {
            clearHoverHighlight(viewer, view);
            return;
        }
        Location eye = viewer.getEyeLocation();
        Vector origin = eye.toVector();
        Vector dir = eye.getDirection().normalize();
        double maxDist = config.getRaycastMaxDistance() + 4.0;

        int hitRow = -1;
        double bestDist = Double.MAX_VALUE;
        for (RowRenderSlot slot : view.rowSlots.values()) {
            double t = slot.hitbox().intersect(origin, dir, maxDist);
            if (t >= 0.0 && t < bestDist) {
                bestDist = t;
                hitRow = slot.rowIndex();
            }
        }

        if (hitRow == view.hoveredRow) return;

        if (view.hoveredRow >= 0) {
            RowRenderSlot prev = view.rowSlots.get(view.hoveredRow);
            if (prev != null && prev.highlightEntityId() > 0) {
                display.updateTextOnly(viewer, prev.highlightEntityId(), Component.text("  "), prev.normalBg());
            }
        }
        view.hoveredRow = hitRow;
        if (hitRow >= 0) {
            RowRenderSlot cur = view.rowSlots.get(hitRow);
            if (cur != null && cur.highlightEntityId() > 0) {
                display.updateTextOnly(viewer, cur.highlightEntityId(), Component.text("  "), cur.hoverBg());
                config.playSound(viewer, "hover");
            }
        }
    }

    private void clearHoverHighlight(Player viewer, ViewerBoardView view) {
        if (view.hoveredRow >= 0) {
            RowRenderSlot prev = view.rowSlots.get(view.hoveredRow);
            if (prev != null && prev.highlightEntityId() > 0) {
                display.updateTextOnly(viewer, prev.highlightEntityId(), Component.text("  "), prev.normalBg());
            }
            view.hoveredRow = -1;
        }
    }

    private void renderBoardForViewer(LeaderboardModel.DisplayDefinition def, Player viewer, ViewerBoardView view, long now) {
        destroyView(viewer, view);
        view.transitioning = false;
        view.hoveredRow = -1;

        LeaderboardModel.BoardDefinition board = resolveBoardAt(def, view.boardIndex);
        if (board == null) return;

        view.activeBoardId = board.id();
        LeaderboardModel.ThemePalette palette = manager.resolveTheme(board);
        LeaderboardModel.LayoutConfig layout = def.layout();
        List<LeaderboardModel.RankedEntry> entries = manager.getRankedEntries(board.id());

        if (entries.isEmpty() && !view.lastRenderedEntries.isEmpty()) {
            entries = view.lastRenderedEntries;
        } else {
            view.lastRenderedEntries = entries;
        }

        Math3D.Frame frame = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), def.pitch(), def.scale());

        int visibleRows = layout.rows();
        if (!manager.isShowEmptyFillerRows() && layout.autoHeight()) {
            visibleRows = Math.max(1, Math.min(layout.rows(), entries.size()));
        }

        switch (layout.preset()) {
            case MINIMAL -> renderMinimal(def, board, palette, layout, entries, visibleRows, frame, viewer, view);
            case COMPACT -> renderCardBoard(def, board, palette, layout, entries, visibleRows, frame, viewer, view, 2.25f, 0.23f);
            case PODIUM -> {
                renderCardBoard(def, board, palette, layout, entries, visibleRows, frame, viewer, view, 2.95f, 0.255f);
                renderPodiumTop3(entries, frame, viewer, view, 2.95f, visibleRows);
            }
            case PANEL -> renderPanelLayout(def, board, palette, layout, entries, visibleRows, frame, viewer, view);
            default -> renderCardBoard(def, board, palette, layout, entries, visibleRows, frame, viewer, view, 2.95f, 0.255f);
        }
    }

    private void renderCardBoard(
            LeaderboardModel.DisplayDefinition def,
            LeaderboardModel.BoardDefinition board,
            LeaderboardModel.ThemePalette palette,
            LeaderboardModel.LayoutConfig layout,
            List<LeaderboardModel.RankedEntry> entries,
            int visibleRows,
            Math3D.Frame f,
            Player viewer,
            ViewerBoardView view,
            float boardW,
            float rowH
    ) {
        float headerH = layout.showHeader() ? 0.68f : 0.08f;
        float footerH = 0.14f;
        float rowsBlockH = visibleRows * rowH;

        float totalH = headerH + rowsBlockH + footerH + 0.16f;
        float topY = totalH * 0.5f;
        float s = f.scale();

        int outerId = display.spawnQuad(viewer, f.origin(), f.yaw(), f.pitch(), (boardW + 0.06f) * s, (totalH + 0.06f) * s, palette.outerColor(), 0);
        view.entityIds.add(outerId);

        int innerId = display.spawnQuad(viewer, f.toWorld(0, 0, 0.004), f.yaw(), f.pitch(), boardW * s, totalH * s, palette.innerColor(), 0);
        view.entityIds.add(innerId);

        if (layout.showStripes()) {
            int stripeId = display.spawnQuad(viewer, f.toWorld(0, topY - 0.025, 0.010), f.yaw(), f.pitch(), boardW * 0.96f * s, 0.036f * s, palette.accentColor(), 0);
            view.entityIds.add(stripeId);
        }

        if (layout.showHeader()) {
            double headerCenterY = topY - (headerH * 0.5) - 0.02;
            int hdrBg = display.spawnQuad(viewer, f.toWorld(0, headerCenterY, 0.007), f.yaw(), f.pitch(), boardW * 0.98f * s, headerH * s, palette.headerColor(), 0);
            view.entityIds.add(hdrBg);

            if (layout.showMedallion()) {
                renderMedallion(board, palette, f, -boardW * 0.38, headerCenterY, viewer, view);
            }

            String titleColor = board.titleColor() != null && !board.titleColor().isBlank() ? board.titleColor() : palette.titleColorHex();
            String titleStr = "<" + titleColor + "><bold>" + board.title() + "</bold></" + titleColor + ">";

            float titleScale = ColorUtil.computeFittedScale(titleStr, 1.05f * s, boardW * 0.66f * s);
            int tid = display.spawnTextDisplay(
                    viewer, f.toWorld(0.10, headerCenterY + 0.11, 0.022), f.yaw(), f.pitch(),
                    text.parseRich(titleStr), 280, 0x00000000, (byte) -1,
                    true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * titleScale, 0), new Vector3f(titleScale, titleScale, titleScale),
                    Math3D.identityQuat(), 0
            );
            view.entityIds.add(tid);

            if (board.subtitle() != null && !board.subtitle().isBlank()) {
                float subScale = ColorUtil.computeFittedScale(board.subtitle(), 0.66f * s, boardW * 0.66f * s);
                int sid = display.spawnTextDisplay(
                        viewer, f.toWorld(0.10, headerCenterY - 0.14, 0.022), f.yaw(), f.pitch(),
                        text.parseRich(board.subtitle()), 280, 0x00000000, (byte) -1,
                        true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                        new Vector3f(0, -0.10f * subScale, 0), new Vector3f(subScale, subScale, subScale),
                        Math3D.identityQuat(), 0
                );
                view.entityIds.add(sid);
            }
        }

        double firstRowY = topY - headerH - 0.06 - (rowH * 0.5);
        for (int i = 0; i < visibleRows; i++) {
            int rank = i + 1;
            double ry = firstRowY - i * rowH;
            LeaderboardModel.RankedEntry entry = i < entries.size() ? entries.get(i) : null;
            int rowBg = switch (rank) {
                case 1 -> palette.rank1Color();
                case 2 -> palette.rank2Color();
                case 3 -> palette.rank3Color();
                default -> palette.rowColor();
            };

            int rowBgId = display.spawnQuad(viewer, f.toWorld(0, ry, 0.010), f.yaw(), f.pitch(), boardW * 0.96f * s, (rowH * 0.92f) * s, rowBg, 0);
            view.entityIds.add(rowBgId);

            spawnRowColumns(board, palette, f, ry, boardW, rank, entry, viewer, view, false);

            Math3D.Hitbox3D hb = Math3D.Hitbox3D.onFrame("row_" + i, f, 0, ry, 0.02, boardW * 0.96, rowH * 0.94);
            view.rowSlots.put(i, new RowRenderSlot(i, rowBgId, rowBg, palette.hoverColor(), hb, entry));
        }

        double barY = -totalH * 0.5 + 0.065;
        float barMaxW = boardW * 0.96f * s;
        float barH = 0.055f * s;
        int trackId = display.spawnQuad(viewer, f.toWorld(0, barY, 0.012), f.yaw(), f.pitch(), barMaxW, barH, palette.trackColor(), 0);
        view.entityIds.add(trackId);

        float initW = barMaxW * 0.03f;
        int fillId = display.spawnQuad(viewer, f.toWorld(0, barY, 0.015), f.yaw(), f.pitch(), initW, barH, palette.fillColor(), 0);
        display.updateQuadShifted(viewer, fillId, initW, barH, -(barMaxW - initW) * 0.5f, palette.fillColor(), 0);
        view.entityIds.add(fillId);
        view.progressFillEntityId = fillId;
        view.progressMaxWidth = barMaxW;
        view.progressHeight = barH;
        view.fillColor = palette.fillColor();
    }

    private void renderMinimal(
            LeaderboardModel.DisplayDefinition def,
            LeaderboardModel.BoardDefinition board,
            LeaderboardModel.ThemePalette palette,
            LeaderboardModel.LayoutConfig layout,
            List<LeaderboardModel.RankedEntry> entries,
            int visibleRows,
            Math3D.Frame f,
            Player viewer,
            ViewerBoardView view
    ) {
        float boardW = 2.60f;
        float rowH = 0.255f;
        float totalH = visibleRows * rowH + 0.55f;
        float topY = totalH * 0.5f;
        float s = f.scale();

        if (layout.showHeader()) {
            String titleColor = board.titleColor() != null && !board.titleColor().isBlank() ? board.titleColor() : palette.titleColorHex();
            int tid = display.spawnTextDisplay(
                    viewer, f.toWorld(0, topY - 0.16, 0.02), f.yaw(), f.pitch(),
                    text.parseRich("<" + titleColor + "><bold>" + board.title() + "</bold></" + titleColor + ">"),
                    260, 0x00000000, (byte) -1, true, false,
                    PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * s, 0), new Vector3f(1.0f * s, 1.0f * s, 1.0f * s),
                    Math3D.identityQuat(), 0
            );
            view.entityIds.add(tid);
        }

        double firstRowY = topY - 0.45;
        for (int i = 0; i < visibleRows; i++) {
            double ry = firstRowY - i * rowH;
            LeaderboardModel.RankedEntry entry = i < entries.size() ? entries.get(i) : null;
            int hlId = display.spawnQuad(viewer, f.toWorld(0, ry, 0.008), f.yaw(), f.pitch(), boardW * s, rowH * 0.90f * s, 0x00000000, 0);
            view.entityIds.add(hlId);
            spawnRowColumns(board, palette, f, ry, boardW, i + 1, entry, viewer, view, false);
            Math3D.Hitbox3D hb = Math3D.Hitbox3D.onFrame("row_" + i, f, 0, ry, 0.02, boardW, rowH * 0.94);
            view.rowSlots.put(i, new RowRenderSlot(i, hlId, 0x00000000, palette.hoverColor(), hb, entry));
        }
    }

    private void renderPanelLayout(
            LeaderboardModel.DisplayDefinition def,
            LeaderboardModel.BoardDefinition board,
            LeaderboardModel.ThemePalette palette,
            LeaderboardModel.LayoutConfig layout,
            List<LeaderboardModel.RankedEntry> entries,
            int visibleRows,
            Math3D.Frame f,
            Player viewer,
            ViewerBoardView view
    ) {
        float pillW = 2.85f;
        float rowH = 0.27f;
        float gap = 0.055f;
        float totalH = 0.52f + visibleRows * (rowH + gap);
        float topY = totalH * 0.5f;
        float s = f.scale();

        if (layout.showHeader()) {
            double titleY = topY - 0.22;
            String titleColor = board.titleColor() != null && !board.titleColor().isBlank() ? board.titleColor() : palette.titleColorHex();
            String titleStr = "<" + titleColor + "><bold>" + board.title() + "</bold></" + titleColor + ">";
            float titlePillW = Math.max(1.45f, Math.min(pillW, (ColorUtil.measureVisiblePixelWidth(titleStr) * 0.025f + 0.55f)));
            int pillBg = display.spawnQuad(viewer, f.toWorld(0, titleY, 0.008), f.yaw(), f.pitch(), titlePillW * s, 0.36f * s, palette.headerColor(), 0);
            view.entityIds.add(pillBg);

            float tsc = ColorUtil.computeFittedScale(titleStr, 0.98f * s, titlePillW * 0.86f * s);
            int tid = display.spawnTextDisplay(
                    viewer, f.toWorld(0, titleY, 0.020), f.yaw(), f.pitch(),
                    text.parseRich(titleStr), 260, 0x00000000, (byte) -1, true, false,
                    PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * tsc, 0), new Vector3f(tsc, tsc, tsc),
                    Math3D.identityQuat(), 0
            );
            view.entityIds.add(tid);
        }

        double firstRowY = topY - 0.62;
        for (int i = 0; i < visibleRows; i++) {
            int rank = i + 1;
            double ry = firstRowY - i * (rowH + gap);
            LeaderboardModel.RankedEntry entry = i < entries.size() ? entries.get(i) : null;
            int pillColor = switch (rank) {
                case 1 -> palette.rank1Color();
                case 2 -> palette.rank2Color();
                case 3 -> palette.rank3Color();
                default -> palette.rowColor();
            };

            int rowPill = display.spawnQuad(viewer, f.toWorld(0, ry, 0.008), f.yaw(), f.pitch(), pillW * s, rowH * s, pillColor, 0);
            view.entityIds.add(rowPill);

            spawnRowColumns(board, palette, f, ry, pillW, rank, entry, viewer, view, true);
            Math3D.Hitbox3D hb = Math3D.Hitbox3D.onFrame("row_" + i, f, 0, ry, 0.02, pillW, rowH);
            view.rowSlots.put(i, new RowRenderSlot(i, rowPill, pillColor, palette.hoverColor(), hb, entry));
        }
    }

    private void renderPodiumTop3(
            List<LeaderboardModel.RankedEntry> entries,
            Math3D.Frame f,
            Player viewer,
            ViewerBoardView view,
            float boardW,
            int visibleRows
    ) {
        float s = f.scale();
        double baseY = -((0.68 + visibleRows * 0.255 + 0.30) * 0.5) - 0.65;
        Material[] blocks = { Material.GOLD_BLOCK, Material.IRON_BLOCK, Material.COPPER_BLOCK };
        double[] xOff = { 0.0, -0.95, 0.95 };
        float[] heights = { 0.75f, 0.52f, 0.36f };

        for (int i = 0; i < 3; i++) {
            float bh = heights[i] * s;
            float bw = 0.68f * s;
            Vector3d blockPos = f.toWorld(xOff[i], baseY, 0.55);
            int bid = display.spawnBlockDisplay(
                    viewer, blockPos, f.yaw(), 0f, blocks[i].createBlockData(),
                    new Vector3f(-bw * 0.5f, 0f, -bw * 0.5f),
                    new Vector3f(bw, bh, bw),
                    Math3D.identityQuat(), 0
            );
            view.entityIds.add(bid);

            if (i < entries.size()) {
                LeaderboardModel.RankedEntry e = entries.get(i);
                ItemStack head = items.resolve("PLAYER_HEAD", "PLAYER_HEAD", 0, false, e.playerName());
                Vector3d headPos = f.toWorld(xOff[i], baseY + heights[i] + 0.32, 0.55);
                int hid = display.spawnItemDisplay(
                        viewer, headPos, f.yaw(), 0f, head,
                        PacketDisplayEngine.parseDisplayTransform("HEAD"),
                        new Vector3f(0, 0, 0), new Vector3f(0.55f * s, 0.55f * s, 0.55f * s),
                        Math3D.eulerDegreesToQuaternion(180f, 0f, 0f), 0
                );
                view.entityIds.add(hid);

                String col = i == 0 ? "#FFD263" : (i == 1 ? "#CCCCCC" : "#CD7F32");
                Component lbl = text.parseRich("<" + col + "><bold>#" + (i + 1) + " " + e.playerName() + "</bold></" + col + ">\n<white>" + e.formattedValue() + "</white>");
                int lid = display.spawnTextDisplay(
                        viewer, f.toWorld(xOff[i], baseY + heights[i] + 0.72, 0.55), f.yaw(), 0f, lbl,
                        180, 0xAA08080C, (byte) -1, true, false,
                        PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                        new Vector3f(0, -0.10f * s, 0), new Vector3f(0.68f * s, 0.68f * s, 0.68f * s),
                        Math3D.identityQuat(), 0
                );
                view.entityIds.add(lid);
            }
        }
    }

    private void renderMedallion(
            LeaderboardModel.BoardDefinition board,
            LeaderboardModel.ThemePalette palette,
            Math3D.Frame f,
            double lx,
            double ly,
            Player viewer,
            ViewerBoardView view
    ) {
        float s = f.scale();

        int plateId = display.spawnQuad(viewer, f.toWorld(lx, ly, 0.012), f.yaw(), f.pitch(), 0.48f * s, 0.48f * s, palette.outerColor(), 0);
        view.entityIds.add(plateId);

        if (board.headerIcon() != null && !board.headerIcon().isBlank()) {
            Component comp = text.parseRich(board.headerIcon());
            float sc = 1.35f * s;
            int id = display.spawnTextDisplay(
                    viewer, f.toWorld(lx, ly, 0.026), f.yaw(), f.pitch(), comp, 100, 0x00000000, (byte) -1,
                    false, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                    new Vector3f(0, -0.10f * sc, 0), new Vector3f(sc, sc, sc), Math3D.identityQuat(), 0
            );
            view.entityIds.add(id);
        } else if (board.headerItem() != null && !board.headerItem().isBlank()) {
            ItemStack item = items.resolve(board.headerItem(), "NETHERITE_SWORD", 0, false, null);
            float sc = 0.42f * board.headerItemScale() * s;
            Quaternion4f rot = Math3D.eulerDegreesToQuaternion(
                    180f + board.headerItemYaw(),
                    board.headerItemPitch(),
                    board.headerItemRoll()
            );
            int id = display.spawnItemDisplay(
                    viewer, f.toWorld(lx, ly, 0.045), f.yaw(), f.pitch(), item,
                    PacketDisplayEngine.parseDisplayTransform("FIXED"),
                    new Vector3f(0, 0, 0), new Vector3f(sc, sc, sc), rot, 0
            );
            view.entityIds.add(id);
        }
    }

    private void spawnRowColumns(
            LeaderboardModel.BoardDefinition board,
            LeaderboardModel.ThemePalette palette,
            Math3D.Frame f,
            double ry,
            float boardW,
            int rank,
            LeaderboardModel.RankedEntry entry,
            Player viewer,
            ViewerBoardView view,
            boolean appendTrailingIcon
    ) {
        float s = f.scale();
        float rowScale = 0.78f * s;
        String rankColor = switch (rank) {
            case 1 -> "#FFD263";
            case 2 -> "#CCCCCC";
            case 3 -> "#CD7F32";
            default -> "#666666";
        };
        String medal = ColorUtil.rankMedal(rank);

        int rankId = display.spawnTextDisplay(
                viewer, f.toWorld(-boardW * 0.42, ry, 0.020), f.yaw(), f.pitch(),
                text.parseRich("<" + rankColor + "><bold>" + medal + "</bold></" + rankColor + ">"),
                80, 0x00000000, (byte) -1, true, false,
                PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * rowScale, 0), new Vector3f(rowScale, rowScale, rowScale),
                Math3D.identityQuat(), 0
        );
        view.entityIds.add(rankId);

        String centerStr;
        if (entry != null) {
            boolean isViewer = viewer.getName().equalsIgnoreCase(entry.playerName());
            String nameColor = isViewer ? "#55FF55" : "#FFFFFF";
            centerStr = "<white><head:" + entry.playerName() + "></white> <" + nameColor + ">" + entry.playerName() + "</" + nameColor + ">";
        } else {
            centerStr = "<#555555>-</#555555>";
        }
        float centerSc = ColorUtil.computeFittedScale(centerStr, rowScale, boardW * 0.50f * s);
        int nameId = display.spawnTextDisplay(
                viewer, f.toWorld(-0.04, ry, 0.020), f.yaw(), f.pitch(),
                text.parseRich(centerStr), 220, 0x00000000, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * centerSc, 0), new Vector3f(centerSc, centerSc, centerSc),
                Math3D.identityQuat(), 0
        );
        view.entityIds.add(nameId);

        String valColor = board.valueColor() != null && !board.valueColor().isBlank() ? board.valueColor() : palette.valueColorHex();
        String valStr;
        if (entry != null) {
            String suffixIcon = (appendTrailingIcon && board.icon() != null && !board.icon().isBlank())
                    ? " <white>" + board.icon() + "</white>" : "";
            valStr = "<" + valColor + "><bold>" + entry.formattedValue() + "</bold></" + valColor + ">" + suffixIcon;
        } else {
            valStr = "<#555555>-</#555555>";
        }
        float valSc = ColorUtil.computeFittedScale(valStr, rowScale, boardW * 0.28f * s);
        int valId = display.spawnTextDisplay(
                viewer, f.toWorld(boardW * 0.36, ry, 0.020), f.yaw(), f.pitch(),
                text.parseRich(valStr), 160, 0x00000000, (byte) -1,
                true, false, PacketDisplayEngine.ALIGN_CENTER, PacketDisplayEngine.BILLBOARD_FIXED,
                new Vector3f(0, -0.10f * valSc, 0), new Vector3f(valSc, valSc, valSc),
                Math3D.identityQuat(), 0
        );
        view.entityIds.add(valId);
    }

    private LeaderboardModel.BoardDefinition resolveBoardAt(LeaderboardModel.DisplayDefinition def, int index) {
        if (def.rotation().isEmpty()) return null;
        int safe = Math.floorMod(index, def.rotation().size());
        return manager.getBoard(def.rotation().get(safe));
    }

    private void destroyView(Player viewer, ViewerBoardView view) {
        if (!view.entityIds.isEmpty()) {
            display.destroy(viewer, view.entityIds);
            view.entityIds.clear();
        }
        view.rowSlots.clear();
        view.progressFillEntityId = -1;
        view.hoveredRow = -1;
    }

    public void despawnDisplay(String displayId) {
        Map<UUID, ViewerBoardView> views = activeViews.remove(displayId.toLowerCase(Locale.ROOT));
        if (views == null) return;
        for (var e : views.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) destroyView(p, e.getValue());
        }
    }

    public void despawnAll() {
        for (var disp : activeViews.values()) {
            for (var e : disp.entrySet()) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) destroyView(p, e.getValue());
            }
        }
        activeViews.clear();
    }

    public void onPlayerQuit(UUID uuid) {
        for (var disp : activeViews.values()) {
            disp.remove(uuid);
        }
    }
}
