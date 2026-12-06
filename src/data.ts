export const REPO = "https://github.com/RoCordXP/FarminSIm";
export const LIB_URL = "https://github.com/RoCordXP/FarminSIm/tree/main/FarmingLib";
export const SIM_URL = "https://github.com/RoCordXP/FarminSIm/tree/main/FarmingSim";

export const JAR_NAME = "FarmingSimulator-1.1.0.jar";

export const CHIPS = [
  "Java 21",
  "MC 1.21.x → 26.3",
  "Paper · Purpur · Folia",
  "Maven",
  "MiniMessage",
  "folia-supported: true",
];

export const STATS = [
  { v: "40", u: "ticks", l: "region task per soil cell — a 2 s burst, not staged growth" },
  { v: "2/1/0.25", u: "%", l: "Silver · Gold · Rainbow mutation odds, rolled on maturity" },
  { v: "170+", u: "classes", l: "compiled into the jar, zero external runtime dependencies" },
  { v: "6", u: "categories", l: "on the animated leaderboard, top-1 NPC with a cached skin" },
  { v: "41", u: "placeholders", l: "%farmingsim_...% — coins, level, multiplier, rebirth, pets, zone, prices" },
  { v: "1.21", u: "→ 26.3", l: "api-version: 1.21, forward-guarded across every supported build" },
];

export const FEATURES = [
  {
    k: "01",
    t: "Soil that never dries",
    d: "Every tilled cell inside a bound region is hydrated on its own region thread. No farmland trample, no hydration decay, no vanilla randomTickSpeed lottery.",
    tag: "GrowthManager",
  },
  {
    k: "02",
    t: "Harvest & replant in one click",
    d: "Left-click a ripe crop: produce flies into your inventory while the seedling is replanted behind you at full age.",
    tag: "smart-replant",
  },
  {
    k: "03",
    t: "Multi-crop fortune hoes",
    d: "/farmtune binds many crops at once — pairs are merged into the hoe's PDC table, so one tool farms a whole valley.",
    tag: "PDC",
  },
  {
    k: "04",
    t: "Crop market board",
    d: "/sell [crop|all] — click to sell one bundle, shift-click to sell the lot. Prices read straight from config.yml.",
    tag: "SellGui",
  },
  {
    k: "05",
    t: "Farmer Guardians",
    d: "Deployable guardian eggs from level 1 to 50, plus patrol posts registered with /farmerspawnset that defend the field.",
    tag: "GuardianCommands",
  },
  {
    k: "06",
    t: "Weather on demand",
    d: "/farmweather start summons a Candy Storm or Radioactive Fallout over a region — event farming when the server is quiet.",
    tag: "EventCommands",
  },
  {
    k: "07",
    t: "Five Infinite Stones",
    d: "/farmgemutil sockets stones into the held item, /farmallgemutil forges all five at once as one combined skill.",
    tag: "GemBindings",
  },
  {
    k: "08",
    t: "Bounded by design",
    d: "/farmmem prints every registry and cache with its hard cap — head cache 1,024, void column cache 8,192, wand selections released on quit.",
    tag: "MemCommand",
  },
];

export const LIFECYCLE = [
  { n: "01", t: "Bind", d: "/farmwand marks two corners, /farm create scans tilled soil chunk-column by chunk-column." },
  { n: "02", t: "Register", d: "Each cell becomes a key in the growth map, anchored to the region that owns it." },
  { n: "03", t: "Schedule", d: "One RegionScheduler task per cell — legacy scheduler adapter on classic Paper." },
  { n: "04", t: "Burst", d: "After 40 ticks the crop snaps to maximum age in a single setType, immune to randomTickSpeed." },
  { n: "05", t: "Roll", d: "rareManager.rollOnMaturity decides Silver, Gold or Rainbow before the harvest is claimed." },
  { n: "06", t: "Halt", d: "The key leaves activeGrowth — the cell costs 0 CPU until it is bound again." },
];

export const MUTATIONS = [
  { name: "Silver", odds: "2.00", tone: "text-[#dfe7ee]", ring: "border-white/25", glow: "rgba(223,231,238,0.45)" },
  { name: "Gold", odds: "1.00", tone: "text-wheat", ring: "border-wheat/35", glow: "rgba(247,206,70,0.45)" },
  { name: "Rainbow", odds: "0.25", tone: "text-leaf", ring: "border-leaf/40", glow: "rgba(140,238,79,0.45)" },
];

