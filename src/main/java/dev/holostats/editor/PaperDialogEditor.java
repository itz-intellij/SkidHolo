package dev.holostats.editor;

import dev.holostats.config.YamlStorage;
import dev.holostats.preset.PresetManager;
import dev.holostats.preset.PresetModel;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.TextProcessor;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

@SuppressWarnings("UnstableApiUsage")
public final class PaperDialogEditor implements DialogEditorBridge {

    final EditorManager manager;
    final PaperDialogSubEditors sub;

    public PaperDialogEditor(EditorManager manager) {
        this.manager = manager;
        this.sub = new PaperDialogSubEditors(this, manager);
    }

    Component mm(String rich) {
        return manager.getText().parseRich(rich);
    }

    Component iconLabel(String itemSpriteId, String richLabel) {
        Component sprite = manager.getText().buildItemSprite(itemSpriteId);
        return Component.empty().append(sprite).append(Component.text(" ")).append(mm(richLabel));
    }

    ActionButton btn(Component label, String tooltipRich, int width, BiConsumer<DialogResponseView, Player> onClick) {
        ActionButton.Builder b = ActionButton.builder(label).width(width);
        if (tooltipRich != null && !tooltipRich.isBlank()) {
            b.tooltip(mm(tooltipRich));
        }
        b.action(DialogAction.customClick((view, audience) -> {
            if (audience instanceof Player p) {
                manager.getConfig().playSound(p, "select-category");
                onClick.accept(view, p);
            }
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(15)).build()));
        return b.build();
    }

    ActionButton navBtn(String itemSprite, String richLabel, String tooltip, int width, RunnableWithPlayer action) {
        return btn(iconLabel(itemSprite, richLabel), tooltip, width, (view, p) -> action.run(p));
    }

