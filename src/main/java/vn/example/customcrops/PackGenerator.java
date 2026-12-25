package vn.example.customcrops;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.command.CommandSender;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Xuất pack mẫu, kiểm tra file còn thiếu và nén thành zip. */
public final class PackGenerator {
    private final CustomCropsPlugin plugin;
    private final CropManager crops;
    private final File jar;

    public PackGenerator(CustomCropsPlugin plugin, CropManager crops, File jar) {
        this.plugin = plugin;
        this.crops = crops;
        this.jar = jar;
    }

    public void build(CommandSender sender) {
        try {
            Path dir = plugin.getDataFolder().toPath().resolve("resourcepack");
            extract(dir);
            List<String> problems = validate(dir);
            if (!problems.isEmpty()) {
                sender.sendMessage("Pack còn " + problems.size() + " lỗi:");
                problems.stream().limit(15).forEach(p -> sender.sendMessage(" - " + p));
                return;
            }
            Path zip = plugin.getDataFolder().toPath().resolve("CustomCrops-pack.zip");
            zip(dir, zip);
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(zip));
            sender.sendMessage("Đã tạo " + zip);
            sender.sendMessage("SHA-1: " + HexFormat.of().formatHex(hash));
        } catch (IOException | NoSuchAlgorithmException | RuntimeException e) {
            sender.sendMessage("Lỗi tạo pack: " + e.getMessage());
        }
    }

    /** Chép pack mẫu trong jar ra ngoài, không ghi đè file bạn đã sửa. */
    private void extract(Path dir) throws IOException {
        try (JarFile file = new JarFile(jar)) {
            for (JarEntry entry : Collections.list(file.entries())) {
                if (entry.isDirectory() || !entry.getName().startsWith("pack/")) continue;
                Path out = dir.resolve(entry.getName().substring(5)).normalize();
                if (!out.startsWith(dir) || Files.exists(out)) continue;
                Files.createDirectories(out.getParent());
                try (InputStream in = file.getInputStream(entry)) {
                    Files.copy(in, out);
                }
            }
        }
    }

    private List<String> validate(Path dir) throws IOException {
        List<String> problems = new ArrayList<>();
        if (!Files.exists(dir.resolve("pack.mcmeta"))) problems.add("thiếu pack.mcmeta");
        Set<String> models = new LinkedHashSet<>();
        for (CropData c : crops.types()) {
            models.add(c.seed().itemModel());
            models.add(c.harvest().itemModel());
            c.stages().forEach(s -> models.add(s.itemModel()));
        }
        for (String id : models) {
            if (id == null) continue;
            Path definition = asset(dir, id, "items", ".json");
            JsonObject json = read(definition, problems);
            if (json == null) continue;
            JsonElement model = json.has("model") ? json.getAsJsonObject("model").get("model") : null;
            if (model == null || model.getAsString().startsWith("minecraft:")) continue;
            JsonObject modelJson = read(asset(dir, model.getAsString(), "models", ".json"), problems);
            if (modelJson == null || !modelJson.has("textures")) continue;
            for (Map.Entry<String, JsonElement> t : modelJson.getAsJsonObject("textures").entrySet()) {
                String texture = t.getValue().getAsString();
                if (texture.startsWith("#") || texture.startsWith("minecraft:")) continue;
                Path png = asset(dir, texture, "textures", ".png");
                if (!Files.exists(png)) problems.add("thiếu " + dir.relativize(png));
            }
        }
        return problems;
    }

    private Path asset(Path dir, String id, String folder, String extension) {
        String[] parts = id.contains(":") ? id.split(":", 2) : new String[]{"minecraft", id};
        return dir.resolve("assets").resolve(parts[0]).resolve(folder).resolve(parts[1] + extension);
    }

    private JsonObject read(Path file, List<String> problems) throws IOException {
        if (!Files.exists(file)) {
            problems.add("thiếu " + file);
            return null;
        }
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (RuntimeException e) {
            problems.add("JSON lỗi: " + file);
            return null;
        }
    }

    private void zip(Path dir, Path target) throws IOException {
        try (OutputStream out = Files.newOutputStream(target);
             ZipOutputStream zip = new ZipOutputStream(out);
             Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                ZipEntry entry = new ZipEntry(dir.relativize(file).toString().replace('\\', '/'));
                entry.setTime(0); // cùng nội dung thì cùng SHA-1
                zip.putNextEntry(entry);
                Files.copy(file, zip);
                zip.closeEntry();
            }
        }
    }
}