/* ───────────────── skills — verbatim from model/SkillType.java ─────────────────
   costFor(n) = max(10, round(costBase × n × (1 + 0.35 × (n-1))))
   perk and penalty both scale with the level, so every node is a trade-off.      */

export type SkillId =
  | "green_thumb" | "bountiful_harvest" | "fortune_seeker" | "midas_touch" | "eternal_bloom"
  | "quick_learner" | "iron_stomach" | "market_savvy" | "storm_chaser" | "compound_interest";

export type Skill = {
  id: SkillId;
  name: string;
  icon: string;
  costBase: number;
  perkPerLevel: number;
  penaltyPerLevel: number;
  desc: string;
};

export const SKILLS: Skill[] = [
  {
    id: "green_thumb",
    name: "Green Thumb",
    icon: "BONE_MEAL",
    costBase: 10,
    perkPerLevel: 6,
    penaltyPerLevel: 10,
    desc: "Regrowth collapses from 2.0 s toward 0.5 s — the field turns over five times faster.",
  },
  {
    id: "bountiful_harvest",
    name: "Bountiful Harvest",
    icon: "GOLDEN_HOE",
    costBase: 16,
    perkPerLevel: 20,
    penaltyPerLevel: 1,
    desc: "Doubles what each harvest drops, and charges exhaustion for the privilege.",
  },
  {
    id: "fortune_seeker",
    name: "Fortune Seeker",
    icon: "AMETHYST_SHARD",
    costBase: 22,
    perkPerLevel: 30,
    penaltyPerLevel: 8,
    desc: "Pushes the 2 / 1 / 0.25 % table upward, but every crop takes longer to come back.",
  },
  {
    id: "midas_touch",
    name: "Midas Touch",
    icon: "GOLD_INGOT",
    costBase: 28,
    perkPerLevel: 50,
    penaltyPerLevel: 6,
    desc: "Coin odds climb steeply while the raw yield of the field thins out.",
  },
  {
    id: "eternal_bloom",
    name: "Eternal Bloom",
    icon: "ENCHANTED_GOLDEN_APPLE",
    costBase: 34,
    perkPerLevel: 12,
    penaltyPerLevel: 10,
    desc: "Mutations linger on the stalk for a minute longer — harvested for less XP.",
  },
  // ── the second five: they plug into farm levels, hunger, the market and the weather ──
  {
    id: "quick_learner",
    name: "Quick Learner",
    icon: "EXPERIENCE_BOTTLE",
    costBase: 40,
    perkPerLevel: 12,
    penaltyPerLevel: 3,
    desc: "Farm levels arrive faster — every harvest banks more XP — at the price of a lighter yield.",
  },
  {
    id: "iron_stomach",
    name: "Iron Stomach",
    icon: "COOKED_BEEF",
    costBase: 46,
    perkPerLevel: 15,
    penaltyPerLevel: 4,
    desc: "Farming barely makes you hungry, but the coin drops thin out.",
  },
  {
    id: "market_savvy",
    name: "Market Savvy",
    icon: "EMERALD",
    costBase: 52,
    perkPerLevel: 4,
    penaltyPerLevel: 6,
    desc: "Every crop sells for more; the fields take longer to grow back.",
  },
  {
    id: "storm_chaser",
    name: "Storm Chaser",
    icon: "LIGHTNING_ROD",
    costBase: 58,
    perkPerLevel: 10,
    penaltyPerLevel: 2,
    desc: "A feast while any weather front is overhead, a famine under clear skies.",
  },
  {
    id: "compound_interest",
    name: "Compound Interest",
    icon: "NETHER_STAR",
    costBase: 64,
    perkPerLevel: 3,
    penaltyPerLevel: 5,
    desc: "A percentage on top of your whole multiplier, paid for in mutation odds.",
  },
];

export const SKILL_GROWTH = 0.35;
export const MINIMUM_COST = 10;
export const MAX_LEVEL = 5;

/** Coin price to step from `nextLevel - 1` up to `nextLevel`. */
export function costFor(skill: Skill, nextLevel: number): number {
  const level = Math.max(1, nextLevel);
  const scaled = skill.costBase * level * (1 + SKILL_GROWTH * (level - 1));
  return Math.max(MINIMUM_COST, Math.round(scaled));
}

