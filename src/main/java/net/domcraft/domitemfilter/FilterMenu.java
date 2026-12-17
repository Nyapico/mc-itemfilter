package net.domcraft.domitemfilter;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;

public final class FilterMenu implements Listener {
    private final DomItemFilter plugin;
    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        final boolean confirmation;
        final UUID owner;
        final Map<Integer, Material> materials = new HashMap<>();
        final Map<Integer, Material> suggestions = new HashMap<>();
        Holder(UUID owner, boolean confirmation) { this.owner = owner; this.confirmation = confirmation; }
        @Override public Inventory getInventory() { return inventory; }
    }
    public FilterMenu(DomItemFilter plugin) { this.plugin = plugin; }
    private ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material); ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name); meta.setLore(Arrays.asList(lore)); item.setItemMeta(meta); return item;
    }
    public void open(Player player, boolean confirmation) {
        Holder holder = new Holder(player.getUniqueId(), confirmation);
        holder.inventory = Bukkit.createInventory(holder, confirmation ? 27 : 54,
                confirmation ? "自動廃棄の確認" : "不要品フィルター（このサーバー）");
        if (confirmation) {
            holder.inventory.setItem(11, icon(Material.LIME_CONCRETE, "確認して有効にする",
                "廃棄した品は復元できません。", "手投げ・死亡・由来不明の品は対象外です。", "確認できた通常採掘素材だけを廃棄します。"));
            holder.inventory.setItem(15, icon(Material.RED_CONCRETE, "戻る"));
        } else {
            var profile = plugin.profiles().get(player.getUniqueId());
            int slot = 0;
            for (Material material : profile.materials) {
                holder.materials.put(slot, material); holder.inventory.setItem(slot++, icon(material, material.name(), "クリックで登録解除"));
            }
            boolean requested = plugin.requestedEnabled(player.getUniqueId());
            boolean active = plugin.enabled(player.getUniqueId()) && plugin.gate().ready();
            int suggestionSlot = 27;
            for (Material material : SafeItemClassifier.INITIAL_CANDIDATES) {
                holder.suggestions.put(suggestionSlot, material);
                holder.inventory.setItem(suggestionSlot++, icon(material, "候補: " + material.name(), "クリックで種類だけ登録（消費なし）"));
            }
            holder.inventory.setItem(45, icon(active ? Material.LIME_DYE : Material.GRAY_DYE,
                "自動廃棄: " + (active ? "ON" : requested ? "停止中（ON設定）" : "OFF"),
                requested ? "クリックでOFFにします" : "クリックで有効化を確認", 
                active ? "確認済みの由来だけ処理" : "安全条件または設定保存を確認中"));
            holder.inventory.setItem(46, icon(Material.RED_DYE, "OFFにする", "停止中もOFFの意思を保存します"));
            holder.inventory.setItem(49, icon(Material.PAPER, "登録 " + profile.materials.size() + "/27 / 廃棄 " + profile.deletedCount + "個",
                "下の持ち物を左クリックして種類を見本登録。", "持ち物は消費しません。無料です。",
                "通常素材を最大27種類まで登録できます。", "由来・属性・数量を確認できない品は廃棄しません。"));
            holder.inventory.setItem(53, icon(Material.BARRIER, "閉じる"));
            if (!profile.healthy) player.sendMessage("プロフィールの読込または保存に失敗したため停止中です。");
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) player.openInventory(holder.inventory);
        });
    }
    public void enable(Player player) {
        var profile = plugin.profiles().get(player.getUniqueId());
        if (!profile.healthy) { player.sendMessage("プロフィールが読めないため停止中です。"); return; }
        if (!profile.consented()) open(player, true); else { plugin.change(player, true); open(player, false); }
    }
    @EventHandler public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }
    @EventHandler public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.owner.equals(player.getUniqueId())
                || event.getClick() != ClickType.LEFT) return;
        int raw = event.getRawSlot(); if (raw < 0) return;
        var profile = plugin.profiles().get(player.getUniqueId());
        if (!holder.confirmation && (raw == 46 || raw == 45 && plugin.requestedEnabled(player.getUniqueId()))) {
            plugin.change(player, false); open(player, false); return;
        }
        if (!profile.healthy) { player.sendMessage("プロフィールが読めないため停止中です。"); return; }
        if (holder.confirmation) {
            if (raw == 15) { open(player, false); return; }
            if (raw == 11) {
                profile.consentVersion = FilterProfileRepository.CONSENT_VERSION;
                profile.consentedAt = System.currentTimeMillis();
                if (!plugin.profiles().save(player.getUniqueId())) { player.sendMessage("確認結果を保存できないため停止中です。"); return; }
                plugin.change(player, true); open(player, false);
            }
            return;
        }
        if (raw == 53) { Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory()); return; }
        if (raw == 45) {
            if (plugin.requestedEnabled(player.getUniqueId())) { plugin.change(player, false); open(player, false); }
            else enable(player);
            return;
        }
        boolean changed = false;
        if (holder.materials.containsKey(raw)) changed = profile.materials.remove(holder.materials.get(raw));
        else if (holder.suggestions.containsKey(raw)) changed = plugin.profiles().addMaterial(player.getUniqueId(), holder.suggestions.get(raw));
        else if (raw >= holder.inventory.getSize() && event.getClickedInventory() == player.getInventory()) {
            ItemStack specimen = event.getCurrentItem();
            if (!SafeItemClassifier.plain(specimen)) { player.sendMessage("名前・独自データなどがない通常アイテムを選んでください。"); return; }
            if (profile.materials.size() >= 27) { player.sendMessage("登録上限は27種類です。"); return; }
            changed = plugin.profiles().addMaterial(player.getUniqueId(), specimen.getType());
        }
        if (changed) {
            if (!plugin.profiles().save(player.getUniqueId())) player.sendMessage("登録を保存できないため停止中です。");
            open(player, false);
        }
    }
}
