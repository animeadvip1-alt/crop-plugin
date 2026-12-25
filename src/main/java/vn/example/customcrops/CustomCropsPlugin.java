package vn.example.customcrops;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

public final class CustomCropsPlugin extends JavaPlugin {
    private CropManager crops;
    private BukkitTask task;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "crops.yml").exists()) saveResource("crops.yml", false);

        ItemFactory items = new ItemFactory(this);
        crops = new CropManager(this, items);
        crops.loadTypes();

        getServer().getPluginManager().registerEvents(new CropListener(this, crops, items), this);
        CropCommand executor = new CropCommand(this, crops, items, new PackGenerator(this, crops, getFile()));
        PluginCommand command = getCommand("ccrop");
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        crops.loadAll();
        startTask();
    }

    @Override
    public void onDisable() {
        if (crops != null) crops.unloadAll();
    }

    public void reloadAll() {
        reloadConfig();
        crops.reload();
        startTask();
    }

    private void startTask() {
        if (task != null) task.cancel();
        int interval = Math.max(1, getConfig().getInt("tick-interval", 20));
        task = getServer().getScheduler().runTaskTimer(this, () -> crops.tick(interval), interval, interval);
    }

    public void sendPack(Player player) {
        if (!getConfig().getBoolean("resource-pack.enabled")) return;
        String url = getConfig().getString("resource-pack.url", "");
        String sha1 = getConfig().getString("resource-pack.sha1", "");
        if (url.isBlank() || !sha1.matches("[0-9a-fA-F]{40}")) {
            getLogger().warning("resource-pack.url hoặc sha1 chưa đúng, không gửi pack.");
            return;
        }
        player.setResourcePack(
                UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)),
                url,
                HexFormat.of().parseHex(sha1),
                MiniMessage.miniMessage().deserialize(getConfig().getString("resource-pack.prompt", "")),
                getConfig().getBoolean("resource-pack.required"));
    }
}
