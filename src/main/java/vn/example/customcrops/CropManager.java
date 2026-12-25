package vn.example.customcrops;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Quản lý cây. Dữ liệu lưu trong PDC của Chunk (key c_x_y_z, giá trị "id;stage;age").
 * ItemDisplay và Interaction không được lưu xuống đĩa (persistent = false),
 * chúng được tạo lại mỗi lần chunk nạp nên không bao giờ bị nhân đôi.
 */
public final class CropManager {

    public record Pos(UUID world, int x, int y, int z) {
        static Pos of(Block b) {
            return new Pos(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
        }
    }

    private record ChunkRef(UUID world, int x, int z) {
        static ChunkRef of(Chunk c) {
            return new ChunkRef(c.getWorld().getUID(), c.getX(), c.getZ());
        }
    }

    private static final class Planted {
        final String id;
        int stage;
        int age; // số tick đã tích luỹ
        ItemDisplay display;
        Interaction hitbox;

        Planted(String id, int stage, int age) {
            this.id = id;
            this.stage = stage;
            this.age = age;
        }
    }

    private final CustomCropsPlugin plugin;
    private final ItemFactory items;
    private final Map<String, CropData> types = new LinkedHashMap<>();
    private final Map<ChunkRef, Map<Pos, Planted>> chunks = new HashMap<>();
    private final Map<UUID, Pos> hitboxes = new HashMap<>();

    public CropManager(CustomCropsPlugin plugin, ItemFactory items) {
        this.plugin = plugin;
        this.items = items;
    }

    // ---------- Cấu hình ----------

    public void loadTypes() {
        types.clear();
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(
                new File(plugin.getDataFolder(), "crops.yml"));
        ConfigurationSection root = yml.getConfigurationSection("crops");
        if (root == null) {
            plugin.getLogger().warning("crops.yml không có mục 'crops' hoặc bị lỗi cú pháp.");
            return;
        }
        for (String id : root.getKeys(false)) {
            try {
                types.put(id, parse(id, root.getConfigurationSection(id)));
            } catch (Exception e) {
                plugin.getLogger().warning("Bỏ qua cây '" + id + "': " + e.getMessage());
            }
        }
        plugin.getLogger().info("Đã nạp " + types.size() + " loại cây.");
    }

    private CropData parse(String id, ConfigurationSection s) {
        if (!id.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("id chỉ gồm a-z, 0-9, _");
        }
        List<CropData.Stage> stages = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("stages")) {
            Object height = m.get("height");
            stages.add(new CropData.Stage(String.valueOf(m.get("item-model")),
                    height instanceof Number n ? n.floatValue() : 0.8f));
        }
        if (stages.isEmpty()) throw new IllegalArgumentException("thiếu stages");

        List<CropData.Drop> drops = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("drops")) {
            String item = String.valueOf(m.get("item"));
            if (!item.equals("seed") && !item.equals("harvest") && Material.matchMaterial(item) == null) {
                throw new IllegalArgumentException("drop không hợp lệ: " + item);
            }
            int min = Math.max(0, number(m, "min", 1));
            drops.add(new CropData.Drop(item, number(m, "chance", 100), min,
                    Math.max(min, number(m, "max", min))));
        }

        Set<Material> soils = EnumSet.noneOf(Material.class);
        for (String name : s.getStringList("soil-requirements.blocks")) {
            Material mat = Material.matchMaterial(name);
            if (mat == null) throw new IllegalArgumentException("đất không hợp lệ: " + name);
            soils.add(mat);
        }
        if (soils.isEmpty()) soils.add(Material.FARMLAND);

