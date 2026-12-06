import { useEffect, useMemo, useRef, useState } from "react";
import { Reveal, SectionHead } from "./ui";
import {
  PETS,
  PET_MAPS,
  PET_RARITIES,
  PET_TIERS,
  effectLevel,
  formatMult,
  fusionChance,
  EYES,
  HEAD_TOP,
  glowFor,
  oldPetSpot,
  petAlongForward,
  petChance,
  petMultiplier,
  petSell,
  petSpot,
  petWorld,
  reelProgress,
  type Pet,
  type PetRarityKey,
  type PetTierKey,
} from "../data";
import { GuiPreview } from "./gui-preview";
import { PetTrade } from "./pet-trade";
import chick from "../assets/pets/chick.png";
import piglet from "../assets/pets/piglet.png";
import fox from "../assets/pets/fox.png";
import unicorn from "../assets/pets/unicorn.png";
import bee from "../assets/pets/bee.png";
import mooshroom from "../assets/pets/mooshroom.png";
import panda from "../assets/pets/panda.png";
import dragon from "../assets/pets/dragon.png";

const FACE: Record<string, string> = { chick, piglet, fox, unicorn, bee, mooshroom, panda, dragon };

const RARITY_TONE: Record<PetRarityKey, string> = {
  normal: "text-bone/70 border-white/20",
  rare: "text-[#7fd8ff] border-[#7fd8ff]/40",
  legendary: "text-wheat border-wheat/50",
};

const ROMAN = ["", "I", "II", "III", "IV", "V"];

/** The glow a worn pet gets: white, gold, or a rainbow that cycles. */
function ringClass(tier: PetTierKey): string {
  if (tier === "golden") return "shadow-[0_0_0_2px_#ffc400,0_0_16px_2px_rgba(255,196,0,0.55)]";
  if (tier === "rainbow") return "ring-rainbow";
  return "shadow-[0_0_0_2px_rgba(255,255,255,0.85),0_0_12px_1px_rgba(255,255,255,0.3)]";
}

function Face({ pet, tier, size = 72 }: { pet: Pet; tier: PetTierKey; size?: number }) {
  return (
    <img
      src={FACE[pet.key]}
      alt={`${pet.name}, ${tier} line`}
      width={size}
      height={size}
      className={`shrink-0 rounded-sm ${ringClass(tier)}`}
      style={{ imageRendering: "pixelated", width: size, height: size }}
    />
  );
}

/* ───────────────────────── the roster ───────────────────────── */

function Roster() {
  const [tier, setTier] = useState<PetTierKey>("normal");
  return (
    <div>
      <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Pet line">
        {PET_TIERS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => setTier(t.key)}
            aria-pressed={tier === t.key}
            className={`rounded-full border px-4 py-1.5 font-code text-[10.5px] tracking-[0.16em] uppercase transition ${
              tier === t.key
                ? "border-leaf bg-leaf text-night"
                : "border-leaf/20 text-bone/55 hover:border-leaf/50 hover:text-bone"
            }`}
          >
            {t.label} ×{t.multiplier}
          </button>
        ))}
        <span className="font-code text-[10.5px] text-bone/40">the line a pet is on — its glow colour in the world</span>
      </div>

      <div className="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {PETS.map((pet, i) => (
          <Reveal key={pet.key} delay={(i % 4) * 60} className="glass card-lift rounded-sm p-4">
            <div className="flex items-start gap-3">
              <Face pet={pet} tier={tier} />
              <div className="min-w-0">
                <h3 className="font-display text-lg leading-tight font-semibold text-bone">{pet.name}</h3>
                <span
                  className={`mt-1.5 inline-block rounded-sm border px-1.5 py-0.5 font-code text-[9.5px] tracking-[0.16em] uppercase ${RARITY_TONE[pet.rarity]}`}
                >
                  {PET_RARITIES[pet.rarity].label}
                </span>
                <p className="mt-1.5 font-code text-[10.5px] text-bone/45">map {pet.map}</p>
              </div>
            </div>

            <p className="mt-4 font-code text-[12px] text-leaf">
              +<span className="tabular">{formatMult(petMultiplier(pet, tier))}</span> multiplier
            </p>
            <ul className="mt-2 space-y-0.5">
              {pet.effects.map((e) => (
                <li key={e.name} className="font-code text-[11.5px] text-bone/60">
                  <span className="text-[#7fd8ff]">◆</span> {e.name} {ROMAN[effectLevel(e.level, tier)]}
                </li>
              ))}
            </ul>
            <div className="mt-3 flex items-baseline justify-between border-t border-leaf/10 pt-2.5 font-code text-[10.5px]">
              <span className="text-bone/40">crate chance</span>
              <span className="tabular text-bone/70">{petChance(pet).toFixed(0)}%</span>
            </div>
            <div className="flex items-baseline justify-between font-code text-[10.5px]">
              <span className="text-bone/40">sells for</span>
              <span className="tabular text-wheat/85">{petSell(pet, tier).toLocaleString("en-US")}</span>
            </div>
          </Reveal>
        ))}
      </div>
    </div>
  );
}

