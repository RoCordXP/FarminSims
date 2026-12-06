import { CHIPS, JAR_NAME, REPO, LIB_URL, SIM_URL } from "../data";
import { CopyButton } from "./ui";
import heroField from "../assets/hero-field.jpg";

export function Hero() {
  return (
    <section id="top" className="noise relative isolate overflow-hidden">
      <div className="absolute inset-0 -z-10">
        <img
          src={heroField}
          alt="Isometric voxel farmland at dusk with glowing grid lines along the furrows"
          className="h-full w-full object-cover object-[68%_62%] opacity-60"
        />
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(102deg, #070a06 16%, rgba(7,10,6,0.88) 44%, rgba(7,10,6,0.45) 76%, rgba(7,10,6,0.9) 100%)",
          }}
        />
        <div
          className="absolute inset-x-0 bottom-0 h-64"
          style={{ background: "linear-gradient(to top, #070a06, rgba(7,10,6,0))" }}
        />
        <div className="grid-veins absolute inset-0" />
      </div>

      <div className="mx-auto w-full max-w-[1400px] px-5 pt-32 pb-16 sm:px-8 md:pt-44 md:pb-24">
        <div className="flex flex-wrap items-center gap-3">
          <span className="inline-flex items-center gap-2 rounded-full border border-leaf/30 bg-leaf/5 px-3 py-1.5 font-code text-[10px] tracking-[0.24em] text-leaf uppercase">
            <span className="h-1.5 w-1.5 animate-glow-pulse rounded-full bg-leaf" />
            Folia-native · Regionized Multithreading
          </span>
          <span className="hidden font-code text-[10px] tracking-[0.24em] text-bone/55 uppercase sm:inline">
            v1.1.0 · api-version 1.21
          </span>
        </div>

        <h1 className="mt-8 font-display leading-[0.84] font-bold tracking-[-0.035em] uppercase">
          <span className="block text-[clamp(3.1rem,13vw,10.5rem)] text-bone">Farming</span>
          <span className="text-outline block text-[clamp(3.1rem,13vw,10.5rem)]">Simulator</span>
        </h1>

        <div className="mt-9 grid gap-10 lg:grid-cols-[minmax(0,52ch)_auto] lg:items-end">
          <div>
            <p className="text-[15px] leading-relaxed text-bone/65 md:text-[17px]">
              Perpetual smart farmland for Paper, Purpur and Folia 1.21.x → 26.3. Soil that never
              dries, crops that harvest and replant themselves, glowing{" "}
              <span className="text-leaf">Silver/Gold/Rainbow</span> mutations you claim with a
              click, and multi-crop fortune hoes — all pinned to the correct region thread.
            </p>

            <div className="mt-8 flex flex-wrap items-center gap-3">
              <a
                href={REPO}
                target="_blank"
                rel="noreferrer"
                className="btn-glow inline-flex items-center gap-2 rounded-sm bg-leaf px-6 py-3.5 font-display text-sm font-semibold tracking-tight text-night transition hover:bg-[#9df76a]"
              >
                <DownloadIcon />
                Download · {JAR_NAME}
              </a>
              <a
                href={SIM_URL}
                target="_blank"
                rel="noreferrer"
                className="glass inline-flex items-center gap-2 rounded-sm px-5 py-3.5 font-display text-sm font-medium text-bone/80 transition hover:border-leaf/40 hover:text-bone"
              >
                FarmingSim · plugin source
              </a>
              <a
                href={LIB_URL}
                target="_blank"
                rel="noreferrer"
                className="font-code text-[11px] tracking-[0.16em] text-bone/55 uppercase transition hover:text-leaf"
              >
                FarmingLib ↗
              </a>
              <span className="inline-flex items-center gap-2 rounded-sm border border-wheat/25 bg-wheat/5 px-3 py-2 font-code text-xs text-wheat">
                /farm help
                <CopyButton text="/farm help" label="copy" />
              </span>
            </div>

            <p className="mt-4 font-code text-[11px] tracking-wide text-bone/55">
              ↳ repo ships source — build the jar with <span className="text-leaf/80">mvn clean package</span>
            </p>

            <ul className="mt-8 flex flex-wrap gap-2">
              {CHIPS.map((c) => (
                <li
                  key={c}
                  className="rounded-full border border-leaf/15 bg-fern/40 px-3 py-1.5 font-code text-[10px] tracking-[0.14em] text-bone/60 uppercase"
                >
                  {c}
                </li>
              ))}
            </ul>
          </div>

          <div className="hidden lg:block">
            <div className="glass w-56 rounded-sm p-4">
              <p className="font-code text-[10px] tracking-[0.2em] text-leaf/70 uppercase">
                Growth burst
              </p>
              <p className="tabular mt-2 font-display text-4xl font-semibold text-bone">40</p>
              <p className="font-code text-[11px] text-bone/60">ticks · 2.0 s · region thread</p>
              <div className="mt-4 h-1 w-full overflow-hidden rounded-full bg-fern">
                <div className="h-full animate-grow-bar bg-gradient-to-r from-leaf-deep to-leaf" />
              </div>
              <p className="mt-3 font-code text-[10px] text-bone/55">halt → 0 CPU when idle</p>
            </div>
          </div>
        </div>
      </div>

      <Marquee />
    </section>
  );
}

function Marquee() {
  const items = [
    "smart farmland",
    "auto replant",
    "silver mutation",
    "gold mutation",
    "rainbow mutation 0.25%",
    "/farmtune",
    "six-category leaderboard",
    "candy storm",
    "radioactive fallout",
    "farm coin",
    "farmer guardian lv.50",
    "folia region scheduler",
  ];
  const row = [...items, ...items];
  return (
    <div className="relative overflow-hidden border-y border-leaf/10 bg-soil/70 py-3">
      <div className="flex w-max animate-marquee items-center gap-8">
        {row.map((t, i) => (
          <span
            key={`${t}-${i}`}
            className="flex shrink-0 items-center gap-8 font-code text-[11px] tracking-[0.22em] text-bone/60 uppercase"
          >
            {t}
            <span className="h-1 w-1 rounded-full bg-wheat/70" />
          </span>
        ))}
      </div>
      <div className="pointer-events-none absolute inset-y-0 left-0 w-24 bg-gradient-to-r from-night to-transparent" />
      <div className="pointer-events-none absolute inset-y-0 right-0 w-24 bg-gradient-to-l from-night to-transparent" />
    </div>
  );
}

function DownloadIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">
      <path d="M8 1.5v8.2" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
      <path d="M4.4 6.6 8 10.2l3.6-3.6" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
      <path d="M2.4 13.2h11.2" stroke="currentColor" strokeWidth="1.8" strokeLinecap="square" />
    </svg>
  );
}
