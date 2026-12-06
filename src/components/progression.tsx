import { useMemo, useState } from "react";
import { Reveal, SectionHead } from "./ui";
import {
  PROGRESSION,
  REBIRTH,
  addXp,
  formatMult,
  multiplierOf,
  rebirthRequirements,
  rebirthStatus,
  totalXpToMax,
  xpToNext,
} from "../data";

const MAX = PROGRESSION.maxLevel;

const COMMAND_CARDS: { cmd: string; who: "player" | "admin"; text: string }[] = [
  { cmd: "/rebirth", who: "player", text: "Opens the one-button panel. Needs farm level 100." },
  { cmd: "/setrebirth <player> <count>", who: "admin", text: "Sets the rebirth count — each is worth a permanent +2.0." },
  { cmd: "/multiplier set <player> <amount>", who: "admin", text: "The permanent multiplier. A rebirth keeps it." },
  { cmd: "/multiplierunlimit set <player> <amount>", who: "admin", text: "The non-permanent multiplier. A rebirth wipes it." },
  { cmd: "/multicard give <player> [amount]", who: "admin", text: "A paper card — right-click to add it to the permanent half." },
  { cmd: "/multiunlimitcard give <player> [amount]", who: "admin", text: "The same card, for the non-permanent half." },
];

type Segment = { label: string; value: number; color: string };

