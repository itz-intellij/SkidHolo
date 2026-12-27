package dev.holostats;
import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.config.YamlStorage;
import dev.holostats.editor.EditorSession;
import dev.holostats.leaderboard.LeaderboardModel;
import dev.holostats.preset.PresetModel;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.Math3D;
import dev.holostats.util.TextProcessor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
final class HoloStatsCoreTest {
    @Test
    void hexTagsDoNotShrinkMeasuredTextWidth_v33Fix() {
        String plain = "TOP KILLS";
        String hexColored = "<#E62228><bold>TOP KILLS</bold></#E62228>";
        String legacyHex = "&#E62228&lTOP KILLS";

        assertEquals(ColorUtil.measureVisiblePixelWidth(plain), ColorUtil.measureVisiblePixelWidth(hexColored));
        assertEquals(ColorUtil.measureVisiblePixelWidth(plain), ColorUtil.measureVisiblePixelWidth(legacyHex));
        assertEquals(
                ColorUtil.computeFittedScale(plain, 1.05f, 2.0f),
                ColorUtil.computeFittedScale(hexColored, 1.05f, 2.0f),
                1e-5f
        );
    }

    @Test
    void argbTransparencyParsingAndFormatting() {
        assertEquals(0xFF06120C, ColorUtil.parseArgb("#FF06120C", 0));
        assertEquals(0x8006120C, ColorUtil.parseArgb("#8006120C", 0));
        assertEquals(0x00000000, ColorUtil.parseArgb("#00000000", -1));
        assertEquals(0xFFE62228, ColorUtil.parseArgb("#E62228", 0));

        assertEquals("1,428", ColorUtil.formatNumber(1428));
        assertEquals("150.2k", ColorUtil.formatNumber(150_200));
        assertEquals("5h 30m", ColorUtil.formatDurationSeconds(5 * 3600 + 30 * 60));
        assertEquals("0m", ColorUtil.formatDurationSeconds(0));
        assertEquals("①", ColorUtil.rankMedal(1));
        assertEquals("⑩", ColorUtil.rankMedal(10));
    }
    @Test
    void frameOrientationAndSidePanelInwardAngleMath() {
        Math3D.Frame root = Math3D.Frame.of(new Vector3d(0, 64, 0), 0.0f, 0.0f, 1.0f);
        assertEquals(0.0, root.forward().getX(), 1e-6);
        assertEquals(1.0, root.forward().getZ(), 1e-6);
        assertEquals(1.0, root.right().getX(), 1e-6);
        assertEquals(1.0, root.up().getY(), 1e-6);
        Math3D.Frame leftPanel = root.child(-1.78, 1.48, 0.26, 20.0f, 0.0f);
        assertTrue(leftPanel.forward().getX() > 0.30, "Left panel must angle inward toward viewer");
        assertTrue(leftPanel.forward().getZ() > 0.90);
        Math3D.Frame rightPanel = root.child(1.78, 1.48, 0.26, -20.0f, 0.0f);
        assertTrue(rightPanel.forward().getX() < -0.30, "Right panel must angle inward toward viewer");
    }

    @Test
    void raycastHitboxIntersectionAccuracy() {
        Math3D.Frame root = Math3D.Frame.of(new Vector3d(0, 64, 0), 0.0f, 0.0f, 1.0f);
        Math3D.Hitbox3D hb = Math3D.Hitbox3D.onFrame("btn", root, 0.0, 1.5, 0.0, 1.0, 0.5);

        double dist = hb.intersect(new Vector(0, 65.5, 4.0), new Vector(0, 0, -1), 8.5);
        assertEquals(4.0, dist, 1e-5);

        double miss = hb.intersect(new Vector(1.2, 65.5, 4.0), new Vector(0, 0, -1), 8.5);
        assertTrue(miss < 0.0);

        double tooFar = hb.intersect(new Vector(0, 65.5, 10.0), new Vector(0, 0, -1), 8.5);
        assertTrue(tooFar < 0.0);
    }