/** Total coins to take a skill from 0 to max. */
export function totalCost(skill: Skill): number {
  let sum = 0;
  for (let l = 1; l <= MAX_LEVEL; l++) sum += costFor(skill, l);
  return sum;
}

/** Perk text at a given level, derived from the enum's perkPerLevel. */
export function perkAt(skill: Skill, lv: number): string {
  switch (skill.id) {
    case "green_thumb":
      return `-${skill.perkPerLevel * lv} ticks regrowth · 2.0s → ${(2 - (skill.perkPerLevel * lv) / 20).toFixed(1)}s`;
    case "bountiful_harvest":
      return `+${skill.perkPerLevel * lv}% yield`;
    case "fortune_seeker":
      return `+${skill.perkPerLevel * lv}% mutation odds`;
    case "midas_touch":
      return `+${skill.perkPerLevel * lv}% coin odds`;
    case "eternal_bloom":
      return `+${skill.perkPerLevel * lv}s mutation lifetime`;
    case "quick_learner":
      return `+${skill.perkPerLevel * lv}% farm XP`;
    case "iron_stomach":
      return `-${skill.perkPerLevel * lv}% hunger from farming`;
    case "market_savvy":
      return `+${skill.perkPerLevel * lv}% sell price`;
    case "storm_chaser":
      return `+${skill.perkPerLevel * lv}% yield in weather`;
    case "compound_interest":
      return `+${skill.perkPerLevel * lv}% total multiplier`;
  }
}

/** Penalty text at a given level, derived from the enum's penaltyPerLevel. */
export function penaltyAt(skill: Skill, lv: number): string {
  switch (skill.id) {
    case "green_thumb":
      return `-${skill.penaltyPerLevel * lv}% mutation odds`;
    case "bountiful_harvest":
      return `+${(skill.penaltyPerLevel * lv).toFixed(1)} exhaustion per harvest`;
    case "fortune_seeker":
      return `+${skill.penaltyPerLevel * lv} ticks regrowth`;
    case "midas_touch":
      return `${-skill.penaltyPerLevel * lv}% yield`;
    case "eternal_bloom":
      return `${-skill.penaltyPerLevel * lv}% harvest XP`;
    case "quick_learner":
      return `-${skill.penaltyPerLevel * lv}% yield`;
    case "iron_stomach":
      return `-${skill.penaltyPerLevel * lv}% coin odds`;
    case "market_savvy":
      return `+${skill.penaltyPerLevel * lv} ticks regrowth`;
    case "storm_chaser":
      return `-${skill.penaltyPerLevel * lv}% yield in clear skies`;
    case "compound_interest":
      return `-${skill.penaltyPerLevel * lv}% mutation odds`;
  }
}

/* ───────────────── /farmmem — every registry, with its bound ───────────────── */

export const REGISTRIES = [
  { label: "smart soil blocks", bound: "live" },
  { label: "farm regions", bound: "live" },
  { label: "growth pipelines", bound: "cleared on burst" },
  { label: "plot attributions", bound: "pruned" },
  { label: "rare mutations", bound: "live" },
  { label: "farmer profiles", bound: "live" },
  { label: "leaderboards", bound: "fixed" },
  { label: "chest pads", bound: "live" },
  { label: "jail sentences", bound: "bounded" },
  { label: "skin head cache", bound: "0 / 1,024" },
  { label: "void column cache", bound: "0 / 8,192" },
  { label: "wand selections", bound: "released on quit" },
];

/* ───────────────── commands ───────────────── */

export type Perm = "admin" | "everyone" | "harvest";

