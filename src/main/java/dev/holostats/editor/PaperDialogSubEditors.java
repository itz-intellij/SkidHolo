package dev.holostats.editor;

import dev.holostats.config.SoundEffect;
import dev.holostats.config.YamlStorage;
import dev.holostats.leaderboard.LeaderboardModel;
import dev.holostats.preset.SceneManager;
import dev.holostats.preset.StationManager;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;



import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@SuppressWarnings("UnstableApiUsage")
final class PaperDialogSubEditors {

    private final PaperDialogEditor ui;
    private final EditorManager manager;

    PaperDialogSubEditors(PaperDialogEditor ui, EditorManager manager) {
        this.ui = ui;
        this.manager = manager;
    }

    void openLeaderboardsHub(Player player) {
        int bCount = manager.getLeaderboardManager().allBoards().size();
        int dCount = manager.getLeaderboardManager().allDisplays().size();

        List<ActionButton> btns = List.of(
                ui.navBtn("gold_ingot", "<#FFFF55>Board Types</#FFFF55> <#888888>(" + bCount + ")</#888888>",
                        "<#AAAAAA>Edit leaderboards/*.yml, theme presets, medallions", 155, this::openBoardTypes),
                ui.navBtn("item_frame", "<#55FFFF>3D Displays</#55FFFF> <#888888>(" + dCount + ")</#888888>",
                        "<#AAAAAA>Layout presets (5), inspect mode, world pose", 155, this::openDisplays),
                ui.navBtn("comparator", "<#55FF55>Global Settings</#55FF55>",
                        "<#AAAAAA>Cache seconds, players per tick, filler rows", 155,
                        p -> openRawNode(p, "leaderboards.yml", "leaderboard-settings")),
                ui.navBtn("painting", "<#FF55FF>Card Themes (6)</#FF55FF>",
                        "<#AAAAAA>Edit leaderboards/themes.yml", 155,
                        p -> openRawNode(p, "leaderboards/themes.yml", "themes"))
        );

        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#FFFF55>3D Leaderboards</#FFFF55>"),
                List.of(DialogBody.plainMessage(ui.mm("<#AAAAAA>Manage Top 10 boards, card themes, 5 layout presets, and displays.</#AAAAAA>"), 320)),
                List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    private void openBoardTypes(Player player) {
        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.navBtn("emerald", "<#55FF55>Add Board Type</#55FF55>",
                "<#AAAAAA>Create a new leaderboards/<id>.yml file", 155, this::openCreateBoard));
        btns.add(ui.navBtn("compass", "<#55FFFF>Reload Boards</#55FFFF>",
                "<#AAAAAA>Reload all board files and live displays", 155, p -> {
                    manager.getLeaderboardManager().reload();
                    manager.getLeaderboardRenderer().forceRefreshAll();
                    openBoardTypes(p);
                }));

        for (LeaderboardModel.BoardDefinition b : manager.getLeaderboardManager().allBoards()) {
            btns.add(ui.navBtn("paper", "<#FFFF55>" + b.id() + "</#FFFF55> <#888888>(" + b.title() + ")</#888888>",
                    "<#AAAAAA>Theme: " + b.themePreset() + " | Source: " + b.source().yamlName(), 230,
                    p -> openBoardEditor(p, b.id())));
            btns.add(ui.navBtn("barrier", "", "<#FF5555>Backup & delete board '" + b.id() + "'</#FF5555>", 74, p -> {
                try {
                    manager.getLeaderboardManager().removeDisplayOrBoard(b.id());
                    manager.getLeaderboardRenderer().forceRefreshAll();
                } catch (IOException ignored) {
                }
                openBoardTypes(p);
            }));
        }

        ui.show(player, ui.mm("<#FFAA00>Leaderboards</#FFAA00> <#666666>»</#666666> <white>Board Types</white>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back</white>", null, 140, this::openLeaderboardsHub));
    }

    private void openCreateBoard(Player player) {
        List<DialogInput> inputs = List.of(
                DialogInput.text("id", ui.mm("<white>Board ID</white>")).width(220).initial("top_custom").build(),
                DialogInput.text("placeholder", ui.mm("<white>PlaceholderAPI Token</white>")).width(240).initial("%statistic_player_kills%").build(),
                DialogInput.text("title", ui.mm("<white>Display Title</white>")).width(220).initial("TOP CUSTOM").build()
        );
        ActionButton create = ui.btn(ui.iconLabel("emerald", "<#55FF55>Create Board</#55FF55>"), null, 160, (v, p) -> {
            try {
                var def = manager.getLeaderboardManager().addPlaceholderBoard(
                        PaperDialogEditor.safeText(v, "id", "top_custom"),
                        PaperDialogEditor.safeText(v, "placeholder", "%statistic_player_kills%"),
                        PaperDialogEditor.safeText(v, "title", "TOP CUSTOM")
                );
                openBoardEditor(p, def.id());
            } catch (IOException ignored) {
                openBoardTypes(p);
            }
        });
        ui.show(player, ui.mm("<#FFAA00>Leaderboards</#FFAA00> <#666666>»</#666666> <white>Add Board Type</white>"),
                List.of(), inputs, List.of(create), 1,
                ui.navBtn("arrow", "<white>Cancel</white>", null, 140, this::openBoardTypes));
    }

