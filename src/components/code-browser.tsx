import { useMemo, useState } from "react";
import { SOURCE_CODE } from "../source-code";
import { Reveal, SectionHead } from "./ui";

const OPEN_DEFAULT = "FarmingLib/src/main/java/com/farminglib/leaderboard/LeaderboardEngine.java";

/** Change history. Each entry opens the actual vendored file. */
const FIXES: { title: string; body: string; file: string }[] = [
  {
    title: "Pet items: withdraw, trade, deposit",
    body: "Shift + left-click in /petinv withdraws an unlocked, un-equipped pet as a skin head. Shift + right-click now locks it. The head carries a random receipt UUID, not a pet definition trusted from its lore. The receipt and storage ownership are saved together in pets.json; right-clicking the head consumes that receipt exactly once and restores the same pet, even for a new owner. A full bag or full 50-pet storage leaves ownership unchanged. Pending deliveries recover on login or /petinv.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/PetTransferBook.java",
  },
  {
    title: "Rebirth costs grow with every rebirth",
    body: "Level 100 remains required. The first rebirth needs 5,000 Farm Coins and 50,000 money; the second 10,000 / 100,000; the third 15,000 / 150,000. Requirements use the player's completed rebirth count in the GUI, validation and PAPI. Configure the base prices and rebirth.requirement-growth. Previous currency and multiplier resets are unchanged.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/ProgressionManager.java",
  },
  {
    title: "Slower leveling, with safe config migration",
    body: "Balance v2 changes ordinary harvest XP from 10 to 5, the XP curve from 100 / 0.12 to 250 / 0.18, and caps rarity XP at twice the base instead of five times. Level 100 takes 247,750 XP, or 49,550 ordinary harvests before skills: about 7.1 times the old count. Existing levels are kept. Old stock config values migrate once after a backup; custom settings are preserved.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/ProgressionConfig.java",
  },
  {
    title: "Top không bao giờ chuyển",
    body: "categoryCursor được khai báo nhưng chưa từng được đọc, còn updateContent() chỉ lặp lại board.category cũ — nên chain animation quay hoài một hạng mục. Giờ advanceCategory() bước tiếp ở mỗi lần cycle tự restart.",
    file: OPEN_DEFAULT,
  },
  {
    title: "Heartbeat chết",
    body: "lastCycleStartMs được ghi nhưng không bao giờ được kiểm tra, còn respawnMissing() là no-op: một chunk/world unload là mọi step đã lên lịch biến mất và bảng đóng băng vĩnh viễn. Sweep giờ re-arm bảng còn sống (1 lần / 5 giây) và rebuild bảng đã chết (1 lần / 1 giây) — không bao giờ spawn hay force-load.",
    file: "FarmingLib/src/main/java/com/farminglib/leaderboard/LeaderboardEngine.java",
  },
  {
    title: "/killall & /kill @e không còn xoá bảng",
    body: "markExternallyKilled() từng gọi engine.retire() — gỡ bảng khỏi live ngay khi entity chết — và sweep thì bỏ qua mọi thứ đã đăng ký, nên bảng mất vĩnh viễn. Giờ kill chỉ ghi nhận để /farmmem, còn sweep tự nhận ra entity chết và dựng lại từ placement trong ≤1 giây. Chỉ /farmlb remove xoá được bảng.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/LeaderboardManager.java",
  },
  {
    title: "Đổi world rồi quay lại — bảng không còn chồng chéo",
    body: "Gốc rễ có 3 lớp: entity bảng là persistent nên bị lưu vào chunk; LeaderboardEntityListener (vốn để dọn bản cũ) chưa từng được đăng ký; và isChunkLoaded() báo true TRƯỚC khi entity đọc xong, nên sweep dựng bảng mới đúng lúc bản cũ load lên. Giờ: entity không persistent, mỗi entity mang dấu (board id + instance), bảng chỉ dựng sau Chunk.isEntitiesLoaded(), EntitiesLoadEvent dọn mọi bản không thuộc instance hiện tại, và cứ 10 giây quét lại các chunk của bảng.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/LeaderboardEntityListener.java",
  },
  {
    title: "Autopickup: túi đầy thì bỏ, không rơi, không lag",
    body: "give() từng dropItem() cho MỌI phần dư — giữ chuột farm trên túi đầy là mỗi lần thu hoạch đẻ thêm một đống item entity. Giờ nó đo chỗ trống trước (một lượt qua 36 slot), chỉ nhét phần vừa, phần dư bị huỷ: không vào túi, không rơi. Cây vẫn reset, XP và coin vẫn được trả; actionbar báo đã huỷ bao nhiêu. settings.drop-overflow: true để quay lại cách cũ (tối đa 8 stack).",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/HarvestService.java",
  },
  {
    title: "Rớt FPS khi đứng gần",
    body: "Mỗi lần ghi text_opacity khiến client dựng lại mesh chữ của display đó. Đã thêm forceAlpha/sendAlpha bỏ qua giá trị không đổi, hạ fade-step-ticks xuống 2 cho fade mượt, và gom mọi dòng — title, 8 ranking, your rank, nameplate — về chung display.shadowed để tất cả cùng có glyph shadow.",
    file: "FarmingSim/src/resources/leaderboard.yml",
  },
  {
    title: "Bảng không vẽ lại khi dữ liệu đổi",
    body: "Bảng chỉ vẽ lại vào đầu mỗi vòng animation (~10 giây) trong khi dữ liệu refresh theo lịch riêng, nên top luôn trễ một nhịp — và start() còn để trống 10 giây đầu. Giờ refreshRankings đẩy thẳng nội dung vào bảng sau mỗi lần nạp, start() nạp dữ liệu trước khi dựng bảng, còn hái lúa / bán hàng / đào mỏ / giết-chết đều báo ngay qua contentChanged().",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/LeaderboardManager.java",
  },
  {
    title: "Một top lỗi làm đóng băng cả 6 top",
    body: "refreshRankings() chạy vòng for qua sáu loại top mà không try/catch riêng: một giá trị PlaceholderAPI không parse được hoặc cú trục Vault là exception bay ra ngoài và giết luôn task repeating — mọi top đứng im vĩnh viễn. Giờ mỗi top được bọc riêng (lỗi thì giữ bảng cũ) và cả vòng lặp có try/catch, nên năm top còn lại vẫn quay.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/LeaderboardManager.java",
  },
  {
    title: "Dòng Your Rank in ra chữ <value>",
    body: "Template mặc định trong code dùng <value> nhưng chỉ truyền self_value vào MiniMessage — máy chủ có leaderboard.yml cũ là dòng cá nhân hiển thị nguyên văn “<value>”. Đã truyền cả hai tên và đồng bộ default với file config, kèm setText() chỉ ghi khi nội dung thật sự đổi để không rebuild mesh chữ thừa.",
    file: "FarmingLib/src/main/java/com/farminglib/leaderboard/LeaderboardEngine.java",
  },
  {
    title: "Thanh đói tụt nhanh khi farm",
    body: "Bountiful Harvest tính exhaustion MỖI lần thu hoạch (0.1/level), mà một thửa ruộng lớn cho phép thu hoạch vài lần mỗi giây — “1/8 điểm” trong comment hoá ra là cả thanh đói trong vài chục giây. Đã đổi sang ngân sách theo phút: tối đa bountiful-exhaustion-max-per-minute (mặc định 2.0 = 1 điểm mỗi 2 phút), 0 để tắt. Test mô phỏng 4 lần thu hoạch liên tiếp trong 1 giây.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/HarvestService.java",
  },
  {
    title: "Playtime và mined đứng im",
    body: "Bảng chỉ vẽ lại khi host đẩy — mà playtime đổi mỗi giây và push thì hay bị throttle hoặc bỏ lỡ, nên top đó đóng băng vô hạn. Thêm duty 1c: chính bảng tự đọc lại source mỗi content.auto-refresh-ticks (mặc định 100 tick = 5 s), và hạ data.refresh-seconds từ 10 xuống 5. setText() bỏ qua dòng không đổi nên bảng im lặng gần như không tốn gì.",
    file: "FarmingLib/src/main/java/com/farminglib/leaderboard/LeaderboardEngine.java",
  },
  {
    title: "Level, multiplier và rebirth",
    body: "Progression.java là toán thuần (không Bukkit) nên test được: level 100 = ×11.0, mỗi rebirth +2.0 vĩnh viễn, XP cong 100 → 1.288 mỗi level (tổng 69.400). ProgressionManager áp multiplier lên lượng hoa màu (cả hai đường thu hoạch) và số coin rơi; applyRebirth() reset level/XP/farmcoin/multiplier không vĩnh viễn nhưng giữ phần vĩnh viễn. Mọi thứ nối qua %farmingsim_multiplier% (gộp hai nửa), /rebirth, thẻ giấy và 5 lệnh admin.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/ProgressionManager.java",
  },
  {
    title: "10 skills và 5 hiệu ứng thời tiết",
    body: "Năm skill mới mỗi cái đều có hook thật: Quick Learner (XP), Iron Stomach (đói), Market Savvy (giá bán), Storm Chaser (sản lượng theo thời tiết), Compound Interest (% trên multiplier). Thời tiết thêm snow / lava / natural: mỗi front có tier mutation độc quyền, hạt trên trời quanh người chơi (SNOWFLAKE, FALLING_LAVA, CHERRY_LEAVES — đã kiểm chứng tồn tại trong Paper API) và Natural bật mưa thật rồi chỉ tắt đúng cơn mưa nó bật.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/WeatherManager.java",
  },
  {
    title: "Hệ thống pet",
    body: "Pet là ItemDisplay đội đầu có skin, ngồi trên người chủ như hành khách — nên đi theo miễn phí, không teleport, không tốn gói tin di chuyển. Mỗi entity không persistent và mang marker (bài học từ leaderboard). 8 pet / 2 crate / 3 line; toàn bộ luật (tỉ lệ 76/20/4, pity, ghép 1–5 con, giá bán, giới hạn 3 ô và 50 con) nằm trong PetRules.java thuần Java nên test được; mô phỏng 300.000 lần bốc cho thấy bán lại chỉ được ~50% giá mở nên không thể thành máy in tiền.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetManager.java",
  },
  {
    title: "Cutscene bốc pet khoá camera",
    body: "Trả tiền và cấp pet NGAY lúc bắt đầu — mất kết nối giữa chừng không mất gì. Rồi người chơi vào spectator và nhìn qua một armor stand ẩn đứng đúng chỗ mắt họ, nên chuột không xoay được view; dải đầu pet trượt qua màn hình rồi giảm tốc bậc 4 và dừng khựng ở giữa. Mọi entity ẩn với người khác; game mode gốc được ghi vào chính người chơi nên crash giữa chừng cũng được sửa ở lần đăng nhập sau.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetRollManager.java",
  },
  {
    title: "Armor stand cạnh bảng vẫn lấy được đồ — đồ rơi ra khi nó chết",
    body: "Lỗ hổng do chính mình để lại: onDamage cho DamageCause.KILL đi qua để /kill @e vẫn chạy bảng. Nhưng khi một armor stand chết, Paper bắn EntityDeathEvent và đồ nó mặc / cầm bị chuyển vào danh sách drops rồi rơi ra đất (cơ chế này nằm trong issue PaperMC #12286) — nên mỗi lần /kill @e hay /killall, áo giáp, cuốc và đầu của NPC văng ra cho người chơi nhặt. Giờ có bốn tầng: (1) huỷ mọi tương tác; (2) huỷ MỌI loại sát thương kể cả KILL — test bắn cả 33 loại vào listener thật; (3) nếu nó vẫn chết (void, plugin khác) thì xoá drops và exp; (4) lá chắn ItemSpawnEvent: gear của NPC xuất hiện trong 2 giây, 3,5 block quanh chỗ nó vừa bị đánh thì bị huỷ. Bảng vẫn dựng lại sau /kill vì các display của nó chết. Nhận diện stand bằng cả stamp lẫn sổ của engine, nên thiếu stamp cũng không hở. Mình không tái hiện được lỗi trong game — đây là nguyên nhân khớp nhất với những gì bạn mô tả.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/LeaderboardEntityListener.java",
  },
  {
    title: "Mặt pet trong animation crate quay lưng",
    body: "Đầu reel là billboard: client xoay display sao cho trục +Z cục bộ hướng về người xem, còn mặt của một cái đầu nằm ở phía đối diện (-Z) — nên người chơi thấy gáy. Giờ mỗi đầu được xoay thêm 180° quanh trục đứng trong left rotation của transformation (không phải yaw của entity, để nằm trong phần client vốn nội suy): mặt từ z = -1,00 sang z = +1,00 trong test JOML. Chỉnh bằng pets.roll.face-yaw (0 nếu client của bạn vẽ ngược lại). Đây là suy luận từ mô tả của bạn nên cần xác nhận trong game.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetRollManager.java",
  },
  {
    title: "GUI pet: ít kính, cân đối, hiện đại",
    body: "Cũ: viền lime/xám xen kẽ phủ mọi ô — 20 kính ở crate, 15 ở /petinv, 26 ở /petmachine (61 tổng, đếm từ chính code cũ dựng lại). Mới: sơ đồ nằm trong PetGuiLayout.java, mọi số slot lấy từ đó — crate còn 6 (bốn góc + hai “ngoặc” màu), /petinv 0, /petmachine 2: tổng 8. Mỗi hàng đối xứng trái-phải; viền để trống thay vì lấp; ô worn rỗng là thuốc nhuộm xám chứ không phải kính. Hai ngoặc cạnh nút chính đổi màu theo trạng thái (lime sẵn sàng, cam thiếu coin, đỏ bị khoá / kho đầy, xám chưa chọn) và hover nói lý do; bấm ngoặc cũng như bấm nút. /petinv: 27 con mỗi trang (50 con = 2 trang), phân trang ở giữa; tooltip pet gom rarity + line thành một dòng.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/PetGuiLayout.java",
  },
  {
    title: "Pet đi theo mượt hơn",
    body: "Gốc rễ: mỗi 4 tick mình gọi setRotation — yaw của entity KHÔNG được client nội suy nên pet nhảy cứng 5 lần/giây — và việc ghi bob (32 tick) còn ghi đè lên. Giờ entity luôn quay 0; cả vị trí lẫn hướng đầu nằm trong transformation, thứ client trượt mượt giữa các keyframe. Khi bạn xoay cứ 2 tick gửi 1 keyframe, client trượt 3 tick; đứng yên thì không gửi gì ngoài bob. Có một cái bẫy: yaw thô nhảy từ 170° sang -170° nên hai keyframe lệch 340° — client có thể quay ngược nguyên vòng — vì vậy mình cộng dồn yaw thành một số liên tục (PetFollow.unwrap). Mô hình client: bước nhảy lớn nhất mỗi khung hình giảm từ 12° xuống 1,2°.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetManager.java",
  },
  {
    title: "Pet ở sau lưng, không che tầm nhìn",
    body: "Con pet thứ ba từng đặt +0,2 TRÊN đỉnh đầu: đáy của nó ở 1,76 trong khi mắt ở 1,62 — tức nằm ngay trên camera. Giờ cả ba đều ở phía sau và thấp hơn mắt: một con thì sau vai, hai con thì sau-trái và sau-phải, ba con thì thêm một con ở giữa, xa hơn và thấp hơn. Test: với 1, 2, 3 pet và mọi hướng nhìn, pet đều ở sau lưng; đỉnh mỗi pet nằm dưới mắt cả lúc đứng lẫn lúc cúi (biên hẹp nhất 0,06 block); ba con cách nhau ít nhất 1,14 block.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/PetFollow.java",
  },
  {
    title: "Block crate không còn tối",
    body: "BlockDisplay của glow đứng ĐÚNG trong ô của block đặc, mà ánh sáng bên trong block đặc bằng 0 — nên khi dùng ánh sáng tự nhiên nó được vẽ gần như đen. Giờ glow được ép độ sáng (pets.crate.brightness, mặc định 15; -1 = ánh sáng tự nhiên) nên trông như block thật dưới nắng.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetCrateVisuals.java",
  },
  {
    title: "Khi đang quay, crate ẩn khỏi màn hình người quay",
    body: "Guồng quay treo cách camera 2,4 block — gần như luôn đúng chỗ crate, nên block, glow và hologram che mất animation. hideCrate() gửi cho CHÍNH người đó một block không khí giả (sendBlockChange) và hideEntity cho glow + hologram; thế giới không đổi nên người khác vẫn thấy và dùng được. Làm lại mỗi 10 tick (glow dựng lại hay block update sẽ làm nó hiện lại); khi xong thì gửi block thật + showEntity. Để biết crate nào, BlockKey đi từ PetListener → PetCrateGui → PetRollManager.start.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetRollManager.java",
  },
  {
    title: "Hologram của crate: billboard vertical",
    body: "Đổi từ CENTER sang VERTICAL (pets.crate.hologram-billboard: vertical | center | horizontal | fixed). VERTICAL xoay ngang về phía người nhìn nhưng giữ thẳng đứng, nên nhìn từ trên xuống chữ bị rút ngắn như một tấm biển dựng chứ không ngả về phía bạn.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetCrateVisuals.java",
  },
  {
    title: "Hệ thống machine block glow",
    body: "/machineblock glow <color> dán màu lên block đang cầm trong tay (PDC trên item, nên đổi tên item không đổi được màu). Khi đặt xuống, BlockPlaceEvent đọc màu và đăng ký: block tự phát sáng đúng màu đã chọn (quá tối thì được nâng cho thấy được) + hologram “Pet Machine / Right-click to fuse”. Màu lưu trong pets.json nên qua restart vẫn còn; có /machineblock list và remove.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/command/MachineBlockCommand.java",
  },
  {
    title: "Cả 2 click mở GUI, chỉ admin shift mới phá được",
    body: "Trước đó chỉ chuột phải mở, và admin click là phá ngay. Giờ chuột TRÁI cũng mở (và huỷ event nên không nứt block), chuột PHẢI mở; BlockDamageEvent bị huỷ nên giữ chuột cũng không nứt; cách duy nhất là admin giữ Shift + chuột trái. Áp dụng cho cả pet crate lẫn machine block; màu của machine block được đọc ngay từ item đang đặt.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/PetListener.java",
  },
  {
    title: "Animation quay: giữa màn hình",
    body: "Anchor trước đây dùng hằng số 1.68 cho độ cao mắt, trong khi camera thật nằm ở mắt của armor stand — lệch là cả dải trượt bị đẩy xuống đáy màn hình. Giờ anchor lấy từ camera.getEyeHeight() cộng pets.roll.vertical-offset; dải đầu về đúng tâm bằng head-height = 0, còn banner/pointer/label thành config riêng. Test: đầu 0.0°, label -19.5°, pointer +15.4° — tất cả trong nón nhìn ±35°.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetRollManager.java",
  },
  {
    title: "Animation chỉ người quay thấy",
    body: "Mọi entity của roll đã setVisibleByDefault(false) + showEntity(chỉ người quay); giờ còn thêm vòng ẩn với MỌI người chơi khác ngay sau khi sinh — client nào bỏ qua cờ mặc định cũng không thấy. Camera, 11 đầu reel và 3 dòng chữ đều đi qua rollEntities(), dùng chung cho việc ẩn và dựng lại.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetRollManager.java",
  },
  {
    title: "Thời tiết natural: lá sồi rơi",
    body: "Đổi CHERRY_LEAVES sang PALE_OAK_LEAVES — hạt lá rơi có sẵn trong enum Particle của Paper API 1.21.4 (mình đã kiểm tra). Server dưới 1.21.4 thì đổi lại thành CHERRY_LEAVES trong config; tên hạt sai thì plugin chỉ cảnh báo và front vẫn chạy, không crash.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/WeatherManager.java",
  },
  {
    title: "Pet skills: bỏ Haste và Slow Falling",
    body: "Haste tăng tốc đào (trên ruộng không đào gì) và Slow Falling phòng ngã (ruộng phẳng) — cả hai thừa. Thay bằng thứ dùng được: Fox → Jump Boost + Absorption, Unicorn → Speed II + Regeneration + Health Boost II, Bee → Water Breathing, Ember Dragon → Strength + Fire Resistance + Health Boost II. Còn lại Chick Speed, Piglet Night Vision, Mooshroom Resistance, Panda Regeneration + Health Boost. Test khẳng định không còn effect nào là haste hay slow_falling.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/PetType.java",
  },
  {
    title: "Machine block đặt ra không có hologram",
    body: "Hai khả năng: một trong hai cái dựng lỗi thì mất cả hai, và ngôn ngữ rỗng thì hologram hiện ra trong suốt. Giờ glow và hologram dựng bằng try/catch RIÊNG (mỗi lỗi ghi rõ nguyên nhân), hologram có chữ dự phòng nếu pets.machine-holo rỗng, và mỗi lần đặt sẽ in ra console một dòng “glow: yes, hologram: yes/NO” để biết chắc. Kèm đó: đặt khối CUỐI trong stack không còn item để đọc màu → dùng lại màu vừa dán (pendingGlow).",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetCrateVisuals.java",
  },
  {
    title: "/machineblock: nhận tên màu vanilla",
    body: "Trước chỉ nhận #RRGGBB và tab list đưa mã hex. Giờ FarmRules.parseColor nhận cả 16 tên màu vanilla (red, lime, dark_gray, light_purple…, có dạng “dark-purple” hay “light purple”), vẫn nhận #RRGGBB cho màu tuỳ chỉnh, và tab list liệt kê tên vanilla + off. Thông báo “Glow set to …” hiện đúng thứ bạn gõ thay vì luôn là mã hex. Lưu ý: vanilla không có “lime” — màu xanh sáng là green (#55FF55).",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/FarmRules.java",
  },
  {
    title: "World unbreak: không tương tác được gì, trừ ender chest",
    body: "Trước đây /unbreak chỉ khoá xây (đặt/phá). Giờ right-click mọi block trong world locked đều bị huỷ: rương, lọ gốm, cần gạt, cửa, đe… Ngoại lệ: ender chest, các panel của plugin (pet crate / machine block — nếu không thì mất luôn GUI), smart farm block (onPlace vốn cho phép đặt), và ai có quyền farmingsimulator.build. Thêm language key protection.interact-denied.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/WorldProtectionListener.java",
  },
  {
    title: "Thanh đói vẫn tụt — hạn chế đúng chỗ",
    body: "Mình tìm khắp plugin: không còn gì khác hao đói ngoài exhaustion của Bountiful Harvest (đã bị chặn theo phút). Phần còn lại là exhaustion của vanilla — chạy giữa các ô, nhảy lên đất, và hiệu ứng Speed của pet làm đi nhanh hơn — plugin không làm nó rẻ đi được. Nên giờ HungerListener huỷ việc TỤT thanh đói khi bạn vừa thu hoạch trong 30 giây (ăn thì không đụng tới). Tắt bằng hunger-protection.enabled: false.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/HungerListener.java",
  },
  {
    title: "Top playtime đứng im — sai đơn vị",
    body: "%farmingsim_playtime_seconds% trả về GIÂY, nhưng format() chia cho 1000 thêm lần nữa vì tưởng là mili-giây: 10 giờ chơi hiện thành 36 giây, tức \"0m\" — bảng trông như đóng băng. Giờ playtime luôn là mili-giây nội bộ, placeholder tuỳ chỉnh được đổi giây → mili-giây, bỏ qua PlaceholderAPI cho placeholder của chính plugin, và chữ hiện đến từng giây (1h 2m 3s) nên thấy nó nhích.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/model/LeaderboardRules.java",
  },
  {
    title: "Top mined không bao giờ nhúc nhích",
    body: "Thu hoạch thông minh HUỶ BlockBreakEvent của cây, còn bộ đếm mined bỏ qua sự kiện bị huỷ — nên người chỉ farm thì mined đứng ở 0 mãi. Mỗi lần thu hoạch giờ tính là 1 block đã đào (leaderboard.count-harvest-as-mined, mặc định bật). /farmlb debug in số lần refresh, độ tuổi lần cuối, người đứng đầu từng top và hạng của bạn.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/HarvestService.java",
  },
  {
    title: "Nút chuyển top ở trên cao không bấm được",
    body: "Sinh tồn chỉ chạm được entity trong 3 block, mà nút trên cùng treo cao 3–4 block và lệch 3,5 block sang bên — vượt tầm. Giờ có reach assist: mỗi click (không khí hoặc block) bắn một tia dài button.reach = 8 block, dừng ở block đặc đầu tiên (không bấm xuyên tường); nếu trúng nút trước thì click thuộc về nút. Ba đường bấm (chuột phải, đánh, tia) dùng chung một cổng 250ms nên một cú click chỉ chuyển bảng một lần. Hitbox cũng được căn giữa vào icon.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/listener/LeaderboardListener.java",
  },
  {
    title: "Rebirth cần 100 level + 50k tiền + 1000 farmcoin",
    body: "Progression.rebirthStatus kiểm cả ba điều kiện và nói điều kiện nào thiếu, nên nút hiện ✔/✘ từng dòng. Server không có Vault thì không đòi tiền (nếu không sẽ không bao giờ rebirth được). Đây là điều kiện chứ không phải phí: rebirth vốn đã reset tiền và farmcoin về 0.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/ProgressionManager.java",
  },
  {
    title: "Boss bar khi farm: level và multiplier",
    body: "FarmBarManager hiện thanh từ lần thu hoạch đầu, tiến độ = XP tới level kế, tiêu đề có level / multiplier / XP, tự ẩn 8 giây sau lần cuối; level 100 chuyển vàng. Mỗi thanh thuộc một người, làm mới bằng task trên scheduler của chính người đó (an toàn cho Folia) và chỉ tạo cho người thật sự farm. Đây cũng là nơi ghi lại lần farm cuối cho HungerListener.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/FarmBarManager.java",
  },
  {
    title: "Crate block phát sáng theo màu block + hologram",
    body: "PetCrateVisuals đặt một BlockDisplay cùng loại block, to hơn 0,6% để viền không z-fight, bật glow với màu map-colour của chính block (nâng sáng nếu quá tối; block không màu như kính thì lấy màu của crate), cộng một TextDisplay hologram ghi tên crate, giá và rebirth cần. Không persistent; cứ 2 giây quét lại và dựng lại thứ bị mất, nhưng chỉ khi entity của chunk đã load nên không bao giờ chồng bản.",
    file: "FarmingSim/src/main/java/com/FarmingSimulator/manager/PetCrateVisuals.java",
  },
];

