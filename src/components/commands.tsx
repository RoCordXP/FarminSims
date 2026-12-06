import { useMemo, useState } from "react";
import { COMMANDS, SOIL_GROUPS, type Perm } from "../data";
import { Reveal, SectionHead } from "./ui";

const FILTERS: { id: Perm | "all"; label: string }[] = [
  { id: "all", label: "all" },
  { id: "admin", label: "admin" },
  { id: "everyone", label: "everyone" },
  { id: "harvest", label: "harvest" },
];

const PERM_TINT: Record<Perm, string> = {
  admin: "border-wheat/30 bg-wheat/10 text-wheat/90",
  everyone: "border-leaf/30 bg-leaf/10 text-leaf/90",
  harvest: "border-fuchsia-300/30 bg-fuchsia-300/10 text-fuchsia-200/90",
};

export function Commands() {
  const [q, setQ] = useState("");
  const [perm, setPerm] = useState<Perm | "all">("all");

  const rows = useMemo(() => {
    const needle = q.trim().toLowerCase();
    return COMMANDS.filter((c) => {
      const okPerm = perm === "all" || c.perm === perm;
      const okQ =
        !needle ||
        c.cmd.toLowerCase().includes(needle) ||
        c.desc.toLowerCase().includes(needle) ||
        c.perm.includes(needle);
      return okPerm && okQ;
    });
  }, [q, perm]);

  return (
    <section id="commands" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Command surface"
            title={
              <>
                Four verbs. <span className="text-leaf">Zero ambiguity.</span>
              </>
            }
            lead="Everything the plugin exposes, with the permission node each one checks. Search it, filter it, paste it straight into your server console."
          />
        </Reveal>

        {/* crops grouped by the soil they need */}
        <div className="mt-12 grid gap-4 md:grid-cols-3">
          {SOIL_GROUPS.map((g, i) => (
            <Reveal key={g.soil} delay={i * 70} className={`glass ${g.tint} rounded-sm p-5`}>
              <div className="flex items-baseline justify-between gap-2">
                <h3 className="font-display text-base font-semibold text-bone">{g.soil}</h3>
                <span className="font-code text-[10px] tracking-[0.14em] uppercase">{g.gives}</span>
              </div>
              <p className="mt-1 font-code text-[11px] text-bone/40">
                {g.crops.length} crop{g.crops.length > 1 ? "s" : ""}
              </p>
              <ul className="mt-3.5 flex flex-wrap gap-1.5">
                {g.crops.map((c) => (
                  <li
                    key={c}
                    className="rounded-sm border border-white/10 bg-night/50 px-2 py-1 font-code text-[10.5px] text-bone/60"
                  >
                    {c}
                  </li>
                ))}
              </ul>
            </Reveal>
          ))}
        </div>

        {/* the table is the hero of this section */}
        <Reveal delay={80} className="mt-14">
          <div className="flex flex-col gap-4 border-b border-leaf/15 pb-5 lg:flex-row lg:items-center lg:justify-between">
            <div className="flex flex-wrap items-center gap-2">
              {FILTERS.map((f) => (
                <button
                  key={f.id}
                  type="button"
                  onClick={() => setPerm(f.id)}
                  aria-pressed={perm === f.id}
                  className={`rounded-full border px-3.5 py-1.5 font-code text-[10.5px] tracking-[0.18em] uppercase transition ${
                    perm === f.id
                      ? "border-leaf bg-leaf text-night"
                      : "border-leaf/20 text-bone/55 hover:border-leaf/50 hover:text-bone"
                  }`}
                >
                  {f.label}
                </button>
              ))}
            </div>

            <div className="flex items-center gap-3">
              <label className="glass flex items-center gap-2 rounded-sm px-3 py-2 focus-within:border-leaf/50">
                <svg width="14" height="14" viewBox="0 0 14 14" fill="none" aria-hidden="true">
                  <circle cx="6" cy="6" r="4.2" stroke="currentColor" className="text-leaf/70" strokeWidth="1.5" />
                  <path d="M9.2 9.2 12.5 12.5" stroke="currentColor" className="text-leaf/70" strokeWidth="1.5" />
                </svg>
                <input
                  value={q}
                  onChange={(e) => setQ(e.target.value)}
                  placeholder="search commands…"
                  aria-label="Search commands"
                  className="w-44 bg-transparent font-code text-[12.5px] text-bone placeholder:text-bone/30 focus:outline-none sm:w-56"
                />
              </label>
              <span className="tabular font-code text-[11px] text-bone/55">
                {rows.length}/{COMMANDS.length}
              </span>
            </div>
          </div>

          <div className="hidden grid-cols-[minmax(0,300px)_104px_minmax(0,1fr)] gap-6 border-b border-leaf/10 px-3 py-3 font-code text-[10px] tracking-[0.2em] text-bone/35 uppercase md:grid">
            <span>command</span>
            <span>permission</span>
            <span>description</span>
          </div>

          <ul>
            {rows.map((r) => (
              <li
                key={r.cmd}
                className="grid gap-1.5 border-b border-white/5 px-3 py-4 transition-colors hover:bg-leaf/[0.04] md:grid-cols-[minmax(0,300px)_104px_minmax(0,1fr)] md:items-baseline md:gap-6"
              >
                <code className="font-code text-[12.5px] break-words text-leaf">{r.cmd}</code>
                <span
                  className={`w-fit rounded-sm border px-2 py-0.5 font-code text-[9.5px] tracking-[0.16em] uppercase ${PERM_TINT[r.perm]}`}
                >
                  {r.perm}
                </span>
                <span className="text-[13.5px] leading-relaxed text-bone/55">{r.desc}</span>
              </li>
            ))}
          </ul>

          {rows.length === 0 && (
            <div className="mt-8 rounded-sm border border-dashed border-leaf/25 bg-leaf/[0.03] px-6 py-12 text-center">
              <p className="font-display text-lg text-bone">Nothing matches “{q}”.</p>
              <p className="mt-2 font-code text-[12px] text-bone/60">
                try <span className="text-leaf">/farm</span> · <span className="text-leaf">/sell</span> ·{" "}
                <span className="text-leaf">/farmcoin</span> · or clear the permission filter
              </p>
              <button
                type="button"
                onClick={() => {
                  setQ("");
                  setPerm("all");
                }}
                className="mt-5 rounded-sm border border-leaf/40 px-4 py-2 font-code text-[11px] tracking-[0.16em] text-leaf uppercase transition hover:bg-leaf hover:text-night"
              >
                reset filters
              </button>
            </div>
          )}
        </Reveal>
      </div>
    </section>
  );
}
