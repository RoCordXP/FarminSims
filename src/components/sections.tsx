import { FEATURES, LIFECYCLE, MUTATIONS, REPO, STATS } from "../data";
import { ChatPreview, Reveal, SectionHead } from "./ui";
import guardianImg from "../assets/guardian.jpg";
import mutationsImg from "../assets/mutations.jpg";
import soilImg from "../assets/soil.jpg";

/* ───────────────────────── stats strip ───────────────────────── */

export function Stats() {
  return (
    <section className="border-b border-leaf/10 bg-night">
      <div className="mx-auto grid max-w-[1400px] grid-cols-2 gap-px bg-leaf/10 md:grid-cols-3 lg:grid-cols-6">
        {STATS.map((s, i) => (
          <Reveal key={s.l} delay={i * 60} className="bg-night p-5 md:p-6">
            <p className="tabular font-display text-[clamp(1.5rem,2.4vw,2.2rem)] leading-none font-semibold text-wheat">
              {s.v}
              <span className="ml-1.5 font-code text-[11px] tracking-wide text-leaf">{s.u}</span>
            </p>
            <p className="mt-3 text-[11.5px] leading-snug text-bone/60">{s.l}</p>
          </Reveal>
        ))}
      </div>
    </section>
  );
}

/* ───────────────────────── features ───────────────────────── */

export function Features() {
  return (
    <section id="features" className="relative mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
      <Reveal>
        <SectionHead
          eyebrow="What ships in the jar"
          title={
            <>
              Eight systems, <span className="text-leaf">one plugin.yml</span>.
            </>
          }
          lead="Nothing here is a stub: every subsystem below is wired into config.yml, language.yml and the Folia scheduler adapter that already ships in FarmingLib."
        />
      </Reveal>

      <div className="mt-12 grid gap-4 md:grid-cols-2 lg:grid-cols-3">
        <Reveal className="glass card-lift relative overflow-hidden rounded-sm md:col-span-2">
          <div className="relative aspect-[16/9] overflow-hidden">
            <img
              src={guardianImg}
              alt="A glowing leaderboard monument standing over a voxel wheat field at night"
              className="h-full w-full object-cover object-center"
            />
            <div
              className="absolute inset-0"
              style={{ background: "linear-gradient(to top, #0b0f0a 6%, rgba(11,15,10,0.15) 60%)" }}
            />
            <div className="absolute top-4 left-4 rounded-sm border border-leaf/30 bg-night/80 px-2.5 py-1 font-code text-[10px] tracking-[0.18em] text-leaf uppercase">
              /farmlb spawn
            </div>
            <div className="absolute right-5 bottom-4 left-5">
              <h3 className="font-display text-2xl font-semibold text-bone">
                Six categories. One cached-skin NPC.
              </h3>
              <p className="mt-1.5 max-w-xl text-sm text-bone/60">
                The leaderboard is fixed in world space, animated category by category, and resolves
                the top-1 head from cache — zero Mojang HTTP lookups during play.
              </p>
            </div>
          </div>
        </Reveal>

        {FEATURES.map((f, i) => (
          <Reveal key={f.k} delay={(i % 3) * 70} className="glass card-lift flex flex-col rounded-sm p-5">
            <div className="flex items-baseline justify-between gap-3">
              <span className="font-code text-[11px] tracking-[0.2em] text-leaf/50">{f.k}</span>
              <span className="font-code text-[10px] tracking-[0.16em] text-bone/45 uppercase">{f.tag}</span>
            </div>
            <h3 className="mt-4 font-display text-lg leading-snug font-medium text-bone">{f.t}</h3>
            <p className="mt-2.5 text-[13.5px] leading-relaxed text-bone/55">{f.d}</p>
          </Reveal>
        ))}

        <Reveal
          delay={140}
          className="glass-warm card-lift flex flex-col justify-between rounded-sm p-5 md:col-span-2"
        >
          <div>
            <p className="font-code text-[10px] tracking-[0.2em] text-wheat/70 uppercase">language.yml</p>
            <p className="mt-4 font-display text-xl leading-snug font-medium text-bone">
              Every syllable is yours to bend — chat, actionbars, titles, lore and sound IDs in one
              MiniMessage file.
            </p>
          </div>
          <div className="mt-6">
            <ChatPreview />
          </div>
        </Reveal>

        <Reveal
          delay={180}
          className="glass card-lift flex flex-col gap-5 rounded-sm p-6 md:col-span-2 md:flex-row md:items-center md:justify-between md:gap-8 lg:col-span-3"
        >
          <div className="flex flex-col gap-2 md:flex-row md:items-baseline md:gap-6">
            <p className="shrink-0 font-code text-[10px] tracking-[0.2em] text-leaf/70 uppercase">
              runtime
            </p>
            <p className="font-display text-lg leading-snug font-medium text-bone md:text-xl">
              One jar, zero external runtime dependencies — 30 classes, FarmingLib included.
            </p>
          </div>
          <a
            href={REPO}
            target="_blank"
            rel="noreferrer"
            className="inline-flex shrink-0 items-center gap-2 font-code text-[11px] tracking-[0.16em] text-leaf uppercase transition hover:gap-3"
          >
            browse source →
          </a>
        </Reveal>
      </div>
    </section>
  );
}

