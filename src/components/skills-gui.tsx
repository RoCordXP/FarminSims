import { useState } from "react";
import {
  MAX_LEVEL,
  SKILLS,
  costFor,
  perkAt,
  penaltyAt,
  totalCost,
  type Skill,
} from "../data";
import { Reveal, SectionHead } from "./ui";

/* ─── geometry taken straight from gui/SkillsGui.java ───
   SIZE = 54 · WALLET_SLOT = 4 · SKILL_SLOTS = {20..24, 29..33} · INFO_SLOT = 49
   frame = first/last column + last row, alternating gray / lime panes      */
const SIZE = 54;
const WALLET_SLOT = 4;
const SKILL_SLOTS = [20, 21, 22, 23, 24, 29, 30, 31, 32, 33];
const TREE_TOTAL = SKILLS.reduce((n, s) => n + totalCost(s), 0);
const INFO_SLOT = 49;
const START_COINS = 1240;

const isFrame = (slot: number) => slot % 9 === 0 || slot % 9 === 8 || slot >= 45;

const SLOT_STYLE: React.CSSProperties = {
  background: "#8b8b8b",
  boxShadow: "inset 2px 2px 0 #373737, inset -2px -2px 0 #ffffff",
};

const paneStyle = (slot: number): React.CSSProperties => ({
  background: slot % 2 === 0 ? "#a4d06a" : "#8d978d",
  boxShadow: "inset 0 0 0 1px rgba(255,255,255,0.35), inset 0 0 0 2px rgba(0,0,0,0.18)",
});

const MC_BUTTON = (on: boolean): React.CSSProperties => ({
  background: on ? "#7bb34a" : "#6f6f6f",
  boxShadow: "inset 2px 2px 0 rgba(255,255,255,0.5), inset -2px -2px 0 rgba(0,0,0,0.45)",
});

const GLINT =
  "linear-gradient(135deg, rgba(186,132,255,0.55) 0%, rgba(96,44,180,0.3) 38%, rgba(255,255,255,0.3) 52%, rgba(150,80,255,0.5) 100%)";

/* ─── hand-drawn blocky item icons, 16×16 like the texture atlas ─── */