    private void openBoardEditor(Player player, String boardId) {
        String relPath = "leaderboards/" + boardId.toLowerCase(Locale.ROOT) + ".yml";
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        var y = draft.yaml();

        List<DialogInput> inputs = List.of(
                DialogInput.text("title", ui.mm("<white>Title</white>")).width(240).initial(y.getString("title", boardId)).build(),
                DialogInput.text("subtitle", ui.mm("<white>Subtitle</white>")).width(240).initial(y.getString("subtitle", "")).build(),
                DialogInput.text("placeholder", ui.mm("<white>Placeholder</white>")).width(240).initial(y.getString("placeholder", "")).build(),
                DialogInput.text("themePreset", ui.mm("<white>Theme Preset (crimson/emerald/royal-gold/cyber-cyan/violet-reign/sunset-blaze)</white>")).width(240).initial(y.getString("theme/preset", "crimson")).build(),
                DialogInput.text("headerIcon", ui.mm("<white>Header 2D Icon Override (blank = 3D item)</white>")).width(240).initial(y.getString("header-icon", "")).build(),
                DialogInput.text("headerItem", ui.mm("<white>Header 3D Item (blank = no item; nexo:/itemsadder:/craftengine: supported)</white>")).width(240).initial(y.getString("header-item", "")).build(),
                DialogInput.text("itemYaw", ui.mm("<white>Header Item Yaw</white>")).width(220).initial(String.valueOf(y.getDouble("header-item-yaw", 10.0))).build(),
                DialogInput.text("itemPitch", ui.mm("<white>Header Item Pitch</white>")).width(220).initial(String.valueOf(y.getDouble("header-item-pitch", 4.0))).build(),
                DialogInput.text("itemRoll", ui.mm("<white>Header Item Roll</white>")).width(220).initial(String.valueOf(y.getDouble("header-item-roll", 0.0))).build(),
                DialogInput.text("rowIcon", ui.mm("<white>Row Trailing Icon (panel layout)</white>")).width(240).initial(y.getString("icon", "")).build()
        );

        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>Apply & Save YAML</#55FF55>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    y.set("title", PaperDialogEditor.safeText(v, "title", boardId));
                    y.set("subtitle", PaperDialogEditor.safeText(v, "subtitle", ""));
                    y.set("placeholder", PaperDialogEditor.safeText(v, "placeholder", ""));
                    y.set("theme/preset", PaperDialogEditor.safeText(v, "themePreset", ""));
                    y.set("header-icon", PaperDialogEditor.safeText(v, "headerIcon", ""));
                    y.set("header-item", PaperDialogEditor.safeText(v, "headerItem", ""));
                    y.set("header-item-yaw", PaperDialogEditor.parseDouble(v.getText("itemYaw"), 10.0));
                    y.set("header-item-pitch", PaperDialogEditor.parseDouble(v.getText("itemPitch"), 4.0));
                    y.set("header-item-roll", PaperDialogEditor.parseDouble(v.getText("itemRoll"), 0.0));
                    y.set("icon", PaperDialogEditor.safeText(v, "rowIcon", ""));
                    try {
                        draft.save(manager.getStorage());
                    } catch (IOException ignored) {
                    }
                    openBoardEditor(p, boardId);
                }),

                ui.navBtn("compass", "<#55FFFF>Reload Boards</#55FFFF>",
                        "<#AAAAAA>Recolor & refresh live displays without restart", 155, p -> {
                            manager.getLeaderboardManager().reload();
                            manager.getLeaderboardRenderer().forceRefreshAll();
                            openBoardEditor(p, boardId);
                        }),
                ui.navBtn("book", "<#AAAAAA>Raw YAML Keys</#AAAAAA>", null, 155, p -> openRawNode(p, relPath, ""))
        );

        ui.show(player, ui.mm("<#FFAA00>Board</#FFAA00> <#666666>»</#666666> <#FFFF55>" + boardId + "</#FFFF55>"),
                List.of(DialogBody.plainMessage(ui.mm("<#AAAAAA>Save YAML, then click Reload Boards to recolor live displays without restarting.</#AAAAAA>"), 320)),
                inputs, btns, 2,
                ui.navBtn("arrow", "<white>All Boards</white>", null, 140, this::openBoardTypes));
    }

    private void openDisplays(Player player) {
        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.navBtn("emerald", "<#55FF55>Create 3D Display Here</#55FF55>",
                "<#AAAAAA>Spawn a new display at your position with current rotation", 316, p -> {
                    String newId = "display_" + (manager.getLeaderboardManager().allDisplays().size() + 1);
                    try {
                        manager.getLeaderboardManager().createDisplay(newId, p.getLocation(), null);
                        manager.getLeaderboardRenderer().forceRefreshDisplay(newId);
                        openDisplayEditor(p, newId);
                    } catch (IOException ignored) {
                        openDisplays(p);
                    }
                }));

        for (LeaderboardModel.DisplayDefinition d : manager.getLeaderboardManager().allDisplays()) {
            btns.add(ui.navBtn("item_frame",
                    "<#FFFF55>" + d.id() + "</#FFFF55> <#888888>(" + d.layout().preset().yamlName() + " | " + (d.autoStart() ? "ON" : "OFF") + ")</#888888>",
                    "<#AAAAAA>Edit Layout, Inspect mode & Position", 230, p -> openDisplayEditor(p, d.id())));
            btns.add(ui.navBtn("blaze_rod", "<#FFAA00>Wand</#FFAA00>",
                    "<#AAAAAA>Equip 3D Laser Editor Wand", 74, p -> {
                        p.closeDialog();
                        manager.getPlugin().getLaserWandManager().giveWand(p, d.id());
                    }));
        }

        ui.show(player, ui.mm("<#FFAA00>Leaderboards</#FFAA00> <#666666>»</#666666> <#55FFFF>3D Displays</#55FFFF>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back</white>", null, 140, this::openLeaderboardsHub));
    }

    private void openDisplayEditor(Player player, String displayId) {
        LeaderboardModel.DisplayDefinition d = manager.getLeaderboardManager().getOrDefaultDisplay(displayId);
        if (d == null) {
            openDisplays(player);
            return;
        }

        List<DialogInput> inputs = List.of(
                DialogInput.bool("autoStart", ui.mm("<white>Auto-Start / Active</white>")).initial(d.autoStart()).build(),
                DialogInput.text("layoutPreset", ui.mm("<white>Layout Preset (glass/minimal/compact/podium/panel)</white>")).width(240).initial(d.layout().preset().yamlName()).build(),
                DialogInput.text("rows", ui.mm("<white>Rows [1..10]</white>")).width(220).initial(String.valueOf(d.layout().rows())).build(),
                DialogInput.bool("medallion", ui.mm("<white>Show Medallion</white>")).initial(d.layout().showMedallion()).build(),
                DialogInput.bool("stripes", ui.mm("<white>Show Stripes</white>")).initial(d.layout().showStripes()).build(),
                DialogInput.bool("header", ui.mm("<white>Show Header</white>")).initial(d.layout().showHeader()).build(),
                DialogInput.bool("autoHeight", ui.mm("<white>Auto-Height</white>")).initial(d.layout().autoHeight()).build(),
                DialogInput.text("inspectMode", ui.mm("<white>Inspect Mode (viewer/fixed/off)</white>")).width(240).initial(d.inspect().mode().yamlName()).build(),
                DialogInput.text("scale", ui.mm("<white>Scale</white>")).width(220).initial(String.valueOf(d.scale())).build()
        );

        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>Apply & Save</#55FF55>"), null, 155, (v, p) -> {
                    d.setAutoStart(Boolean.TRUE.equals(v.getBoolean("autoStart")));
                    d.setScale((float) PaperDialogEditor.parseDouble(v.getText("scale"), d.scale()));
                    d.setLayout(new LeaderboardModel.LayoutConfig(
                            LeaderboardModel.LayoutPreset.parse(PaperDialogEditor.safeText(v, "layoutPreset", "glass")),
                            Math.max(1, Math.min(10, PaperDialogEditor.parseInt(v.getText("rows"), 10))),
                            Boolean.TRUE.equals(v.getBoolean("medallion")),
                            Boolean.TRUE.equals(v.getBoolean("stripes")),
                            Boolean.TRUE.equals(v.getBoolean("header")),
                            Boolean.TRUE.equals(v.getBoolean("autoHeight"))
                    ));
                    d.setInspect(new LeaderboardModel.InspectConfig(
                            LeaderboardModel.InspectMode.parse(PaperDialogEditor.safeText(v, "inspectMode", "viewer")),
                            d.inspect().world(), d.inspect().x(), d.inspect().y(), d.inspect().z(),
                            d.inspect().yaw(), d.inspect().pitch()
                    ));
                    try {
                        manager.getLeaderboardManager().saveDisplaysToDisk();
                    } catch (IOException ignored) {
                    }
                    manager.getLeaderboardRenderer().forceRefreshDisplay(d.id());
                    openDisplayEditor(p, d.id());
                }),
                ui.navBtn("ender_pearl", "<#55FFFF>Place In Front of Me</#55FFFF>",
                        "<#AAAAAA>Moves display 4.2 blocks ahead of you and starts it", 155, p -> {
                            try {
                                manager.getLeaderboardManager().pullDisplay(d.id(), p, 4.2);
                                manager.getLeaderboardRenderer().forceRefreshDisplay(d.id());
                            } catch (IOException ignored) {
                            }
                            openDisplayEditor(p, d.id());
                        }),
                ui.navBtn("spyglass", "<#FFFF55>Pin Inspect Spot Here</#FFFF55>",
                        "<#AAAAAA>Sets click-to-inspect mode to fixed at your spot", 155, p -> {
                            try {
                                manager.getLeaderboardManager().pinInspectLocation(d.id(), p);
                            } catch (IOException ignored) {
                            }
                            openDisplayEditor(p, d.id());
                        }),
                ui.navBtn("blaze_rod", "<#FFAA00>Grab with Laser Wand</#FFAA00>",
                        "<#AAAAAA>Equip 3D Laser Editor Wand", 155, p -> {
                            p.closeDialog();
                            manager.getPlugin().getLaserWandManager().giveWand(p, d.id());
                        })
        );

        ui.show(player, ui.mm("<#FFAA00>Display</#FFAA00> <#666666>»</#666666> <#FFFF55>" + d.id() + "</#FFFF55>"),
                List.of(DialogBody.plainMessage(ui.mm(String.format(Locale.US,
                        "<#AAAAAA>World: %s (%.1f, %.1f, %.1f) | Inspect: %s</#AAAAAA>",
                        d.world(), d.x(), d.y(), d.z(), d.inspect().mode().yamlName())), 320)),
                inputs, btns, 2,
                ui.navBtn("arrow", "<white>All Displays</white>", null, 140, this::openDisplays));
    }

    void openStationsAndScenes(Player player) {
        List<ActionButton> btns = List.of(
                ui.navBtn("compass", "<#55FFFF>Lobby Stations</#55FFFF> <#888888>(" + manager.getStationManager().all().size() + ")</#888888>",
                        "<#AAAAAA>Fixed world holograms (stations.yml)", 155, this::openStations),
                ui.navBtn("painting", "<#FF55FF>Multi-Slide Scenes</#FF55FF> <#888888>(" + manager.getSceneManager().all().size() + ")</#888888>",
                        "<#AAAAAA>Animated multi-slide scenes (scenes/*.yml)", 155, this::openScenes)
        );
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#55FFFF>Stations & Scenes</#55FFFF>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    void openStations(Player player) {
        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.navBtn("emerald", "<#55FF55>+ Create Station Here</#55FF55>",
                "<#AAAAAA>Spawn a persistent lobby station at your feet", 316, p -> {
                    String id = "station_" + (manager.getStationManager().all().size() + 1);
                    try {
                        manager.getStationManager().createStation(id, p.getLocation(), manager.getConfig().getDefaultPreset(), "viewer");
                    } catch (IOException ignored) {
                    }
                    openStations(p);
                }));
        for (StationManager.StationDef st : manager.getStationManager().all()) {
            btns.add(ui.navBtn("compass",
                    "<#FFFF55>" + st.id() + "</#FFFF55> <#888888>(" + st.presetId() + " | " + st.targetSpec() + ")</#888888>",
                    "<#AAAAAA>Edit in raw YAML", 230, p -> openRawNode(p, "stations.yml", "stations/" + st.id())));
            btns.add(ui.navBtn("barrier", "", "<#FF5555>Remove station '" + st.id() + "'</#FF5555>", 74, p -> {
                try {
                    manager.getStationManager().removeStation(st.id());
                } catch (IOException ignored) {
                }
                openStations(p);
            }));
        }
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#55FFFF>Lobby Stations</#55FFFF>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back</white>", null, 140, this::openStationsAndScenes));
    }

    void openScenes(Player player) {
        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.navBtn("emerald", "<#55FF55>+ Create Scene Here</#55FF55>",
                "<#AAAAAA>Create a multi-slide scene cloned from default preset", 316, p -> {
                    String id = "scene_" + (manager.getSceneManager().all().size() + 1);
                    try {
                        manager.getSceneManager().createScene(id, p.getLocation(), manager.getConfig().getDefaultPreset());
                    } catch (IOException ignored) {
                    }
                    openScenes(p);
                }));
        for (SceneManager.SceneDef sc : manager.getSceneManager().all()) {
            btns.add(ui.navBtn("painting",
                    "<#FFFF55>" + sc.id() + "</#FFFF55> <#888888>(" + sc.slides().size() + " slides)</#888888>",
                    "<#AAAAAA>Edit scenes/" + sc.id() + ".yml", 230, p -> openRawNode(p, "scenes/" + sc.id() + ".yml", "")));
            btns.add(ui.navBtn("barrier", "", "<#FF5555>Remove scene '" + sc.id() + "'</#FF5555>", 74, p -> {
                try {
                    manager.getSceneManager().removeScene(sc.id());
                } catch (IOException ignored) {
                }
                openScenes(p);
            }));
        }
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#FF55FF>Multi-Slide Scenes</#FF55FF>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back</white>", null, 140, this::openStationsAndScenes));
    }

    void openSettings(Player player) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, "config.yml");
        if (draft == null) return;
        var y = draft.yaml();

        List<DialogInput> inputs = List.of(
                DialogInput.text("defaultPreset", ui.mm("<white>Default Preset</white>")).width(220).initial(y.getString("general/default-preset", "classic")).build(),
                DialogInput.bool("demoMode", ui.mm("<white>Demo Mode (sample placeholder values)</white>")).initial(y.getBoolean("general/demo-mode", false)).build(),
                DialogInput.text("spawnDist", ui.mm("<white>Spawn Distance</white>")).width(220).initial(String.valueOf(y.getDouble("general/spawn-distance", 3.65))).build(),
                DialogInput.text("autoClose", ui.mm("<white>Auto-Close Distance</white>")).width(220).initial(String.valueOf(y.getDouble("general/auto-close-distance", 11.5))).build(),
                DialogInput.text("raycast", ui.mm("<white>Raycast Max Distance</white>")).width(220).initial(String.valueOf(y.getDouble("general/raycast-max-distance", 8.5))).build(),
                DialogInput.text("cooldown", ui.mm("<white>Command Cooldown (s)</white>")).width(220).initial(String.valueOf(y.getInt("general/command-cooldown-seconds", 3))).build(),
                DialogInput.bool("summon", ui.mm("<white>Summon Animation Enabled</white>")).initial(y.getBoolean("summon-animation/enabled", true)).build(),
                DialogInput.bool("particles", ui.mm("<white>Summon Ring Particles</white>")).initial(y.getBoolean("summon-animation/particles-enabled", false)).build()
        );

        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>Save & Reload</#55FF55>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    y.set("general/default-preset", PaperDialogEditor.safeText(v, "defaultPreset", "classic"));
                    y.set("general/demo-mode", Boolean.TRUE.equals(v.getBoolean("demoMode")));
                    y.set("general/spawn-distance", PaperDialogEditor.parseDouble(v.getText("spawnDist"), 3.65));
                    y.set("general/auto-close-distance", PaperDialogEditor.parseDouble(v.getText("autoClose"), 11.5));
                    y.set("general/raycast-max-distance", PaperDialogEditor.parseDouble(v.getText("raycast"), 8.5));
                    y.set("general/command-cooldown-seconds", PaperDialogEditor.parseInt(v.getText("cooldown"), 3));
                    y.set("summon-animation/enabled", Boolean.TRUE.equals(v.getBoolean("summon")));
                    y.set("summon-animation/particles-enabled", Boolean.TRUE.equals(v.getBoolean("particles")));
                    try {
                        draft.save(manager.getStorage());
                        manager.getPlugin().reloadAllConfigs();
                    } catch (IOException ignored) {
                    }
                    openSettings(p);
                }),
                ui.navBtn("book", "<#AAAAAA>All config.yml Keys</#AAAAAA>", null, 155, p -> openRawNode(p, "config.yml", ""))
        );

        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#55FF55>Settings & Animation</#55FF55>"),
                List.of(), inputs, btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    void openMessages(Player player) {
        EditorSession session = manager.getOrCreateSession(player);
        EditorSession.DraftFile draft = manager.openDraftLocked(player, "messages.yml");
        if (draft == null) return;
        String filter = session.getMessageSearchFilter().toLowerCase(Locale.ROOT);

        List<DialogInput> inputs = List.of(
                DialogInput.text("search", ui.mm("<white>Search Key Filter</white>")).width(240).initial(session.getMessageSearchFilter()).build()
        );

        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.btn(ui.iconLabel("spyglass", "<#55FFFF>Filter</#55FFFF>"), null, 155, (v, p) -> {
            session.setMessageSearchFilter(PaperDialogEditor.safeText(v, "search", ""));
            openMessages(p);
        }));
        btns.add(ui.navBtn("writable_book", "<#FFAA00>Save messages.yml</#FFAA00>", null, 155, p -> {
            try {
                draft.save(manager.getStorage());
                manager.getConfig().reload();
            } catch (IOException ignored) {
            }
            openMessages(p);
        }));

        for (String key : draft.yaml().getKeys(false)) {
            if (key.equals("config-version")) continue;
            if (!filter.isEmpty() && !key.toLowerCase(Locale.ROOT).contains(filter)) continue;
            String raw = draft.yaml().getString(key, "");
            btns.add(ui.navBtn("paper", "<#FFFF55>" + key + "</#FFFF55>",
                    raw.isBlank() ? "<#888888>(silenced)" : raw, 155, p -> openMessageKeyEdit(p, key)));
        }

        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <white>Messages</white>"),
                List.of(DialogBody.plainMessage(ui.mm("<#AAAAAA>Hover any key for live MiniMessage preview. Set blank \"\" to silence.</#AAAAAA>"), 320)),
                inputs, btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    private void openMessageKeyEdit(Player player, String key) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, "messages.yml");
        if (draft == null) return;
        String current = draft.yaml().getString(key, "");

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(ui.mm("<#AAAAAA>Live Preview:</#AAAAAA>"), 320),
                DialogBody.plainMessage(ui.mm(current.isBlank() ? "<#666666>(silenced)</#666666>" : current), 320)
        );
        List<DialogInput> inputs = List.of(
                DialogInput.text("val", ui.mm("<white>" + key + "</white>")).width(280).initial(current).maxLength(512).build()
        );
        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>Apply & Preview</#55FF55>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    draft.yaml().set(key, PaperDialogEditor.safeText(v, "val", ""));
                    openMessageKeyEdit(p, key);
                }),
                ui.btn(ui.iconLabel("writable_book", "<#FFAA00>Save & Back</#FFAA00>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    draft.yaml().set(key, PaperDialogEditor.safeText(v, "val", ""));
                    try {
                        draft.save(manager.getStorage());
                        manager.getConfig().reload();
                    } catch (IOException ignored) {
                    }
                    openMessages(p);
                })
        );
        ui.show(player, ui.mm("<#FFAA00>Message</#FFAA00> <#666666>»</#666666> <#FFFF55>" + key + "</#FFFF55>"),
                bodies, inputs, btns, 2,
                ui.navBtn("arrow", "<white>All Messages</white>", null, 140, this::openMessages));
    }

    void openSounds(Player player) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, "config.yml");
        if (draft == null) return;
        ConfigurationSection sec = draft.yaml().getConfigurationSection("sounds");
        List<ActionButton> btns = new ArrayList<>();
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                String soundName = sec.getString(key + "/sound", "UI_BUTTON_CLICK");
                boolean en = sec.getBoolean(key + "/enabled", true);
                float vol = (float) sec.getDouble(key + "/volume", 0.5);
                float pitch = (float) sec.getDouble(key + "/pitch", 1.0);
                btns.add(ui.navBtn("music_disc_cat",
                        (en ? "<#55FF55>" : "<#FF5555>") + key + (en ? "</#55FF55>" : "</#FF5555>") + " <#888888>(" + soundName + ")</#888888>",
                        "<#AAAAAA>Click to edit sound, volume, pitch", 230, p -> openSoundKeyEdit(p, key)));
                btns.add(ui.navBtn("emerald", "<#55FF55>▶ Play</#55FF55>",
                        "<#AAAAAA>Preview sound in-game", 74, p -> {
                            new SoundEffect(true, soundName, vol, pitch).play(p);
                            openSounds(p);
                        }));
            }
        }
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#FFFF55>Sounds</#FFFF55>"),
                List.of(), List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    private void openSoundKeyEdit(Player player, String key) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, "config.yml");
        if (draft == null) return;
        String base = "sounds/" + key;
        var y = draft.yaml();
        List<DialogInput> inputs = List.of(
                DialogInput.bool("enabled", ui.mm("<white>Enabled</white>")).initial(y.getBoolean(base + "/enabled", true)).build(),
                DialogInput.text("sound", ui.mm("<white>Sound Name</white>")).width(240).initial(y.getString(base + "/sound", "UI_BUTTON_CLICK")).build(),
                DialogInput.text("vol", ui.mm("<white>Volume</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/volume", 0.5))).build(),
                DialogInput.text("pitch", ui.mm("<white>Pitch</white>")).width(220).initial(String.valueOf(y.getDouble(base + "/pitch", 1.0))).build()
        );
        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>▶ Play Preview</#55FF55>"), null, 155, (v, p) -> {
                    new SoundEffect(true, PaperDialogEditor.safeText(v, "sound", "UI_BUTTON_CLICK"),
                            (float) PaperDialogEditor.parseDouble(v.getText("vol"), 0.5),
                            (float) PaperDialogEditor.parseDouble(v.getText("pitch"), 1.0)).play(p);
                    openSoundKeyEdit(p, key);
                }),
                ui.btn(ui.iconLabel("writable_book", "<#FFAA00>Save Sound</#FFAA00>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    y.set(base + "/enabled", Boolean.TRUE.equals(v.getBoolean("enabled")));
                    y.set(base + "/sound", PaperDialogEditor.safeText(v, "sound", "UI_BUTTON_CLICK"));
                    y.set(base + "/volume", PaperDialogEditor.parseDouble(v.getText("vol"), 0.5));
                    y.set(base + "/pitch", PaperDialogEditor.parseDouble(v.getText("pitch"), 1.0));
                    try {
                        draft.save(manager.getStorage());
                        manager.getConfig().reload();
                    } catch (IOException ignored) {
                    }
                    openSounds(p);
                })
        );
        ui.show(player, ui.mm("<#FFAA00>Sound</#FFAA00> <#666666>»</#666666> <#FFFF55>" + key + "</#FFFF55>"),
                List.of(), inputs, btns, 2,
                ui.navBtn("arrow", "<white>All Sounds</white>", null, 140, this::openSounds));
    }

    void openRawBrowser(Player player) {
        List<String> files = manager.getStorage().listAllYamlFiles();
        List<ActionButton> btns = new ArrayList<>();
        for (String rel : files) {
            btns.add(ui.navBtn("paper", "<#FFFF55>" + rel + "</#FFFF55>",
                    "<#AAAAAA>Browse keys in " + rel, 155, p -> openRawNode(p, rel, "")));
        }
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <white>Raw YAML Browser</white>"),
                List.of(DialogBody.plainMessage(ui.mm("<#AAAAAA>Raw YAML Browser - inspect and edit configuration files in plugins/HoloStats/.</#AAAAAA>"), 340)),
                List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    void openRawNode(Player player, String relPath, String yamlPath) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        String cleanPath = yamlPath == null ? "" : yamlPath;
        ConfigurationSection sec = cleanPath.isEmpty() ? draft.yaml() : draft.yaml().getConfigurationSection(cleanPath);
        if (sec == null) {
            openRawNode(player, relPath, "");
            return;
        }

        List<String> keys = new ArrayList<>(sec.getKeys(false));
        String status = draft.isDirty() ? "<#FFAA00>Unsaved *</#FFAA00>" : "<#55FF55>Clean</#55FF55>";
        String displayPath = cleanPath.isEmpty() ? "/(root)" : "/" + cleanPath;

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(net.kyori.adventure.text.Component.empty()
                        .append(ui.mm("<#AAAAAA>File: " + relPath + "  </#AAAAAA>"))
                        .append(manager.getText().buildItemSprite("emerald"))
                        .append(ui.mm(" " + status)), 340),
                DialogBody.plainMessage(ui.mm("<#AAAAAA>Path: </#AAAAAA><#FFFF55>" + displayPath + "</#FFFF55> <#888888>(" + keys.size() + " keys)</#888888>"), 340)
        );

        List<ActionButton> btns = new ArrayList<>();
        btns.add(ui.navBtn("emerald", "<#55FF55>Add Key Here</#55FF55>",
                "<#AAAAAA>Add a new key inside " + displayPath, 155, p -> openRawAddKey(p, relPath, cleanPath)));
        btns.add(ui.navBtn("writable_book", "<#FFFF55>Save File</#FFFF55>",
                "<#AAAAAA>Save " + relPath + " with backup & reload", 155, p -> {
                    try {
                        draft.save(manager.getStorage());
                        manager.getPlugin().reloadAllConfigs();
                    } catch (IOException ignored) {
                    }
                    openRawNode(p, relPath, cleanPath);
                }));

        for (String k : keys) {
            String childPath = cleanPath.isEmpty() ? k : (cleanPath + "/" + k);
            if (sec.isConfigurationSection(k)) {
                int subCount = sec.getConfigurationSection(k).getKeys(false).size();
                btns.add(ui.navBtn("book", "<white>" + k + ":</white> <#55FFFF>{" + subCount + " keys}</#55FFFF>",
                        "<#AAAAAA>Open section /" + childPath, 155, p -> openRawNode(p, relPath, childPath)));
            } else {
                String val = String.valueOf(sec.get(k));
                String clipped = val.length() > 18 ? val.substring(0, 18) + "..." : val;
                btns.add(ui.btn(ui.mm("<white>" + k + ":</white> <#AAAAAA>" + clipped + "</#AAAAAA>"),
                        "<#AAAAAA>Current value: <white>" + val + "</white>", 155,
                        (v, p) -> openRawKeyEdit(p, relPath, cleanPath, k)));
            }
        }

        String parentPath = cleanPath.contains("/") ? cleanPath.substring(0, cleanPath.lastIndexOf('/')) : "";
        ActionButton upBtn = cleanPath.isEmpty()
                ? ui.navBtn("arrow", "<white>Up / Back</white>", null, 140, this::openRawBrowser)
                : ui.navBtn("arrow", "<white>Up / Back</white>", null, 140, p -> openRawNode(p, relPath, parentPath));

        ui.show(player, ui.mm("<#FFAA00>YAML</#FFAA00> <#666666>»</#666666> <white>" + relPath + "</white>"),
                bodies, List.of(), btns, 2, upBtn);
    }

    private void openRawKeyEdit(Player player, String relPath, String parentPath, String key) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        String fullPath = parentPath.isEmpty() ? key : (parentPath + "/" + key);
        Object raw = draft.yaml().get(fullPath);

        List<DialogInput> inputs = List.of(
                DialogInput.text("val", ui.mm("<white>" + key + "</white>")).width(260).initial(raw != null ? raw.toString() : "").maxLength(512).build()
        );
        List<ActionButton> btns = List.of(
                ui.btn(ui.iconLabel("emerald", "<#55FF55>Set Value</#55FF55>"), null, 155, (v, p) -> {
                    draft.recordSnapshotBeforeEdit();
                    draft.yaml().set(fullPath, coerceYamlScalar(PaperDialogEditor.safeText(v, "val", "")));
                    openRawNode(p, relPath, parentPath);
                }),
                ui.navBtn("barrier", "<#FF5555>Delete Key</#FF5555>", null, 155, p -> {
                    draft.recordSnapshotBeforeEdit();
                    draft.yaml().set(fullPath, null);
                    openRawNode(p, relPath, parentPath);
                })
        );
        ui.show(player, ui.mm("<#FFAA00>Edit Key</#FFAA00> <#666666>»</#666666> <#FFFF55>" + key + "</#FFFF55>"),
                List.of(), inputs, btns, 2,
                ui.navBtn("arrow", "<white>Cancel</white>", null, 140, p -> openRawNode(p, relPath, parentPath)));
    }

    private void openRawAddKey(Player player, String relPath, String parentPath) {
        EditorSession.DraftFile draft = manager.openDraftLocked(player, relPath);
        if (draft == null) return;
        List<DialogInput> inputs = List.of(
                DialogInput.text("k", ui.mm("<white>Key Name</white>")).width(220).initial("new-key").build(),
                DialogInput.text("v", ui.mm("<white>Value</white>")).width(240).initial("").build()
        );
        ActionButton add = ui.btn(ui.iconLabel("emerald", "<#55FF55>Add Key</#55FF55>"), null, 155, (v, p) -> {
            String k = PaperDialogEditor.safeText(v, "k", "").trim();
            if (!k.isEmpty()) {
                draft.recordSnapshotBeforeEdit();
                String full = parentPath.isEmpty() ? k : (parentPath + "/" + k);
                draft.yaml().set(full, coerceYamlScalar(PaperDialogEditor.safeText(v, "v", "")));
            }
            openRawNode(p, relPath, parentPath);
        });
        ui.show(player, ui.mm("<#FFAA00>Add Key</#FFAA00>"),
                List.of(), inputs, List.of(add), 1,
                ui.navBtn("arrow", "<white>Cancel</white>", null, 140, p -> openRawNode(p, relPath, parentPath)));
    }

    private static Object coerceYamlScalar(String s) {
        if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
        try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        return s;
    }

    void openBackups(Player player) {
        List<String> files = manager.getStorage().listBackedUpRelativeFiles();
        List<ActionButton> btns = new ArrayList<>();
        for (String rel : files) {
            int count = manager.getStorage().listBackups(rel).size();
            btns.add(ui.navBtn("clock", "<#00AAAA>" + rel + "</#00AAAA> <#888888>(" + count + ")</#888888>",
                    "<#AAAAAA>Browse snapshots for " + rel, 155, p -> openFileBackups(p, rel)));
        }
        ui.show(player, ui.mm("<#FFAA00>HoloStats</#FFAA00> <#666666>»</#666666> <#00AAAA>Backups & Restore</#00AAAA>"),
                List.of(DialogBody.plainMessage(ui.mm(files.isEmpty()
                        ? "<#AAAAAA>No backups recorded yet. Backups are created automatically on every Save YAML.</#AAAAAA>"
                        : "<#AAAAAA>Up to 20 timestamped backups are kept per file. Select a file to restore.</#AAAAAA>"), 320)),
                List.of(), btns, 2,
                ui.navBtn("arrow", "<white>Back to Hub</white>", null, 140, ui::openHub));
    }

    private void openFileBackups(Player player, String relativeFile) {
        List<YamlStorage.BackupEntry> entries = manager.getStorage().listBackups(relativeFile);
        List<ActionButton> btns = new ArrayList<>();
        for (YamlStorage.BackupEntry entry : entries) {
            btns.add(ui.navBtn("clock", "<#55FFFF>" + entry.timestampLabel() + "</#55FFFF>",
                    "<#AAAAAA>Click to restore " + relativeFile + " to this snapshot", 155, p -> {
                        try {
                            manager.getStorage().restoreBackup(entry);
                            manager.getOrCreateSession(p).drafts().remove(YamlStorage.normalizeRel(relativeFile));
                            manager.getPlugin().reloadAllConfigs();
                            manager.getOrCreateSession(p).setStatusBanner("Restored " + relativeFile + " from " + entry.timestampLabel());
                        } catch (IOException e) {
                            manager.getOrCreateSession(p).setStatusBanner("Restore failed: " + e.getMessage());
                        }
                        ui.openHub(p);
                    }));
        }
        ui.show(player, ui.mm("<#00AAAA>Restore</#00AAAA> <#666666>»</#666666> <white>" + relativeFile + "</white>"),
                List.of(DialogBody.plainMessage(ui.mm("<#AAAAAA>Select a timestamped snapshot to restore in one click.</#AAAAAA>"), 320)),
                List.of(), btns, 2,
                ui.navBtn("arrow", "<white>All Backups</white>", null, 140, this::openBackups));
    }
}
