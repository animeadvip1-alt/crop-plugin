package vn.example.customcrops;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

public final class CropCommand implements TabExecutor {
    private final CustomCropsPlugin plugin;
    private final CropManager crops;
    private final ItemFactory items;
    private final PackGenerator pack;

    public CropCommand(CustomCropsPlugin plugin, CropManager crops, ItemFactory items, PackGenerator pack) {
        this.plugin = plugin;
        this.crops = crops;
        this.items = items;
        this.pack = pack;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        switch (args[0].toLowerCase()) {
            case "reload" -> {
                plugin.reloadAll();
                sender.sendMessage("Đã tải lại: " + crops.types().size() + " loại cây.");
            }
            case "buildpack" -> pack.build(sender);
            case "give" -> give(sender, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sender.sendMessage("/ccrop give <player> <crop_id> <seed|harvest> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        CropData type = crops.type(args[2]);
        String kind = args[3].toLowerCase();
        if (target == null || type == null || !(kind.equals("seed") || kind.equals("harvest"))) {
            sender.sendMessage("Sai người chơi, id cây hoặc loại vật phẩm.");
            return;
        }
        int amount = 1;
        if (args.length > 4) {
            try {
                amount = Integer.parseInt(args[4]);
            } catch (NumberFormatException e) {
                amount = 0;
            }
        }
        if (amount < 1 || amount > 2304) {
            sender.sendMessage("Số lượng phải từ 1 đến 2304.");
            return;
        }
        int left = amount;
        while (left > 0) {
            ItemStack stack = items.create(type, kind, 1);
            int size = Math.min(left, stack.getMaxStackSize());
            stack.setAmount(size);
            left -= size;
            target.getInventory().addItem(stack).values()
                    .forEach(rest -> target.getWorld().dropItemNaturally(target.getLocation(), rest));
        }
        sender.sendMessage("Đã đưa " + amount + " " + kind + " " + type.id() + " cho " + target.getName());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = switch (args.length) {
            case 1 -> List.of("give", "reload", "buildpack");
            case 2 -> args[0].equalsIgnoreCase("give")
                    ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
            case 3 -> args[0].equalsIgnoreCase("give")
                    ? crops.types().stream().map(CropData::id).toList() : List.of();
            case 4 -> args[0].equalsIgnoreCase("give") ? List.of("seed", "harvest") : List.of();
            default -> List.of();
        };
        String typed = args[args.length - 1].toLowerCase();
        return options.stream().filter(o -> o.toLowerCase().startsWith(typed)).toList();
    }
}
