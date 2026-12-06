import { GROWTH_JAVA, LANGUAGE_YAML, LIB_URL, REGISTRIES, REPO, SETUP } from "../data";
import { CopyButton, Reveal, SectionHead } from "./ui";
import heroField from "../assets/hero-field.jpg";

/* ───────────────────────── tiny highlighter ───────────────────────── */

function Inline({ text, mode }: { text: string; mode: "yaml" | "java" }) {
  const re =
    mode === "java"
      ? /(<[^>]*>|"[^"]*"|\/\/.*|[A-Za-z_][A-Za-z0-9_]*(?=\s*\())/g
      : /(<[^>]*>|"[^"]*"|\/\/.*)/g;
  const parts = text.split(re).filter((p) => p !== "" && p !== undefined);
  return (
    <>
      {parts.map((p, i) => {
        if (p.startsWith("//")) return <span key={i} className="text-leaf/45 italic">{p}</span>;
        if (p.startsWith('"')) return <span key={i} className="text-wheat-soft">{p}</span>;
        if (mode === "java" && /^[A-Za-z_][A-Za-z0-9_]*$/.test(p))
          return <span key={i} className="text-leaf/85">{p}</span>;
        if (p.startsWith("<") && p.endsWith(">"))
          return (
            <span key={i} className="text-wheat/80">
              {p}
            </span>
          );
        if (mode === "yaml") {
          const m = p.match(/^(\s*)([\w.-]+)(:)([\s\S]*)$/);
          if (m)
            return (
              <span key={i}>
                {m[1]}
                <span className="text-leaf">{m[2]}</span>
                <span className="text-bone/40">{m[3]}</span>
                {m[4]}
              </span>
            );
        }
        return <span key={i}>{p}</span>;
      })}
    </>
  );
}

function CodeBlock({
  title,
  code,
  mode,
}: {
  title: string;
  code: string;
  mode: "yaml" | "java";
}) {
  const body = code.includes("\n") ? code : code;
  const lines = body.split("\n");
  return (
    <div className="glass overflow-hidden rounded-sm">
      <div className="flex items-center justify-between gap-3 border-b border-leaf/12 bg-night/70 px-4 py-3">
        <div className="flex min-w-0 items-center gap-3">
          <span className="flex gap-1.5" aria-hidden="true">
            <span className="h-2 w-2 bg-wheat/70" />
            <span className="h-2 w-2 bg-leaf/70" />
            <span className="h-2 w-2 bg-white/20" />
          </span>
          <span className="truncate font-code text-[11px] tracking-[0.12em] text-bone/55">{title}</span>
        </div>
        <CopyButton text={body} label="copy" />
      </div>
      <pre className="overflow-x-auto px-4 py-5 font-code text-[12.5px] leading-6 text-bone/80">
        {lines.map((line, i) => (
          <div key={i} className="whitespace-pre">
            <span className="tabular mr-4 inline-block w-5 text-right text-bone/20 select-none">
              {i + 1}
            </span>
            <Inline text={line} mode={mode} />
          </div>
        ))}
      </pre>
    </div>
  );
}

export function CodePanels() {
  return (
    <section id="code" className="border-t border-leaf/10 bg-soil/30">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Configuration & threading"
            title={
              <>
                Every syllable. <span className="text-leaf">RegionScheduler or nothing.</span>
              </>
            }
            lead="language.yml bends the words; GrowthManager.java bends the clock. Both ship in the jar and both reload with /farm reload."
          />
        </Reveal>

        <div className="mt-12 grid grid-cols-1 gap-4 lg:grid-cols-2">
          <Reveal>
            <CodeBlock title="plugins/FarmingSimulator/language.yml" code={LANGUAGE_YAML} mode="yaml" />
            <p className="mt-4 text-[13.5px] leading-relaxed text-bone/50">
              Chat, actionbars, titles, item names, lore and even sound IDs live in one
              MiniMessage-powered file. Gradients included.
            </p>
          </Reveal>

          <Reveal delay={90}>
            <CodeBlock title="GrowthManager.java — burst, not stages" code={GROWTH_JAVA} mode="java" />
            <p className="mt-4 text-[13.5px] leading-relaxed text-bone/50">
              One region-anchored task per soil cell. After 40 ticks it plants, snaps the crop straight
              to maximum age and rolls its mutation — in a single burst, immune to randomTickSpeed.
              Graceful legacy fallback for classic Paper is baked in.
            </p>
          </Reveal>
        </div>

        <div className="mt-4 grid gap-4 sm:grid-cols-2">
          <Reveal className="glass rounded-sm p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-bone/40 uppercase">Maven · Java 21</p>
            <p className="mt-2 font-code text-lg text-leaf">mvn clean package</p>
          </Reveal>
          <Reveal delay={70} className="glass-warm rounded-sm p-5">
            <p className="font-code text-[10px] tracking-[0.2em] text-wheat/60 uppercase">
              1.21.x — 26.3
            </p>
            <p className="mt-2 font-code text-lg text-wheat">api-version: 1.21 · forward-guarded</p>
          </Reveal>
        </div>

        <Reveal delay={120} className="glass mt-4 rounded-sm p-5 md:p-6">
          <div className="flex flex-wrap items-baseline justify-between gap-3 border-b border-leaf/12 pb-4">
            <p className="font-code text-[11px] tracking-[0.18em] text-leaf uppercase">
              /farmmem — registry bounds
            </p>
            <p className="font-code text-[11px] text-bone/50">
              every collection the plugin owns, with its hard cap
            </p>
          </div>
          <ul className="mt-4 grid gap-x-8 gap-y-1 sm:grid-cols-2 lg:grid-cols-3">
            {REGISTRIES.map((r) => (
              <li
                key={r.label}
                className="flex items-baseline justify-between gap-4 border-b border-white/5 py-2"
              >
                <span className="text-[13px] text-bone/70">{r.label}</span>
                <span className="tabular font-code text-[11.5px] text-wheat/85">{r.bound}</span>
              </li>
            ))}
          </ul>
        </Reveal>
      </div>
    </section>
  );
}

