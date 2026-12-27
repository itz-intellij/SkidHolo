package dev.holostats.editor;
import dev.holostats.config.YamlStorage;
import dev.holostats.preset.HologramSession;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.Math3D;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class EditorSession {

    public static final int MAX_UNDO_STEPS = 200;

    public static final class DraftFile {
        private final String relativePath;
        private YamlConfiguration yaml;
        private String lastSavedSnapshot;
        private final Deque<String> undoStack = new ArrayDeque<>();
        private final Deque<String> redoStack = new ArrayDeque<>();

        public DraftFile(String relativePath, YamlConfiguration initial) {
            this.relativePath = YamlStorage.normalizeRel(relativePath);
            this.yaml = initial;
            this.yaml.options().pathSeparator(YamlStorage.PATH_SEPARATOR);
            this.yaml.options().parseComments(true);
            this.lastSavedSnapshot = this.yaml.saveToString();
        }

        public String relativePath() { return relativePath; }
        public YamlConfiguration yaml() { return yaml; }

        public boolean isDirty() {
            return !yaml.saveToString().equals(lastSavedSnapshot);
        }

        public int undoSize() { return undoStack.size(); }
        public int redoSize() { return redoStack.size(); }

        public void recordSnapshotBeforeEdit() {
            String snap = yaml.saveToString();
            if (!undoStack.isEmpty() && undoStack.peekFirst().equals(snap)) return;
            undoStack.addFirst(snap);
            while (undoStack.size() > MAX_UNDO_STEPS) {
                undoStack.removeLast();
            }
            redoStack.clear();
        }

        public boolean undo(YamlStorage storage) {
            if (undoStack.isEmpty()) return false;
            redoStack.addFirst(yaml.saveToString());
            String prev = undoStack.removeFirst();
            try {
                yaml = storage.parseFromString(prev);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        public boolean redo(YamlStorage storage) {
            if (redoStack.isEmpty()) return false;
            undoStack.addFirst(yaml.saveToString());
            String next = redoStack.removeFirst();
            try {
                yaml = storage.parseFromString(next);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        public void discard(YamlStorage storage) {
            try {
                yaml = storage.parseFromString(lastSavedSnapshot);
                undoStack.clear();
                redoStack.clear();
            } catch (Exception ignored) {
            }
        }

        public File save(YamlStorage storage) throws IOException {
            File target = storage.resolveSafe(relativePath);
            File backup = storage.saveWithBackup(target, yaml);
            lastSavedSnapshot = yaml.saveToString();
            return backup;
        }
    }

    public static final class GrabWandState {
        public final String relativeFile;
        public final String basePath;
        public final boolean localOffsetMode;
        public final double origX, origY, origZ;
        public final float origYaw;
        public double distance = 4.2;
        public float currentYaw;
        public ItemStack savedHandItem;
        public int savedSlot;
        public Runnable reopenDialog;

        public GrabWandState(String relativeFile, String basePath, boolean localOffsetMode,
                             double origX, double origY, double origZ, float origYaw,
                             ItemStack savedHandItem, int savedSlot, Runnable reopenDialog) {
            this.relativeFile = relativeFile;
            this.basePath = basePath;
            this.localOffsetMode = localOffsetMode;
            this.origX = origX;
            this.origY = origY;
            this.origZ = origZ;
            this.origYaw = origYaw;
            this.currentYaw = origYaw;
            this.savedHandItem = savedHandItem;
            this.savedSlot = savedSlot;
            this.reopenDialog = reopenDialog;
        }
    }

    private final UUID adminId;
    private final String adminName;
    private final Map<String, DraftFile> drafts = new LinkedHashMap<>();

    private boolean previewEnabled = true;
    private String previewPresetId = "classic";
    private Math3D.Frame previewAnchor;
    private HologramSession previewSession;
    private TaskScheduler.CancellableHandle pendingPreviewRefresh;
    private GrabWandState grabState;
    private String statusBanner = "";
    private String messageSearchFilter = "";

    public EditorSession(UUID adminId, String adminName) {
        this.adminId = adminId;
        this.adminName = adminName;
    }

    public UUID adminId() { return adminId; }
    public String adminName() { return adminName; }
    public Map<String, DraftFile> drafts() { return drafts; }

    public DraftFile getOrLoadDraft(YamlStorage storage, String relativePath) {
        String key = YamlStorage.normalizeRel(relativePath);
        return drafts.computeIfAbsent(key, k -> {
            File f = storage.resolveSafe(k);
            return new DraftFile(k, storage.loadCommentPreserving(f));
        });
    }

    public boolean hasAnyDirtyDraft() {
        for (DraftFile d : drafts.values()) {
            if (d.isDirty()) return true;
        }
        return false;
    }

    public boolean isPreviewEnabled() { return previewEnabled; }
    public void setPreviewEnabled(boolean previewEnabled) { this.previewEnabled = previewEnabled; }
    public String getPreviewPresetId() { return previewPresetId; }
    public void setPreviewPresetId(String previewPresetId) { this.previewPresetId = previewPresetId; }
    public Math3D.Frame getPreviewAnchor() { return previewAnchor; }
    public void setPreviewAnchor(Math3D.Frame previewAnchor) { this.previewAnchor = previewAnchor; }
    public HologramSession getPreviewSession() { return previewSession; }
    public void setPreviewSession(HologramSession previewSession) { this.previewSession = previewSession; }

    public void setPendingPreviewRefresh(TaskScheduler.CancellableHandle handle) {
        if (pendingPreviewRefresh != null) pendingPreviewRefresh.cancel();
        pendingPreviewRefresh = handle;
    }

    public void destroyPreview() {
        if (pendingPreviewRefresh != null) {
            pendingPreviewRefresh.cancel();
            pendingPreviewRefresh = null;
        }
        if (previewSession != null) {
            previewSession.destroy();
            previewSession = null;
        }
    }

    public GrabWandState getGrabState() { return grabState; }
    public void setGrabState(GrabWandState grabState) { this.grabState = grabState; }

    public String getStatusBanner() { return statusBanner; }
    public void setStatusBanner(String statusBanner) { this.statusBanner = statusBanner != null ? statusBanner : ""; }

    public String getMessageSearchFilter() { return messageSearchFilter; }
    public void setMessageSearchFilter(String filter) { this.messageSearchFilter = filter != null ? filter : ""; }
}
