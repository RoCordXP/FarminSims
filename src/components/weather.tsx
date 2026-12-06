import { useEffect, useRef } from "react";
import { WEATHERS, type Weather as Front } from "../data";
import { Reveal, SectionHead } from "./ui";

type Kind = "snow" | "lava" | "natural";

type Particle = { x: number; y: number; v: number; s: number; ph: number };

/** A small canvas that draws the same sky effect the plugin spawns around a player. */
function Sky({ kind, color }: { kind: Kind; color: string }) {
  const ref = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = ref.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx) return;

    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    let w = 0;
    let h = 0;
    let raf = 0;

    const resize = () => {
      const r = canvas.getBoundingClientRect();
      const dpr = Math.min(2, window.devicePixelRatio || 1);
      w = r.width;
      h = r.height;
      canvas.width = Math.max(1, Math.round(w * dpr));
      canvas.height = Math.max(1, Math.round(h * dpr));
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();

    const spawn = (initial: boolean): Particle => ({
      x: Math.random() * w,
      y: initial ? Math.random() * h : -12,
      v: kind === "snow" ? 0.35 + Math.random() * 0.6 : kind === "lava" ? 1.6 + Math.random() * 1.6 : 0.5 + Math.random() * 0.6,
      s: kind === "snow" ? 1 + Math.random() * 2.2 : kind === "lava" ? 1.6 + Math.random() * 1.6 : 2.4 + Math.random() * 2.2,
      ph: Math.random() * Math.PI * 2,
    });
    const count = kind === "snow" ? 64 : kind === "lava" ? 34 : 30;
    const particles = Array.from({ length: count }, () => spawn(true));

    const draw = () => {
      ctx.clearRect(0, 0, w, h);
      for (const p of particles) {
        if (kind === "snow") {
          ctx.globalAlpha = 0.85;
          ctx.fillStyle = color;
          ctx.beginPath();
          ctx.arc(p.x, p.y, p.s, 0, Math.PI * 2);
          ctx.fill();
        } else if (kind === "lava") {
          ctx.globalAlpha = 0.95;
          ctx.shadowColor = color;
          ctx.shadowBlur = 8;
          ctx.fillStyle = color;
          ctx.beginPath();
          ctx.ellipse(p.x, p.y, p.s * 0.7, p.s * 1.7, 0, 0, Math.PI * 2);
          ctx.fill();
          ctx.shadowBlur = 0;
        } else {
          ctx.globalAlpha = 0.9;
          ctx.fillStyle = color;
          ctx.save();
          ctx.translate(p.x, p.y);
          ctx.rotate(p.ph);
          ctx.beginPath();
          ctx.ellipse(0, 0, p.s * 1.7, p.s * 0.8, 0, 0, Math.PI * 2);
          ctx.fill();
          ctx.restore();
        }
      }
      ctx.globalAlpha = 1;
    };

    const step = () => {
      for (const p of particles) {
        p.y += p.v;
        p.ph += 0.03;
        if (kind !== "lava") p.x += Math.sin(p.ph) * (kind === "natural" ? 0.9 : 0.35);
        if (p.y > h + 12) Object.assign(p, spawn(false));
      }
      draw();
      raf = requestAnimationFrame(step);
    };

    // Only animate while on screen; with reduced motion, paint one still frame.
    const io = new IntersectionObserver(([entry]) => {
      cancelAnimationFrame(raf);
      if (!entry.isIntersecting) return;
      if (reduce) draw();
      else raf = requestAnimationFrame(step);
    });
    io.observe(canvas);
    window.addEventListener("resize", resize);

    return () => {
      cancelAnimationFrame(raf);
      io.disconnect();
      window.removeEventListener("resize", resize);
    };
  }, [kind, color]);

  return <canvas ref={ref} aria-hidden="true" className="absolute inset-0 h-full w-full" />;
}

function Card({ f, index }: { f: Front; index: number }) {
  const animated = f.fresh;
  return (
    <Reveal delay={index * 70} className="glass card-lift relative flex flex-col overflow-hidden rounded-sm">
      <div className="relative h-36 overflow-hidden" style={{ background: `linear-gradient(180deg, ${f.color}22, #070a06 85%)` }}>
        {animated && <Sky kind={f.key as Kind} color={f.color} />}
        {!animated && (
          <div
            className="absolute inset-0 opacity-60"
            style={{ background: `radial-gradient(ellipse at 50% 120%, ${f.color}55, transparent 65%)` }}
          />
        )}
        {f.fresh && (
          <span className="absolute top-3 left-3 rounded-sm border border-leaf/40 bg-night/80 px-2 py-0.5 font-code text-[9.5px] tracking-[0.18em] text-leaf uppercase">
            new
          </span>
        )}
      </div>
      <div className="flex flex-1 flex-col p-5">
        <h3 className="font-display text-xl font-semibold" style={{ color: f.color }}>
          {f.name}
        </h3>
        <p className="mt-2 text-[13px] leading-relaxed text-bone/60">{f.note}</p>
        <dl className="mt-4 grid grid-cols-3 gap-2 border-t border-leaf/12 pt-4">
          <div>
            <dt className="font-code text-[9.5px] tracking-[0.16em] text-bone/40 uppercase">tier</dt>
            <dd className="mt-0.5 text-[12.5px] text-bone/80">{f.tier}</dd>
          </div>
          <div>
            <dt className="font-code text-[9.5px] tracking-[0.16em] text-bone/40 uppercase">yield</dt>
            <dd className="tabular mt-0.5 font-code text-[12.5px] text-wheat">×{f.yield}</dd>
          </div>
          <div>
            <dt className="font-code text-[9.5px] tracking-[0.16em] text-bone/40 uppercase">chance</dt>
            <dd className="tabular mt-0.5 font-code text-[12.5px] text-leaf">{f.chance}%</dd>
          </div>
        </dl>
        <p className="mt-3 font-code text-[10.5px] text-bone/40">
          sky effect · {f.particle === "—" ? "none" : f.particle}
        </p>
      </div>
    </Reveal>
  );
}

export function Weather() {
  return (
    <section id="weather" className="border-t border-leaf/10 bg-night">
      <div className="mx-auto max-w-[1400px] px-5 py-20 sm:px-8 md:py-28">
        <Reveal>
          <SectionHead
            eyebrow="/farmweather · five fronts"
            title={
              <>
                Snow, lava, natural — <span className="text-leaf">and the two that were already there</span>.
              </>
            }
            lead="Every thirty minutes the sky rolls a weighted die across all five fronts. Each one unlocks its own exclusive mutation tier for as long as it lasts; the three new ones also paint the sky around every player. Particle, count, weight and duration are all editable in config.yml."
          />
        </Reveal>

        <div className="mt-12 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {WEATHERS.map((f, i) => (
            <Card key={f.key} f={f} index={i} />
          ))}
        </div>

        <Reveal delay={120} className="mt-4 rounded-sm border border-leaf/15 bg-white/[0.02] p-5">
          <p className="font-code text-[11.5px] leading-relaxed text-bone/60">
            <span className="text-leaf">/farmweather start &lt;candy|radioactive|snow|lava|natural&gt; [seconds]</span>
            {"  ·  "}
            weight 0 switches a front off{"  ·  "}
            the Natural front also turns on real rain, and only clears the rain it started
          </p>
        </Reveal>
      </div>
    </section>
  );
}
