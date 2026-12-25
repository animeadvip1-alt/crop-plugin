package vn.example.customcrops;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;

public final class CropListener implements Listener {
    private final CustomCropsPlugin plugin;
    private final CropManager crops;
    private final ItemFactory items;

    public CropListener(CustomCropsPlugin plugin, CropManager crops, ItemFactory items) {
        this.plugin = plugin;
        this.crops = crops;
        this.items = items;
    }

    // ---------- Trồng ----------
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlant(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() == null) return;
        ItemStack item = e.getItem();
        String tag = items.tag(item);
        if (tag == null) return;
        // Chặn hành vi vanilla của vật phẩm gốc (trồng lúa, ủ phân...)
        boolean denied = e.useInteractedBlock() == Event.Result.DENY;
        e.setUseItemInHand(Event.Result.DENY);
        if (denied || !tag.endsWith(":seed") || e.getBlockFace() != BlockFace.UP) return;

        CropData type = crops.type(tag.substring(0, tag.indexOf(':')));
        Block soil = e.getClickedBlock();
        if (type == null || soil == null || !type.soils().contains(soil.getType())) return;
        e.setCancelled(true);
        Player player = e.getPlayer();
        if (player.getGameMode() == GameMode.ADVENTURE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (crops.plant(soil.getRelative(BlockFace.UP), type)) {
            if (player.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
            player.swingHand(e.getHand());
        }
    }

    // ---------- Thu hoạch / phá ----------
    @EventHandler(ignoreCancelled = true)
    public void onUse(PlayerInteractEntityEvent e) {
        CropManager.Pos pos = crops.byHitbox(e.getRightClicked().getUniqueId());
        if (pos == null) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND && e.getPlayer().getGameMode() != GameMode.SPECTATOR
                && crops.harvest(pos)) {
            e.getPlayer().swingMainHand();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        CropManager.Pos pos = crops.byHitbox(e.getAttacked().getUniqueId());
        if (pos == null) return;
        e.setCancelled(true);
        GameMode mode = e.getPlayer().getGameMode();
        if (mode == GameMode.ADVENTURE || mode == GameMode.SPECTATOR) return;
        crops.destroy(pos, mode != GameMode.CREATIVE);
    }

    // ---------- Đất ----------
    /** Farmland khô không có cây vanilla phía trên sẽ hoá đất, nên phải chặn. */
    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        if (e.getBlock().getType() == Material.FARMLAND
                && crops.has(e.getBlock().getRelative(BlockFace.UP))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        destroyAt(e.getBlock().getRelative(BlockFace.UP));
    }

    // ---------- Nước, khối, piston ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        destroyAt(e.getToBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        destroyAt(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        destroyAt(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        destroyAt(e.getBlock().getRelative(e.getDirection()));
        moved(e.getBlocks(), e.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent e) {
        moved(e.getBlocks(), e.getDirection());
    }

    private void moved(List<Block> blocks, BlockFace direction) {
        for (Block b : blocks) destroyAt(b.getRelative(direction));
    }

    private void destroyAt(Block block) {
        if (crops.has(block)) {
            crops.destroy(new CropManager.Pos(block.getWorld().getUID(),
                    block.getX(), block.getY(), block.getZ()), true);
        }
    }

    // ---------- Không cho dùng đồ custom làm nguyên liệu vanilla ----------
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (items.tag(item) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    // ---------- Chunk ----------
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        // Đợi 1 tick để tránh spawn entity ngay trong lúc chunk đang nạp
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (e.getChunk().isLoaded()) crops.load(e.getChunk());
        });
    }

    @EventHandler
    public void onUnload(ChunkUnloadEvent e) {
        crops.unload(e.getChunk());
    }

    // ---------- Resource pack ----------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.sendPack(e.getPlayer());
    }
}