    void show(Player player, Component title, List<DialogBody> bodies, List<DialogInput> inputs,
              List<ActionButton> buttons, int columns, ActionButton exitButton) {
        DialogType dialogType = (buttons == null || buttons.isEmpty())
                ? DialogType.notice(exitButton)
                : DialogType.multiAction(buttons)
                        .columns(Math.max(1, columns))
                        .exitAction(exitButton)
                        .build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title)
                        .pause(false)
                        .canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .inputs(inputs)
                        .build())
                .type(dialogType)
        );
        player.showDialog(dialog);
    }

    @FunctionalInterface
    interface RunnableWithPlayer {
        void run(Player p);
    }

    @Override
    public void openSection(Player player, String section, String extraArg) {
        switch (section.toLowerCase(Locale.ROOT)) {
            case "presets" -> {
                if (extraArg != null && !extraArg.isBlank() && manager.getPresetManager().get(extraArg) != null) {
                    openPreset(player, extraArg);
                } else {
                    openPresetsList(player);
                }
            }
            case "themes" -> openThemes(player, "config.yml", "theme");
            case "leaderboards", "lb" -> sub.openLeaderboardsHub(player);
            case "stations" -> sub.openStations(player);
            case "scenes" -> sub.openScenes(player);
            case "settings" -> sub.openSettings(player);
            case "messages" -> sub.openMessages(player);
            case "sounds" -> sub.openSounds(player);
            case "raw" -> sub.openRawBrowser(player);
            case "restore", "backups" -> sub.openBackups(player);
            default -> openHub(player);
        }
    }

    @Override
    public void openRawFile(Player player, String relativePath, String yamlPath) {
        sub.openRawNode(player, relativePath, yamlPath);
    }

    @Override
    public void openHub(Player player) {
        EditorSession session = manager.getOrCreateSession(player);
        int presetCount = manager.getPresetManager().all().size();
        boolean previewOn = session.isPreviewEnabled() && session.getPreviewSession() != null;

        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(DialogBody.plainMessage(mm("<white>Configure holograms, leaderboards, themes, and server settings.</white>"), 320));
        if (!session.getStatusBanner().isBlank()) {
            bodies.add(DialogBody.plainMessage(mm("<#55FF55>" + session.getStatusBanner() + "</#55FF55>"), 320));
        }

        List<ActionButton> btns = new ArrayList<>();
        btns.add(navBtn("nether_star", "<#FFAA00>Presets & Elements</#FFAA00> <#666666>(" + presetCount + ")</#666666>",
                "<#AAAAAA>Manage 3D presets and all 9 element types", 155, this::openPresetsList));
        btns.add(navBtn("painting", "<#FF55FF>Themes & Palette</#FF55FF>",
                "<#AAAAAA>Global theme colors and quick swatches", 155, p -> openThemes(p, "config.yml", "theme")));

        btns.add(navBtn("gold_ingot", "<#FFFF55>3D Leaderboards</#FFFF55>",
                "<#AAAAAA>Boards, 6 themes, 5 layouts, displays, inspect", 155, sub::openLeaderboardsHub));
        btns.add(navBtn("compass", "<#55FFFF>Stations & Scenes</#55FFFF>",
                "<#AAAAAA>Persistent lobby stations & multi-slide scenes", 155, sub::openStationsAndScenes));

        btns.add(navBtn("comparator", "<#55FF55>Settings & Animation</#55FF55>",
                "<#AAAAAA>Distances, cooldowns, summon animation, demo mode", 155, sub::openSettings));
        btns.add(navBtn("writable_book", "<white>Messages</white>",
                "<#AAAAAA>Searchable messages.yml with MiniMessage preview", 155, sub::openMessages));

        btns.add(navBtn("music_disc_cat", "<#FFFF55>Sounds</#FFFF55>",
                "<#AAAAAA>Edit sound effects with in-game ▶ Play preview", 155, sub::openSounds));
        btns.add(navBtn("book", "<#AAAAAA>Raw YAML Browser</#AAAAAA>",
                "<#AAAAAA>Browse and edit every .yml in plugins/HoloStats/", 155, sub::openRawBrowser));

        btns.add(navBtn("clock", "<#00AAAA>Backups & Restore</#00AAAA>",
                "<#AAAAAA>Restore timestamped automatic YAML backups", 155, sub::openBackups));
        btns.add(navBtn("ender_eye", previewOn ? "<#FF55FF>Hide Preview</#FF55FF>" : "<#FF55FF>Show Preview</#FF55FF>",
                "<#AAAAAA>Toggle private 3D hologram preview in front of you", 155, p -> {
                    manager.togglePreview(p, session.getPreviewPresetId());
                    openHub(p);
                }));

        String saveLabel = session.hasAnyDirtyDraft()
                ? "<#FFAA00><bold>Save All Changes *</bold></#FFAA00>"
                : "<#FFAA00><bold>Save All Changes</bold></#FFAA00>";
        btns.add(navBtn("writable_book", saveLabel,
                "<#AAAAAA>Write all modified drafts with timestamped backups", 316, p -> {
                    manager.saveAllDrafts(p);
                    openHub(p);
                }));

        ActionButton exit = navBtn("barrier", "<#FF5555>Close Editor</#FF5555>",
                "<#AAAAAA>Close editor and release file locks", 160, p -> {
                    manager.closeEditor(p);
                    p.closeDialog();
                });

        show(player, mm("<white>✦</white> <#FFAA00><bold>HoloStats Editor</bold></#FFAA00>"), bodies, List.of(), btns, 2, exit);
    }

    void openPresetsList(Player player) {
        EditorSession session = manager.getOrCreateSession(player);
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(DialogBody.plainMessage(mm("<#AAAAAA>Select a preset to inspect elements, live-preview, or edit.</#AAAAAA>"), 320));
        if (!session.getStatusBanner().isBlank()) {
            bodies.add(DialogBody.plainMessage(mm("<#55FF55>" + session.getStatusBanner() + "</#55FF55>"), 320));
        }

        List<ActionButton> btns = new ArrayList<>();
        btns.add(navBtn("emerald", "<#55FF55>Create Preset</#55FF55>",
                "<#AAAAAA>Create blank starter or clone existing preset", 155, this::openCreatePreset));
        btns.add(navBtn("ender_pearl", "<#55FFFF>Move Preview Here</#55FFFF>",
                "<#AAAAAA>Anchor live 3D preview in front of your current spot", 155, p -> {
                    manager.movePreviewHere(p);
                    openPresetsList(p);
                }));

        for (PresetModel.Preset preset : manager.getPresetManager().all()) {
            String pid = preset.id();
            btns.add(navBtn("nether_star",
                    "<#FFFF55>" + pid + "</#FFFF55> <#888888>(" + preset.elements().size() + " elements)</#888888>",
                    "<#AAAAAA>Edit presets/" + pid + ".yml", 230, p -> openPreset(p, pid)));
            btns.add(navBtn("barrier", "<#FF5555>Delete</#FF5555>",
                    "<#FF5555>Backup and delete presets/" + pid + ".yml", 76, p -> {
                        try {
                            File bak = manager.getPresetManager().deletePreset(pid);
                            session.setStatusBanner("Deleted preset '" + pid + "'" + (bak != null ? " (backup: " + bak.getName() + ")" : ""));
                        } catch (IOException e) {
                            session.setStatusBanner("Delete failed: " + e.getMessage());
                        }
                        openPresetsList(p);
                    }));
        }

        show(player, mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <white>Presets</white>"),
                bodies, List.of(), btns, 2,
                navBtn("arrow", "<white>Back to Hub</white>", null, 150, this::openHub));
    }

    private void openCreatePreset(Player player) {
        List<SingleOptionDialogInput.OptionEntry> sources = new ArrayList<>();
        sources.add(SingleOptionDialogInput.OptionEntry.create("__blank__", mm("<white>Blank Starter</white>"), true));
        for (String pid : manager.getPresetManager().ids()) {
            sources.add(SingleOptionDialogInput.OptionEntry.create(pid, mm("<#FFFF55>Clone: " + pid + "</#FFFF55>"), false));
        }

        List<DialogInput> inputs = List.of(
                DialogInput.text("id", mm("<white>Preset ID</white>")).width(220).initial("custom").maxLength(32).build(),
                DialogInput.singleOption("source", mm("<white>Template</white>"), sources).width(220).build()
        );

        ActionButton create = btn(iconLabel("emerald", "<#55FF55>Create Preset</#55FF55>"), null, 160, (view, p) -> {
            String id = PresetManager.sanitizeId(view.getText("id"));
            String src = view.getText("source");
            try {
                if (src == null || src.equals("__blank__")) {
                    manager.getPresetManager().createBlank(id);
                } else {
                    manager.getPresetManager().clonePreset(src, id);
                }
                manager.getOrCreateSession(p).setStatusBanner("Created preset '" + id + "'.");
                openPreset(p, id);
            } catch (IOException e) {
                manager.getOrCreateSession(p).setStatusBanner("Error: " + e.getMessage());
                openPresetsList(p);
            }
        });

        show(player, mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <white>Create Preset</white>"),
                List.of(DialogBody.plainMessage(mm("<#AAAAAA>Enter a preset ID and choose Blank Starter or clone an existing preset.</#AAAAAA>"), 300)),
                inputs, List.of(create), 1,
                navBtn("arrow", "<white>Cancel</white>", null, 140, this::openPresetsList));
    }

    @Override
    public void openPreset(Player player, String presetId) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;

        EditorSession session = manager.getOrCreateSession(player);
        session.setPreviewPresetId(presetId);
        if (session.isPreviewEnabled()) {
            manager.refreshPreviewNow(player, presetId);
        }

        PresetModel.Preset model = manager.getPresetManager().parseDraft(presetId, draft.yaml());
        String dirtyStr = draft.isDirty() ? "<#FFAA00>Unsaved *</#FFAA00>" : "<#55FF55>Clean</#55FF55>";
        String prevStr = session.isPreviewEnabled() ? "<#55FF55>ON (" + presetId + ")</#55FF55>" : "<#AAAAAA>OFF</#AAAAAA>";

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(Component.empty()
                        .append(mm("<#AAAAAA>File: " + relPath + "  </#AAAAAA>"))
                        .append(manager.getText().buildItemSprite("emerald"))
                        .append(mm(" " + dirtyStr + " <#666666>|</#666666> <#AAAAAA>Preview: </#AAAAAA>" + prevStr)), 340),
                DialogBody.plainMessage(mm("<white>Preset " + presetId + " - " + model.displayName() + " (" + model.elements().size() + " elements)</white>"), 340)
        );

        List<ActionButton> btns = new ArrayList<>();
        btns.add(navBtn("comparator", "<#FFFF55>General Settings</#FFFF55>",
                "<#AAAAAA>Display name and allow-everyone permission", 155, p -> openPresetGeneral(p, presetId)));
        btns.add(navBtn("painting", "<#FF55FF>Theme Overrides</#FF55FF>",
                "<#AAAAAA>Per-preset accent/panel color overrides", 155, p -> openThemes(p, relPath, "theme-overrides")));

        btns.add(navBtn("ender_eye", session.isPreviewEnabled() ? "<#FF55FF>Preview: </#FF55FF><#55FF55>ON</#55FF55>" : "<#FF55FF>Preview: </#FF55FF><#AAAAAA>OFF</#AAAAAA>",
                "<#AAAAAA>Toggle private 3D preview hologram", 155, p -> {
                    manager.togglePreview(p, presetId);
                    openPreset(p, presetId);
                }));
        btns.add(navBtn("emerald", draft.isDirty() ? "<#55FF55>Validate & Save *</#55FF55>" : "<#55FF55>Validate & Save</#55FF55>",
                "<#AAAAAA>Save YAML with automatic backup & reload", 155, p -> {
                    try {
                        File bak = draft.save(manager.getStorage());
                        manager.getPresetManager().reload();
                        session.setStatusBanner("Saved " + relPath + (bak != null ? " (backup: " + bak.getName() + ")" : ""));
                    } catch (IOException e) {
                        session.setStatusBanner("Save error: " + e.getMessage());
                    }
                    openPreset(p, presetId);
                }));

        btns.add(navBtn("blaze_rod", "<#FFAA00>3D Studio Wand Editor</#FFAA00>",
                "<#AAAAAA>Launch 9-slot hotbar world editor (/hs studio)", 155, p -> {
                    p.closeDialog();
                    manager.getPlugin().getPresetStudioManager().startStudio(p, presetId, null);
                }));
        btns.add(navBtn("emerald", "<#55FF55>Add 3D Element</#55FF55>",
                "<#AAAAAA>Add one of the 9 element types to this preset", 155, p -> openAddElement(p, presetId)));

        btns.add(navBtn("spectral_arrow", "<#FFFF55>↶ Undo</#FFFF55> <#888888>(" + draft.undoSize() + ")</#888888>",
                "<#AAAAAA>Undo last draft edit (200-step stack)", 155, p -> {
                    draft.undo(manager.getStorage());
                    manager.schedulePreviewUpdate(p, presetId);
                    openPreset(p, presetId);
                }));
        btns.add(navBtn("arrow", "<#55FFFF>↷ Redo</#55FFFF> <#888888>(" + draft.redoSize() + ")</#888888>",
                "<#AAAAAA>Redo previously undone edit", 155, p -> {
                    draft.redo(manager.getStorage());
                    manager.schedulePreviewUpdate(p, presetId);
                    openPreset(p, presetId);
                }));

        List<PresetModel.ElementSpec> sorted = new ArrayList<>(model.elements().values());
        sorted.sort(Comparator.comparingInt(PresetModel.ElementSpec::wave).thenComparing(PresetModel.ElementSpec::id));

        for (PresetModel.ElementSpec el : sorted) {
            String sprite = elementSprite(el.type());
            btns.add(navBtn(sprite,
                    "<#888888>[W" + el.wave() + "]</#888888> <white>" + el.id() + "</white>",
                    "<#AAAAAA>Type: " + el.type().yamlName() + " | Click to inspect", 236,
                    p -> openElement(p, presetId, el.id(), "common")));
            btns.add(navBtn("barrier", "", "<#FF5555>Delete element '" + el.id() + "'</#FF5555>", 70, p -> {
                draft.recordSnapshotBeforeEdit();
                draft.yaml().set("elements/" + el.id(), null);
                manager.schedulePreviewUpdate(p, presetId);
                openPreset(p, presetId);
            }));
        }

        show(player, mm("<#FFAA00>Preset</#FFAA00> <#666666>»</#666666> <#FFFF55>" + presetId + "</#FFFF55>"),
                bodies, List.of(), btns, 2,
                navBtn("arrow", "<white>All Presets</white>", null, 150, this::openPresetsList));
    }

    private void openPresetGeneral(Player player, String presetId) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;

        List<DialogInput> inputs = List.of(
                DialogInput.text("displayName", mm("<white>Display Name</white>")).width(220)
                        .initial(draft.yaml().getString("display-name", presetId)).maxLength(64).build(),
                DialogInput.bool("allowEveryone", mm("<white>Allow Everyone (otherwise holostats.preset." + presetId + ")</white>"))
                        .initial(draft.yaml().getBoolean("allow-everyone", true)).build()
        );

        ActionButton apply = btn(iconLabel("emerald", "<#55FF55>Apply Inputs</#55FF55>"), null, 155, (view, p) -> {
            draft.recordSnapshotBeforeEdit();
            draft.yaml().set("display-name", safeText(view, "displayName", presetId));
            draft.yaml().set("allow-everyone", Boolean.TRUE.equals(view.getBoolean("allowEveryone")));
            openPreset(p, presetId);
        });

        show(player, mm("<#FFAA00>Preset</#FFAA00> <#666666>»</#666666> <#FFFF55>" + presetId + " Settings</#FFFF55>"),
                List.of(DialogBody.plainMessage(mm("<#AAAAAA>Edit general preset metadata.</#AAAAAA>"), 300)),
                inputs, List.of(apply), 1,
                navBtn("arrow", "<white>Back</white>", null, 140, p -> openPreset(p, presetId)));
    }

    private void openAddElement(Player player, String presetId) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;

        List<SingleOptionDialogInput.OptionEntry> types = List.of(
                SingleOptionDialogInput.OptionEntry.create("panel", mm("<white>panel</white>"), true),
                SingleOptionDialogInput.OptionEntry.create("text", mm("<white>text</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("button", mm("<white>button</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("item", mm("<white>item</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("statue", mm("<white>statue</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("pedestal", mm("<white>pedestal</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("card", mm("<white>card</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("carousel", mm("<white>carousel</white>"), false),
                SingleOptionDialogInput.OptionEntry.create("tab_bar", mm("<white>tabs (tab_bar)</white>"), false)
        );

        List<DialogInput> inputs = List.of(
                DialogInput.text("id", mm("<white>Element ID</white>")).width(220).initial("new_element").maxLength(40).build(),
                DialogInput.singleOption("type", mm("<white>Element Type</white>"), types).width(220).build()
        );

        ActionButton add = btn(iconLabel("emerald", "<#55FF55>Add Element</#55FF55>"), null, 160, (view, p) -> {
            String eid = PresetManager.sanitizeId(view.getText("id"));
            String type = safeText(view, "type", "text");
            draft.recordSnapshotBeforeEdit();
            String base = "elements/" + eid;
            draft.yaml().set(base + "/type", type);
            draft.yaml().set(base + "/wave", 2);
            draft.yaml().set(base + "/offset/x", 0.0);
            draft.yaml().set(base + "/offset/y", 1.5);
            draft.yaml().set(base + "/offset/z", 0.1);
            draft.yaml().set(base + "/yaw-angle", 0.0);
            draft.yaml().set(base + "/scale", 1.0);
            if ("text".equals(type)) draft.yaml().set(base + "/text", "<white>New Text</white>");
            if ("button".equals(type)) {
                draft.yaml().set(base + "/label", "<white>Click</white>");
                draft.yaml().set(base + "/action", "[close]");
            }
            if ("card".equals(type)) {
                draft.yaml().set(base + "/title", "NEW CARD");
                draft.yaml().set(base + "/value", "%statistic_player_kills%");
                draft.yaml().set(base + "/icon/enabled", true);
                draft.yaml().set(base + "/icon/material", "DIAMOND_SWORD");
            }
            if ("item".equals(type)) draft.yaml().set(base + "/material", "DIAMOND_SWORD");
            manager.schedulePreviewUpdate(p, presetId);
            openElement(p, presetId, eid, "common");
        });

        show(player, mm("<#FFAA00>Preset</#FFAA00> <#666666>»</#666666> <white>Add 3D Element</white>"),
                List.of(DialogBody.plainMessage(mm("<#AAAAAA>All 9 HoloStats 3D element types are supported.</#AAAAAA>"), 300)),
                inputs, List.of(add), 1,
                navBtn("arrow", "<white>Cancel</white>", null, 140, p -> openPreset(p, presetId)));
    }

    @Override
    public void openElement(Player player, String presetId, String elementId, String tab) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;

        String base = "elements/" + elementId;
        var y = draft.yaml();
        String typeStr = y.getString(base + "/type", "text");
        PresetModel.ElementType type = PresetModel.ElementType.parse(typeStr);
        String activeTab = (tab == null || tab.isBlank()) ? "common" : tab.toLowerCase(Locale.ROOT);

        List<DialogBody> bodies = new ArrayList<>();
        List<DialogInput> inputs = new ArrayList<>();

        switch (activeTab) {
            case "position" -> {
                bodies.add(DialogBody.plainMessage(mm("<#AAAAAA>Local 3D offset (X/Y/Z), angles, scale & wave.</#AAAAAA>"), 320));
                inputs.add(DialogInput.text("x", mm("<#55FFFF>Offset X</#55FFFF>")).width(220).initial(String.valueOf(y.getDouble(base + "/offset/x", 0.0))).build());
                inputs.add(DialogInput.text("y", mm("<#55FF55>Offset Y</#55FF55>")).width(220).initial(String.valueOf(y.getDouble(base + "/offset/y", 1.0))).build());
                inputs.add(DialogInput.text("z", mm("<#FFFF55>Offset Z</#FFFF55>")).width(220).initial(String.valueOf(y.getDouble(base + "/offset/z", 0.0))).build());
                inputs.add(DialogInput.text("yaw", mm("<white>Yaw Angle</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/yaw-angle", 0.0))).build());
                inputs.add(DialogInput.text("pitch", mm("<white>Pitch Angle</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/pitch-angle", 0.0))).build());
                inputs.add(DialogInput.text("scale", mm("<white>Scale</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/scale", 1.0))).build());
                inputs.add(DialogInput.text("wave", mm("<white>Wave [1..4]</white>")).width(220).initial(String.valueOf(y.getInt(base + "/wave", 2))).build());
            }
            case "motion" -> {
                bodies.add(DialogBody.plainMessage(mm("<#AAAAAA>v3.4 Motion: enter/exit glides, delays, idle loop & switch transition.</#AAAAAA>"), 320));
                inputs.add(DialogInput.text("enter", mm("<white>Enter (none/rise/fade/pop/slide-left/slide-right)</white>")).width(240).initial(y.getString(base + "/enter", "none")).build());
                inputs.add(DialogInput.text("exit", mm("<white>Exit (mirror/none/rise/sink/fade/pop/shrink)</white>")).width(240).initial(y.getString(base + "/exit", "mirror")).build());
                inputs.add(DialogInput.text("enterDelay", mm("<white>Enter Delay (ticks)</white>")).width(240).initial(String.valueOf(y.getInt(base + "/enter-delay", 0))).build());
                inputs.add(DialogInput.text("enterTicks", mm("<white>Enter Duration [2..60]</white>")).width(240).initial(String.valueOf(y.getInt(base + "/enter-ticks", 10))).build());
                inputs.add(DialogInput.text("motionPreset", mm("<white>Idle Loop (none/float/sway/spin/pulse/bounce/drift)</white>")).width(240).initial(y.getString(base + "/motion/preset", "none")).build());
                inputs.add(DialogInput.text("motionSpeed", mm("<white>Motion Speed [0.1..4.0]</white>")).width(240).initial(String.valueOf(y.getDouble(base + "/motion-speed", 1.0))).build());
                inputs.add(DialogInput.text("motionAmount", mm("<white>Motion Amount [0.0..3.0]</white>")).width(240).initial(String.valueOf(y.getDouble(base + "/motion-amount", 1.0))).build());
                if (type == PresetModel.ElementType.CAROUSEL || type == PresetModel.ElementType.TABS) {
                    inputs.add(DialogInput.text("switchAnim", mm("<white>Switch (none/slide/fade/pop)</white>")).width(240).initial(y.getString(base + "/switch", "none")).build());
                    inputs.add(DialogInput.text("switchTicks", mm("<white>Switch Duration [2..40]</white>")).width(240).initial(String.valueOf(y.getInt(base + "/switch-ticks", 6))).build());
                }
            }
            case "icon" -> {
                bodies.add(DialogBody.plainMessage(mm("<#AAAAAA>Card 3D icon / 2D head sprite settings (matches v3.3.1 custom items).</#AAAAAA>"), 320));
                inputs.add(DialogInput.bool("iconEnabled", mm("<white>Icon Enabled - Show 3D item icon on card</white>")).initial(y.getBoolean(base + "/icon/enabled", true)).build());
                inputs.add(DialogInput.text("iconMat", mm("<white>Icon Material - Material, nexo:/itemsadder:/craftengine: or head tag</white>")).width(240).initial(y.getString(base + "/icon/material", "DIAMOND_SWORD")).build());
                inputs.add(DialogInput.text("iconCmd", mm("<white>Icon CustomModelData [0..9999999]</white>")).width(240).initial(String.valueOf(y.getInt(base + "/icon/custom-model-data", 0))).build());
                inputs.add(DialogInput.bool("iconEnch", mm("<white>Icon Enchanted - Enchantment glow on icon</white>")).initial(y.getBoolean(base + "/icon/enchanted", false)).build());
                inputs.add(DialogInput.text("ix", mm("<white>Icon Offset </white><#55FFFF>[X]</#55FFFF>")).width(240).initial(String.valueOf(y.getDouble(base + "/icon/offset/x", -0.45))).build());
                inputs.add(DialogInput.text("iy", mm("<white>Icon Offset </white><#55FF55>[Y]</#55FF55>")).width(240).initial(String.valueOf(y.getDouble(base + "/icon/offset/y", 0.0))).build());
                inputs.add(DialogInput.text("iz", mm("<white>Icon Offset </white><#FFFF55>[Z]</#FFFF55>")).width(240).initial(String.valueOf(y.getDouble(base + "/icon/offset/z", 0.024))).build());
            }
            default -> {

                bodies.add(DialogBody.plainMessage(mm("<#AAAAAA>Edit fields then click Apply Inputs to update live 3D preview.</#AAAAAA>"), 320));
                switch (type) {
                    case TEXT -> {
                        inputs.add(DialogInput.text("text", mm("<white>Text</white>")).width(260).initial(y.getString(base + "/text", "")).maxLength(256).build());
                        inputs.add(DialogInput.text("bg", mm("<white>Background ARGB</white>")).width(220).initial(y.getString(base + "/background", "#00000000")).build());
                        inputs.add(DialogInput.text("lineW", mm("<white>Line Width</white>")).width(220).initial(String.valueOf(y.getInt(base + "/line-width", 220))).build());
                        inputs.add(DialogInput.bool("shadow", mm("<white>Text Shadow</white>")).initial(y.getBoolean(base + "/shadow", true)).build());
                        inputs.add(DialogInput.text("action", mm("<white>Click Action</white>")).width(240).initial(y.getString(base + "/action", "")).build());
                    }
                    case BUTTON -> {
                        inputs.add(DialogInput.text("label", mm("<white>Label</white>")).width(240).initial(y.getString(base + "/label", "")).build());
                        inputs.add(DialogInput.text("hoverLabel", mm("<white>Hover Label</white>")).width(240).initial(y.getString(base + "/hover-label", "")).build());
                        inputs.add(DialogInput.text("width", mm("<white>Width</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/width", 0.4))).build());
                        inputs.add(DialogInput.text("height", mm("<white>Height</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/height", 0.36))).build());
                        inputs.add(DialogInput.text("bg", mm("<white>Background ARGB</white>")).width(220).initial(y.getString(base + "/background", "#00000000")).build());
                        inputs.add(DialogInput.text("action", mm("<white>Action ([close], [preset:..], [command:..])</white>")).width(240).initial(y.getString(base + "/action", "[close]")).build());
                    }
                    case PANEL -> {
                        inputs.add(DialogInput.text("width", mm("<white>Width</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/width", 1.88))).build());
                        inputs.add(DialogInput.text("height", mm("<white>Height</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/height", 2.10))).build());
                        inputs.add(DialogInput.text("outer", mm("<white>Outer Border ARGB</white>")).width(220).initial(y.getString(base + "/outer-color", "#EE08080C")).build());
                        inputs.add(DialogInput.text("inner", mm("<white>Inner Surface ARGB</white>")).width(220).initial(y.getString(base + "/inner-color", "#EE101117")).build());
                        inputs.add(DialogInput.bool("stripe", mm("<white>Top Accent Stripe</white>")).initial(y.getBoolean(base + "/top-stripe", true)).build());
                        inputs.add(DialogInput.bool("checker", mm("<white>Checkerboard Tiles</white>")).initial(y.getBoolean(base + "/checkerboard", false)).build());
                    }
                    case CARD -> {
                        inputs.add(DialogInput.text("title", mm("<white>Card Title</white>")).width(240).initial(y.getString(base + "/title", "STAT")).build());
                        inputs.add(DialogInput.text("titleIcon", mm("<white>Title Prefix Icon</white>")).width(220).initial(y.getString(base + "/title-icon", "")).build());
                        inputs.add(DialogInput.text("value", mm("<white>Default Value Placeholder</white>")).width(240).initial(y.getString(base + "/value", "%statistic_player_kills%")).build());
                        inputs.add(DialogInput.text("accent", mm("<white>Title Accent Color</white>")).width(220).initial(y.getString(base + "/accent-color", "#6AD8D8")).build());
                        inputs.add(DialogInput.bool("borderEnabled", mm("<white>Neon Outline Border</white>")).initial(y.getBoolean(base + "/border-enabled", false)).build());
                        inputs.add(DialogInput.text("borderColor", mm("<white>Border Color ARGB</white>")).width(220).initial(y.getString(base + "/border-color", "#FF2D9CFF")).build());
                        inputs.add(DialogInput.bool("sideBarEnabled", mm("<white>Detached Side Accent Bar</white>")).initial(y.getBoolean(base + "/side-bar-enabled", false)).build());
                        inputs.add(DialogInput.text("sideBarColor", mm("<white>Side Bar Color ARGB</white>")).width(220).initial(y.getString(base + "/side-bar-color", "#FF2D9CFF")).build());
                    }
                    case ITEM -> {
                        inputs.add(DialogInput.text("material", mm("<white>Material / Custom Item Ref</white>")).width(240).initial(y.getString(base + "/material", "DIAMOND_SWORD")).build());
                        inputs.add(DialogInput.text("skull", mm("<white>Skull Owner</white>")).width(220).initial(y.getString(base + "/skull-owner", "%player_name%")).build());
                        inputs.add(DialogInput.text("cmd", mm("<white>CustomModelData</white>")).width(220).initial(String.valueOf(y.getInt(base + "/custom-model-data", 0))).build());
                        inputs.add(DialogInput.bool("glow", mm("<white>Enchantment Glow</white>")).initial(y.getBoolean(base + "/enchanted", false)).build());
                        inputs.add(DialogInput.text("transform", mm("<white>Transform (FIXED/GROUND/GUI/HEAD)</white>")).width(220).initial(y.getString(base + "/display-transform", "FIXED")).build());
                    }
                    case STATUE -> {
                        inputs.add(DialogInput.bool("lookAt", mm("<white>Look At Viewer</white>")).initial(y.getBoolean(base + "/look-at-viewer", true)).build());
                        inputs.add(DialogInput.text("spin", mm("<white>Spin Speed (deg/tick)</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/spin-speed", 0.0))).build());
                        inputs.add(DialogInput.text("helmet", mm("<white>Helmet</white>")).width(220).initial(y.getString(base + "/equipment/helmet", "")).build());
                        inputs.add(DialogInput.text("chest", mm("<white>Chestplate</white>")).width(220).initial(y.getString(base + "/equipment/chestplate", "")).build());
                        inputs.add(DialogInput.text("mainHand", mm("<white>Main Hand</white>")).width(220).initial(y.getString(base + "/equipment/main-hand", "")).build());
                    }
                    case PEDESTAL -> {
                        inputs.add(DialogInput.bool("flatBar", mm("<white>Flat Sleek Bar (false = 3D multi-ring blocks)</white>")).initial(y.getBoolean(base + "/flat-bar", true)).build());
                        inputs.add(DialogInput.text("stripe", mm("<white>Top Stripe Color</white>")).width(220).initial(y.getString(base + "/stripe-color", "{accent}")).build());
                        inputs.add(DialogInput.text("baseBlk", mm("<white>Base Block</white>")).width(220).initial(y.getString(base + "/base-block", "BLACK_CONCRETE")).build());
                        inputs.add(DialogInput.text("innerBlk", mm("<white>Inner Block</white>")).width(220).initial(y.getString(base + "/inner-block", "OBSIDIAN")).build());
                        inputs.add(DialogInput.text("trimBlk", mm("<white>Trim Block</white>")).width(220).initial(y.getString(base + "/trim-block", "RED_CONCRETE")).build());
                        inputs.add(DialogInput.text("glowBlk", mm("<white>Glow Block</white>")).width(220).initial(y.getString(base + "/glow-block", "REDSTONE_BLOCK")).build());
                    }
                    case CAROUSEL -> {
                        inputs.add(DialogInput.text("maxPages", mm("<white>Max Pages</white>")).width(220).initial(String.valueOf(y.getInt(base + "/max-pages", 2))).build());
                        inputs.add(DialogInput.bool("showArrows", mm("<white>Show < / > Pagination Arrows</white>")).initial(y.getBoolean(base + "/show-arrows", false)).build());
                        inputs.add(DialogInput.text("spacing", mm("<white>Item Spacing</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/item-spacing", 0.62))).build());
                        inputs.add(DialogInput.text("itemScale", mm("<white>Item Scale</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/item-scale", 0.46))).build());
                    }
                    case TABS -> {
                        inputs.add(DialogInput.text("tabStyle", mm("<white>Style (item / pill)</white>")).width(220).initial(y.getString(base + "/style", "item")).build());
                        inputs.add(DialogInput.text("spacing", mm("<white>Tab Spacing</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/spacing", 0.82))).build());
                        inputs.add(DialogInput.text("defaultTab", mm("<white>Default Tab ID</white>")).width(220).initial(y.getString(base + "/default-tab", "daily")).build());
                        inputs.add(DialogInput.text("activeBg", mm("<white>Pill Active BG ARGB</white>")).width(220).initial(y.getString(base + "/active-bg", "#F22D9CFF")).build());
                        inputs.add(DialogInput.text("inactiveBg", mm("<white>Pill Inactive BG ARGB</white>")).width(220).initial(y.getString(base + "/inactive-bg", "#EE131922")).build());
                    }
                }
            }
        }

        List<ActionButton> btns = new ArrayList<>();

        btns.add(btn(iconLabel("emerald", "<#55FF55>Apply Inputs</#55FF55>"),
                "<#AAAAAA>Stage changes to draft and live-update 3D preview", 155, (view, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    applyElementInputs(y, base, type, activeTab, view);
                    manager.schedulePreviewUpdate(p, presetId);
                    openElement(p, presetId, elementId, activeTab);
                }));
        btns.add(navBtn("writable_book", draft.isDirty() ? "<#FFAA00>Save YAML *</#FFAA00>" : "<#FFAA00>Save YAML</#FFAA00>",
                "<#AAAAAA>Write file with automatic backup & reload presets", 155, p -> {
                    try {
                        draft.save(manager.getStorage());
                        manager.getPresetManager().reload();
                    } catch (IOException ignored) {
                    }
                    openElement(p, presetId, elementId, activeTab);
                }));

        btns.add(navBtn("paper", activeTab.equals("common") ? "<#FFFF55>✦ [ Common ]</#FFFF55>" : "<white>[ Common ]</white>",
                "<#AAAAAA>Primary element fields", 155, p -> openElement(p, presetId, elementId, "common")));
        btns.add(navBtn("compass", activeTab.equals("position") ? "<#FFFF55>✦ [ Position ]</#FFFF55>" : "<white>[ Position ]</white>",
                "<#AAAAAA>X, Y, Z, Yaw, Pitch, Scale, Wave", 155, p -> openElement(p, presetId, elementId, "position")));

        btns.add(navBtn("feather", activeTab.equals("motion") ? "<#FFFF55>✦ [ Motion ]</#FFFF55>" : "<white>[ Motion ]</white>",
                "<#AAAAAA>Enter/exit glides, idle loop, switch transitions", 155, p -> openElement(p, presetId, elementId, "motion")));
        if (type == PresetModel.ElementType.CARD) {
            btns.add(navBtn("diamond_sword", activeTab.equals("icon") ? "<#FFFF55>✦ [ Icon ]</#FFFF55>" : "<white>[ Icon ]</white>",
                    "<#AAAAAA>Card 3D icon material, offset & glint", 155, p -> openElement(p, presetId, elementId, "icon")));
        } else if (type == PresetModel.ElementType.PANEL) {
            btns.add(navBtn("writable_book", "<#55FFFF>📝 Edit Panel Lines</#55FFFF>",
                    "<#AAAAAA>Add, reorder ▲/▼, delete or edit panel lines", 155, p -> openLinesEditor(p, presetId, elementId, "lines")));
        } else {
            btns.add(navBtn("book", "<#AAAAAA>Raw YAML Node</#AAAAAA>",
                    "<#AAAAAA>Inspect all raw keys for this element", 155, p -> sub.openRawNode(p, relPath, base)));
        }

        btns.add(navBtn("compass", "<#55FFFF>🧭 Quick Nudge Pose</#55FFFF>",
                "<#AAAAAA>Nudge X/Y/Z ±0.05/±0.25, Yaw ±15°, Center X=0", 155, p -> openQuickNudge(p, presetId, elementId)));
        btns.add(navBtn("blaze_rod", "<#FFAA00>✦ Grab with Laser Wand</#FFAA00>",
                "<#AAAAAA>Grab element in 3D space with particle laser", 155, p -> {
                    p.closeDialog();
                    manager.startGrabWand(p, relPath, base, true, () -> openElement(p, presetId, elementId, "position"));
                }));

        show(player,
                mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <white>Element: " + elementId + " [" + type.yamlName() + "]</white>"),
                bodies, inputs, btns, 2,
                navBtn("arrow", "<white>Back</white>", null, 140, p -> openPreset(p, presetId)));
    }

    private void applyElementInputs(org.bukkit.configuration.file.YamlConfiguration y, String base,
                                    PresetModel.ElementType type, String tab, DialogResponseView v) {
        switch (tab) {
            case "position" -> {
                y.set(base + "/offset/x", parseDouble(v.getText("x"), 0.0));
                y.set(base + "/offset/y", parseDouble(v.getText("y"), 1.0));
                y.set(base + "/offset/z", parseDouble(v.getText("z"), 0.0));
                y.set(base + "/yaw-angle", parseDouble(v.getText("yaw"), 0.0));
                y.set(base + "/pitch-angle", parseDouble(v.getText("pitch"), 0.0));
                y.set(base + "/scale", parseDouble(v.getText("scale"), 1.0));
                y.set(base + "/wave", Math.max(1, Math.min(4, parseInt(v.getText("wave"), 2))));
            }
            case "motion" -> {
                y.set(base + "/enter", safeText(v, "enter", "none"));
                y.set(base + "/exit", safeText(v, "exit", "mirror"));
                y.set(base + "/enter-delay", Math.max(0, parseInt(v.getText("enterDelay"), 0)));
                y.set(base + "/enter-ticks", Math.max(2, Math.min(60, parseInt(v.getText("enterTicks"), 10))));
                y.set(base + "/motion/preset", safeText(v, "motionPreset", "none"));
                y.set(base + "/motion-speed", Math.max(0.1, Math.min(4.0, parseDouble(v.getText("motionSpeed"), 1.0))));
                y.set(base + "/motion-amount", Math.max(0.0, Math.min(3.0, parseDouble(v.getText("motionAmount"), 1.0))));
                if (type == PresetModel.ElementType.CAROUSEL || type == PresetModel.ElementType.TABS) {
                    y.set(base + "/switch", safeText(v, "switchAnim", "none"));
                    y.set(base + "/switch-ticks", Math.max(2, Math.min(40, parseInt(v.getText("switchTicks"), 6))));
                }
            }
            case "icon" -> {
                y.set(base + "/icon/enabled", Boolean.TRUE.equals(v.getBoolean("iconEnabled")));
                y.set(base + "/icon/material", safeText(v, "iconMat", "DIAMOND_SWORD"));
                y.set(base + "/icon/custom-model-data", Math.max(0, parseInt(v.getText("iconCmd"), 0)));
                y.set(base + "/icon/enchanted", Boolean.TRUE.equals(v.getBoolean("iconEnch")));
                y.set(base + "/icon/offset/x", parseDouble(v.getText("ix"), -0.45));
                y.set(base + "/icon/offset/y", parseDouble(v.getText("iy"), 0.0));
                y.set(base + "/icon/offset/z", parseDouble(v.getText("iz"), 0.024));
            }
            default -> {
                switch (type) {
                    case TEXT -> {
                        y.set(base + "/text", safeText(v, "text", ""));
                        y.set(base + "/background", safeText(v, "bg", "#00000000"));
                        y.set(base + "/line-width", parseInt(v.getText("lineW"), 220));
                        y.set(base + "/shadow", Boolean.TRUE.equals(v.getBoolean("shadow")));
                        y.set(base + "/action", safeText(v, "action", ""));
                    }
                    case BUTTON -> {
                        y.set(base + "/label", safeText(v, "label", ""));
                        y.set(base + "/hover-label", safeText(v, "hoverLabel", ""));
                        y.set(base + "/width", parseDouble(v.getText("width"), 0.4));
                        y.set(base + "/height", parseDouble(v.getText("height"), 0.36));
                        y.set(base + "/background", safeText(v, "bg", "#00000000"));
                        y.set(base + "/action", safeText(v, "action", "[close]"));
                    }
                    case PANEL -> {
                        y.set(base + "/width", parseDouble(v.getText("width"), 1.88));
                        y.set(base + "/height", parseDouble(v.getText("height"), 2.10));
                        y.set(base + "/outer-color", safeText(v, "outer", "#EE08080C"));
                        y.set(base + "/inner-color", safeText(v, "inner", "#EE101117"));
                        y.set(base + "/top-stripe", Boolean.TRUE.equals(v.getBoolean("stripe")));
                        y.set(base + "/checkerboard", Boolean.TRUE.equals(v.getBoolean("checker")));
                    }
                    case CARD -> {
                        y.set(base + "/title", safeText(v, "title", "STAT"));
                        y.set(base + "/title-icon", safeText(v, "titleIcon", ""));
                        y.set(base + "/value", safeText(v, "value", ""));
                        y.set(base + "/accent-color", safeText(v, "accent", "#6AD8D8"));
                        y.set(base + "/border-enabled", Boolean.TRUE.equals(v.getBoolean("borderEnabled")));
                        y.set(base + "/border-color", safeText(v, "borderColor", "#FF2D9CFF"));
                        y.set(base + "/side-bar-enabled", Boolean.TRUE.equals(v.getBoolean("sideBarEnabled")));
                        y.set(base + "/side-bar-color", safeText(v, "sideBarColor", "#FF2D9CFF"));
                    }
                    case ITEM -> {
                        y.set(base + "/material", safeText(v, "material", "DIAMOND_SWORD"));
                        y.set(base + "/skull-owner", safeText(v, "skull", ""));
                        y.set(base + "/custom-model-data", parseInt(v.getText("cmd"), 0));
                        y.set(base + "/enchanted", Boolean.TRUE.equals(v.getBoolean("glow")));
                        y.set(base + "/display-transform", safeText(v, "transform", "FIXED"));
                    }
                    case STATUE -> {
                        y.set(base + "/look-at-viewer", Boolean.TRUE.equals(v.getBoolean("lookAt")));
                        y.set(base + "/spin-speed", parseDouble(v.getText("spin"), 0.0));
                        y.set(base + "/equipment/helmet", safeText(v, "helmet", ""));
                        y.set(base + "/equipment/chestplate", safeText(v, "chest", ""));
                        y.set(base + "/equipment/main-hand", safeText(v, "mainHand", ""));
                    }
                    case PEDESTAL -> {
                        y.set(base + "/flat-bar", Boolean.TRUE.equals(v.getBoolean("flatBar")));
                        y.set(base + "/stripe-color", safeText(v, "stripe", "{accent}"));
                        y.set(base + "/base-block", safeText(v, "baseBlk", "BLACK_CONCRETE"));
                        y.set(base + "/inner-block", safeText(v, "innerBlk", "OBSIDIAN"));
                        y.set(base + "/trim-block", safeText(v, "trimBlk", "RED_CONCRETE"));
                        y.set(base + "/glow-block", safeText(v, "glowBlk", "REDSTONE_BLOCK"));
                    }
                    case CAROUSEL -> {
                        y.set(base + "/max-pages", Math.max(1, parseInt(v.getText("maxPages"), 2)));
                        y.set(base + "/show-arrows", Boolean.TRUE.equals(v.getBoolean("showArrows")));
                        y.set(base + "/item-spacing", parseDouble(v.getText("spacing"), 0.62));
                        y.set(base + "/item-scale", parseDouble(v.getText("itemScale"), 0.46));
                    }
                    case TABS -> {
                        y.set(base + "/style", safeText(v, "tabStyle", "item"));
                        y.set(base + "/spacing", parseDouble(v.getText("spacing"), 0.82));
                        y.set(base + "/default-tab", safeText(v, "defaultTab", "daily"));
                        y.set(base + "/active-bg", safeText(v, "activeBg", "#F22D9CFF"));
                        y.set(base + "/inactive-bg", safeText(v, "inactiveBg", "#EE131922"));
                    }
                }
            }
        }
    }

    private void openQuickNudge(Player player, String presetId, String elementId) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        String base = "elements/" + elementId;
        var y = draft.yaml();
        double x = y.getDouble(base + "/offset/x", 0.0);
        double py = y.getDouble(base + "/offset/y", 0.0);
        double z = y.getDouble(base + "/offset/z", 0.0);
        double yaw = y.getDouble(base + "/yaw-angle", 0.0);

        List<DialogBody> bodies = List.of(DialogBody.plainMessage(mm(String.format(Locale.US,
                "<#55FFFF>X: %.2f</#55FFFF>  <#55FF55>Y: %.2f</#55FF55>  <#FFFF55>Z: %.2f</#FFFF55>  <white>Yaw: %.0f°</white>",
                x, py, z, yaw)), 320));

        List<ActionButton> btns = new ArrayList<>();
        addNudgeRow(btns, draft, presetId, elementId, base + "/offset/x", "<#55FFFF>X", new double[]{-0.25, -0.05, 0.05, 0.25});
        addNudgeRow(btns, draft, presetId, elementId, base + "/offset/y", "<#55FF55>Y", new double[]{-0.25, -0.05, 0.05, 0.25});
        addNudgeRow(btns, draft, presetId, elementId, base + "/offset/z", "<#FFFF55>Z", new double[]{-0.25, -0.05, 0.05, 0.25});

        btns.add(btn(mm("<white>Yaw -15°</white>"), null, 74, (v, p) -> nudge(p, draft, presetId, elementId, base + "/yaw-angle", -15.0)));
        btns.add(btn(mm("<white>Yaw +15°</white>"), null, 74, (v, p) -> nudge(p, draft, presetId, elementId, base + "/yaw-angle", 15.0)));
        btns.add(btn(mm("<#FFAA00>Center X=0</#FFAA00>"), null, 74, (v, p) -> {
            draft.recordSnapshotBeforeEdit();
            draft.yaml().set(base + "/offset/x", 0.0);
            manager.schedulePreviewUpdate(p, presetId);
            openQuickNudge(p, presetId, elementId);
        }));
        btns.add(btn(mm("<#FFAA00>Yaw = 0°</#FFAA00>"), null, 74, (v, p) -> {
            draft.recordSnapshotBeforeEdit();
            draft.yaml().set(base + "/yaw-angle", 0.0);
            manager.schedulePreviewUpdate(p, presetId);
            openQuickNudge(p, presetId, elementId);
        }));

        show(player, mm("<#FFAA00>Quick Nudge</#FFAA00> <#666666>»</#666666> <white>" + elementId + "</white>"),
                bodies, List.of(), btns, 4,
                navBtn("arrow", "<white>Back</white>", null, 140, p -> openElement(p, presetId, elementId, "position")));
    }

    private void addNudgeRow(List<ActionButton> btns, EditorSession.DraftFile draft, String presetId,
                             String elementId, String key, String prefix, double[] steps) {
        for (double s : steps) {
            String sign = s > 0 ? "+" : "";
            btns.add(btn(mm(prefix + " " + sign + s), null, 74, (v, p) -> nudge(p, draft, presetId, elementId, key, s)));
        }
    }

    private void nudge(Player p, EditorSession.DraftFile draft, String presetId, String elementId, String key, double delta) {
        draft.recordSnapshotBeforeEdit();
        double val = Math.round((draft.yaml().getDouble(key, 0.0) + delta) * 100.0) / 100.0;
        draft.yaml().set(key, val);
        manager.schedulePreviewUpdate(p, presetId);
        openQuickNudge(p, presetId, elementId);
    }

    private void openLinesEditor(Player player, String presetId, String elementId, String listKey) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;

        String path = "elements/" + elementId + "/" + listKey;
        List<Map<String, Object>> lines = copyMapList(draft.yaml().getMapList(path));

        List<ActionButton> btns = new ArrayList<>();
        btns.add(navBtn("emerald", "<#55FF55>+ Add Line</#55FF55>", null, 155, p -> {
            draft.recordSnapshotBeforeEdit();
            Map<String, Object> nl = new LinkedHashMap<>();
            nl.put("text", "<white>New Line</white>");
            nl.put("y-offset", 0.0);
            nl.put("z-offset", 0.03);
            nl.put("scale", 0.85);
            lines.add(nl);
            draft.yaml().set(path, lines);
            manager.schedulePreviewUpdate(p, presetId);
            openLinesEditor(p, presetId, elementId, listKey);
        }));
        String otherKey = listKey.equals("lines") ? "selected-view-lines" : "lines";
        btns.add(navBtn("spyglass", listKey.equals("lines") ? "<#55FFFF>🔍 Selected-View Lines</#55FFFF>" : "<#55FFFF>📝 Default Lines</#55FFFF>",
                null, 155, p -> openLinesEditor(p, presetId, elementId, otherKey)));

        for (int i = 0; i < lines.size(); i++) {
            final int idx = i;
            Map<String, Object> m = lines.get(i);
            String preview = ColorUtil.stripInvisibleCodes(String.valueOf(m.getOrDefault("text", "")));
            if (preview.length() > 22) preview = preview.substring(0, 22) + "...";

            btns.add(btn(mm("<#AAAAAA>#" + (i + 1) + "</#AAAAAA> <white>" + preview + "</white>"),
                    "<#AAAAAA>Click to edit text, Y offset & scale", 180,
                    (v, p) -> openSingleLineEdit(p, presetId, elementId, listKey, idx)));
            btns.add(btn(mm("<#FFFF55>▲</#FFFF55> / <#FF5555>✕</#FF5555>"),
                    "<#AAAAAA>Click to move up (or delete if #1)", 126, (v, p) -> {
                        draft.recordSnapshotBeforeEdit();
                        if (idx > 0) {
                            var tmp = lines.get(idx - 1);
                            lines.set(idx - 1, lines.get(idx));
                            lines.set(idx, tmp);
                        } else {
                            lines.remove(idx);
                        }
                        draft.yaml().set(path, lines);
                        manager.schedulePreviewUpdate(p, presetId);
                        openLinesEditor(p, presetId, elementId, listKey);
                    }));
        }

        show(player, mm("<#FFAA00>Panel Lines</#FFAA00> <#666666>»</#666666> <white>" + elementId + " (" + listKey + ")</white>"),
                List.of(DialogBody.plainMessage(mm("<#AAAAAA>" + lines.size() + " line(s). Click a line to edit its text, Y/Z offset, and scale.</#AAAAAA>"), 320)),
                List.of(), btns, 2,
                navBtn("arrow", "<white>Back</white>", null, 140, p -> openElement(p, presetId, elementId, "common")));
    }

    private void openSingleLineEdit(Player player, String presetId, String elementId, String listKey, int idx) {
        String relPath = manager.getPresetManager().getRelativePath(presetId);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        String path = "elements/" + elementId + "/" + listKey;
        List<Map<String, Object>> lines = copyMapList(draft.yaml().getMapList(path));
        if (idx < 0 || idx >= lines.size()) {
            openLinesEditor(player, presetId, elementId, listKey);
            return;
        }
        Map<String, Object> m = lines.get(idx);

        List<DialogInput> inputs = List.of(
                DialogInput.text("text", mm("<white>Text</white>")).width(260).initial(String.valueOf(m.getOrDefault("text", ""))).maxLength(256).build(),
                DialogInput.text("y", mm("<white>Y Offset</white>")).width(220).initial(String.valueOf(m.getOrDefault("y-offset", 0.0))).build(),
                DialogInput.text("z", mm("<white>Z Offset</white>")).width(220).initial(String.valueOf(m.getOrDefault("z-offset", 0.03))).build(),
                DialogInput.text("scale", mm("<white>Scale</white>")).width(220).initial(String.valueOf(m.getOrDefault("scale", 0.85))).build()
        );

        List<ActionButton> btns = List.of(
                btn(iconLabel("emerald", "<#55FF55>Apply Line</#55FF55>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    m.put("text", safeText(v, "text", ""));
                    m.put("y-offset", parseDouble(v.getText("y"), 0.0));
                    m.put("z-offset", parseDouble(v.getText("z"), 0.03));
                    m.put("scale", parseDouble(v.getText("scale"), 0.85));
                    lines.set(idx, m);
                    draft.yaml().set(path, lines);
                    manager.schedulePreviewUpdate(p, presetId);
                    openLinesEditor(p, presetId, elementId, listKey);
                }),
                navBtn("barrier", "<#FF5555>Delete Line</#FF5555>", null, 155, p -> {
                    draft.recordSnapshotBeforeEdit();
                    lines.remove(idx);
                    draft.yaml().set(path, lines);
                    manager.schedulePreviewUpdate(p, presetId);
                    openLinesEditor(p, presetId, elementId, listKey);
                })
        );

        show(player, mm("<#FFAA00>Edit Line #" + (idx + 1) + "</#FFAA00>"),
                List.of(), inputs, btns, 2,
                navBtn("arrow", "<white>Back</white>", null, 140, p -> openLinesEditor(p, presetId, elementId, listKey)));
    }

    void openThemes(Player player, String relativeFile, String sectionPath) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relativeFile);
        if (draft == null) return;
        var y = draft.yaml();

        List<DialogInput> inputs = List.of(
                DialogInput.text("accent", mm("<#E62228>Accent Hex</#E62228>")).width(220).initial(y.getString(sectionPath + "/accent", "#E62228")).build(),
                DialogInput.text("outer", mm("<white>Panel Outer ARGB</white>")).width(220).initial(y.getString(sectionPath + "/panel-outer", "#FF08080C")).build(),
                DialogInput.text("inner", mm("<white>Panel Inner ARGB</white>")).width(220).initial(y.getString(sectionPath + "/panel-inner", "#FF14121C")).build(),
                DialogInput.text("label", mm("<#55FFFF>Label Color</#55FFFF>")).width(220).initial(y.getString(sectionPath + "/label", "#55FFFF")).build(),
                DialogInput.text("value", mm("<white>Value Color</white>")).width(220).initial(y.getString(sectionPath + "/value", "#FFFFFF")).build(),
                DialogInput.text("muted", mm("<#AAAAAA>Muted Color</#AAAAAA>")).width(220).initial(y.getString(sectionPath + "/muted", "#AAAAAA")).build()
        );

        List<ActionButton> btns = new ArrayList<>();

        btns.add(swatchBtn("Crimson", "#E62228", "#FF08080C", "#FF14121C", "#55FFFF", draft, relativeFile, sectionPath));
        btns.add(swatchBtn("Cyber Cyan", "#22D3EE", "#FF060F14", "#FF0B161E", "#BAE6FD", draft, relativeFile, sectionPath));
        btns.add(swatchBtn("Royal Gold", "#FFC83D", "#FF120E06", "#FF17130C", "#FFF1B8", draft, relativeFile, sectionPath));
        btns.add(swatchBtn("Emerald Matrix", "#22C55E", "#FF06120C", "#FF0D1712", "#A7F3D0", draft, relativeFile, sectionPath));

        btns.add(btn(iconLabel("emerald", "<#55FF55>Apply Inputs</#55FF55>"), null, 155, (v, p) -> {
            draft.recordSnapshotBeforeEdit();
            y.set(sectionPath + "/accent", safeText(v, "accent", "#E62228"));
            y.set(sectionPath + "/panel-outer", safeText(v, "outer", "#FF08080C"));
            y.set(sectionPath + "/panel-inner", safeText(v, "inner", "#FF14121C"));
            y.set(sectionPath + "/label", safeText(v, "label", "#55FFFF"));
            y.set(sectionPath + "/value", safeText(v, "value", "#FFFFFF"));
            y.set(sectionPath + "/muted", safeText(v, "muted", "#AAAAAA"));
            openThemes(p, relativeFile, sectionPath);
        }));
        btns.add(navBtn("writable_book", "<#FFAA00>Save YAML</#FFAA00>", null, 155, p -> {
            try {
                draft.save(manager.getStorage());
                manager.getPlugin().reloadAllConfigs();
            } catch (IOException ignored) {
            }
            openThemes(p, relativeFile, sectionPath);
        }));

        show(player, mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#FF55FF>Themes & Palette</#FF55FF>"),
                List.of(DialogBody.plainMessage(mm("<#AAAAAA>Editing " + relativeFile + " (" + sectionPath + "). Click a swatch or enter hex colors.</#AAAAAA>"), 320)),
                inputs, btns, 2,
                navBtn("arrow", "<white>Back</white>", null, 140, this::openHub));
    }

    private ActionButton swatchBtn(String name, String accent, String outer, String inner, String label,
                                   EditorSession.DraftFile draft, String relativeFile, String sectionPath) {
        return navBtn("painting", "<" + accent + ">✦ " + name + "</" + accent + ">",
                "<#AAAAAA>Apply " + name + " palette swatch", 155, p -> {
                    draft.recordSnapshotBeforeEdit();
                    draft.yaml().set(sectionPath + "/accent", accent);
                    draft.yaml().set(sectionPath + "/panel-outer", outer);
                    draft.yaml().set(sectionPath + "/panel-inner", inner);
                    draft.yaml().set(sectionPath + "/label", label);
                    openThemes(p, relativeFile, sectionPath);
                });
    }

    static String elementSprite(PresetModel.ElementType type) {
        return switch (type) {
            case BUTTON -> "bell";
            case PANEL -> "item_frame";
            case TEXT -> "name_tag";
            case PEDESTAL -> "brick";
            case STATUE -> "armor_stand";
            case CARD -> "diamond_sword";
            case ITEM -> "diamond";
            case CAROUSEL -> "nether_star";
            case TABS -> "clock";
        };
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> copyMapList(List<Map<?, ?>> src) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (src == null) return out;
        for (Map<?, ?> m : src) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (var e : m.entrySet()) {
                copy.put(String.valueOf(e.getKey()), e.getValue());
            }
            out.add(copy);
        }
        return out;
    }

    static String safeText(DialogResponseView view, String key, String def) {
        String s = view.getText(key);
        return s != null ? s : def;
    }

    static double parseDouble(String raw, double def) {
        if (raw == null || raw.isBlank()) return def;
        try { return Double.parseDouble(raw.trim()); } catch (NumberFormatException ignored) { return def; }
    }

    static int parseInt(String raw, int def) {
        if (raw == null || raw.isBlank()) return def;
        try { return Integer.parseInt(raw.trim()); } catch (NumberFormatException ignored) { return def; }
    }
}
