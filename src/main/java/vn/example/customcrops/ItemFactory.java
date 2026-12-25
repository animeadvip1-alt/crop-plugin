package vn.example.customcrops;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Tạo và nhận diện vật phẩm custom. */
public final class ItemFactory {
    private final NamespacedKey key;

    public ItemFactory(CustomCropsPlugin plugin) {
        this.key = new NamespacedKey(plugin, "item");
    }

    /** kind là "seed" hoặc "harvest". */
    public ItemStack create(CropData crop, String kind, int amount) {
        CropData.ItemSpec spec = kind.equals("seed") ? crop.seed() : crop.harvest();
        ItemStack item = new ItemStack(spec.material(), amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(text(spec.name()));
        meta.lore(spec.lore().stream().map(this::text).toList());
        applyModel(meta, spec.itemModel());
        if (spec.customModelData() != null) {
            meta.setCustomModelData(spec.customModelData());
        }
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, crop.id() + ":" + kind);
        item.setItemMeta(meta);
        return item;
    }

    /** Vật phẩm chỉ dùng để hiển thị trong ItemDisplay. */
    public ItemStack model(String itemModel) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        applyModel(meta, itemModel);
        item.setItemMeta(meta);
        return item;
    }

    /** Trả về "cropId:kind", hoặc null nếu không phải đồ của plugin. */
    public String tag(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private void applyModel(ItemMeta meta, String model) {
        if (model != null) {
            meta.setItemModel(NamespacedKey.fromString(model));
        }
    }

    private Component text(String raw) {
        return MiniMessage.miniMessage().deserialize(raw)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