/* ───────────────────────── the crate reel ───────────────────────── */

const WINDOW = 11;
const HALF = 5;
const SPACING = 88;
const DURATION = 5200; // the demo is quicker than the plugin's 8 s

type Win = { pet: Pet; tier: PetTierKey; pity: boolean };

function rollPet(mapId: 1 | 2, pity: boolean): Win {
  const roll = Math.random() * 100;
  const rarity: PetRarityKey = pity ? "legendary" : roll < 76 ? "normal" : roll < 96 ? "rare" : "legendary";
  const pool = PETS.filter((p) => p.map === mapId && p.rarity === rarity);
  const tierRoll = Math.random() * 100;
  const tier: PetTierKey = tierRoll < 0.2 ? "rainbow" : tierRoll < 2.2 ? "golden" : "normal";
  return { pet: pool[Math.floor(Math.random() * pool.length)], tier, pity };
}

function Reel() {
  const [mapId, setMapId] = useState<1 | 2>(1);
  const [coins, setCoins] = useState(3000);
  const [rebirths, setRebirths] = useState(0);
  const [pity, setPity] = useState(0);
  const [owned, setOwned] = useState(0);
  const [rolling, setRolling] = useState(false);
  const [offset, setOffset] = useState(0);
  const [win, setWin] = useState<Win | null>(null);
  const [message, setMessage] = useState("");
  const target = useRef(36);
  const seed = useRef(1);
  const frame = useRef(0);
  const winRef = useRef<Win | null>(null);

  const map = PET_MAPS.find((m) => m.id === mapId) ?? PET_MAPS[0];
  const pool = useMemo(() => PETS.filter((p) => p.map === mapId), [mapId]);

  useEffect(() => () => cancelAnimationFrame(frame.current), []);

  const petAt = (entry: number): Pet => {
    if (entry === target.current && winRef.current) return winRef.current.pet;
    let h = Math.imul(entry, 0x9e3779b1) ^ seed.current;
    h ^= h >>> 15;
    return pool[((h % pool.length) + pool.length) % pool.length];
  };

  const start = () => {
    if (rolling) return;
    if (rebirths < map.rebirths) return setMessage(`Locked — this crate needs ${map.rebirths} rebirth.`);
    if (coins < map.cost) return setMessage(`Not enough Farm Coins — ${map.cost} needed.`);
    const forced = pity + 1 >= 40;
    const result = rollPet(mapId, forced);
    winRef.current = result;
    target.current = 34 + Math.floor(Math.random() * 8);
    seed.current = Math.floor(Math.random() * 1e9);
    setCoins((c) => c - map.cost);
    setWin(null);
    setMessage("");
    setRolling(true);
    setOffset(0);

    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const begin = performance.now();
    const step = (now: number) => {
      const t = reduce ? 1 : (now - begin) / DURATION;
      setOffset(target.current * reelProgress(t));
      if (t < 1) {
        frame.current = requestAnimationFrame(step);
        return;
      }
      setRolling(false);
      setWin(result);
      setPity(result.pet.rarity === "legendary" ? 0 : pity + 1);
      setOwned((n) => n + 1);
    };
    frame.current = requestAnimationFrame(step);
  };

  const base = Math.floor(offset) - HALF;
  const entries = Array.from({ length: WINDOW }, (_, k) => base + k);

  return (
    <div className="glass rounded-sm p-5 md:p-7">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="group" aria-label="Crate">
          {PET_MAPS.map((m) => (
            <button
              key={m.id}
              type="button"
              disabled={rolling}
              onClick={() => {
                setMapId(m.id);
                setWin(null);
                setMessage("");
                setOffset(0);
              }}
              aria-pressed={mapId === m.id}
              className={`rounded-sm border px-3 py-1.5 font-code text-[10.5px] tracking-[0.14em] uppercase transition disabled:opacity-50 ${
                mapId === m.id ? "border-leaf bg-leaf text-night" : "border-leaf/25 text-bone/60 hover:border-leaf/60"
              }`}
            >
              {m.name}
            </button>
          ))}
        </div>
        <p className="tabular font-code text-[12px] text-wheat">{coins.toLocaleString("en-US")} coins</p>
      </div>

      {/* the screen */}
      <div
        className="relative mt-5 h-44 overflow-hidden rounded-sm border border-leaf/15"
        style={{ background: "radial-gradient(ellipse at 50% 50%, #1b2a14, #070a06 75%)" }}
        aria-label="Crate reel"
      >
        {entries.map((entry) => {
          const x = (entry - offset) * SPACING;
          const focus = 1 + 0.35 * Math.max(0, 1 - Math.abs(x) / SPACING);
          const pet = petAt(entry);
          return (
            <img
              key={entry}
              src={FACE[pet.key]}
              alt=""
              aria-hidden="true"
              className="absolute top-1/2 left-1/2 rounded-sm"
              style={{
                width: 64,
                height: 64,
                imageRendering: "pixelated",
                transform: `translate(calc(-50% + ${x}px), -50%) scale(${focus})`,
                opacity: Math.max(0.15, 1 - Math.abs(x) / (SPACING * 5.4)),
              }}
            />
          );
        })}
        <div className="pointer-events-none absolute inset-x-0 top-1.5 text-center text-lg text-wheat" aria-hidden="true">
          ▼
        </div>
        <div className="pointer-events-none absolute inset-x-0 bottom-1.5 text-center text-lg text-wheat" aria-hidden="true">
          ▲
        </div>
        <div
          className="pointer-events-none absolute inset-y-0 left-0 w-24"
          style={{ background: "linear-gradient(90deg,#070a06,transparent)" }}
        />
        <div
          className="pointer-events-none absolute inset-y-0 right-0 w-24"
          style={{ background: "linear-gradient(270deg,#070a06,transparent)" }}
        />
      </div>

      <div className="mt-4 flex flex-wrap items-center gap-3">
        <button
          type="button"
          onClick={start}
          disabled={rolling}
          className="btn-glow rounded-sm bg-leaf px-6 py-3 font-display text-sm font-semibold text-night transition hover:bg-[#9df76a] disabled:cursor-wait disabled:opacity-60"
        >
          {rolling ? "rolling…" : `Open crate · ${map.cost}`}
        </button>
        <label className="flex items-center gap-2 font-code text-[11px] text-bone/60">
          <input
            type="checkbox"
            checked={rebirths > 0}
            disabled={rolling}
            onChange={(e) => setRebirths(e.target.checked ? 1 : 0)}
            className="accent-[#8cee4f]"
          />
          reborn once
        </label>
        <button
          type="button"
          onClick={() => setCoins((c) => c + 2000)}
          disabled={rolling}
          className="font-code text-[11px] tracking-[0.14em] text-bone/45 uppercase transition hover:text-leaf disabled:opacity-40"
        >
          +2000 coins
        </button>
        <span className="tabular ml-auto font-code text-[11px] text-bone/45">
          pity {pity}/40 · {owned}/50 pets
        </span>
      </div>

      <div className="mt-4 min-h-14" aria-live="polite">
        {message && <p className="font-code text-[12px] text-[#ff9b9b]">{message}</p>}
        {win && (
          <div className="flex items-center gap-4 rounded-sm border border-leaf/20 bg-leaf/[0.04] p-3">
            <Face pet={win.pet} tier={win.tier} size={56} />
            <div>
              <p className="font-display text-lg font-semibold text-bone">
                {win.tier !== "normal" && <span className="text-wheat">{win.tier} </span>}
                {win.pet.name}
                {win.pity && <span className="ml-2 font-code text-[10px] text-leaf">pity</span>}
              </p>
              <p className="font-code text-[11.5px] text-bone/55">
                {PET_RARITIES[win.pet.rarity].label} · +{formatMult(petMultiplier(win.pet, win.tier))} multiplier · sells for{" "}
                {petSell(win.pet, win.tier).toLocaleString("en-US")}
              </p>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

/* ───────────────────────── the machine ───────────────────────── */

function Machine() {
  const [type, setType] = useState("fox");
  const [from, setFrom] = useState<PetTierKey>("normal");
  const [count, setCount] = useState(3);
  const [outcome, setOutcome] = useState<null | { ok: boolean; chance: number; count: number }>(null);
  const pet = PETS.find((p) => p.key === type) ?? PETS[0];
  const to: PetTierKey = from === "normal" ? "golden" : "rainbow";
  const chance = fusionChance(count);

  const fuse = () => setOutcome({ ok: Math.random() < chance, chance, count });

  return (
    <div className="glass rounded-sm p-5 md:p-7">
      <div className="flex flex-wrap gap-2" role="group" aria-label="Pet">
        {PETS.map((p) => (
          <button
            key={p.key}
            type="button"
            onClick={() => {
              setType(p.key);
              setOutcome(null);
            }}
            aria-pressed={type === p.key}
            aria-label={p.name}
            className={`rounded-sm p-1 transition ${type === p.key ? "bg-leaf/20 ring-1 ring-leaf" : "opacity-60 hover:opacity-100"}`}
          >
            <img src={FACE[p.key]} alt="" width={36} height={36} style={{ imageRendering: "pixelated" }} />
          </button>
        ))}
      </div>

      <div className="mt-5 flex flex-wrap items-center gap-2">
        {(["normal", "golden"] as PetTierKey[]).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => {
              setFrom(t);
              setOutcome(null);
            }}
            aria-pressed={from === t}
            className={`rounded-full border px-3.5 py-1.5 font-code text-[10.5px] tracking-[0.14em] uppercase transition ${
              from === t ? "border-leaf bg-leaf text-night" : "border-leaf/25 text-bone/60 hover:border-leaf/60"
            }`}
          >
            {t} → {t === "normal" ? "golden" : "rainbow"}
          </button>
        ))}
      </div>

      <div className="mt-5 flex items-center gap-1 sm:gap-1.5" role="group" aria-label="How many pets">
        {[1, 2, 3, 4, 5].map((n) => (
          <button
            key={n}
            type="button"
            onClick={() => {
              setCount(n);
              setOutcome(null);
            }}
            aria-pressed={count === n}
            className={`flex h-10 w-9 shrink-0 items-center justify-center rounded-sm border transition sm:h-14 sm:w-14 ${
              n <= count ? "border-leaf/60 bg-leaf/10" : "border-white/10 bg-white/[0.02] opacity-50"
            }`}
          >
            {n <= count ? (
              <img src={FACE[type]} alt="" width={36} height={36} className="h-6 w-6 sm:h-9 sm:w-9" style={{ imageRendering: "pixelated" }} />
            ) : (
              <span className="font-code text-[11px] text-bone/40">{n}</span>
            )}
          </button>
        ))}
        <span className="mx-1 text-bone/30 sm:mx-3">→</span>
        <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-sm border border-wheat/30 bg-wheat/[0.06] sm:h-14 sm:w-14">
          <Face pet={pet} tier={to} size={40} />
        </div>
      </div>

      <div className="mt-5 flex flex-wrap items-center gap-4">
        <p className="tabular font-display text-4xl font-semibold text-bone">
          {Math.round(chance * 100)}
          <span className="font-code text-base text-bone/50">%</span>
        </p>
        <p className="max-w-xs font-code text-[11.5px] leading-relaxed text-bone/55">
          {count === 5
            ? "five of a kind: a certain upgrade"
            : `each pet fewer takes 20% off — and a failed fusion loses all ${count}`}
        </p>
        <button
          type="button"
          onClick={fuse}
          className="ml-auto rounded-sm border border-wheat/50 px-5 py-2.5 font-code text-[11px] tracking-[0.14em] text-wheat uppercase transition hover:bg-wheat hover:text-night"
        >
          fuse {count}
        </button>
      </div>

      <p className="mt-4 min-h-6 font-code text-[12.5px]" aria-live="polite">
        {outcome &&
          (outcome.ok ? (
            <span className="text-leaf">
              Success — {outcome.count} {pet.name} became one {to} {pet.name}.
            </span>
          ) : (
            <span className="text-[#ff9b9b]">
              Failed — the {outcome.count} {pet.name} were lost ({Math.round(outcome.chance * 100)}% was not enough).
            </span>
          ))}
      </p>
    </div>
  );
}

/* ───────────────────────── the crate block ───────────────────────── */

const BLOCKS = [
  { name: "Grass block", rgb: 0x7fb238 },
  { name: "Gold block", rgb: 0xfaee4d },
  { name: "Lapis block", rgb: 0x4a80ff },
  { name: "Crimson planks", rgb: 0x943f61 },
  { name: "Glass", rgb: 0x000000 }, // no colour of its own → takes the crate's
];

const hex = (n: number) => `#${n.toString(16).padStart(6, "0")}`;

/** What one player sees of the crate: either the crate, or (while they roll) the clear space the reel plays in. */
function CrateScreen({
  label,
  hidden,
  glow,
  colour,
  colourless,
  dark,
  name,
  cost,
  rebirths,
  vertical,
  view,
}: {
  label: string;
  hidden: boolean;
  glow: number;
  colour: number;
  colourless: boolean;
  dark: boolean;
  name: string;
  cost: number;
  rebirths: number;
  vertical: boolean;
  view: number;
}) {
  // An upright sign seen from above is foreshortened by cos(angle); a billboard that tilts to face you is not.
  const squash = vertical ? Math.cos((view * Math.PI) / 180) : 1;
  return (
    <div>
      <p className="mb-1.5 font-code text-[10px] tracking-[0.18em] text-bone/45 uppercase">{label}</p>
      <div
        className="relative flex h-64 flex-col items-center justify-end overflow-hidden rounded-sm pb-9"
        style={{ background: "radial-gradient(ellipse at 50% 100%, #1b2a14, #070a06 70%)" }}
      >
        {hidden ? (
          <>
            <div className="mb-3 flex items-center gap-2" aria-label="The reel, with nothing in front of it">
              {[0, 1, 2, 3, 4].map((i) => (
                <img
                  key={i}
                  src={[chick, piglet, fox, unicorn, bee][i]}
                  alt=""
                  width={i === 2 ? 52 : 38}
                  height={i === 2 ? 52 : 38}
                  style={{ imageRendering: "pixelated", opacity: i === 2 ? 1 : 0.55 }}
                />
              ))}
            </div>
            <p className="font-code text-[11px] text-leaf">▲ the reel plays here — the crate is out of the way</p>
          </>
        ) : (
          <>
            <div
              className="mb-5 origin-bottom text-center font-display leading-snug transition-transform duration-200"
              style={{ transform: `scaleY(${squash})` }}
              aria-label="Crate hologram"
            >
              <p className="text-[16px] font-bold" style={{ color: "#c6f25a" }}>
                {name}
              </p>
              <p className="font-code text-[11px] text-bone/60">Pet Crate</p>
              <p className="font-code text-[12px] font-semibold text-wheat">{cost} Farm Coins</p>
              {rebirths > 0 && <p className="font-code text-[11px] text-[#ff6b6b]">Needs {rebirths} rebirth</p>}
              <p className="font-code text-[11px] text-leaf">Right-click to open</p>
            </div>
            <div
              role="img"
              aria-label={`${dark ? "Dark" : "Bright"} crate block, glowing ${hex(glow)}`}
              className="h-[64px] w-[64px] transition-all duration-300"
              style={{
                background: colourless ? "rgba(255,255,255,0.05)" : hex(colour),
                filter: dark ? "brightness(0.16)" : "none",
                boxShadow: `0 0 0 3px ${hex(glow)}, 0 0 26px 5px ${hex(glow)}99`,
              }}
            />
          </>
        )}
      </div>
    </div>
  );
}

function CrateDemo() {
  const [block, setBlock] = useState(0);
  const [mapId, setMapId] = useState<1 | 2>(1);
  const [rolling, setRolling] = useState(false);
  const [dark, setDark] = useState(false);
  const [vertical, setVertical] = useState(true);
  const [view, setView] = useState(50);
  const b = BLOCKS[block];
  const map = PET_MAPS.find((m) => m.id === mapId) ?? PET_MAPS[0];
  const glow = glowFor(b.rgb, mapId === 1 ? 0x8cee4f : 0xc084fc);
  const colourless = b.rgb === 0;
  const shared = { glow, colour: b.rgb, colourless, dark, name: map.name, cost: map.cost, rebirths: map.rebirths, vertical, view };

  return (
    <div className="glass rounded-sm p-5 md:p-7">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="group" aria-label="Block">
          {BLOCKS.map((x, i) => (
            <button
              key={x.name}
              type="button"
              onClick={() => setBlock(i)}
              aria-pressed={block === i}
              className={`flex items-center gap-2 rounded-sm border px-2.5 py-1.5 font-code text-[10.5px] tracking-[0.1em] uppercase transition ${
                block === i ? "border-leaf bg-leaf/10 text-leaf" : "border-leaf/20 text-bone/55 hover:border-leaf/50"
              }`}
            >
              <span
                className="h-3 w-3 border border-white/20"
                style={{ background: x.rgb === 0 ? "transparent" : hex(x.rgb) }}
                aria-hidden="true"
              />
              {x.name}
            </button>
          ))}
        </div>
        <div className="flex gap-2" role="group" aria-label="Crate">
          {PET_MAPS.map((m) => (
            <button
              key={m.id}
              type="button"
              onClick={() => setMapId(m.id)}
              aria-pressed={mapId === m.id}
              className={`rounded-sm border px-2.5 py-1.5 font-code text-[10.5px] tracking-[0.1em] uppercase transition ${
                mapId === m.id ? "border-wheat bg-wheat text-night" : "border-wheat/30 text-bone/55 hover:border-wheat/60"
              }`}
            >
              map {m.id}
            </button>
          ))}
        </div>
      </div>

      <div className="mt-4 flex flex-wrap items-center gap-x-6 gap-y-2 font-code text-[11.5px] text-bone/65">
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={rolling} onChange={(e) => setRolling(e.target.checked)} className="accent-[#8cee4f]" />
          I am opening it (the spin is playing)
        </label>
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={dark} onChange={(e) => setDark(e.target.checked)} className="accent-[#8cee4f]" />
          show the old dark glow
        </label>
        <span className="flex items-center gap-2">
          hologram
          {(["vertical", "center"] as const).map((mode) => (
            <button
              key={mode}
              type="button"
              onClick={() => setVertical(mode === "vertical")}
              aria-pressed={vertical === (mode === "vertical")}
              className={`rounded-sm border px-2 py-0.5 text-[10px] tracking-[0.12em] uppercase transition ${
                vertical === (mode === "vertical") ? "border-leaf bg-leaf text-night" : "border-leaf/25 text-bone/55"
              }`}
            >
              {mode}
            </button>
          ))}
        </span>
        <label className="flex items-center gap-2">
          looking down
          <input
            type="range"
            min={0}
            max={70}
            value={view}
            onChange={(e) => setView(Number(e.target.value))}
            aria-label="How far down you are looking at the hologram"
            className="w-28 accent-[#8cee4f]"
          />
          <span className="tabular w-8 text-wheat">{view}°</span>
        </label>
      </div>

      <div className={`mt-4 grid gap-3 ${rolling ? "sm:grid-cols-2" : ""}`}>
        <CrateScreen label={rolling ? "your screen — rolling" : "what everyone sees"} hidden={rolling} {...shared} />
        {rolling && <CrateScreen label="everyone else — unchanged" hidden={false} {...shared} />}
      </div>

      <p className="mt-4 font-code text-[11.5px] leading-relaxed text-bone/55">
        glow <span style={{ color: hex(glow) }}>{hex(glow)}</span>
        {colourless
          ? " — this block has no colour of its own, so it takes the crate's"
          : " — the block's own colour, lifted only if it was too dark to read"}
        , drawn at full brightness: the glow block stands inside the real one, where there is no light, so with natural
        light it came out almost black. Hidden while you roll with a client-side air block plus hideEntity — nothing changes
        in the world, so everybody else keeps seeing and using it. The hologram is a <span className="text-leaf">vertical</span>{" "}
        billboard: it turns to face you sideways but stays upright, so from above it is foreshortened instead of tilting
        back at you.
      </p>
    </div>
  );
}

/* ───────────────────────── following: behind you, below your eyes ───────────────────────── */

function FollowDemo() {
  const [yaw, setYaw] = useState(35);
  const [count, setCount] = useState(3);
  const [old, setOld] = useState(false);

  const SCALE = 56; // px per block
  const rad = (yaw * Math.PI) / 180;
  const fx = -Math.sin(rad);
  const fz = Math.cos(rad);
  const rows = Array.from({ length: count }, (_, i) => {
    const spot = old ? oldPetSpot(i) : petSpot(i, count);
    const at = petWorld(yaw, spot);
    return { i, at, along: petAlongForward(yaw, spot), centre: HEAD_TOP + spot.up };
  });
  const dir = (deg: number) => [-Math.sin((deg * Math.PI) / 180), Math.cos((deg * Math.PI) / 180)];
  const [lx, lz] = dir(yaw - 36);
  const [rx, rz] = dir(yaw + 36);
  const reach = 138;

  return (
    <div className="glass rounded-sm p-5 md:p-7">
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex gap-1.5" role="group" aria-label="Pets worn">
          {[1, 2, 3].map((n) => (
            <button
              key={n}
              type="button"
              onClick={() => setCount(n)}
              aria-pressed={count === n}
              className={`h-8 w-8 rounded-sm border font-code text-[12px] transition ${
                count === n ? "border-leaf bg-leaf text-night" : "border-leaf/25 text-bone/60 hover:border-leaf/60"
              }`}
            >
              {n}
            </button>
          ))}
        </div>
        <label className="flex items-center gap-2 font-code text-[11px] text-bone/65">
          turn
          <input
            type="range"
            min={-180}
            max={179}
            value={yaw}
            onChange={(e) => setYaw(Number(e.target.value))}
            aria-label="Which way you are looking"
            className="w-44 accent-[#8cee4f]"
          />
          <span className="tabular w-12 text-wheat">{yaw}°</span>
        </label>
        <label className="flex items-center gap-2 font-code text-[11px] text-bone/65">
          <input type="checkbox" checked={old} onChange={(e) => setOld(e.target.checked)} className="accent-[#ff6b6b]" />
          show the old layout
        </label>
      </div>

      <div className="mt-4 grid items-center gap-5 md:grid-cols-[minmax(0,300px)_minmax(0,1fr)]">
        <svg viewBox="-150 -150 300 300" className="mx-auto h-72 w-72" role="img" aria-label="Top-down view of you and your pets">
          <rect x="-150" y="-150" width="300" height="300" fill="#0b0f0a" />
          {[40, 90, 140].map((r) => (
            <circle key={r} r={r} fill="none" stroke="#8cee4f" strokeOpacity="0.08" />
          ))}
          <polygon
            points={`0,0 ${lx * reach},${lz * reach} ${rx * reach},${rz * reach}`}
            fill="#f7ce46"
            fillOpacity="0.09"
            stroke="#f7ce46"
            strokeOpacity="0.35"
            strokeDasharray="3 4"
          />
          <text x="0" y="-136" textAnchor="middle" fontSize="10" fill="#e6f2df" fillOpacity="0.4" fontFamily="monospace">
            N
          </text>
          <line x1="0" y1="0" x2={fx * 34} y2={fz * 34} stroke="#f7ce46" strokeWidth="3" strokeLinecap="round" />
          <circle r="13" fill="#233318" stroke="#8cee4f" strokeWidth="2" />
          <text x="0" y="4" textAnchor="middle" fontSize="9" fill="#e6f2df" fontFamily="monospace">
            you
          </text>
          {rows.map((r) => {
            const bad = r.along >= -0.001 || r.centre > EYES;
            return (
              <g key={r.i}>
                <rect
                  x={r.at.x * SCALE - 9}
                  y={r.at.z * SCALE - 9}
                  width="18"
                  height="18"
                  rx="2"
                  fill={bad ? "#ff6b6b" : "#4fffa8"}
                  fillOpacity="0.9"
                />
                <text x={r.at.x * SCALE} y={r.at.z * SCALE + 4} textAnchor="middle" fontSize="10" fill="#070a06" fontFamily="monospace">
                  {r.i + 1}
                </text>
              </g>
            );
          })}
        </svg>

        <ul className="space-y-2">
          {rows.map((r) => {
            const behind = r.along < -0.001;
            const low = r.centre < EYES;
            return (
              <li key={r.i} className="rounded-sm border border-white/10 bg-night/50 px-3 py-2 font-code text-[11.5px]">
                <span className="text-bone/85">pet {r.i + 1}</span>
                <span className={`ml-3 ${behind ? "text-leaf" : "text-[#ff6b6b]"}`}>
                  {behind ? `✔ ${(-r.along).toFixed(2)} behind you` : "✘ not behind you"}
                </span>
                <span className={`ml-3 ${low ? "text-leaf" : "text-[#ff6b6b]"}`}>
                  {low ? "✔" : "✘"} centre {r.centre.toFixed(2)} · eyes {EYES}
                </span>
                {!low && <span className="ml-2 text-[#ff9b9b]">over the camera</span>}
              </li>
            );
          })}
          <li className="font-code text-[10.5px] leading-relaxed text-bone/45">
            The dashed wedge is roughly what you see. A pet is pinned to the way you face, so as you turn it swings round
            you and stays behind. The turning is a client-side glide between keyframes, not a step every few ticks.
          </li>
        </ul>
      </div>
    </div>
  );
}

/* ───────────────────────── section ───────────────────────── */

export function Pets() {
  return (
    <section id="pets" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="/petinv · /petmachine · /petblock"
            title={
              <>
                Eight pets, <span className="text-leaf">three lines</span>, one multiplier.
              </>
            }
            lead={
              <>
                A pet is a player head wearing its own skin, riding behind you, below your eyes — no teleporting, so it costs
                nothing however many people have one. Wear up to three of the fifty you can keep: each adds to your
                multiplier and grants potion effects, and glows white, gold or rainbow for its line. Rebirth does not
                take them away.
              </>
            }
          />
        </Reveal>

        <div className="mt-12">
          <Roster />
        </div>

        <Reveal className="mt-12">
          <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
            Shift + left-click: take your pet with you
          </h3>
          <PetTrade />
        </Reveal>

        <Reveal className="mt-16">
          <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
            following — always behind you, never in front of the camera
          </h3>
          <FollowDemo />
        </Reveal>

        <div className="mt-6 grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,0.85fr)]">
          <Reveal>
            <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
              the crate — the view locks, the strip slides, then slowly stops
            </h3>
            <Reel />
          </Reveal>
          <Reveal delay={90}>
            <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
              the machine — five of a kind is certain
            </h3>
            <Machine />
          </Reveal>
        </div>

        <Reveal className="mt-6">
          <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
            the crate block — glows in its own colour, with a hologram
          </h3>
          <CrateDemo />
        </Reveal>

        <Reveal className="mt-6">
          <h3 className="mb-3 font-code text-[11px] tracking-[0.22em] text-leaf uppercase">
            the three panels — balanced, and almost no glass
          </h3>
          <GuiPreview />
        </Reveal>

        <div className="mt-6 grid gap-3 md:grid-cols-3">
          {[
            ["3 worn · 50 kept", "Left-click equips, right-click sells, Shift + left-click withdraws a tradeable head. Shift + right-click locks a pet against withdrawing, selling and fusing."],
            ["500 and 1000 coins", "Map 1 is open to all. Map 2 needs a rebirth, costs double, and its pets sell for double. Crates are blocks you place with /petblock."],
            ["no coin machine", "Selling a pet pays about half of what a roll cost on average, and five pets always sell for more than the one they fuse into."],
          ].map(([title, body]) => (
            <div key={title} className="glass rounded-sm p-4">
              <p className="font-display text-base font-semibold text-bone">{title}</p>
              <p className="mt-1.5 text-[13px] leading-relaxed text-bone/55">{body}</p>
            </div>
          ))}
        </div>
      </div>
    </section>
  );
}