/* ───────────────────────── lifecycle ───────────────────────── */

export function Lifecycle() {
  return (
    <section id="lifecycle" className="relative overflow-hidden border-y border-leaf/10 bg-soil/40">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="Lifecycle of one soil cell"
            title={
              <>
                Bind it, burst it, <span className="text-wheat">halt it</span>.
              </>
            }
            lead="A region task is only alive while a crop is growing. Everything else costs nothing — the map entry leaves activeGrowth the moment the burst fires."
          />
        </Reveal>

        <div className="relative mt-14">
          <div className="dashed-path absolute top-[26px] right-0 left-0 hidden h-px animate-dash lg:block" />
          <ol className="grid gap-8 sm:grid-cols-2 lg:grid-cols-6 lg:gap-4">
            {LIFECYCLE.map((s, i) => (
              <Reveal as="li" key={s.n} delay={i * 70} className="relative">
                <div className="flex items-center gap-3 lg:block">
                  <span className="tabular flex h-[52px] w-[52px] shrink-0 items-center justify-center rounded-sm border border-leaf/30 bg-night font-code text-sm text-leaf">
                    {s.n}
                  </span>
                  <span className="dashed-path-v h-8 w-px lg:hidden" />
                </div>
                <h3 className="mt-4 font-display text-base font-semibold tracking-tight text-bone lg:mt-5">
                  {s.t}
                </h3>
                <p className="mt-2 text-[13px] leading-relaxed text-bone/60">{s.d}</p>
              </Reveal>
            ))}
          </ol>
        </div>
      </div>
    </section>
  );
}

/* ───────────────────────── mutations ───────────────────────── */

export function Mutations() {
  return (
    <section id="mutations" className="relative overflow-hidden">
      <div
        className="absolute inset-0 opacity-25"
        style={{
          backgroundImage: `url(${soilImg})`,
          backgroundSize: "620px",
          backgroundRepeat: "repeat",
        }}
      />
      <div
        className="absolute inset-0"
        style={{ background: "radial-gradient(ellipse at 20% 20%, rgba(35,51,24,0.55), #070a06 72%)" }}
      />

      <div className="relative mx-auto grid max-w-[1400px] items-center gap-12 px-5 py-20 sm:px-8 md:py-28 lg:grid-cols-[1.05fr_0.95fr]">
        <div>
          <Reveal>
            <SectionHead
              eyebrow="Rare roll on maturity"
              title={
                <>
                  Silver. Gold. <span className="text-leaf">Rainbow.</span>
                </>
              }
              lead="rareManager.rollOnMaturity runs inside the same burst that snaps the crop to maximum age — so a mutation and a harvest are one event, claimed with a single click."
            />
          </Reveal>

          <ul className="mt-10 space-y-5">
            {MUTATIONS.map((m, i) => (
              <Reveal as="li" key={m.name} delay={i * 90}>
                <div className={`glass ${m.ring} rounded-sm p-4`}>
                  <div className="flex items-end justify-between gap-4">
                    <div>
                      <p className={`font-display text-2xl font-semibold tracking-tight ${m.tone}`}>
                        {m.name}
                      </p>
                      <p className="mt-1 font-code text-[11px] text-bone/60">
                        glow · claim with a click · persists in the crop PDC
                      </p>
                    </div>
                    <p className={`tabular font-display text-4xl leading-none font-bold ${m.tone}`}>
                      {m.odds}
                      <span className="ml-1 font-code text-sm font-normal opacity-60">%</span>
                    </p>
                  </div>
                  <div className="mt-4 h-1.5 w-full overflow-hidden rounded-full bg-night">
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${(Number(m.odds) / 2) * 100}%`,
                        background: m.glow,
                        boxShadow: `0 0 14px ${m.glow}`,
                      }}
                    />
                  </div>
                </div>
              </Reveal>
            ))}
          </ul>
        </div>

        <Reveal delay={120} className="relative">
          <div className="glass relative overflow-hidden rounded-sm">
            <img
              src={mutationsImg}
              alt="Three voxel wheat stalks mutated into silver, gold and rainbow, glowing on dark soil"
              className="aspect-[4/3] w-full object-cover"
            />
            <div
              className="absolute inset-0"
              style={{ background: "linear-gradient(to top, rgba(7,10,6,0.85), rgba(7,10,6,0) 55%)" }}
            />
            <div className="absolute inset-x-5 bottom-4 flex items-center justify-between font-code text-[10px] tracking-[0.18em] text-bone/55 uppercase">
              <span>rollOnMaturity(key, crop)</span>
              <span className="text-leaf">single burst</span>
            </div>
          </div>
          <div className="absolute -top-4 -left-4 hidden h-16 w-16 border-t border-l border-leaf/40 sm:block" />
          <div className="absolute -right-4 -bottom-4 hidden h-16 w-16 border-r border-b border-wheat/40 sm:block" />
        </Reveal>
      </div>
    </section>
  );
}

