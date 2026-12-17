package com.skw.clanes;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class ClanesPlugin extends JavaPlugin {

    private Messages messages;
    private ClanManager manager;
    private ClanMenus menus;
    private Runnable unregisterPapi;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "messages.yml").exists()) {
            saveResource("messages.yml", false);
        }

        this.messages = new Messages(this);
        this.manager = new ClanManager(this, messages);
        this.menus = new ClanMenus(this, manager, messages);

        ClanCommand command = new ClanCommand(this, manager, menus, messages);
        PluginCommand pc = getCommand("clan");
        if (pc != null) {
            pc.setExecutor(command);
            pc.setTabCompleter(command);
        }

        getServer().getPluginManager().registerEvents(new ClanListener(this, manager, menus, messages), this);

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            ClanPlaceholders expansion = new ClanPlaceholders(this, manager);
            expansion.register();
            this.unregisterPapi = () -> {
                expansion.unregister();
            };
            getLogger().info("PlaceholderAPI detectado: variables %clanes_...% registradas.");
        }
        getLogger().info("Clanes activado: " + manager.allClans().size() + " clan(es) cargado(s).");
    }

    @Override
    public void onDisable() {
        if (unregisterPapi != null) unregisterPapi.run();
        if (manager != null) manager.shutdown();
    }

    /** /clan reload */
    public void reloadAll() {
        reloadConfig();
        messages.reload();
        manager.reloadSettings();
    }
}