export const COMMANDS: { cmd: string; perm: Perm; desc: string }[] = [
  { cmd: "/farm help", perm: "everyone", desc: "The full command index, paginated, with permissions and cooldowns." },
  { cmd: "/farmwand <region>", perm: "admin", desc: "Select the two corner blocks that bound a farm — the wand renders the box in-game." },
  { cmd: "/farm create <name> <crop>", perm: "admin", desc: "Scan the selection for tilled soil and convert it into a named smart region." },
  { cmd: "/farm delete <name>", perm: "admin", desc: "Dissolve a region; its soil returns to vanilla behaviour." },
  { cmd: "/farm list · /farm info", perm: "everyone", desc: "Browse registered regions and inspect crop, bounds and block counts." },
  { cmd: "/farmblock [amount]", perm: "admin", desc: "Standalone smart farmland item — place it anywhere, it hydrates and plants itself." },
  { cmd: "/farmtune <crop> <lvl> …", perm: "admin", desc: "Bind many crops at once — pairs are merged into the hoe's PDC table." },
  { cmd: "/farmtune clear", perm: "admin", desc: "Strip every crop binding, name and lore from the hoe in hand." },
  { cmd: "/farmgemutil add|list|clear", perm: "admin", desc: "Socket the five Infinite Stones into the held item — add, inspect or strip them." },
  { cmd: "/farmallgemutil add", perm: "admin", desc: "Forge all five stones at once as one combined skill." },
  { cmd: "/sell [crop|all]", perm: "everyone", desc: "Crop market board — click to sell one, shift-click to sell the lot." },
  { cmd: "/farmeregg <level>", perm: "admin", desc: "Deployable Farmer Guardian egg, levels 1-50." },
  { cmd: "/farmerspawnset <id>", perm: "admin", desc: "Register a guardian patrol post — also list / remove." },
  { cmd: "/farmlb spawn [id]", perm: "admin", desc: "Spawn a fixed, animated six-category leaderboard with a cached-skin top-1 NPC — no Mojang HTTP lookups." },
  { cmd: "/farmweather start <event>", perm: "admin", desc: "Summon a Candy Storm or Radioactive Fallout on demand." },
  { cmd: "/chestwand <pad>", perm: "admin", desc: "Mark sky-drop landing pads; /chestspawntime schedules them." },
  { cmd: "/cooldown [player|all]", perm: "admin", desc: "Instantly wipe legendary skill cooldowns." },
  { cmd: "/weaponskill add <skill>", perm: "admin", desc: "Forge God Lightning, Bone Eruption, Twin Fang or Soul Harvest onto a weapon." },
  { cmd: "/unbreak <world> on|off", perm: "admin", desc: "Lock building per world — WorldGuard regions still take priority." },
  { cmd: "/farmmem", perm: "admin", desc: "Heap and registry report — every collection the plugin owns, with its hard bound." },
  { cmd: "%farmingsim_coin%", perm: "everyone", desc: "21 PlaceholderAPI placeholders — coins, mastery, zone, countdown, prices, bags." },
  { cmd: "/daily", perm: "everyone", desc: "Twelve-month gift calendar with a live 00:00 countdown clock." },
  { cmd: "/skills", perm: "everyone", desc: "Open the Farm Coin talent panel — 10 skills, 5 levels each, real trade-offs." },
  { cmd: "/rebirth", perm: "everyone", desc: "Level 100, plus 50,000 money and 5,000 Farm Coins for the first rebirth. The money and coin requirements grow with each rebirth." },
  { cmd: "/petinv", perm: "everyone", desc: "Left-click equips, right-click sells, Shift + left-click withdraws a tradeable head, Shift + right-click locks. Three worn, fifty kept." },
  { cmd: "/petmachine", perm: "everyone", desc: "Fuse up to five pets of one type and line into the next line. Five is certain; each fewer is 20% less." },
  { cmd: "/petblock set <map1|map2>", perm: "admin", desc: "Turn the block you look at into a pet crate. Also /petblock remove and /petblock list." },
  { cmd: "/give pet <pet> <player> [line]", perm: "admin", desc: "Hand a pet to a player — vanilla /give keeps working for everything else. Also /petgive." },
  { cmd: "/machineblock glow <color>", perm: "admin", desc: "Stamp the block you hold — a vanilla colour name (red, lime, yellow…) or #RRGGBB for a custom one. Placed, it glows in that colour and right-clicking it opens /petmachine. Also /machineblock list and remove." },
  { cmd: "/setrebirth <player> <count>", perm: "admin", desc: "Set a farmer's rebirth count — each one is worth a permanent +2.0 multiplier." },
  { cmd: "/multiplier set <player> <amount>", perm: "admin", desc: "Set the PERMANENT multiplier — a rebirth keeps it." },
  { cmd: "/multiplierunlimit set <player> <amount>", perm: "admin", desc: "Set the NON-permanent multiplier — a rebirth wipes it." },
  { cmd: "/multicard give <player> [amount]", perm: "admin", desc: "Hand over a paper card; right-click it to add that amount to the permanent multiplier." },
  { cmd: "/multiunlimitcard give <player> [amount]", perm: "admin", desc: "The same card for the non-permanent multiplier." },
  { cmd: "/farmcoin [balance]", perm: "everyone", desc: "Check your coin pouch and lifetime earnings." },
  { cmd: "/farmcoin give|take|set", perm: "admin", desc: "Mint, burn or overwrite any farmer's Farm Coin balance." },
  { cmd: "/farmlb debug", perm: "admin", desc: "Is the leaderboard data moving? Prints the refresh count, how old the last one is, and each top's leader and your rank." },
  { cmd: "/farm reload", perm: "admin", desc: "Hot-reload config.yml and language.yml. Permission: farmingsimulator.admin." },
  { cmd: "(breaking mature crops)", perm: "harvest", desc: "farmingsimulator.harvest — granted to everyone by default." },
];