function ItemIcon({ name }: { name: string }) {
  const p = { viewBox: "0 0 16 16", style: { width: "64%", height: "64%" } } as const;
  switch (name) {
    case "BONE_MEAL":
      return (
        <svg {...p} aria-hidden="true">
          <g fill="#efefef">
            <rect x="3" y="9" width="10" height="4" />
            <rect x="4" y="7" width="8" height="2" />
            <rect x="6" y="5" width="4" height="2" />
          </g>
          <g fill="#c6c6c6">
            <rect x="5" y="10" width="2" height="2" />
            <rect x="9" y="8" width="2" height="2" />
          </g>
        </svg>
      );
    case "GOLDEN_HOE":
      return (
        <svg {...p} aria-hidden="true">
          <g fill="#6f431c">
            <rect x="4" y="5" width="2" height="2" />
            <rect x="6" y="7" width="2" height="2" />
            <rect x="8" y="9" width="2" height="2" />
            <rect x="10" y="11" width="2" height="2" />
          </g>
          <rect x="7" y="3" width="7" height="2" fill="#f7ce46" />
          <rect x="12" y="5" width="2" height="3" fill="#f7ce46" />
          <rect x="8" y="3" width="5" height="1" fill="#ffe9a8" />
        </svg>
      );
    case "AMETHYST_SHARD":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="7" y="3" width="3" height="10" fill="#a855e8" />
          <rect x="5" y="6" width="2" height="6" fill="#8a3fc9" />
          <rect x="10" y="5" width="2" height="7" fill="#c98cf0" />
          <rect x="8" y="4" width="1" height="6" fill="#e9caff" />
          <rect x="6" y="13" width="5" height="1" fill="#6d2aa6" />
        </svg>
      );
    case "GOLD_INGOT":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="3" y="7" width="10" height="5" fill="#f7ce46" />
          <rect x="4" y="6" width="8" height="1" fill="#ffe9a8" />
          <rect x="4" y="12" width="8" height="1" fill="#c99a1e" />
          <rect x="5" y="7" width="2" height="4" fill="#ffe9a8" opacity="0.75" />
        </svg>
      );
    case "ENCHANTED_GOLDEN_APPLE":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="7" y="2" width="2" height="4" fill="#6f431c" />
          <rect x="9" y="3" width="4" height="2" fill="#8cee4f" />
          <rect x="4" y="6" width="8" height="7" fill="#f7ce46" />
          <rect x="5" y="7" width="2" height="3" fill="#ffe9a8" />
          <rect x="4" y="6" width="8" height="7" fill="#b06ae0" opacity="0.5" />
        </svg>
      );
    case "EXPERIENCE_BOTTLE":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="6" y="2" width="4" height="2" fill="#8a6a3a" />
          <rect x="6" y="4" width="4" height="2" fill="#cfe8f2" />
          <rect x="4" y="6" width="8" height="7" fill="#7ee05a" />
          <rect x="5" y="7" width="2" height="3" fill="#c8ff9d" />
          <rect x="4" y="13" width="8" height="1" fill="#3f8f2a" />
        </svg>
      );
    case "COOKED_BEEF":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="3" y="5" width="10" height="7" fill="#8a4b27" />
          <rect x="4" y="4" width="8" height="1" fill="#a85f33" />
          <rect x="4" y="7" width="3" height="2" fill="#5e2f16" />
          <rect x="9" y="9" width="3" height="2" fill="#c47a45" />
        </svg>
      );
    case "EMERALD":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="6" y="3" width="4" height="1" fill="#9dffb6" />
          <rect x="5" y="4" width="6" height="8" fill="#2fd16a" />
          <rect x="6" y="5" width="2" height="4" fill="#9dffb6" />
          <rect x="6" y="12" width="4" height="1" fill="#14733a" />
        </svg>
      );
    case "LIGHTNING_ROD":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="7" y="2" width="2" height="2" fill="#f3b27a" />
          <rect x="7" y="4" width="2" height="9" fill="#c9783a" />
          <rect x="6" y="13" width="4" height="1" fill="#8a4b27" />
          <rect x="7" y="4" width="1" height="8" fill="#e9a366" />
        </svg>
      );
    case "NETHER_STAR":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="7" y="2" width="2" height="12" fill="#e9e9ff" />
          <rect x="2" y="7" width="12" height="2" fill="#e9e9ff" />
          <rect x="5" y="5" width="6" height="6" fill="#ffffff" />
          <rect x="6" y="6" width="4" height="4" fill="#b9b9ff" />
        </svg>
      );
    case "COIN":
      return (
        <svg {...p} aria-hidden="true">
          <rect x="4" y="4" width="8" height="8" fill="#f7ce46" />
          <rect x="6" y="6" width="4" height="4" fill="#c99a1e" />
          <rect x="5" y="5" width="2" height="2" fill="#ffe9a8" />
        </svg>
      );
    default: /* BOOK */
      return (
        <svg {...p} aria-hidden="true">
          <rect x="3" y="4" width="10" height="8" fill="#7a4a1f" />
          <rect x="4" y="5" width="8" height="6" fill="#e8e2d0" />
          <rect x="7" y="5" width="1" height="6" fill="#b9b2a0" />
        </svg>
      );
  }
}

function statusOf(lv: number, coins: number, skill: Skill): "maxed" | "ready" | "locked" {
  if (lv >= MAX_LEVEL) return "maxed";
  return coins >= costFor(skill, lv + 1) ? "ready" : "locked";
}