        return new CropData(id,
                spec(s.getConfigurationSection("seed-item")),
                spec(s.getConfigurationSection("harvest-item")),
                stages,
                Math.max(1, s.getInt("growth-time", 60)),
                s.getDouble("growth-chance", 1.0),
                soils,
                s.getBoolean("soil-requirements.require-water", false),
                s.getInt("soil-requirements.min-light", 0),
                drops,
                Math.min(s.getInt("replant-stage", -1), stages.size() - 2));
    }

    private static int number(Map<?, ?> map, String key, int def) {
        return map.get(key) instanceof Number n ? n.intValue() : def;
    }

    private CropData.ItemSpec spec(ConfigurationSection s) {
        if (s == null) throw new IllegalArgumentException("thiếu seed-item hoặc harvest-item");
        Material mat = Material.matchMaterial(s.getString("material", ""));
        if (mat == null) throw new IllegalArgumentException("material không hợp lệ");
        String model = s.getString("item-model");
        if (model != null && NamespacedKey.fromString(model) == null) {
            throw new IllegalArgumentException("item-model không hợp lệ: " + model);
        }
        return new CropData.ItemSpec(mat, s.getString("name", mat.name()), s.getStringList("lore"),
                model, s.contains("custom-model-data") ? s.getInt("custom-model-data") : null);
    }

    public CropData type(String id) {
        return types.get(id);
    }

    public Collection<CropData> types() {
        return types.values();
    }

    // ---------- Nạp / lưu theo chunk ----------

    public void loadAll() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                if (chunk.isEntitiesLoaded()) load(chunk);
            }
        }
    }

    public Map<?, ?> load(Chunk chunk) {
        ChunkRef ref = ChunkRef.of(chunk);
        Map<Pos, Planted> existing = chunks.get(ref);
        if (existing != null) return existing;

        Map<Pos, Planted> map = new HashMap<>();
        chunks.put(ref, map);
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        for (NamespacedKey key : pdc.getKeys()) {
            if (!key.getNamespace().equals(plugin.getName().toLowerCase(Locale.ROOT))
                    || !key.getKey().startsWith("c_")) continue;
            try {
                String[] p = key.getKey().split("_");
                String[] v = pdc.get(key, PersistentDataType.STRING).split(";");
                Pos pos = new Pos(ref.world(), Integer.parseInt(p[1]),
                        Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                Planted planted = new Planted(v[0], Integer.parseInt(v[1]), Integer.parseInt(v[2]));
                map.put(pos, planted);
                spawn(pos, planted);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Dữ liệu cây lỗi tại " + key.getKey() + ": " + e.getMessage());
            }
        }
        return map;
    }

    public void unload(Chunk chunk) {
        Map<Pos, Planted> map = chunks.remove(ChunkRef.of(chunk));
        if (map == null) return;
        map.forEach((pos, planted) -> {
            save(chunk, pos, planted);
            despawn(planted);
        });
    }

    public void unloadAll() {
        for (ChunkRef ref : List.copyOf(chunks.keySet())) {
            World world = Bukkit.getWorld(ref.world());
            if (world != null) unload(world.getChunkAt(ref.x(), ref.z()));
        }
    }

    private NamespacedKey key(Pos p) {
        return new NamespacedKey(plugin, "c_" + p.x() + "_" + p.y() + "_" + p.z());
    }

    private void save(Chunk chunk, Pos pos, Planted c) {
        chunk.getPersistentDataContainer().set(key(pos), PersistentDataType.STRING,
                c.id + ";" + c.stage + ";" + c.age);
    }

    // ---------- Hiển thị ----------

    private void spawn(Pos pos, Planted c) {
        CropData type = types.get(c.id);
        World world = Bukkit.getWorld(pos.world());
        if (type == null || world == null) return; // giữ dữ liệu, chỉ không hiển thị
        CropData.Stage stage = type.stages().get(Math.min(c.stage, type.maxStage()));

        c.display = world.spawn(new Location(world, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5),
                ItemDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setItemStack(items.model(stage.itemModel()));
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setBillboard(Display.Billboard.FIXED);
                });
        // Mặt trên farmland thấp hơn một block đầy 1/16
        c.hitbox = world.spawn(new Location(world, pos.x() + 0.5, pos.y() - 0.0625, pos.z() + 0.5),
                Interaction.class, i -> {
                    i.setPersistent(false);
                    i.setInteractionWidth(0.8f);
                    i.setInteractionHeight(stage.height());
                    i.setResponsive(true);
                });
        hitboxes.put(c.hitbox.getUniqueId(), pos);
    }

    private void despawn(Planted c) {
        if (c.display != null) c.display.remove();
        if (c.hitbox != null) {
            hitboxes.remove(c.hitbox.getUniqueId());
            c.hitbox.remove();
        }
        c.display = null;
        c.hitbox = null;
    }

    private void refresh(Pos pos, Planted c) {
        despawn(c);
        spawn(pos, c);
    }

    // ---------- Gameplay ----------

    public Pos byHitbox(UUID entity) {
        return hitboxes.get(entity);
    }

    private Planted get(Pos pos) {
        Map<Pos, Planted> map = chunks.get(new ChunkRef(pos.world(), pos.x() >> 4, pos.z() >> 4));
        return map == null ? null : map.get(pos);
    }

    public boolean has(Block block) {
        return get(Pos.of(block)) != null;
    }

    public Block block(Pos pos) {
        return Bukkit.getWorld(pos.world()).getBlockAt(pos.x(), pos.y(), pos.z());
    }

    public boolean soilOk(CropData type, Block soil) {
        if (!type.soils().contains(soil.getType())) return false;
        return !type.requireWater()
                || !(soil.getBlockData() instanceof Farmland f)
                || f.getMoisture() > 0;
    }

    @SuppressWarnings("unchecked")
    public boolean plant(Block block, CropData type) {
        Map<Pos, Planted> map = (Map<Pos, Planted>) load(block.getChunk());
        Pos pos = Pos.of(block);
        if (!block.getType().isAir() || map.containsKey(pos)
                || !soilOk(type, block.getRelative(0, -1, 0))) return false;
        Planted c = new Planted(type.id(), 0, 0);
        map.put(pos, c);
        save(block.getChunk(), pos, c);
        spawn(pos, c);
        return true;
    }

    /** Phá cây. dropItems = false dùng cho chế độ Creative. */
    public void destroy(Pos pos, boolean dropItems) {
        Planted c = get(pos);
        if (c == null) return;
        Block block = block(pos);
        CropData type = types.get(c.id);
        chunks.get(new ChunkRef(pos.world(), pos.x() >> 4, pos.z() >> 4)).remove(pos);
        block.getChunk().getPersistentDataContainer().remove(key(pos));
        despawn(c);
        if (!dropItems || type == null) return;
        if (c.stage >= type.maxStage()) {
            drop(block, type);
        } else {
            dropAt(block, items.create(type, "seed", 1));
        }
    }

    /** Thu hoạch bằng chuột phải, cây quay về replant-stage. */
    public boolean harvest(Pos pos) {
        Planted c = get(pos);
        if (c == null) return false;
        CropData type = types.get(c.id);
        if (type == null || type.replantStage() < 0 || c.stage < type.maxStage()) return false;
        Block block = block(pos);
        drop(block, type);
        c.stage = type.replantStage();
        c.age = 0;
        save(block.getChunk(), pos, c);
        refresh(pos, c);
        return true;
    }

    private void drop(Block block, CropData type) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (CropData.Drop d : type.drops()) {
            if (random.nextDouble(100) >= d.chance()) continue;
            int amount = random.nextInt(d.min(), d.max() + 1);
            if (amount <= 0) continue;
            ItemStack item = d.item().equals("seed") || d.item().equals("harvest")
                    ? items.create(type, d.item(), amount)
                    : new ItemStack(Material.matchMaterial(d.item()), amount);
            dropAt(block, item);
        }
    }

    private void dropAt(Block block, ItemStack item) {
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.2, 0.5), item);
    }

    /** Gọi định kỳ: kiểm tra đất, vị trí và cho cây lớn. */
    public void tick(int interval) {
        for (Map.Entry<ChunkRef, Map<Pos, Planted>> entry : List.copyOf(chunks.entrySet())) {
            for (Map.Entry<Pos, Planted> e : List.copyOf(entry.getValue().entrySet())) {
                Pos pos = e.getKey();
                Planted c = e.getValue();
                CropData type = types.get(c.id);
                if (type == null) continue;
                Block block = block(pos);
                Block soil = block.getRelative(0, -1, 0);
                // Bị khối khác chiếm chỗ hoặc mất đất
                if (!block.getType().isAir() || !type.soils().contains(soil.getType())) {
                    destroy(pos, true);
                    continue;
                }
                // Entity bị xoá bởi lệnh /kill hoặc plugin dọn entity
                if (c.display == null || !c.display.isValid()
                        || c.hitbox == null || !c.hitbox.isValid()) {
                    refresh(pos, c);
                }
                if (c.stage >= type.maxStage() || !soilOk(type, soil)
                        || block.getLightLevel() < type.minLight()) continue;
                c.age += interval;
                if (c.age >= type.growthSeconds() * 20) {
                    c.age = 0;
                    if (ThreadLocalRandom.current().nextDouble() < type.growthChance()) {
                        c.stage++;
                        refresh(pos, c);
                    }
                    save(block.getChunk(), pos, c);
                }
            }
        }
    }

    /** Tải lại cấu hình và dựng lại toàn bộ hiển thị. */
    public void reload() {
        unloadAll();
        loadTypes();
        loadAll();
    }
}
