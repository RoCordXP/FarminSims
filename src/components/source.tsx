import { useMemo, useState } from "react";
import { ARTIFACTS, type Artifact } from "../downloads";
import { REPO, SIM_URL, LIB_URL } from "../data";
import { SOURCE_FILES, SOURCE_COUNT } from "../source-tree";
import { Reveal, SectionHead } from "./ui";

const kb = (bytes: number) => `${(bytes / 1024).toFixed(1)} KB`;

function Slab({ a, index }: { a: Artifact; index: number }) {
  return (
    <Reveal
      delay={index * 90}
      className="glass card-lift relative flex flex-col justify-between gap-6 overflow-hidden rounded-sm p-6 md:p-8"
    >
      <div
        className="pointer-events-none absolute -top-16 -right-10 h-40 w-40 rounded-full opacity-30 blur-2xl"
        style={{ background: index === 0 ? "rgba(140,238,79,0.55)" : "rgba(247,206,70,0.5)" }}
      />
      <div className="relative">
        <p className="font-code text-[10px] tracking-[0.24em] text-leaf/70 uppercase">
          artifact {String(index + 1).padStart(2, "0")} · data:application/java-archive
        </p>
        <h3 className="mt-4 font-display text-[clamp(1.5rem,3vw,2.1rem)] leading-tight font-semibold tracking-tight text-bone">
          {a.title}
        </h3>
        <p className="mt-2 font-code text-[13px] break-all text-wheat">{a.file}</p>
        <p className="tabular mt-5 font-display text-[clamp(2.6rem,6vw,4rem)] leading-none font-bold text-bone">
          {kb(a.bytes)}
        </p>
        <p className="mt-3 font-code text-[11.5px] leading-relaxed text-bone/55">{a.note}</p>
      </div>

      <div className="relative flex flex-wrap items-center gap-3">
        <a
          href={a.href}
          download={a.file}
          className="btn-glow inline-flex items-center gap-2 rounded-sm bg-leaf px-6 py-3.5 font-display text-sm font-semibold tracking-tight text-night transition hover:bg-[#9df76a]"
        >
          <svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M8 1.5v8.2" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
            <path d="M4.4 6.6 8 10.2l3.6-3.6" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
            <path d="M2.4 13.2h11.2" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
          </svg>
          Download .jar
        </a>
        <span className="tabular font-code text-[11px] text-bone/45">
          {(a.bytes * 1.34).toFixed(0)} KB base64 · inline · 0 requests
        </span>
      </div>
    </Reveal>
  );
}

