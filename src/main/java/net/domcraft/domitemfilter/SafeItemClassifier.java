package net.domcraft.domitemfilter;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

/** Unknown components, entity PDC, ownership and throwing all protect an item. */
public final class SafeItemClassifier {
    public static final List<Material> INITIAL_CANDIDATES = List.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE,
            Material.DIRT, Material.GRAVEL, Material.DIORITE, Material.GRANITE, Material.ANDESITE);
    /** Canonical material metadata, not a restriction to the seven initially suggested examples. */
    public static boolean knownMaterial(Material material) {
        return material != null && !material.isLegacy() && material != Material.AIR
                && material != Material.CAVE_AIR && material != Material.VOID_AIR;
    }
    public static boolean registrableMaterial(Material material) {
        return knownMaterial(material) && material.isItem();
    }
    public static boolean plain(ItemStack stack) {
        return stack != null && registrableMaterial(stack.getType()) && stack.getAmount() > 0
                && stack.getAmount() <= stack.getMaxStackSize()
                && stack.isSimilar(new ItemStack(stack.getType(), stack.getAmount()))
                && java.util.Arrays.equals(stack.serializeAsBytes(), new ItemStack(stack.getType(), stack.getAmount()).serializeAsBytes());
    }
    public static boolean unprotected(Item item) {
        return item != null && item.isValid() && !item.isDead() && item.getOwner() == null
                && item.getThrower() == null && item.getPersistentDataContainer().isEmpty()
                && item.getPickupDelay() <= 0 && item.canPlayerPickup() && plain(item.getItemStack());
    }
    public static int pickupAmount(int amount, int remaining) {
        // Supported proven path only: one original item, event exposes one collectible item, no remainder.
        return amount == 1 && remaining == 0 ? 1 : 0;
    }
}