    @Test
    void defaultClassicAndCardsPresetsParseExactStructure() throws Exception {
        YamlConfiguration classicYaml = loadResource("presets/classic.yml");
        PresetModel.Preset classic = PresetModel.fromYaml("classic", classicYaml);
        assertEquals("classic", classic.id());
        assertEquals(10, classic.elements().size());
        assertEquals(PresetModel.ElementType.BUTTON, classic.elements().get("close").type());
        assertEquals(PresetModel.ElementType.STATUE, classic.elements().get("statue").type());
        assertEquals(PresetModel.ElementType.CAROUSEL, classic.elements().get("category_carousel").type());
        assertEquals(12, classic.elements().get("category_carousel").categories().size());

        YamlConfiguration cardsYaml = loadResource("presets/cards.yml");
        PresetModel.Preset cards = PresetModel.fromYaml("cards", cardsYaml);
        assertEquals("cards", cards.id());
        PresetModel.ElementSpec killsCard = cards.elements().get("card_kills");
        assertNotNull(killsCard);
        assertEquals(-0.45, killsCard.icon().offset().x(), 1e-6);
        assertEquals(0.0, killsCard.icon().offset().y(), 1e-6);
        assertEquals(0.024, killsCard.icon().offset().z(), 1e-6);
        assertEquals(4, cards.elements().get("timeframe_tabs").tabs().size());

        YamlConfiguration profileYaml = loadResource("presets/profile.yml");
        PresetModel.Preset profile = PresetModel.fromYaml("profile", profileYaml);
        assertEquals("profile", profile.id());
        PresetModel.ElementSpec pKills = profile.elements().get("card_kills");
        PresetModel.ElementSpec pDeaths = profile.elements().get("card_deaths");
        PresetModel.ElementSpec pTokens = profile.elements().get("card_tokens");
        PresetModel.ElementSpec pTabs = profile.elements().get("timeframe_tabs");
        assertTrue(pKills.borderEnabled() && pKills.sideBarEnabled());
        assertEquals("#FF2D9CFF", pKills.borderColor());
        assertEquals("#FFE61919", pDeaths.borderColor());
        assertEquals("#FF14E626", pTokens.borderColor());
        assertEquals("pill", pTabs.tabStyle());
        assertEquals("alltime", pTabs.defaultTab());
        assertEquals(4, pTabs.tabs().size());
    }

    @Test
    void defaultLeaderboardBoardAndThemesParseCorrectly() throws Exception {
        YamlConfiguration boardYaml = loadResource("leaderboards/top_kills.yml");
        LeaderboardModel.BoardDefinition board = LeaderboardModel.parseBoard("top_kills", boardYaml);
        assertEquals("TOP KILLS", board.title());
        assertEquals("NETHERITE_SWORD", board.headerItem());
        assertEquals(10.0f, board.headerItemYaw(), 1e-4f);
        assertEquals(4.0f, board.headerItemPitch(), 1e-4f);
        assertEquals("crimson", board.themePreset());

        YamlConfiguration themesYaml = loadResource("leaderboards/themes.yml");
        var sec = themesYaml.getConfigurationSection("themes");
        assertNotNull(sec);
        assertEquals(6, sec.getKeys(false).size());
        assertTrue(sec.contains("crimson"));
        assertTrue(sec.contains("emerald"));
        assertTrue(sec.contains("royal-gold"));
        assertTrue(sec.contains("cyber-cyan"));
        assertTrue(sec.contains("violet-reign"));
        assertTrue(sec.contains("sunset-blaze"));

        LeaderboardModel.ThemePalette emerald = LeaderboardModel.ThemePalette.fromSection(
                "emerald", sec.getConfigurationSection("emerald"), LeaderboardModel.ThemePalette.DEFAULT_CRIMSON);
        LeaderboardModel.ThemePalette overridden = emerald.withInlineOverrides(Map.of("fill-color", "#FF123456"));
        assertEquals(0xFF123456, overridden.fillColor());
        assertEquals(emerald.outerColor(), overridden.outerColor());
    }

    @Test
    void versionCheckHandles121And26x() {
        assertFalse(TextProcessor.isVersionAtLeast("1.21.4", 1, 21, 9));
        assertFalse(TextProcessor.isVersionAtLeast("1.21.8", 1, 21, 9));
        assertTrue(TextProcessor.isVersionAtLeast("1.21.9", 1, 21, 9));
        assertTrue(TextProcessor.isVersionAtLeast("1.21.11", 1, 21, 9));
        assertTrue(TextProcessor.isVersionAtLeast("26.1", 1, 21, 9));
        assertTrue(TextProcessor.isVersionAtLeast("26.3", 1, 21, 9));
    }
// it woked HELLLLLLLLLLL yeaaaaaaaaaaaaaaaaaaaaaaa
    @Test
    void draftUndoStackRespects200LimitAndPreservesDottedKeys() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.options().pathSeparator(YamlStorage.PATH_SEPARATOR);
        cfg.set("placeholder-defaults/%player.world%", "world");
        EditorSession.DraftFile draft = new EditorSession.DraftFile("config.yml", cfg);
        assertFalse(draft.isDirty());

        for (int i = 0; i < 210; i++) {
            draft.recordSnapshotBeforeEdit();
            draft.yaml().set("general/spawn-distance", 3.0 + i * 0.01);
        }
        assertTrue(draft.isDirty());
        assertEquals(EditorSession.MAX_UNDO_STEPS, draft.undoSize());
        assertEquals("world", draft.yaml().getString("placeholder-defaults/%player.world%"));
    }

    private static YamlConfiguration loadResource(String path) throws Exception {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.options().pathSeparator(YamlStorage.PATH_SEPARATOR);
        try (var is = HoloStatsCoreTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(is, "Missing resource: " + path);
            try (var reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                cfg.load(reader);
            }
        }
        return cfg;
    }
}
