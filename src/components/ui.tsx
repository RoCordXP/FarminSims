import { useEffect, useRef, useState, type ReactNode } from "react";

/** Reveal-on-scroll wrapper: elements settle upward like a planted seedling. */
export function Reveal({
  children,
  delay = 0,
  className = "",
  as: Tag = "div",
}: {
  children: ReactNode;
  delay?: number;
  className?: string;
  as?: "div" | "section" | "li" | "tr";
}) {
  const ref = useRef<HTMLDivElement | null>(null);
  const [seen, setSeen] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((e) => {
          if (e.isIntersecting) {
            setSeen(true);
            io.unobserve(e.target);
          }
        });
      },
      { rootMargin: "0px 0px -8% 0px", threshold: 0.08 },
    );
    io.observe(el);
    return () => io.disconnect();
  }, []);

  const Component = Tag as "div";
  return (
    <Component
      ref={ref}
      className={`reveal ${seen ? "is-in" : ""} ${className}`}
      style={{ transitionDelay: `${delay}ms` }}
    >
      {children}
    </Component>
  );
}

/** Section eyebrow + headline, aligned to the page's left rail. */
export function SectionHead({
  eyebrow,
  title,
  lead,
  align = "left",
}: {
  eyebrow: string;
  title: ReactNode;
  lead?: ReactNode;
  align?: "left" | "center";
}) {
  return (
    <div className={align === "center" ? "mx-auto max-w-3xl text-center" : "max-w-3xl"}>
      <div
        className={`mb-5 flex items-center gap-3 font-code text-[11px] tracking-[0.3em] text-leaf uppercase ${
          align === "center" ? "justify-center" : ""
        }`}
      >
        <span className="h-px w-8 bg-leaf/50" />
        {eyebrow}
        <span className={`dashed-path h-px w-16 ${align === "center" ? "" : ""}`} />
      </div>
      <h2 className="font-display text-[clamp(2rem,4.6vw,3.5rem)] leading-[1.02] font-semibold tracking-tight text-bone">
        {title}
      </h2>
      {lead && (
        <p className="mt-5 text-[15px] leading-relaxed text-bone/55 md:text-base">{lead}</p>
      )}
    </div>
  );
}

/** Minecraft-style chat line, used for the language.yml preview. */
export function ChatPreview() {
  return (
    <div className="mc-frame relative overflow-hidden rounded-sm bg-black/85 p-4 font-code text-[13px] leading-6">
      <p className="mc-shadow text-[#ff6b6b]">
        <span className="text-[#ff9f43]">[!] </span>
        This tool lacks the required crop permission or Fortune level!
        <span className="text-[#9aa5a0]">&lt;gray&gt;</span>
      </p>
      <p className="mc-shadow">
        <span className="text-wheat">+12</span>
        <span className="text-[#f4f7f2]"> Wheat </span>
        <span className="text-[#9aa5a0]">| </span>
        <span className="text-leaf">Smart replant engaged.</span>
      </p>
      <p className="mc-shadow bg-gradient-to-r from-wheat to-leaf bg-clip-text font-semibold text-transparent">
        Harvester… &lt;gradient:#f7ce46:#8cee4f&gt;
      </p>
      <p className="mc-shadow text-[#9aa5a0]">[FarmingSimulator] region “valley” · 480 cells · Folia region thread #7</p>
    </div>
  );
}

export function CopyButton({ text, label = "Copy" }: { text: string; label?: string }) {
  const [done, setDone] = useState(false);
  return (
    <button
      type="button"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(text);
        } catch {
          /* clipboard blocked — the label still confirms the intent */
        }
        setDone(true);
        window.setTimeout(() => setDone(false), 1600);
      }}
      className="rounded-sm border border-leaf/25 px-2.5 py-1 font-code text-[10px] tracking-[0.18em] text-leaf/80 uppercase transition hover:border-leaf/60 hover:text-leaf"
    >
      {done ? "copied ✓" : label}
    </button>
  );
}
