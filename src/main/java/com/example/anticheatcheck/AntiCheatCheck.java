package com.example.anticheatcheck;

import org.bukkit.plugin.java.JavaPlugin;

public final class AntiCheatCheck extends JavaPlugin {

    private CheckManager checkManager;

    @Override
    public void onEnable() {
        this.checkManager = new CheckManager(this);
        getCommand("check").setExecutor(checkManager);
        getCommand("uncheck").setExecutor(checkManager);
        getCommand("checkstop").setExecutor(checkManager);
        getLogger().info("AntiCheatCheck включён.");
    }

    @Override
    public void onDisable() {
        if (checkManager != null) {
            checkManager.cleanupAll();
        }
        getLogger().info("AntiCheatCheck выключен.");
    }

    public CheckManager getCheckManager() {
        return checkManager;
    }
}