function subsystem(path: string): string {
  const parts = path.split("/");
  if (parts[0] === "FarmingLib" && parts[1] === "pom.xml") return "build";
  const idx = parts.indexOf("java");
  if (idx >= 0) {
    const pkg = parts.slice(idx + 4, -1);
    return pkg.length ? pkg[pkg.length - 1] : "core";
  }
  if (parts.includes("resources")) return "resources";
  return "build";
}

const lang = (path: string) => (path.endsWith(".java") ? "java" : path.endsWith(".yml") ? "yaml" : "xml");

const JAVA_KEYWORDS =
  /\b(public|private|protected|static|final|void|class|interface|enum|record|extends|implements|return|new|if|else|for|while|switch|case|break|continue|try|catch|throw|throws|this|super|import|package|int|long|double|float|boolean|byte|short|char|instanceof|synchronized|volatile|transient|abstract|default|lambda|yield|null|true|false)\b/;

function Line({ text, kind }: { text: string; kind: string }) {
  const trimmed = text.trimStart();

  if (kind === "yaml") {
    if (trimmed.startsWith("#")) return <span className="text-bone/35 italic">{text}</span>;
    const m = text.match(/^(\s*)([\w.-]+)(:)(.*)$/);
    if (m)
      return (
        <>
          {m[1]}
          <span className="text-leaf">{m[2]}</span>
          <span className="text-bone/40">{m[3]}</span>
          <span className="text-wheat-soft">{m[4]}</span>
        </>
      );
    return <span className="text-wheat-soft">{text}</span>;
  }

  if (kind === "xml") {
    if (trimmed.startsWith("<!--")) return <span className="text-bone/35 italic">{text}</span>;
    const m = text.match(/^(\s*)(<\/?)([\w.-]+)(.*)$/);
    if (m)
      return (
        <>
          {m[1]}
          <span className="text-bone/40">{m[2]}</span>
          <span className="text-leaf">{m[3]}</span>
          <span className="text-bone/70">{m[4]}</span>
        </>
      );
    return <span className="text-wheat-soft">{text}</span>;
  }

  // java
  if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*"))
    return <span className="text-bone/35 italic">{text}</span>;

  const parts = text.split(/("(?:[^"\\]|\\.)*"|\/\/.*|@[A-Za-z][A-Za-z0-9_.]*|\b\d+(?:\.\d+)?[LlDdFf]?\b)/g);
  return (
    <>
      {parts.map((p, i) => {
        if (!p) return null;
        if (p.startsWith("//")) return <span key={i} className="text-bone/35 italic">{p}</span>;
        if (p.startsWith('"')) return <span key={i} className="text-wheat-soft">{p}</span>;
        if (p.startsWith("@")) return <span key={i} className="text-wheat/75">{p}</span>;
        if (/^\d/.test(p)) return <span key={i} className="text-wheat">{p}</span>;
        if (JAVA_KEYWORDS.test(p) && p.length > 1)
          return <span key={i} className="text-leaf">{p}</span>;
        return <span key={i}>{p}</span>;
      })}
    </>
  );
}