export function Progression() {
  const [level, setLevel] = useState(0);
  const [xp, setXp] = useState(0);
  const [rebirths, setRebirths] = useState(0);
  const [permanent, setPermanent] = useState(0);
  const [temporary, setTemporary] = useState(0);
  const [compound, setCompound] = useState(0);
  const [pet, setPet] = useState(0);
  const [money, setMoney] = useState(0);
  const [coins, setCoins] = useState(0);
  const [log, setLog] = useState<string[]>([]);

  const total = multiplierOf({ level, permanent, rebirths, temporary, compound, pet });
  const status = rebirthStatus(level, money, coins, true, rebirths);
  const requirement = rebirthRequirements(rebirths);
  const need = xpToNext(level);
  const progress = level >= MAX ? 100 : need === 0 ? 0 : (xp / need) * 100;
  const totalXp = useMemo(() => totalXpToMax(), []);

  const harvest = (n: number) => {
    const next = addXp(level, xp, n * PROGRESSION.xpPerHarvest);
    setLevel(next.level);
    setXp(next.xp);
  };

  const reborn = () => {
    if (!status.ready) return;
    setLog((l) =>
      [
        `Rebirth #${rebirths + 1} — level ${level} → 0, money and Farm Coins → 0, non-permanent ×${formatMult(temporary)} → 0. ` +
          `Kept: permanent ×${formatMult(permanent)}. Gained: +${PROGRESSION.perRebirth.toFixed(1)} permanent.`,
        ...l,
      ].slice(0, 3),
    );
    setLevel(0);
    setXp(0);
    setTemporary(0);
    setMoney(0);
    setCoins(0);
    setRebirths((r) => r + 1);
  };

  const reset = () => {
    setLevel(0);
    setXp(0);
    setRebirths(0);
    setPermanent(0);
    setTemporary(0);
    setCompound(0);
    setPet(0);
    setMoney(0);
    setCoins(0);
    setLog([]);
  };

  // What each source contributes before Compound Interest scales the lot.
  const parts: Segment[] = [
    { label: "base", value: 1, color: "#9aa5a0" },
    { label: "level", value: level * PROGRESSION.perLevel, color: "#8cee4f" },
    { label: "permanent", value: permanent, color: "#f7ce46" },
    { label: "rebirths", value: rebirths * PROGRESSION.perRebirth, color: "#ffb24a" },
    { label: "non-permanent", value: temporary, color: "#4fc3ff" },
    { label: "pets", value: pet, color: "#4fffa8" },
  ];
  const sum = parts.reduce((n, s) => n + s.value, 0);
  const boost = Math.max(0, total - sum);
  const segments: Segment[] = boost > 0.0001 ? [...parts, { label: "compound", value: boost, color: "#ff7ad9" }] : parts;

  return (
    <section id="progression" className="border-t border-leaf/10 bg-soil/30">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="/rebirth · farm levels · multiplier"
            title={
              <>
                Farm to level 100. <span className="text-wheat">Be reborn.</span> Hit harder.
              </>
            }
            lead={
              <>
                Every harvest banks XP. Every level adds <span className="font-code text-bone/75">+0.1</span> to
                your multiplier, which scales both what a harvest yields and how many coins drop. At level 100
                the first rebirth asks for 50,000 money and 5,000 Farm Coins. Each later rebirth adds that same base cost.
                Level, money, Farm Coins and the non-permanent multiplier reset, and{" "}
                <span className="font-code text-bone/75">+2.0</span> is added to the permanent multiplier for good.
                The calculator below runs the same arithmetic as the plugin.
              </>
            }
          />
        </Reveal>

        <div className="mt-12 grid gap-4 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)]">
          {/* ── the number ── */}
          <Reveal className="glass relative overflow-hidden rounded-sm p-6 md:p-8">
            <p className="font-code text-[10px] tracking-[0.24em] text-leaf/70 uppercase">
              %farmingsim_multiplier% — permanent and non-permanent, merged
            </p>
            <p
              className="tabular mt-4 font-display text-[clamp(3.4rem,10vw,6.5rem)] leading-none font-bold text-bone"
              aria-live="polite"
            >
              ×{formatMult(total)}
            </p>

            <div className="mt-7 flex h-3 w-full overflow-hidden rounded-full bg-night" aria-hidden="true">
              {segments.map((s) => (
                <div
                  key={s.label}
                  title={`${s.label} ${formatMult(s.value)}`}
                  style={{ width: `${(s.value / total) * 100}%`, background: s.color }}
                  className="h-full transition-[width] duration-300"
                />
              ))}
            </div>
            <ul className="mt-4 flex flex-wrap gap-x-5 gap-y-1.5">
              {segments.map((s) => (
                <li key={s.label} className="flex items-center gap-2 font-code text-[11px] text-bone/60">
                  <span className="h-2 w-2" style={{ background: s.color }} />
                  {s.label}
                  <span className="tabular text-bone/85">+{formatMult(s.value)}</span>
                </li>
              ))}
            </ul>

            <dl className="mt-8 grid gap-3 sm:grid-cols-3">
              <div className="rounded-sm border border-leaf/15 bg-night/50 px-4 py-3">
                <dt className="font-code text-[10px] tracking-[0.18em] text-bone/45 uppercase">10 wheat yield</dt>
                <dd className="tabular mt-1 font-display text-2xl font-semibold text-leaf">
                  {Math.round(10 * total).toLocaleString("en-US")}
                </dd>
              </div>
              <div className="rounded-sm border border-leaf/15 bg-night/50 px-4 py-3">
                <dt className="font-code text-[10px] tracking-[0.18em] text-bone/45 uppercase">1 coin drop</dt>
                <dd className="tabular mt-1 font-display text-2xl font-semibold text-wheat">
                  {Math.max(1, Math.round(total)).toLocaleString("en-US")}
                </dd>
              </div>
              <div className="rounded-sm border border-leaf/15 bg-night/50 px-4 py-3">
                <dt className="font-code text-[10px] tracking-[0.18em] text-bone/45 uppercase">rebirths</dt>
                <dd className="tabular mt-1 font-display text-2xl font-semibold text-bone">{rebirths}</dd>
              </div>
            </dl>

            <div className="mt-6">
              <p className="font-code text-[10px] tracking-[0.2em] text-bone/40 uppercase">
                the boss bar you see while farming
              </p>
              <div className="mt-2 max-w-md" role="img" aria-label={`Level ${level} of ${MAX}, multiplier ${formatMult(total)}`}>
                <p className="text-center font-display text-[13px] font-semibold tracking-tight text-bone">
                  <span className={level >= MAX ? "text-wheat" : "text-leaf"}>
                    Level {level}
                    {level >= MAX && " ★ MAX"}
                  </span>
                  {level < MAX && <span className="text-bone/40">/{MAX}</span>}
                  <span className="text-bone/30"> · </span>
                  <span className="text-bone">×{formatMult(total)}</span>
                  {level < MAX && (
                    <>
                      <span className="text-bone/30"> · </span>
                      <span className="font-code text-[11px] text-bone/55">
                        {xp}/{need} xp
                      </span>
                    </>
                  )}
                </p>
                <div className="mt-1 h-[7px] w-full bg-black/60 ring-1 ring-white/10">
                  <div
                    className={`h-full transition-[width] duration-200 ${level >= MAX ? "bg-[#f7ce46]" : "bg-[#8cee4f]"}`}
                    style={{ width: `${progress}%` }}
                  />
                </div>
              </div>
            </div>

            <p className="mt-6 font-code text-[11px] leading-relaxed text-bone/50">
              (1 + level × 0.1 + permanent + rebirths × 2.0 + non-permanent + pets) × (1 + Compound Interest %)
            </p>
          </Reveal>

          {/* ── the controls ── */}
          <Reveal delay={90} className="glass rounded-sm p-6 md:p-7">
            <div className="flex items-baseline justify-between gap-3">
              <h3 className="font-display text-xl font-semibold text-bone">
                Level <span className="tabular text-leaf">{level}</span>
                <span className="text-bone/40"> / {MAX}</span>
              </h3>
              <span className="tabular font-code text-[11px] text-bone/50">
                {level >= MAX ? "max level" : `${xp.toLocaleString("en-US")} / ${need.toLocaleString("en-US")} XP`}
              </span>
            </div>
            <div className="mt-3 h-2 w-full overflow-hidden bg-night" role="progressbar" aria-valuenow={Math.round(progress)} aria-valuemin={0} aria-valuemax={100} aria-label="XP toward the next level">
              <div className="h-full bg-gradient-to-r from-leaf-deep to-leaf transition-[width] duration-200" style={{ width: `${progress}%` }} />
            </div>

            <div className="mt-5 flex flex-wrap gap-2">
              {[1, 100, 1000, 10000].map((n) => (
                <button
                  key={n}
                  type="button"
                  onClick={() => harvest(n)}
                  disabled={level >= MAX}
                  className="rounded-sm border border-leaf/30 px-3.5 py-2 font-code text-[11px] tracking-[0.12em] text-leaf uppercase transition hover:bg-leaf hover:text-night disabled:cursor-not-allowed disabled:opacity-35 disabled:hover:bg-transparent disabled:hover:text-leaf"
                >
                  harvest ×{n}
                </button>
              ))}
              <button
                type="button"
                onClick={reset}
                className="ml-auto font-code text-[11px] tracking-[0.14em] text-bone/45 uppercase transition hover:text-leaf"
              >
                reset
              </button>
            </div>
            <p className="mt-2 font-code text-[10.5px] text-bone/40">
              {PROGRESSION.xpPerHarvest} XP per harvest · {totalXp.toLocaleString("en-US")} XP to level 100
            </p>
            <p className="mt-2 text-[12px] leading-relaxed text-bone/60">
              Slower progression: 49,550 ordinary harvests to reach the cap before skill bonuses,
              about 7.1 times the old curve. Current levels are kept.
            </p>

            <div className="mt-6 space-y-4 border-t border-leaf/12 pt-5">
              <Slider label="permanent multiplier" hint="/multiplier · /multicard" value={permanent} max={20} step={0.5} onChange={setPermanent} />
              <Slider label="non-permanent multiplier" hint="/multiplierunlimit · /multiunlimitcard" value={temporary} max={20} step={0.5} onChange={setTemporary} />
              <Slider label="equipped pets" hint="/petinv — survives a rebirth" value={pet} max={10} step={0.1} onChange={setPet} />
              <Slider label="Compound Interest" hint={`+${PROGRESSION.compoundPerLevel}% per level`} value={compound} max={5} step={1} onChange={setCompound} />
              <Slider label="money" hint={`next rebirth needs ${requirement.money.toLocaleString("en-US")}`} value={money} max={Math.max(money, requirement.money * 2)} step={2500} onChange={setMoney} wide />
              <Slider label="Farm Coins" hint={`next rebirth needs ${requirement.coins.toLocaleString("en-US")}`} value={coins} max={Math.max(coins, requirement.coins * 2)} step={250} onChange={setCoins} wide />
            </div>

            <ul className="mt-5 space-y-1.5" aria-label="Rebirth requirements">
              <li className="mb-3 font-code text-[11px] tracking-[0.16em] text-wheat uppercase">
                Rebirth #{rebirths + 1}
              </li>
              {[
                ["Level", status.levelOk, `${level} / ${REBIRTH.level}`],
                ["Money", status.moneyOk, `${money.toLocaleString("en-US")} / ${requirement.money.toLocaleString("en-US")}`],
                ["Farm Coins", status.coinsOk, `${coins.toLocaleString("en-US")} / ${requirement.coins.toLocaleString("en-US")}`],
              ].map(([label, ok, text]) => (
                <li key={String(label)} className="flex items-center gap-2.5 font-code text-[12px]">
                  <span className={ok ? "text-leaf" : "text-[#ff6b6b]"} aria-hidden="true">
                    {ok ? "✔" : "✘"}
                  </span>
                  <span className="text-bone/70">{label}</span>
                  <span className="tabular ml-auto text-bone/45">{text}</span>
                  <span className="sr-only">{ok ? "met" : "not met"}</span>
                </li>
              ))}
            </ul>

            <button
              type="button"
              onClick={reborn}
              disabled={!status.ready}
              className="btn-glow mt-4 w-full rounded-sm bg-wheat px-5 py-3.5 font-display text-sm font-semibold tracking-tight text-night transition disabled:cursor-not-allowed disabled:opacity-40 disabled:shadow-none"
            >
              {status.ready ? "★ Be reborn" : "Rebirth locked — meet all three requirements"}
            </button>
          </Reveal>
        </div>

        <Reveal className="mt-8 overflow-x-auto">
          <table className="w-full min-w-[420px] text-left font-code text-[12px]">
            <caption className="mb-3 text-left text-[11px] tracking-[0.18em] text-leaf uppercase">
              Every rebirth takes a little more
            </caption>
            <thead className="border-b border-leaf/20 text-bone/50">
              <tr>
                <th className="py-3 font-normal">Next rebirth</th>
                <th className="py-3 text-right font-normal">Level</th>
                <th className="py-3 text-right font-normal">Money</th>
                <th className="py-3 text-right font-normal">Farm Coins</th>
              </tr>
            </thead>
            <tbody>
              {[0, 1, 2, 3].map((r) => {
                const cost = rebirthRequirements(r);
                return (
                  <tr key={r} className={`border-b border-white/5 ${r === rebirths ? "text-leaf" : "text-bone/70"}`}>
                    <td className="py-3">#{r + 1}</td>
                    <td className="tabular py-3 text-right">{cost.level}</td>
                    <td className="tabular py-3 text-right">{cost.money.toLocaleString("en-US")}</td>
                    <td className="tabular py-3 text-right text-wheat">{cost.coins.toLocaleString("en-US")}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </Reveal>

        {/* ── what resets, what stays ── */}
        <div className="mt-4 grid gap-4 md:grid-cols-2">
          <Reveal className="rounded-sm border border-[#ff6b6b]/25 bg-[#ff6b6b]/[0.05] p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-[#ff9b9b]/90 uppercase">▼ a rebirth resets</p>
            <ul className="mt-3 space-y-1.5 text-[13.5px] text-bone/70">
              <li>Farm level and banked XP</li>
              <li>Farm Coins</li>
              <li>Money (the whole Vault balance)</li>
              <li>The non-permanent multiplier</li>
            </ul>
          </Reveal>
          <Reveal delay={80} className="rounded-sm border border-leaf/25 bg-leaf/[0.05] p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-leaf/90 uppercase">▲ a rebirth keeps</p>
            <ul className="mt-3 space-y-1.5 text-[13.5px] text-bone/70">
              <li>The permanent multiplier — and adds +2.0 to it</li>
              <li>Your pets, with their multiplier and effects</li>
              <li>Your ten skills (configurable)</li>
              <li>Your rebirth count and lifetime statistics</li>
            </ul>
          </Reveal>
        </div>

        {log.length > 0 && (
          <div className="mt-4 rounded-sm border border-wheat/20 bg-wheat/[0.04] p-4" aria-live="polite">
            {log.map((line) => (
              <p key={line} className="font-code text-[11.5px] leading-relaxed text-wheat/85">
                {line}
              </p>
            ))}
          </div>
        )}

        {/* ── commands ── */}
        <div className="mt-10 grid gap-3 md:grid-cols-2 lg:grid-cols-3">
          {COMMAND_CARDS.map((c, i) => (
            <Reveal key={c.cmd} delay={i * 50} className="glass card-lift rounded-sm p-4">
              <div className="flex items-start justify-between gap-3">
                <code className="font-code text-[12px] break-words text-leaf">{c.cmd}</code>
                <span
                  className={`shrink-0 rounded-sm border px-2 py-0.5 font-code text-[9.5px] tracking-[0.16em] uppercase ${
                    c.who === "admin"
                      ? "border-wheat/30 bg-wheat/10 text-wheat/90"
                      : "border-leaf/30 bg-leaf/10 text-leaf/90"
                  }`}
                >
                  {c.who}
                </span>
              </div>
              <p className="mt-2 text-[13px] leading-relaxed text-bone/55">{c.text}</p>
            </Reveal>
          ))}
        </div>
      </div>
    </section>
  );
}

function Slider({
  label,
  hint,
  value,
  max,
  step,
  onChange,
  wide = false,
}: {
  label: string;
  hint: string;
  value: number;
  max: number;
  step: number;
  onChange: (v: number) => void;
  wide?: boolean;
}) {
  return (
    <label className="block">
      <span className="flex items-baseline justify-between gap-3">
        <span className="font-code text-[11px] tracking-[0.12em] text-bone/70 uppercase">{label}</span>
        <span className="tabular font-code text-[12px] text-wheat">
          {wide ? value.toLocaleString("en-US") : formatMult(value)}
        </span>
      </span>
      <input
        type="range"
        min={0}
        max={max}
        step={step}
        value={value}
        onChange={(e) => onChange(Number(e.target.value))}
        className="mt-1.5 w-full accent-[#8cee4f]"
        aria-label={label}
      />
      <span className="font-code text-[10px] text-bone/35">{hint}</span>
    </label>
  );
}