export function Skills() {
  const [levels, setLevels] = useState<Record<string, number>>(
    Object.fromEntries(SKILLS.map((s) => [s.id, 0])),
  );
  const [coins, setCoins] = useState(START_COINS);
  const [selected, setSelected] = useState<string>(SKILLS[0].id);

  const skill = SKILLS.find((s) => s.id === selected) ?? SKILLS[0];
  const lv = levels[skill.id];
  const status = statusOf(lv, coins, skill);
  const nextCost = lv >= MAX_LEVEL ? 0 : costFor(skill, lv + 1);
  const mastery = Object.values(levels).reduce((a, b) => a + b, 0);

  const buy = () => {
    if (status !== "ready") return;
    setCoins((c) => c - nextCost);
    setLevels((m) => ({ ...m, [skill.id]: Math.min(MAX_LEVEL, m[skill.id] + 1) }));
  };

  const reset = () => {
    setLevels(Object.fromEntries(SKILLS.map((s) => [s.id, 0])));
    setCoins(START_COINS);
  };

  const bar = "■".repeat(lv) + "□".repeat(MAX_LEVEL - lv);

  return (
    <section id="skills" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="/skills · SkillsGui.java · 54 slots"
            title={
              <>
                Ten skills, five levels each, <span className="text-wheat">real trade-offs</span>.
              </>
            }
            lead={
              <>
                Every node is a genuine bargain: the perk scales up with each level, so does the
                penalty — Green Thumb against Fortune Seeker and Midas Touch against Bountiful
                Harvest cancel each other out, so the interesting builds are the lopsided ones.
                Mastering the whole tree runs to roughly <span className="text-wheat">{TREE_TOTAL.toLocaleString("en-US")} Farm Coins</span>.
              </>
            }
          />
        </Reveal>

        <div className="mt-12 grid items-start gap-6 lg:grid-cols-[minmax(0,560px)_minmax(0,1fr)]">
          {/* ── the inventory itself ── */}
          <Reveal>
            <div
              className="w-full p-2.5"
              style={{
                background: "#c6c6c6",
                boxShadow: "inset 3px 3px 0 #ffffff, inset -3px -3px 0 #555555, 0 30px 70px -30px #000",
              }}
            >
              <div className="mb-2 flex items-baseline justify-between px-1">
                <span className="font-code text-[11px]" style={{ color: "#3f3f3f" }}>
                  Farm Coin Skills
                </span>
                <span className="tabular font-code text-[11px]" style={{ color: "#3f3f3f" }}>
                  mastery {mastery}/{SKILLS.length * MAX_LEVEL}
                </span>
              </div>

              <div className="grid grid-cols-9 gap-[3px]">
                {Array.from({ length: SIZE }, (_, slot) => {
                  /* slot 49 sits inside the last row, so it must win over the frame */
                  if (slot === INFO_SLOT)
                    return (
                      <div key={slot} className="relative aspect-square" style={SLOT_STYLE}>
                        <span className="absolute inset-0 flex items-center justify-center">
                          <ItemIcon name="BOOK" />
                        </span>
                        <span
                          className="tabular absolute right-0.5 bottom-0 font-code text-[9px] font-bold"
                          style={{ color: "#fff", textShadow: "1px 1px 0 #3f3f3f" }}
                        >
                          {mastery}
                        </span>
                      </div>
                    );

                  if (isFrame(slot))
                    return <div key={slot} className="aspect-square" style={paneStyle(slot)} />;

                  if (slot === WALLET_SLOT)
                    return (
                      <div key={slot} className="relative aspect-square" style={SLOT_STYLE}>
                        <span className="absolute inset-0 flex items-center justify-center">
                          <ItemIcon name="COIN" />
                        </span>
                        <span
                          className="tabular absolute right-0.5 bottom-0 font-code text-[9px] font-bold"
                          style={{ color: "#fff", textShadow: "1px 1px 0 #3f3f3f" }}
                        >
                          {coins}
                        </span>
                      </div>
                    );

                  const idx = SKILL_SLOTS.indexOf(slot);
                  if (idx >= 0) {
                    const s = SKILLS[idx];
                    const sLv = levels[s.id];
                    const st = statusOf(sLv, coins, s);
                    const on = s.id === selected;
                    return (
                      <button
                        key={slot}
                        type="button"
                        onClick={() => setSelected(s.id)}
                        aria-pressed={on}
                        aria-label={`${s.name}, level ${sLv} of ${MAX_LEVEL}`}
                        className="relative aspect-square transition-transform hover:scale-[1.06] focus-visible:scale-[1.06]"
                        style={SLOT_STYLE}
                      >
                        <span
                          className="absolute inset-0 flex items-center justify-center"
                          style={{ opacity: st === "locked" ? 0.55 : 1 }}
                        >
                          <ItemIcon name={s.icon} />
                        </span>
                        {(st === "ready" || st === "maxed") && (
                          <span
                            className="pointer-events-none absolute inset-0"
                            style={{ background: GLINT, mixBlendMode: "screen", opacity: 0.75 }}
                          />
                        )}
                        {on && (
                          <span
                            className="pointer-events-none absolute inset-0"
                            style={{ boxShadow: "inset 0 0 0 2px #ffffff" }}
                          />
                        )}
                        <span
                          className="tabular absolute right-0.5 bottom-0 font-code text-[9px] font-bold"
                          style={{ color: "#fff", textShadow: "1px 1px 0 #3f3f3f" }}
                        >
                          {sLv}
                        </span>
                      </button>
                    );
                  }

                  return <div key={slot} className="aspect-square" style={SLOT_STYLE} />;
                })}
              </div>

              <p
                className="mt-2 px-1 font-code text-[10.5px] leading-snug"
                style={{ color: "#3f3f3f" }}
              >
                slots 20–24 and 29–33 hold the ten nodes · 4 is the wallet · 49 is mastery · frame alternates
                gray and lime panes
              </p>
            </div>
          </Reveal>

          {/* ── the tooltip / purchase terminal ── */}
          <Reveal delay={90} className="glass rounded-sm p-5 md:p-7">
            <div className="flex flex-wrap items-start justify-between gap-4 border-b border-leaf/12 pb-5">
              <div>
                <p className="font-code text-[10px] tracking-[0.2em] text-leaf/70 uppercase">
                  {skill.icon} · node {skill.id}
                </p>
                <h3 className="mt-2 font-display text-2xl font-semibold tracking-tight text-bone">
                  {skill.name}
                </h3>
              </div>
              <span
                className={`rounded-sm border px-2.5 py-1 font-code text-[10px] tracking-[0.16em] uppercase ${
                  status === "maxed"
                    ? "border-leaf/45 bg-leaf/10 text-leaf"
                    : status === "ready"
                      ? "border-wheat/45 bg-wheat/10 text-wheat"
                      : "border-white/15 bg-white/5 text-bone/50"
                }`}
              >
                {status}
              </span>
            </div>

            <p className="tabular mt-5 font-code text-[13px] text-bone/80">
              <span className="text-bone/45">level </span>
              <span className="text-leaf">{bar}</span>
              <span className="text-bone/45"> {lv}/{MAX_LEVEL}</span>
            </p>

            <dl className="mt-5 space-y-3">
              <div className="rounded-sm border border-leaf/15 bg-leaf/[0.05] px-4 py-3">
                <dt className="font-code text-[10px] tracking-[0.18em] text-leaf/70 uppercase">
                  perk at Lv.{Math.max(lv, 1)}
                </dt>
                <dd className="mt-1 text-sm text-bone/85">{perkAt(skill, Math.max(lv, 1))}</dd>
              </div>
              <div className="rounded-sm border border-[#ff6b6b]/25 bg-[#ff6b6b]/[0.06] px-4 py-3">
                <dt className="font-code text-[10px] tracking-[0.18em] text-[#ff9b9b]/80 uppercase">
                  penalty at Lv.{Math.max(lv, 1)}
                </dt>
                <dd className="mt-1 text-sm text-bone/85">{penaltyAt(skill, Math.max(lv, 1))}</dd>
              </div>
            </dl>

            <p className="mt-4 text-[13.5px] leading-relaxed text-bone/55">{skill.desc}</p>

            <div className="mt-6 flex flex-wrap items-center gap-3 border-t border-leaf/12 pt-5">
              <button
                type="button"
                onClick={buy}
                disabled={status !== "ready"}
                className="px-5 py-3 font-code text-[12px] font-bold tracking-[0.1em] uppercase disabled:cursor-not-allowed"
                style={{
                  ...MC_BUTTON(status === "ready"),
                  color: status === "ready" ? "#12100a" : "#bdbdbd",
                }}
              >
                {status === "maxed"
                  ? "maxed out"
                  : status === "ready"
                    ? `buy Lv.${lv + 1} · ${nextCost}`
                    : `need ${nextCost - coins} more`}
              </button>
              <button
                type="button"
                onClick={reset}
                className="font-code text-[11px] tracking-[0.14em] text-bone/50 uppercase transition hover:text-leaf"
              >
                reset build
              </button>
              <span className="tabular ml-auto font-code text-[12px] text-wheat">
                {coins.toLocaleString("en-US")} coins
              </span>
            </div>

            <p className="mt-4 font-code text-[11px] leading-relaxed text-bone/45">
              status flips maxed → ready → locked exactly as SkillsGui renders it, glint included.
            </p>
          </Reveal>
        </div>

        {/* ── the numbers, straight from the enum ── */}
        <Reveal delay={120} className="mt-6 overflow-x-auto">
          <table className="w-full min-w-[720px] border-collapse text-left">
            <thead>
              <tr className="border-b border-leaf/15 font-code text-[10px] tracking-[0.2em] text-bone/40 uppercase">
                <th className="py-3 pr-4 font-normal">skill</th>
                <th className="py-3 pr-4 font-normal">perk @ Lv.5</th>
                <th className="py-3 pr-4 font-normal">penalty @ Lv.5</th>
                <th className="py-3 pr-4 font-normal">icon</th>
                <th className="py-3 pr-4 text-right font-normal">Lv.1</th>
                <th className="py-3 text-right font-normal">0 → 5</th>
              </tr>
            </thead>
            <tbody>
              {SKILLS.map((s) => (
                <tr
                  key={s.id}
                  onClick={() => setSelected(s.id)}
                  className={`cursor-pointer border-b border-white/5 text-[13.5px] transition-colors hover:bg-leaf/[0.05] ${
                    s.id === selected ? "bg-leaf/[0.06]" : ""
                  }`}
                >
                  <td className="py-3 pr-4 font-medium text-bone">{s.name}</td>
                  <td className="py-3 pr-4 text-leaf/85">{perkAt(s, MAX_LEVEL)}</td>
                  <td className="py-3 pr-4 text-[#ff9b9b]/85">{penaltyAt(s, MAX_LEVEL)}</td>
                  <td className="py-3 pr-4 font-code text-[11px] text-bone/45">{s.icon}</td>
                  <td className="tabular py-3 pr-4 text-right font-code text-wheat/85">
                    {costFor(s, 1)}
                  </td>
                  <td className="tabular py-3 text-right font-code text-wheat">
                    {totalCost(s).toLocaleString("en-US")}
                  </td>
                </tr>
              ))}
              <tr className="text-[13.5px]">
                <td className="py-3 pr-4 font-code text-[11px] tracking-[0.16em] text-bone/45 uppercase">
                  full tree
                </td>
                <td colSpan={4} className="py-3 pr-4 text-[13px] text-bone/50">
                  cost of level n = base × n × (1 + 0.35 × (n−1)), floored at 10 coins
                </td>
                <td className="tabular py-3 text-right font-code font-bold text-wheat">{TREE_TOTAL.toLocaleString("en-US")}</td>
              </tr>
            </tbody>
          </table>
        </Reveal>
      </div>
    </section>
  );
}
