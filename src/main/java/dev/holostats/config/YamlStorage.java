package dev.holostats.config;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class YamlStorage {
    public static final char PATH_SEPARATOR = '/';
    public static final int MAX_BACKUPS_PER_FILE = 20;
    private static final DateTimeFormatter BACKUP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final Plugin plugin;
    private final Path rootDir;
    private final Path backupsDir;
    private final Map<String, EditLock> locks = new ConcurrentHashMap<>();

    public record EditLock(UUID ownerId, String ownerName, long acquiredAt) {}

    public record BackupEntry(String relativeFile, File backupFile, String timestampLabel) {}

    public YamlStorage(Plugin plugin) {
        this.plugin = plugin;
        this.rootDir = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        this.backupsDir = rootDir.resolve("backups");
    }

    public Path getRootDir() {
        return rootDir;
    }

    public YamlConfiguration loadCommentPreserving(File file) {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.options().pathSeparator(PATH_SEPARATOR);
        cfg.options().parseComments(true);
        if (file.exists() && file.isFile()) {
            try {
                String raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                cfg.loadFromString(raw);
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to parse YAML " + file.getName() + ": " + e.getMessage());
            }
        }
        return cfg;
    }
    public YamlConfiguration parseFromString(String content) throws Exception {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.options().pathSeparator(PATH_SEPARATOR);
        cfg.options().parseComments(true);
        cfg.loadFromString(content);
        return cfg;
    }
    public File saveWithBackup(File targetFile, YamlConfiguration yaml) throws IOException {
        yaml.options().pathSeparator(PATH_SEPARATOR);
        yaml.options().parseComments(true);
        return saveRawWithBackup(targetFile, yaml.saveToString());
    }
    public File saveRawWithBackup(File targetFile, String content) throws IOException {
        Path target = targetFile.toPath().toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());

        File backupCreated = null;
        if (Files.exists(target)) {
            backupCreated = createBackup(targetFile);
        }

        Path temp = target.resolveSibling(target.getFileName() + ".tmp." + System.nanoTime());
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return backupCreated;
    }
    public File createBackup(File targetFile) throws IOException {
        if (!targetFile.exists()) return null;
        Path target = targetFile.toPath().toAbsolutePath().normalize();
        String rel = relativePath(target);
        Path relPath = Path.of(rel);
        Path backupSubDir = relPath.getParent() != null
                ? backupsDir.resolve(relPath.getParent())
                : backupsDir;
        Files.createDirectories(backupSubDir);

        String baseName = relPath.getFileName().toString();
        String stamp = LocalDateTime.now().format(BACKUP_FMT);
        Path backupPath = backupSubDir.resolve(baseName + "." + stamp + ".bak");
        int disambig = 1;
        while (Files.exists(backupPath)) {
            backupPath = backupSubDir.resolve(baseName + "." + stamp + "-" + (disambig++) + ".bak");
        }
        Files.copy(target, backupPath, StandardCopyOption.REPLACE_EXISTING);
        pruneBackups(backupSubDir.toFile(), baseName);
        return backupPath.toFile();
    }

    private void pruneBackups(File dir, String baseName) {
        String prefix = baseName + ".";
        File[] matches = dir.listFiles((d, name) -> name.startsWith(prefix) && name.endsWith(".bak"));
        if (matches == null || matches.length <= MAX_BACKUPS_PER_FILE) return;
        Arrays.sort(matches, Comparator.comparingLong(File::lastModified).reversed());
        for (int i = MAX_BACKUPS_PER_FILE; i < matches.length; i++) {
            matches[i].delete();
        }
    }
    public List<BackupEntry> listBackups(String relativeFile) {
        String cleanRel = normalizeRel(relativeFile);
        Path relPath = Path.of(cleanRel);
        Path backupSubDir = relPath.getParent() != null
                ? backupsDir.resolve(relPath.getParent())
                : backupsDir;
        File dir = backupSubDir.toFile();
        if (!dir.isDirectory()) return List.of();
        String baseName = relPath.getFileName().toString();
        String prefix = baseName + ".";
        File[] matches = dir.listFiles((d, name) -> name.startsWith(prefix) && name.endsWith(".bak"));
        if (matches == null) return List.of();
        Arrays.sort(matches, Comparator.comparingLong(File::lastModified).reversed());
        List<BackupEntry> result = new ArrayList<>();
        for (File f : matches) {
            String n = f.getName();
            String label = n.substring(prefix.length(), n.length() - 4);
            result.add(new BackupEntry(cleanRel, f, label));
        }
        return result;
    }

    public List<String> listBackedUpRelativeFiles() {
        if (!Files.isDirectory(backupsDir)) return List.of();
        List<String> files = new ArrayList<>();
        try (var stream = Files.walk(backupsDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".bak"))
                    .forEach(p -> {
                        String rel = backupsDir.relativize(p).toString().replace('\\', '/');
                        int ymlIdx = rel.indexOf(".yml.");
                        if (ymlIdx > 0) {
                            String original = rel.substring(0, ymlIdx + 4);
                            if (!files.contains(original)) {
                                files.add(original);
                            }
                        }
                    });
        } catch (IOException ignored) {
        }
        files.sort(String::compareToIgnoreCase);
        return files;
    }

    public boolean restoreBackup(BackupEntry entry) throws IOException {
        if (entry == null || !entry.backupFile().isFile()) return false;
        File target = resolveSafe(entry.relativeFile());
        String content = Files.readString(entry.backupFile().toPath(), StandardCharsets.UTF_8);
        saveRawWithBackup(target, content);
        return true;
    }

    public List<String> listAllYamlFiles() {
        List<String> result = new ArrayList<>();
        if (!Files.isDirectory(rootDir)) return result;
        try (var stream = Files.walk(rootDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> !p.startsWith(backupsDir))
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".yml"))
                    .map(this::relativePath)
                    .sorted(String::compareToIgnoreCase)
                    .forEach(result::add);
        } catch (IOException ignored) {
        }
        return result;
    }

    public File resolveSafe(String relativeFile) {
        String clean = normalizeRel(relativeFile);
        Path resolved = rootDir.resolve(clean).normalize();
        if (!resolved.startsWith(rootDir)) {
            throw new IllegalArgumentException("Path escapes HoloStats directory: " + relativeFile);
        }
        return resolved.toFile();
    }

    public String relativePath(Path path) {
        Path norm = path.toAbsolutePath().normalize();
        if (norm.startsWith(rootDir)) {
            return rootDir.relativize(norm).toString().replace('\\', '/');
        }
        return norm.getFileName().toString();
    }

    public static String normalizeRel(String rel) {
        String s = rel == null ? "" : rel.replace('\\', '/').trim();
        while (s.startsWith("/")) s = s.substring(1);
        return s;
    }

    public EditLock tryAcquireLock(String relativeFile, UUID adminId, String adminName) {
        String key = normalizeRel(relativeFile);
        EditLock existing = locks.get(key);
        if (existing != null && !existing.ownerId().equals(adminId)) {
            return existing;
        }
        locks.put(key, new EditLock(adminId, adminName, System.currentTimeMillis()));
        return null;
    }

    public void releaseLock(String relativeFile, UUID adminId) {
        String key = normalizeRel(relativeFile);
        EditLock existing = locks.get(key);
        if (existing != null && existing.ownerId().equals(adminId)) {
            locks.remove(key);
        }
    }

    public void releaseAllLocks(UUID adminId) {
        locks.entrySet().removeIf(e -> e.getValue().ownerId().equals(adminId));
    }

    public EditLock getLock(String relativeFile) {
        return locks.get(normalizeRel(relativeFile));
    }
}
