package net.domcraft.domitemfilter;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.java.JavaPlugin;
import net.domcraft.domsettings.api.*;

public final class DomItemFilter extends JavaPlugin implements Listener {
    private DomSettingsApi settings;
    private FilterProfileRepository profiles;
    private PickupProtectionGate gate;
    private DropProvenanceTracker origins;
    private FilterMenu menu;
    private String settingKey;
    public boolean configured() {
        String serverId = getConfig().getString("server-id", "");
        return serverId.matches("[a-z0-9_-]{1,30}") && !serverId.equals("unconfigured");
    }
    @Override public void onEnable() {
        saveDefaultConfig();
        profiles = new FilterProfileRepository(getDataFolder().toPath().resolve("profiles"));
        gate = new PickupProtectionGate(this); origins = new DropProvenanceTracker(this); menu = new FilterMenu(this);
        settings = Bukkit.getServicesManager().load(DomSettingsApi.class);
        if (settings == null) { getLogger().severe("domsettings API unavailable; filter disabled."); Bukkit.getPluginManager().disablePlugin(this); return; }
        String serverId = configured() ? getConfig().getString("server-id") : "unconfigured";
        settingKey = "domitemfilter:" + serverId + ":enabled";
        try {
            settings.register(SettingDefinition.builder(settingKey).owner(getName()).displayName("不要品の自動廃棄")
                .description("このサーバーの設定", "初回は /filter で廃棄の確認が必要です。")
                .category(SettingCategory.OTHER).defaultValue(false)
                .booleanGuard((uuid, on) -> !on ? null : !configured() ? "サーバー設定が未確定のため停止中です。"
                    : !Bukkit.isPrimaryThread() ? "ゲーム内の画面から設定してください。"
                    : !settings.isStorageHealthy() || !settings.isCached(uuid) ? "設定の保存状態を確認中です。"
                    : !profiles.get(uuid).consented() ? "初回は /filter で廃棄の確認が必要です。"
                    : !gate.ready() ? "安全条件を確認中のため停止中です。" : null).build());
        } catch (LinkageError | RuntimeException e) {
            getLogger().severe("Verified domsettings guard API required; filter disabled."); Bukkit.getPluginManager().disablePlugin(this); return;
        }
        var pm = Bukkit.getPluginManager();
        pm.registerEvents(this, this); pm.registerEvents(origins, this); pm.registerEvents(menu, this);
        pm.registerEvents(new PickupFilterListener(this), this);
        getCommand("filter").setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof org.bukkit.entity.Player player)) { sender.sendMessage("ゲーム内で使ってください。"); return true; }
            if (args.length == 1 && args[0].equalsIgnoreCase("off")) { change(player, false); return true; }
            if (args.length == 1 && args[0].equalsIgnoreCase("on")) { menu.enable(player); return true; }
            menu.open(player, false); return true;
        });
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try { getLogger().info("Runtime handler fingerprint (requires independent verification): " + gate.fingerprint()); }
            catch (Exception e) { getLogger().warning("Handler fingerprint unavailable; deletion remains stopped."); }
        }, 1L);
        Bukkit.getScheduler().runTaskTimer(this, origins::prune, 1200L, 1200L);
    }
    public boolean enabled(UUID uuid) {
        try { return configured() && settings != null && settings.isStorageHealthy() && settings.isCached(uuid) && profiles.get(uuid).consented()
                && settings.getOrDefault(uuid, settingKey, false); }
        catch (LinkageError | RuntimeException e) { return false; }
    }
    public boolean requestedEnabled(UUID uuid) {
        try { return settings != null && settings.getRequestedBoolean(uuid, settingKey); }
        catch (LinkageError | RuntimeException e) { return false; }
    }
    public void change(org.bukkit.entity.Player player, boolean on) {
        try { settings.set(player.getUniqueId(), settingKey, on); player.sendMessage("不要品の自動廃棄を " + (on ? "ON" : "OFF") + " にしました。"); }
        catch (LinkageError | RuntimeException e) { player.sendMessage(e.getMessage() == null ? "設定を変更できません。" : e.getMessage()); }
    }
    @EventHandler public void quit(PlayerQuitEvent event) { profiles.forget(event.getPlayer().getUniqueId()); }
    @EventHandler public void pluginChange(PluginDisableEvent event) { if (gate != null) gate.stop(); if (origins != null) origins.clear(); }
    @EventHandler public void pluginChange(PluginEnableEvent event) { if (event.getPlugin() != this && gate != null && gate.isVerified()) { gate.stop(); origins.clear(); } }
    @Override public void onDisable() {
        if (origins != null) origins.clear();
        if (settings != null && settingKey != null) try { settings.unregister(settingKey); } catch (LinkageError | RuntimeException ignored) {}
    }
    public FilterProfileRepository profiles() { return profiles; }
    public PickupProtectionGate gate() { return gate; }
    public DropProvenanceTracker origins() { return origins; }
}
