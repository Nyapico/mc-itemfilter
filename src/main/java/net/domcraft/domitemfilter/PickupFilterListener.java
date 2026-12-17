package net.domcraft.domitemfilter;

import org.bukkit.entity.Player;
import org.bukkit.entity.Item;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityPickupItemEvent;

public final class PickupFilterListener implements Listener {
    private final DomItemFilter plugin;
    public PickupFilterListener(DomItemFilter plugin) { this.plugin = plugin; }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || !plugin.gate().ready()
                || !plugin.enabled(player.getUniqueId())) return;
        var profile = plugin.profiles().get(player.getUniqueId());
        Item item = event.getItem();
        if (!profile.consented() || !profile.materials.contains(item.getItemStack().getType())
                || !SafeItemClassifier.unprotected(item) || !plugin.origins().authenticated(item)) return;
        int amount = item.getItemStack().getAmount();
        int deleted = SafeItemClassifier.pickupAmount(amount, event.getRemaining());
        if (deleted <= 0 || profile.deletedCount > Long.MAX_VALUE - deleted) return;
        // Final synchronous comparison before the only destructive mutation.
        if (!plugin.origins().authenticated(item) || !SafeItemClassifier.unprotected(item) || event.isCancelled()) return;
        event.setCancelled(true);
        plugin.origins().invalidate(item);
        // Initial proven source is a single item, and Paper temporarily presents collectible amount.
        // Multi-item/partial pickup is unsupported and pickupAmount returns zero for it.
        item.remove();
        profile.deletedCount += deleted;
        if (!plugin.profiles().save(player.getUniqueId())) {
            plugin.gate().stop();
            plugin.getLogger().severe("Item filter metadata save failed; deletion stopped without retry.");
        }
    }
}