export const SOIL_GROUPS = [
  {
    soil: "Tilled farmland",
    gives: "FARMLAND",
    tint: "border-leaf/25 bg-leaf/5 text-leaf/90",
    crops: ["wheat", "carrots", "potatoes", "beetroots", "sweet_berries", "melon", "pumpkin", "torchflower"],
  },
  {
    soil: "Soul sand",
    gives: "SOUL_SAND",
    tint: "border-orange-300/25 bg-orange-300/5 text-orange-200/90",
    crops: ["nether_wart"],
  },
  {
    soil: "Grass / dirt",
    gives: "GRASS_BLOCK",
    tint: "border-fuchsia-300/25 bg-fuchsia-300/5 text-fuchsia-200/90",
    crops: [
      "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet",
      "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy",
      "cornflower", "lily_of_the_valley", "wither_rose", "open_eyeblossom",
      "closed_eyeblossom", "sunflower", "lilac", "rose_bush", "peony", "pitcher_plant",
    ],
  },
];

export const LANGUAGE_YAML = `harvest:
  tool-denied: "<red>[!] </red>This tool lacks the required crop
             permission or Fortune level!<gray>"
  success:     "<gold>+<yellow>{amount} <gray>| <green>Smart replant engaged."

items:
  hoe-name:    "<gradient:#f7ce46:#8cee4f>Harvester…</gradient>"

skills:
  gui-title:   "<gradient:#f7ce46:#8cee4f>Farm Coin Skills</gradient>"
  bar-filled:  "■"
  bar-empty:   "□"`;

export const GROWTH_JAVA = `// 2 real seconds later, on the owning region thread:
cropBlock.setType(crop.blockType(), false);
age.setAge(age.getMaximumAge());   // burst, not stages
activeGrowth.remove(key);          // halt → 0 CPU
rareManager.rollOnMaturity(key, crop);  // 2 / 1 / 0.25 %`;

export const SETUP = [
  {
    n: "1",
    title: "Build",
    code: "mvn clean package",
    body: "JDK 21+ compiles the project into target/FarmingSimulator-1.1.0.jar — 170+ classes, zero external runtime dependencies.",
  },
  {
    n: "2",
    title: "Deploy",
    code: "plugins/FarmingSimulator-1.1.0.jar",
    body: "Drop it into any Paper, Purpur or Folia server from 1.21.x through 26.3 and boot. config.yml and language.yml generate on first run.",
  },
  {
    n: "3",
    title: "Define",
    code: "/farmwand → /farm create valley wheat",
    body: "Click two corners, till your soil inside the box, then bind it. The scanner sweeps chunk-column by chunk-column, region-thread safe.",
  },
  {
    n: "4",
    title: "Harvest",
    code: "/farmtune wheat 3",
    body: "Tune a hoe, left-click a ripe crop, watch produce fly into your inventory while the seedling regrows behind you.",
  },
];

/* ───────────────── levels, multiplier, rebirth — mirrors model/Progression.java ───────────────── */

export const PROGRESSION = {
  maxLevel: 100,
  perLevel: 0.1,
  perRebirth: 2.0,
  xpBase: 250,
  xpGrowth: 0.18,
  xpPerHarvest: 5,
  compoundPerLevel: 3, // % per Compound Interest level
} as const;

