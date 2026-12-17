package net.domcraft.domitemfilter;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

/** Server-local metadata. Bad/missing-version existing files never silently become fresh profiles. */
public final class FilterProfileRepository {
    public static final int CONSENT_VERSION = 1;
    public static final class Profile {
        public final Set<Material> materials = new LinkedHashSet<>();
        public int consentVersion;
        public long consentedAt;
        public long deletedCount;
        public boolean healthy = true;
        public boolean consented() { return healthy && consentVersion == CONSENT_VERSION && consentedAt > 0; }
    }
    private final Path folder;
    private final java.util.function.Predicate<Material> materialValidator;
    private final Map<UUID, Profile> profiles = new HashMap<>();
    public FilterProfileRepository(Path folder) { this(folder, SafeItemClassifier::registrableMaterial); }
    // Package-local registry resolver permits deterministic metadata tests without starting Paper.
    FilterProfileRepository(Path folder, java.util.function.Predicate<Material> materialValidator) {
        this.folder = folder; this.materialValidator = materialValidator;
    }
    public Profile get(UUID uuid) { return profiles.computeIfAbsent(uuid, this::load); }
    private Profile load(UUID uuid) {
        Profile p = new Profile();
        Path file = folder.resolve(uuid + ".yml");
        if (!Files.exists(file)) return p;
        try {
            if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) throw new IOException("Unsafe profile file");
            YamlConfiguration y = new YamlConfiguration(); y.load(file.toFile());
            if (y.getInt("schema-version", -1) != 1 || !y.isList("materials")
                    || !y.isInt("consent-version") || !y.isLong("consented-at") && !y.isInt("consented-at")
                    || !y.isLong("deleted-count") && !y.isInt("deleted-count")) throw new IOException("Invalid profile schema");
            p.consentVersion = y.getInt("consent-version"); p.consentedAt = y.getLong("consented-at");
            p.deletedCount = y.getLong("deleted-count");
            if (p.consentVersion < 0 || p.consentVersion > CONSENT_VERSION || p.consentedAt < 0 || p.deletedCount < 0)
                throw new IOException("Invalid profile values");
            for (Object raw : y.getList("materials")) {
                if (!(raw instanceof String name)) throw new IOException("Invalid material value");
                Material m = Material.matchMaterial(name);
                if (!materialValidator.test(m) || !p.materials.add(m)) throw new IOException("Invalid materials");
            }
            if (p.materials.size() > 27) throw new IOException("Too many materials");
        } catch (Exception e) { p.healthy = false; }
        return p;
    }
    public boolean save(UUID uuid) {
        Profile p = get(uuid); if (!p.healthy) return false;
        Path tmp = null;
        try {
            if (p.materials.size() > 27 || p.materials.stream().anyMatch(m -> !materialValidator.test(m)))
                throw new IOException("Invalid material profile");
            Files.createDirectories(folder);
            if (Files.isSymbolicLink(folder)) throw new IOException("Unsafe profile directory");
            Path file = folder.resolve(uuid + ".yml");
            if (Files.isSymbolicLink(file)) throw new IOException("Unsafe profile file");
            YamlConfiguration y = new YamlConfiguration(); y.set("schema-version", 1);
            y.set("materials", p.materials.stream().map(Material::name).toList());
            y.set("consent-version", p.consentVersion); y.set("consented-at", p.consentedAt);
            y.set("deleted-count", p.deletedCount);
            tmp = Files.createTempFile(folder, uuid + ".", ".tmp");
            try (var channel = java.nio.channels.FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                byte[] bytes = y.saveToString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                var buffer = java.nio.ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            if (Files.exists(file)) {
                Path backup = folder.resolve(uuid + ".yml.bak");
                if (Files.isSymbolicLink(backup)) throw new IOException("Unsafe backup path");
                Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            // Rename visibility alone is not durable acknowledgement of consent/material changes.
            try (var directory = java.nio.channels.FileChannel.open(folder, StandardOpenOption.READ)) {
                directory.force(true);
            }
            return true;
        } catch (Exception e) { p.healthy = false; return false; }
        finally { if (tmp != null) try { Files.deleteIfExists(tmp); } catch (IOException ignored) {} }
    }
    /** Called after the GUI has verified a plain non-consumed specimen, or a plain suggestion icon. */
    public boolean addMaterial(UUID uuid, Material material) {
        Profile p = get(uuid);
        return p.healthy && materialValidator.test(material) && p.materials.size() < 27
                && p.materials.add(material);
    }
    public void forget(UUID uuid) { profiles.remove(uuid); }
}
