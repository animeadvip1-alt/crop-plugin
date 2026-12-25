# CustomCrops (Paper 1.21.4, Java 21)

## Build và cài
1. `mvn clean package` (cần mạng để tải paper-api).
2. Chép `target/CustomCrops-1.0.0.jar` vào `plugins/`, khởi động server.
3. Trong game: `/ccrop give <tên> ca_chua seed 16`, cuốc đất gần nước rồi chuột phải.
4. Chuột trái để phá. Chuột phải khi chín để thu hoạch và trồng lại.

## Cấu trúc
```
CustomCrops/
├── pom.xml
└── src/main/
    ├── java/vn/example/customcrops/
    │   ├── CustomCropsPlugin.java   (Main)
    │   ├── CropData.java, CropManager.java, ItemFactory.java
    │   └── CropListener.java, CropCommand.java, PackGenerator.java
    └── resources/
        ├── plugin.yml, config.yml, crops.yml
        └── pack/                    (resource pack mẫu)
            ├── pack.mcmeta
            └── assets/customcrops/
                ├── items/           (định nghĩa item_model của 1.21.4)
                ├── models/item/     (hạt giống, quả)
                ├── models/block/    (stage_0..3)
                └── textures/item/, textures/block/   (PNG 16x16)
```

## Cách hiển thị
Ô trồng vẫn là không khí. `ItemDisplay` hiển thị model, `Interaction` nhận cú click.
Cách này không cần chiếm blockstate của tripwire hay note block, và không có va chạm.
Dữ liệu nằm trong PDC của chunk. Cây không lớn khi chunk chưa nạp.

## Resource pack
- Thay PNG trong `plugins/CustomCrops/resourcepack/` (sau lần `/ccrop buildpack` đầu).
- Chạy `/ccrop buildpack` để kiểm tra, tạo `CustomCrops-pack.zip` và in SHA-1.
- Đưa zip lên host có link tải trực tiếp.

Cách 1, qua plugin (`config.yml`): đặt `enabled: true`, `url`, `sha1`, rồi `/ccrop reload`.
Người đang online cần vào lại.

Cách 2, qua `server.properties`:
```
resource-pack=https://ten-mien/CustomCrops-pack.zip
resource-pack-sha1=<sha1>
require-resource-pack=false
```
Chỉ dùng một trong hai cách.

## Thêm cây mới
Sao chép khối `ca_chua` trong `crops.yml`, đổi id và `item-model`.
Mỗi `item-model` `customcrops:ten` cần `items/ten.json`, một model và một PNG.

## Giới hạn
- Bedrock (Geyser): Geyser không tự hiển thị ItemDisplay, nên người chơi Bedrock sẽ không
  thấy cây nếu không có giải pháp bổ sung (ví dụ extension hỗ trợ display entity và
  pack Bedrock riêng). Cần thử trên server của bạn.
- Plugin bảo vệ đất (WorldGuard, claim): chưa tích hợp API riêng. Hãy thử trồng, phá,
  thu hoạch trong vùng được bảo vệ trước khi dùng thật.
- Dispenser, dịch chuyển khối bằng lệnh: cây được kiểm tra lại ở chu kỳ kế tiếp.
- Bone meal không thúc cây.