/** XP to climb from `level` to `level + 1`; 0 at the cap. */
export function xpToNext(level: number): number {
  const at = Math.max(0, level);
  if (at >= PROGRESSION.maxLevel) return 0;
  return Math.max(1, Math.round(PROGRESSION.xpBase * (1 + PROGRESSION.xpGrowth * at)));
}

export function totalXpToMax(): number {
  let sum = 0;
  for (let l = 0; l < PROGRESSION.maxLevel; l++) sum += xpToNext(l);
  return sum;
}

/** Banks XP, rolling over levels; XP past the cap is dropped. */
export function addXp(level: number, xp: number, gain: number): { level: number; xp: number } {
  let at = Math.max(0, Math.min(PROGRESSION.maxLevel, level));
  if (at >= PROGRESSION.maxLevel) return { level: PROGRESSION.maxLevel, xp: 0 };
  let banked = Math.max(0, xp) + Math.max(0, gain);
  while (at < PROGRESSION.maxLevel) {
    const need = xpToNext(at);
    if (banked < need) break;
    banked -= need;
    at++;
  }
  return { level: at, xp: at >= PROGRESSION.maxLevel ? 0 : banked };
}

export type MultiplierInput = {
  level: number;
  permanent: number;
  rebirths: number;
  temporary: number;
  compound: number; // Compound Interest skill level
  pet?: number; // what the equipped pets add
};

/** (1 + level x 0.1 + permanent + rebirths x 2 + temporary + pets) x (1 + compound%). */
export function multiplierOf(m: MultiplierInput): number {
  const sum =
    1 + m.level * PROGRESSION.perLevel + m.permanent + m.rebirths * PROGRESSION.perRebirth + m.temporary + (m.pet ?? 0);
  return sum * (1 + (m.compound * PROGRESSION.compoundPerLevel) / 100);
}

export function formatMult(value: number): string {
  const r = Math.round(value * 100) / 100;
  if (Number.isInteger(r)) return r.toFixed(1);
  const s = r.toFixed(2);
  return s.endsWith("0") ? s.slice(0, -1) : s;
}

/* ───────────────── weather fronts ───────────────── */

export type Weather = {
  key: string;
  name: string;
  tier: string;
  yield: number;
  chance: number;
  particle: string;
  color: string;
  note: string;
  fresh: boolean;
};

export const WEATHERS: Weather[] = [
  { key: "candy", name: "Candy Storm", tier: "Candy Crop", yield: 20, chance: 12, particle: "—", color: "#ff7ad9", fresh: false,
    note: "Pink boss bar, exclusive ×20 mutation tier." },
  { key: "radioactive", name: "Radioactive Fallout", tier: "Radioactive Crop", yield: 25, chance: 10, particle: "—", color: "#7cff1f", fresh: false,
    note: "Toxic green boss bar, exclusive ×25 mutation tier." },
  { key: "snow", name: "Snowfall", tier: "Snow Crop", yield: 18, chance: 11, particle: "SNOWFLAKE", color: "#bdebff", fresh: true,
    note: "Snowflakes drift down around every player. Exclusive ×18 mutation tier." },
  { key: "lava", name: "Lava Rain", tier: "Lava Crop", yield: 24, chance: 9, particle: "FALLING_LAVA", color: "#ff6a00", fresh: true,
    note: "Molten drops fall from the sky. Exclusive ×24 mutation tier — the rarest of the three." },
  { key: "natural", name: "Natural Rain", tier: "Natural Crop", yield: 14, chance: 13, particle: "PALE_OAK_LEAVES", color: "#a8c66c", fresh: true,
    note: "Oak leaves drift down while it rains for real — the world's weather is switched on, and back when the front ends." },
];

/* ───────────────── pets — mirrors model/PetType, PetTier, PetRules ───────────────── */

export type PetTierKey = "normal" | "golden" | "rainbow";
export type PetRarityKey = "normal" | "rare" | "legendary";

export const PET_TIERS: { key: PetTierKey; label: string; multiplier: number; effectBonus: number; sell: number }[] = [
  { key: "normal", label: "Normal", multiplier: 1, effectBonus: 0, sell: 1 },
  { key: "golden", label: "Golden", multiplier: 2, effectBonus: 0, sell: 4 },
  { key: "rainbow", label: "Rainbow", multiplier: 4, effectBonus: 1, sell: 16 },
];