export function Source() {
  const [q, setQ] = useState("");
  const [module, setModule] = useState<"all" | "FarmingSim" | "FarmingLib">("all");

  const groups = useMemo(() => {
    const needle = q.trim().toLowerCase();
    const rows = SOURCE_FILES.filter((f) => {
      const mod = f.path.startsWith("FarmingSim") ? "FarmingSim" : "FarmingLib";
      if (module !== "all" && mod !== module) return false;
      return !needle || f.path.toLowerCase().includes(needle);
    });
    return ["FarmingSim", "FarmingLib"]
      .map((m) => ({ name: m, files: rows.filter((r) => r.path.startsWith(m)) }))
      .filter((g) => g.files.length > 0);
  }, [q, module]);

  const shown = groups.reduce((n, g) => n + g.files.length, 0);

  return (
    <section id="source" className="border-t border-leaf/10 bg-soil/30">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Build artifacts · javac 21"
            title={
              <>
                Two jars, <span className="text-leaf">compiled and inlined</span>.
              </>
            }
            lead={
              <>
                Both modules were built here from the vendored source below —{" "}
                <span className="font-code text-bone/75">javac 21</span> against Paper API
                1.21.4-R0.1-SNAPSHOT, Adventure 4.17, PlaceholderAPI, Vault and WorldEdit — then
                base64'd straight into the page. The buttons are real{" "}
                <span className="font-code text-bone/75">data:application/java-archive</span> links,
                so a click downloads the bytes with zero extra requests.
              </>
            }
          />
        </Reveal>

        <div className="mt-12 grid gap-4 md:grid-cols-2">
          {ARTIFACTS.map((a, i) => (
            <Slab key={a.id} a={a} index={i} />
          ))}
        </div>

        <Reveal delay={120} className="mt-6">
          <div className="glass rounded-sm p-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <p className="font-code text-[11px] tracking-[0.18em] text-leaf uppercase">
                vendored source · {SOURCE_COUNT} files
              </p>
              <p className="tabular font-code text-[11px] text-bone/45">
                {shown}/{SOURCE_COUNT} shown
              </p>
            </div>

            <div className="mt-4 flex flex-wrap items-center gap-2">
              {(["all", "FarmingSim", "FarmingLib"] as const).map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setModule(m)}
                  aria-pressed={module === m}
                  className={`rounded-full border px-3.5 py-1.5 font-code text-[10.5px] tracking-[0.16em] uppercase transition ${
                    module === m
                      ? "border-leaf bg-leaf text-night"
                      : "border-leaf/20 text-bone/55 hover:border-leaf/50 hover:text-bone"
                  }`}
                >
                  {m === "all" ? "both modules" : m}
                </button>
              ))}
              <label className="glass ml-auto flex items-center gap-2 rounded-sm px-3 py-2">
                <input
                  value={q}
                  onChange={(e) => setQ(e.target.value)}
                  placeholder="filter paths…"
                  aria-label="Filter source files"
                  className="w-40 bg-transparent font-code text-[12.5px] text-bone placeholder:text-bone/30 focus:outline-none sm:w-56"
                />
              </label>
            </div>

            <div className="mt-5 grid grid-cols-1 gap-x-8 gap-y-6 md:grid-cols-2">
              {groups.map((g) => (
                <div key={g.name}>
                  <p className="border-b border-leaf/15 pb-2 font-code text-[11px] tracking-[0.16em] text-wheat uppercase">
                    {g.name}/ <span className="text-bone/40">· {g.files.length}</span>
                  </p>
                  <ul className="mt-2 max-h-[320px] overflow-y-auto pr-1">
                    {g.files.map((f) => (
                      <li
                        key={f.path}
                        className="flex items-baseline justify-between gap-3 border-b border-white/5 py-1.5 transition-colors hover:bg-leaf/[0.05]"
                      >
                        <span className="truncate font-code text-[11.5px] text-bone/70">
                          {f.path.slice(g.name.length + 1)}
                        </span>
                        <span className="tabular shrink-0 font-code text-[10.5px] text-bone/40">
                          {f.bytes.toLocaleString("en-US")}
                        </span>
                      </li>
                    ))}
                  </ul>
                </div>
              ))}
              {groups.length === 0 && (
                <p className="col-span-full rounded-sm border border-dashed border-leaf/25 px-4 py-8 text-center font-code text-[12px] text-bone/55">
                  no path matches “{q}” — try <span className="text-leaf">GrowthManager</span>,{" "}
                  <span className="text-leaf">plugin.yml</span> or{" "}
                  <span className="text-leaf">LeaderboardEngine</span>
                </p>
              )}
            </div>
          </div>
        </Reveal>

        <Reveal delay={160} className="mt-6 grid gap-4 md:grid-cols-3">
          <div className="glass rounded-sm p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-leaf/70 uppercase">toolchain</p>
            <p className="mt-2 text-[13.5px] leading-relaxed text-bone/65">
              javac 21.0.13 · Paper API 1.21.4-R0.1-SNAPSHOT · Adventure 4.17 · PlaceholderAPI
              2.11.5 · VaultAPI 1.7 · WorldEdit 7.3.6
            </p>
          </div>
          <div className="glass rounded-sm p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-wheat/70 uppercase">patched</p>
            <p className="mt-2 text-[13.5px] leading-relaxed text-bone/65">
              One upstream fix: the host&apos;s duplicate{" "}
              <span className="font-code text-bone/85">LeaderboardSource</span> now{" "}
              <span className="font-code text-bone/85">extends</span> FarmingLib&apos;s, otherwise{" "}
              <span className="font-code text-bone/85">engine.setSource(this)</span> cannot compile.
            </p>
          </div>
          <div className="glass rounded-sm p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-bone/50 uppercase">note</p>
            <p className="mt-2 text-[13.5px] leading-relaxed text-bone/65">
              WorldGuard 7 was unreachable from Maven, so{" "}
              <span className="font-code text-bone/85">WorldGuardKey</span> compiled against
              classpath-only stubs — those stubs are <em>not</em> in the jar, so the real WorldGuard
              resolves at runtime.
            </p>
          </div>
        </Reveal>

        <Reveal delay={200} className="mt-6 flex flex-wrap gap-x-6 gap-y-2 font-code text-[11px] tracking-[0.14em] text-bone/50 uppercase">
          <a className="transition hover:text-leaf" href={SIM_URL} target="_blank" rel="noreferrer">
            FarmingSim on GitHub ↗
          </a>
          <a className="transition hover:text-leaf" href={LIB_URL} target="_blank" rel="noreferrer">
            FarmingLib on GitHub ↗
          </a>
          <a className="transition hover:text-leaf" href={REPO} target="_blank" rel="noreferrer">
            repository ↗
          </a>
        </Reveal>
      </div>
    </section>
  );
}
