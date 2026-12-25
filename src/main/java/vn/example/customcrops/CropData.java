package vn.example.customcrops;

import org.bukkit.Material;

import java.util.List;
import java.util.Set;

/** Định nghĩa một loại cây, đọc từ crops.yml. */
public record CropData(
        String id,
        ItemSpec seed,
        ItemSpec harvest,
        List<Stage> stages,
        int growthSeconds,
        double growthChance,
        Set<Material> soils,
        boolean requireWater,
        int minLight,
        List<Drop> drops,
        int replantStage) {

    public record ItemSpec(Material material, String name, List<String> lore,
                           String itemModel, Integer customModelData) {}

    public record Stage(String itemModel, float height) {}

    public record Drop(String item, double chance, int min, int max) {}

    public int maxStage() {
        return stages.size() - 1;
    }
}