/* ───────────────────────── setup ───────────────────────── */

export function Setup() {
  return (
    <section id="setup" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Field manual"
            title={
              <>
                From jar to golden field in <span className="text-leaf">four moves</span>.
              </>
            }
          />
        </Reveal>

        <ol className="relative mt-14 grid gap-10 md:grid-cols-2 lg:grid-cols-4 lg:gap-6">
          <div className="dashed-path absolute top-7 right-0 left-0 hidden h-px animate-dash lg:block" />
          {SETUP.map((s, i) => (
            <Reveal as="li" key={s.n} delay={i * 80} className="relative">
              <div className="flex items-center gap-4 lg:block">
                <span className="tabular flex h-14 w-14 shrink-0 items-center justify-center rounded-sm border border-leaf/40 bg-night font-display text-2xl font-semibold text-leaf">
                  {s.n}
                </span>
                <span className="dashed-path-v h-10 w-px lg:hidden" />
                <h3 className="font-display text-lg font-semibold text-bone lg:mt-5">{s.title}</h3>
              </div>
              <code className="mt-4 block rounded-sm border border-leaf/15 bg-fern/30 px-3 py-2.5 font-code text-[12.5px] break-words text-leaf">
                {s.code}
              </code>
              <p className="mt-3 text-[13.5px] leading-relaxed text-bone/55">{s.body}</p>
            </Reveal>
          ))}
        </ol>
      </div>
    </section>
  );
}

/* ───────────────────────── download / footer ───────────────────────── */

export function Finale() {
  return (
    <section id="download" className="relative overflow-hidden border-t border-leaf/15">
      <img
        src={heroField}
        alt=""
        aria-hidden="true"
        className="absolute inset-0 h-full w-full object-cover object-[50%_70%] opacity-40"
      />
      <div
        className="absolute inset-0"
        style={{ background: "linear-gradient(180deg, #070a06 4%, rgba(7,10,6,0.72) 45%, #070a06 98%)" }}
      />
      <div className="grid-veins absolute inset-0" />

      <div className="relative mx-auto max-w-[1400px] px-5 py-24 text-center sm:px-8 md:py-32">
        <Reveal>
          <p className="font-code text-[11px] tracking-[0.3em] text-leaf uppercase">
            build · deploy · bind · burst
          </p>
          <h2 className="mx-auto mt-6 max-w-4xl font-display text-[clamp(2.4rem,7vw,5.5rem)] leading-[0.94] font-bold tracking-tight text-bone uppercase">
            Plant it once.
            <br />
            <span className="text-outline">Harvest forever.</span>
          </h2>
          <p className="mx-auto mt-7 max-w-xl text-[15px] leading-relaxed text-bone/60">
            Clone the repo, run <span className="font-code text-leaf">mvn clean package</span>, drop the
            jar into plugins/ and type <span className="font-code text-wheat">/farm help</span>. config.yml
            and language.yml generate on first boot.
          </p>

          <div className="mt-10 flex flex-wrap items-center justify-center gap-3">
            <a
              href={REPO}
              target="_blank"
              rel="noreferrer"
              className="btn-glow inline-flex items-center gap-2 rounded-sm bg-leaf px-7 py-4 font-display text-sm font-semibold tracking-tight text-night transition hover:bg-[#9df76a]"
            >
              Get the source on GitHub
            </a>
            <a
              href={LIB_URL}
              target="_blank"
              rel="noreferrer"
              className="glass inline-flex items-center gap-2 rounded-sm px-6 py-4 font-display text-sm font-medium text-bone/80 transition hover:border-leaf/40 hover:text-bone"
            >
              FarmingLib · scheduler + leaderboard
            </a>
          </div>

          <p className="mt-6 font-code text-[11px] text-bone/40">
            folia-supported: true · no external runtime dependencies · MIT-ready source
          </p>
        </Reveal>
      </div>
    </section>
  );
}

export function Footer() {
  return (
    <footer className="border-t border-leaf/10 bg-night">
      <div className="mx-auto flex max-w-[1400px] flex-col gap-6 px-5 py-10 sm:px-8 md:flex-row md:items-center md:justify-between">
        <div>
          <p className="font-display text-sm font-medium text-bone/80">
            FarmingSimulator <span className="text-bone/35">/ FarmingLib</span>
          </p>
          <p className="mt-1.5 font-code text-[11px] text-bone/40">
            v1.1.0 · Java 21 · Paper, Purpur &amp; Folia 1.21.x → 26.3
          </p>
        </div>
        <nav className="flex flex-wrap gap-x-6 gap-y-2 font-code text-[11px] tracking-[0.14em] text-bone/60 uppercase">
          <a className="transition hover:text-leaf" href="#features">features</a>
          <a className="transition hover:text-leaf" href="#lifecycle">lifecycle</a>
          <a className="transition hover:text-leaf" href="#mutations">mutations</a>
          <a className="transition hover:text-leaf" href="#skills">skills</a>
          <a className="transition hover:text-leaf" href="#commands">commands</a>
          <a className="transition hover:text-leaf" href="#setup">setup</a>
          <a className="transition hover:text-leaf" href={REPO} target="_blank" rel="noreferrer">
            github ↗
          </a>
        </nav>
      </div>
    </footer>
  );
}
