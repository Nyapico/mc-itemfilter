package net.domcraft.domitemfilter;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.bukkit.event.HandlerList;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.plugin.RegisteredListener;

/** A verified exact handler order and binaries are prerequisites; changes latch deletion off. */
public final class PickupProtectionGate {
    private final DomItemFilter plugin;
    private final String expected;
    private boolean stopped;
    private boolean verified;
    private String actual = "unavailable";
    private record CachedHash(long size, long modified, String hash) {}
    private final Map<Path, CachedHash> hashes = new HashMap<>();
    public PickupProtectionGate(DomItemFilter plugin) {
        this.plugin = plugin;
        expected = plugin.getConfig().getString("verification.handler-fingerprint", "");
    }
    public boolean ready() {
        if (stopped || !plugin.configured() || !plugin.getConfig().getBoolean("deletion-enabled", false)
                || !plugin.getConfig().getBoolean("verification.pickup-quantity-confirmed", false)
                || !plugin.getConfig().getBoolean("verification.block-origin-confirmed", false)) return false;
        try {
            actual = fingerprint();
            if (expected.isBlank() || !expected.equals(actual) || !lastChangingPickupHandler()) {
                stopped = true; plugin.getLogger().warning("Item filter deletion stopped: handler verification mismatch.");
                return false;
            }
            verified = true;
            return true;
        } catch (Exception e) { stopped = true; return false; }
    }
    public void stop() { stopped = true; }
    public boolean isVerified() { return verified; }
    public String fingerprint() throws Exception {
        StringBuilder text = new StringBuilder();
        append(text, "break", BlockBreakEvent.getHandlerList());
        append(text, "block", BlockDropItemEvent.getHandlerList());
        append(text, "pickup", EntityPickupItemEvent.getHandlerList());
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    private void append(StringBuilder text, String kind, HandlerList list) throws Exception {
        for (RegisteredListener listener : list.getRegisteredListeners()) {
            var owner = listener.getPlugin();
            var url = owner.getClass().getProtectionDomain().getCodeSource().getLocation();
            Path jar = Path.of(url.toURI());
            if (!Files.isRegularFile(jar)) throw new IllegalStateException("Plugin artifact unavailable");
            long size = Files.size(jar), modified = Files.getLastModifiedTime(jar).toMillis();
            CachedHash cached = hashes.get(jar);
            if (cached == null || cached.size() != size || cached.modified() != modified) {
                cached = new CachedHash(size, modified, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(jar))));
                hashes.put(jar, cached);
            }
            String hash = cached.hash();
            text.append(kind).append('|').append(owner.getName()).append('|').append(hash).append('|')
                    .append(listener.getListener().getClass().getName()).append('|')
                    .append(listener.getPriority()).append('|').append(listener.isIgnoringCancelled()).append('\n');
        }
    }
    private boolean lastChangingPickupHandler() {
        RegisteredListener last = null;
        for (RegisteredListener listener : EntityPickupItemEvent.getHandlerList().getRegisteredListeners())
            if (listener.getPriority() != EventPriority.MONITOR) last = listener;
        return last != null && last.getPlugin() == plugin && last.getListener() instanceof PickupFilterListener
                && last.getPriority() == EventPriority.HIGHEST;
    }
}
