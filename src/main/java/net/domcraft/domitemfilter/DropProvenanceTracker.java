package net.domcraft.domitemfilter;

import java.util.*;
import org.bukkit.entity.Item;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.ItemStack;

/** Receipts belong to live entities only. Merge, unload, throw, pickup or mutation invalidate them. */
public final class DropProvenanceTracker implements Listener {
    private record Receipt(UUID world, UUID breaker, int x, int y, int z, ItemStack stack) {}
    private record BreakKey(UUID world, UUID breaker, int x, int y, int z) {}
    private record BreakReceipt(int tick, String blockData, ItemStack expected) {}
    private final Map<BreakKey, BreakReceipt> breaks = new HashMap<>();
    private final DomItemFilter plugin;
    private final Map<UUID, Receipt> receipts = new HashMap<>();
    private final Map<BlockDropItemEvent, Map<UUID, Receipt>> pending = new IdentityHashMap<>();
    public DropProvenanceTracker(DomItemFilter plugin) { this.plugin = plugin; }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent event) {
        if (!event.isDropItems() || !plugin.gate().ready()) return;
        var block = event.getBlock();
        // Predict native block loot from the original block/tool; no Material deletion whitelist.
        var drops = block.getDrops(event.getPlayer().getInventory().getItemInMainHand(), event.getPlayer());
        if (drops.size() != 1) return;
        ItemStack expected = drops.iterator().next();
        if (expected.getAmount() != 1 || !SafeItemClassifier.plain(expected)) return;
        BreakKey key = new BreakKey(block.getWorld().getUID(), event.getPlayer().getUniqueId(), block.getX(), block.getY(), block.getZ());
        breaks.put(key, new BreakReceipt(org.bukkit.Bukkit.getCurrentTick(), block.getBlockData().getAsString(), expected.clone()));
    }
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void before(BlockDropItemEvent event) {
        if (!plugin.gate().ready()) return;
        var block = event.getBlock();
        BreakKey key = new BreakKey(block.getWorld().getUID(), event.getPlayer().getUniqueId(), block.getX(), block.getY(), block.getZ());
        BreakReceipt broken = breaks.remove(key);
        if (broken == null || broken.tick() != org.bukkit.Bukkit.getCurrentTick()
                || !broken.blockData().equals(event.getBlockState().getBlockData().getAsString())
                || event.getItems().size() != 1) return;
        Map<UUID, Receipt> snapshot = new HashMap<>();
        for (Item item : event.getItems()) {
            // Strict vanilla item equality; owner/thrower/PDC may not be set at this point, recheck at pickup.
            if (!SafeItemClassifier.plain(item.getItemStack()) || !item.getItemStack().equals(broken.expected())) return;
            snapshot.put(item.getUniqueId(), new Receipt(item.getWorld().getUID(), event.getPlayer().getUniqueId(),
                    event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ(), item.getItemStack().clone()));
        }
        pending.put(event, snapshot);
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void after(BlockDropItemEvent event) {
        Map<UUID, Receipt> snapshot = pending.remove(event);
        if (snapshot == null || event.isCancelled() || !plugin.gate().ready() || snapshot.size() != event.getItems().size()) return;
        for (Item item : event.getItems()) {
            Receipt r = snapshot.get(item.getUniqueId());
            if (r == null || !r.world().equals(item.getWorld().getUID()) || !r.stack().equals(item.getItemStack())) return;
        }
        receipts.putAll(snapshot);
    }
    public boolean authenticated(Item item) {
        Receipt r = receipts.get(item.getUniqueId());
        return r != null && r.world().equals(item.getWorld().getUID()) && r.stack().equals(item.getItemStack());
    }
    public void invalidate(Item item) { receipts.remove(item.getUniqueId()); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void merge(ItemMergeEvent event) { invalidate(event.getEntity()); invalidate(event.getTarget()); }
    @EventHandler(priority = EventPriority.MONITOR)
    public void pickup(EntityPickupItemEvent event) { invalidate(event.getItem()); }
    @EventHandler(priority = EventPriority.MONITOR)
    public void drop(org.bukkit.event.player.PlayerDropItemEvent event) { invalidate(event.getItemDrop()); }
    @EventHandler(priority = EventPriority.MONITOR)
    public void unload(EntitiesUnloadEvent event) {
        for (var entity : event.getEntities()) receipts.remove(entity.getUniqueId());
    }
    public void clear() { receipts.clear(); pending.clear(); breaks.clear(); }
    public void prune() {
        breaks.values().removeIf(receipt -> receipt.tick() != org.bukkit.Bukkit.getCurrentTick());
        receipts.keySet().removeIf(id -> org.bukkit.Bukkit.getEntity(id) == null);
    }
}