export function CodeBrowser() {
  const paths = useMemo(() => Object.keys(SOURCE_CODE), []);
  const [selected, setSelected] = useState(OPEN_DEFAULT);
  const [q, setQ] = useState("");

  const groups = useMemo(() => {
    const needle = q.trim().toLowerCase();
    const hits = paths.filter((p) => !needle || p.toLowerCase().includes(needle));
    const order = ["core", "command", "gui", "hook", "listener", "manager", "model", "util", "weapon", "leaderboard", "resources", "build"];
    const map = new Map<string, string[]>();
    for (const p of hits) {
      const g = subsystem(p);
      if (!map.has(g)) map.set(g, []);
      map.get(g)!.push(p);
    }
    return [...map.entries()].sort((a, b) => {
      const ia = order.indexOf(a[0]), ib = order.indexOf(b[0]);
      return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib);
    });
  }, [paths, q]);

  const code = SOURCE_CODE[selected] ?? "";
  const lines = code.split("\n");
  const kind = lang(selected);

  return (
    <section id="code" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Source browser · embedded, no server"
            title={
              <>
                Every file, <span className="text-leaf">with its code</span>.
              </>
            }
            lead={`All ${Object.keys(SOURCE_CODE).length} vendored files ship inside the page itself — pick a subsystem on the left, read the file on the right. Nothing is fetched, so the viewer works offline.`}
          />
        </Reveal>

        <Reveal delay={80} className="mt-10 grid gap-4 lg:grid-cols-[minmax(0,300px)_minmax(0,1fr)]">
          {/* file tree */}
          <div className="glass flex flex-col rounded-sm p-4 lg:max-h-[72vh]">
            <label className="mb-3 flex items-center gap-2 rounded-sm border border-leaf/15 bg-night/60 px-3 py-2">
              <input
                value={q}
                onChange={(e) => setQ(e.target.value)}
                placeholder="filter files…"
                aria-label="Filter source files"
                className="w-full bg-transparent font-code text-[12.5px] text-bone placeholder:text-bone/30 focus:outline-none"
              />
            </label>

            <div className="-mr-2 overflow-y-auto pr-2">
              {groups.map(([g, items]) => (
                <div key={g} className="mb-4">
                  <p className="sticky top-0 bg-night/95 py-1.5 font-code text-[10px] tracking-[0.2em] text-wheat uppercase">
                    {g}/ <span className="text-bone/35">· {items.length}</span>
                  </p>
                  <ul>
                    {items.map((p) => {
                      const on = p === selected;
                      const base = p.split("/").pop()!;
                      return (
                        <li key={p}>
                          <button
                            type="button"
                            onClick={() => setSelected(p)}
                            aria-pressed={on}
                            className={`block w-full truncate rounded-sm px-2 py-1.5 text-left font-code text-[11.5px] transition ${
                              on
                                ? "bg-leaf/15 text-leaf"
                                : "text-bone/55 hover:bg-white/[0.04] hover:text-bone"
                            }`}
                            title={p}
                          >
                            {base}
                          </button>
                        </li>
                      );
                    })}
                  </ul>
                </div>
              ))}
              {groups.length === 0 && (
                <p className="rounded-sm border border-dashed border-leaf/25 px-3 py-6 text-center font-code text-[11.5px] text-bone/55">
                  no file matches “{q}”
                </p>
              )}
            </div>
          </div>

          {/* viewer */}
          <div className="glass flex min-w-0 flex-col rounded-sm">
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-leaf/12 px-4 py-3">
              <div className="flex min-w-0 items-center gap-3">
                <span className="flex gap-1.5" aria-hidden="true">
                  <span className="h-2 w-2 bg-wheat/70" />
                  <span className="h-2 w-2 bg-leaf/70" />
                  <span className="h-2 w-2 bg-white/20" />
                </span>
                <span className="truncate font-code text-[11.5px] text-bone/70">{selected}</span>
              </div>
              <div className="flex items-center gap-3">
                <span className="tabular font-code text-[10.5px] text-bone/40">
                  {lines.length} lines · {(code.length / 1024).toFixed(1)} KB
                </span>
                <button
                  type="button"
                  onClick={async () => {
                    try {
                      await navigator.clipboard.writeText(code);
                    } catch {
                      /* clipboard blocked */
                    }
                  }}
                  className="rounded-sm border border-leaf/25 px-2.5 py-1 font-code text-[10px] tracking-[0.16em] text-leaf/80 uppercase transition hover:border-leaf/60 hover:text-leaf"
                >
                  copy file
                </button>
              </div>
            </div>

            <div className="max-h-[62vh] min-h-[320px] overflow-auto bg-black/35">
              <pre className="min-w-max py-3 font-code text-[12px] leading-[1.55]">
                {lines.map((l, i) => (
                  <div key={i} className="flex hover:bg-leaf/[0.05]">
                    <span className="tabular sticky left-0 w-12 shrink-0 bg-black/40 pr-3 text-right text-bone/25 select-none">
                      {i + 1}
                    </span>
                    <code className="whitespace-pre pr-6 text-bone/85">
                      <Line text={l} kind={kind} />
                    </code>
                  </div>
                ))}
              </pre>
            </div>
          </div>
        </Reveal>

        {/* what changed */}
        <div className="mt-6 grid gap-4 md:grid-cols-3">
          {FIXES.map((f, i) => (
            <Reveal key={f.title} delay={i * 80} className="glass card-lift flex flex-col rounded-sm p-5">
              <p className="font-code text-[10px] tracking-[0.2em] text-leaf/70 uppercase">
                change {String(i + 1).padStart(2, "0")}
              </p>
              <h3 className="mt-3 font-display text-lg font-medium text-bone">{f.title}</h3>
              <p className="mt-2.5 text-[13.5px] leading-relaxed text-bone/60">{f.body}</p>
              <button
                type="button"
                onClick={() => {
                  setSelected(f.file);
                  document.getElementById("code")?.scrollIntoView({ behavior: "smooth", block: "start" });
                }}
                className="mt-4 inline-flex items-start gap-2 text-left font-code text-[11px] leading-snug text-wheat/85 transition hover:text-wheat"
              >
                open file →<span className="block break-all text-bone/40">{f.file.split("/").pop()}</span>
              </button>
            </Reveal>
          ))}
        </div>
      </div>
    </section>
  );
}