export const PET_RARITIES: Record<PetRarityKey, { label: string; weight: number; sell: number }> = {
  normal: { label: "Normal", weight: 76, sell: 80 },
  rare: { label: "Rare", weight: 20, sell: 350 },
  legendary: { label: "Legendary", weight: 4, sell: 2000 },
};

export const PET_MAPS = [
  { id: 1 as const, name: "Map 1 — Meadow", cost: 500, rebirths: 0, sellFactor: 1 },
  { id: 2 as const, name: "Map 2 — Deepwoods", cost: 1000, rebirths: 1, sellFactor: 2 },
];

export type Pet = {
  key: string;
  name: string;
  map: 1 | 2;
  rarity: PetRarityKey;
  multiplier: number;
  effects: { name: string; level: number }[];
};

export const PETS: Pet[] = [
  { key: "chick", name: "Chick", map: 1, rarity: "normal", multiplier: 0.1, effects: [{ name: "Speed", level: 1 }] },
  { key: "piglet", name: "Piglet", map: 1, rarity: "normal", multiplier: 0.15, effects: [{ name: "Night Vision", level: 1 }] },
  { key: "fox", name: "Fox", map: 1, rarity: "rare", multiplier: 0.4,
    effects: [{ name: "Jump Boost", level: 1 }, { name: "Absorption", level: 1 }] },
  { key: "unicorn", name: "Unicorn", map: 1, rarity: "legendary", multiplier: 1.0,
    effects: [{ name: "Speed", level: 2 }, { name: "Regeneration", level: 1 }, { name: "Health Boost", level: 2 }] },
  { key: "bee", name: "Bee", map: 2, rarity: "normal", multiplier: 0.2, effects: [{ name: "Water Breathing", level: 1 }] },
  { key: "mooshroom", name: "Mooshroom", map: 2, rarity: "normal", multiplier: 0.3, effects: [{ name: "Resistance", level: 1 }] },
  { key: "panda", name: "Panda", map: 2, rarity: "rare", multiplier: 0.7,
    effects: [{ name: "Regeneration", level: 1 }, { name: "Health Boost", level: 1 }] },
  { key: "dragon", name: "Ember Dragon", map: 2, rarity: "legendary", multiplier: 1.8,
    effects: [{ name: "Strength", level: 1 }, { name: "Fire Resistance", level: 1 }, { name: "Health Boost", level: 2 }] },
];

const tierOf = (key: PetTierKey) => PET_TIERS.find((t) => t.key === key) ?? PET_TIERS[0];

/** What the pet adds to the multiplier on this line. */
export function petMultiplier(pet: Pet, tier: PetTierKey): number {
  return pet.multiplier * tierOf(tier).multiplier;
}

/** Farm Coins the pet sells for. */
export function petSell(pet: Pet, tier: PetTierKey): number {
  const map = PET_MAPS.find((m) => m.id === pet.map) ?? PET_MAPS[0];
  return Math.round(PET_RARITIES[pet.rarity].sell * map.sellFactor * tierOf(tier).sell);
}

/** Level of an effect on this line (rainbow adds one, capped at IV). */
export function effectLevel(base: number, tier: PetTierKey): number {
  return Math.min(4, base + tierOf(tier).effectBonus);
}

/** 1 pet = 20 %, 5 pets = 100 %. */
export function fusionChance(count: number): number {
  return count <= 0 ? 0 : Math.min(1, count / 5);
}

/** Quartic ease-out: how far along the strip the reel is at fraction t of the roll. */
export function reelProgress(t: number): number {
  const c = Math.max(0, Math.min(1, t));
  return 1 - Math.pow(1 - c, 4);
}

/** Chance (percent) a specific pet comes out of its crate on the normal line. */
export function petChance(pet: Pet): number {
  const total = Object.values(PET_RARITIES).reduce((n, r) => n + r.weight, 0);
  const same = PETS.filter((p) => p.map === pet.map && p.rarity === pet.rarity).length;
  return ((PET_RARITIES[pet.rarity].weight / total) * 100) / same;
}

/* ───────────────── rebirth cost — mirrors Progression.rebirthStatus ───────────────── */

export const REBIRTH = { level: 100, money: 50_000, coins: 5_000, growth: 1 } as const;

export function rebirthRequirements(completed: number): { level: number; money: number; coins: number } {
  const factor = 1 + Math.max(0, completed) * REBIRTH.growth;
  return {
    level: REBIRTH.level,
    money: Math.min(1e15, Math.ceil(REBIRTH.money * factor)),
    coins: Math.min(2_147_483_647, Math.ceil(REBIRTH.coins * factor)),
  };
}

