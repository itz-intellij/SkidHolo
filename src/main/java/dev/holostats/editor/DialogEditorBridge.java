package dev.holostats.editor;
import org.bukkit.entity.Player;
public interface DialogEditorBridge {
    void openHub(Player player);
    void openSection(Player player, String section, String extraArg);
    void openPreset(Player player, String presetId);
    void openElement(Player player, String presetId, String elementId, String tab);
    void openRawFile(Player player, String relativePath, String yamlPath);
}