export type RebirthStatus = { levelOk: boolean; moneyOk: boolean; coinsOk: boolean; ready: boolean };

/** Level AND money AND Farm Coins. Money is only asked for while an economy exists. */
export function rebirthStatus(level: number, money: number, coins: number, economy = true, completed = 0): RebirthStatus {
  const need = rebirthRequirements(completed);
  const levelOk = level >= need.level;
  const moneyOk = !economy || money >= need.money;
  const coinsOk = coins >= need.coins;
  return { levelOk, moneyOk, coinsOk, ready: levelOk && moneyOk && coinsOk };
}

/* ───────────────── crate glow — mirrors FarmRules.glowFor ───────────────── */

export function luminance(rgb: number): number {
  const r = (rgb >> 16) & 0xff;
  const g = (rgb >> 8) & 0xff;
  const b = rgb & 0xff;
  return 0.299 * r + 0.587 * g + 0.114 * b;
}

/** Lifts a colour that is too dark towards white, keeping its hue. */
export function visibleGlow(rgb: number, minLuminance: number): number {
  const lum = luminance(rgb);
  if (lum >= minLuminance) return rgb & 0xffffff;
  const lift = (minLuminance - lum) / (255 - lum);
  const lerp = (c: number) => Math.max(0, Math.min(255, Math.round(c + (255 - c) * lift)));
  return (lerp((rgb >> 16) & 0xff) << 16) | (lerp((rgb >> 8) & 0xff) << 8) | lerp(rgb & 0xff);
}

/** The glow of a crate block: its own colour, bright enough to see; a colourless block takes the crate's. */
export function glowFor(blockRgb: number, fallbackRgb: number): number {
  if (luminance(blockRgb) < 25) return fallbackRgb & 0xffffff;
  return visibleGlow(blockRgb, 110);
}

/* ───────────────── following — mirrors model/PetFollow.java ───────────────── */

export type PetSpot = { right: number; back: number; up: number };

/** The default layout: every pet behind the owner and below their eyes. */
export const PET_FOLLOW = { side: 0.8, back: 0.8, up: -0.55, rearBack: 1.5, rearUp: -0.95 } as const;

/** Standing: where the pets ride (the top of the head) and where the eyes are. */
export const HEAD_TOP = 1.8;
export const EYES = 1.62;

/** One pet of `count`: one sits behind a shoulder, two behind either side, three add a lower one further back. */
export function petSpot(index: number, count: number): PetSpot {
  const total = Math.max(1, Math.min(3, count));
  const slot = Math.max(0, Math.min(total - 1, index));
  if (total === 1) return { right: PET_FOLLOW.side * 0.55, back: PET_FOLLOW.back, up: PET_FOLLOW.up };
  if (slot === 0) return { right: PET_FOLLOW.side, back: PET_FOLLOW.back, up: PET_FOLLOW.up };
  if (slot === 1) return { right: -PET_FOLLOW.side, back: PET_FOLLOW.back, up: PET_FOLLOW.up };
  return { right: 0, back: PET_FOLLOW.rearBack, up: PET_FOLLOW.rearUp };
}

/** The layout this replaces: two at the sides, and the third ABOVE the head. */
export function oldPetSpot(index: number): PetSpot {
  if (index === 0) return { right: 0.85, back: 0, up: -0.45 };
  if (index === 1) return { right: -0.85, back: 0, up: -0.45 };
  return { right: 0, back: 0, up: 0.2 };
}

/** An offset in world axes for an owner looking along `yawDeg` (0 = south, 90 = west). */
export function petWorld(yawDeg: number, s: PetSpot): { x: number; y: number; z: number } {
  const r = (yawDeg * Math.PI) / 180;
  const sin = Math.sin(r);
  const cos = Math.cos(r);
  return { x: s.right * -cos + s.back * sin, y: s.up, z: s.right * -sin + s.back * -cos };
}

/** Negative = behind the owner. */
export function petAlongForward(yawDeg: number, s: PetSpot): number {
  const w = petWorld(yawDeg, s);
  const r = (yawDeg * Math.PI) / 180;
  return w.x * -Math.sin(r) + w.z * Math.cos(r);
}
