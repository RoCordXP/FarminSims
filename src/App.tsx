import { useEffect, useState } from "react";
import { Hero } from "./components/hero";
import { Commands } from "./components/commands";
import { Features, Lifecycle, Mutations, Stats } from "./components/sections";
import { Skills } from "./components/skills-gui";
import { Progression } from "./components/progression";
import { Pets } from "./components/pets";
import { Weather } from "./components/weather";
import { Source } from "./components/source";
import { CodeBrowser } from "./components/code-browser";
import { CodePanels, Finale, Footer, Setup } from "./components/panels";

const LINKS = [
  { href: "#features", label: "Features" },
  { href: "#lifecycle", label: "Lifecycle" },
  { href: "#mutations", label: "Mutations" },
  { href: "#weather", label: "Weather" },
  { href: "#skills", label: "Skills" },
  { href: "#progression", label: "Levels" },
  { href: "#pets", label: "Pets" },
  { href: "#commands", label: "Commands" },
  { href: "#source", label: "Downloads" },
  { href: "#code", label: "Code" },
  { href: "#setup", label: "Setup" },
];

function Mark() {
  return (
    <svg width="26" height="26" viewBox="0 0 24 24" aria-hidden="true" className="shrink-0">
      <rect x="10" y="11" width="4" height="8" fill="#4c9a1f" />
      <rect x="6" y="7" width="4" height="4" fill="#8cee4f" />
      <rect x="10" y="3" width="4" height="4" fill="#8cee4f" />
      <rect x="14" y="7" width="4" height="4" fill="#f7ce46" />
      <rect x="3" y="19" width="18" height="3" fill="#233318" />
      <rect x="3" y="22" width="18" height="2" fill="#12100a" />
    </svg>
  );
}

function Nav() {
  const [solid, setSolid] = useState(false);
  const [open, setOpen] = useState(false);
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      setSolid(y > 28);
      const max = document.documentElement.scrollHeight - window.innerHeight;
      setProgress(max > 0 ? Math.min(y / max, 1) : 0);
    };
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    window.addEventListener("resize", onScroll);
    return () => {
      window.removeEventListener("scroll", onScroll);
      window.removeEventListener("resize", onScroll);
    };
  }, []);

  return (
    <header
      className={`fixed inset-x-0 top-0 z-50 transition-colors duration-300 ${
        solid ? "border-b border-leaf/12 bg-night/90 backdrop-blur-md" : "border-b border-transparent"
      }`}
    >
      <div className="mx-auto flex h-16 max-w-[1400px] items-center justify-between gap-4 px-5 sm:px-8">
        <a href="#top" className="flex items-center gap-2.5" aria-label="FarmingSimulator — top">
          <Mark />
          <span className="font-display text-[13.5px] leading-none font-semibold tracking-tight text-bone">
            Farming<span className="text-leaf">Simulator</span>
          </span>
        </a>

        <nav className="hidden items-center gap-4 xl:flex" aria-label="Sections">
          {LINKS.map((l) => (
            <a
              key={l.href}
              href={l.href}
              className="font-code text-[11px] tracking-[0.16em] text-bone/50 uppercase transition hover:text-leaf"
            >
              {l.label}
            </a>
          ))}
        </nav>

        <div className="flex items-center gap-2">
          <a
            href="#source"
            className="rounded-sm bg-leaf px-3.5 py-2 font-code text-[11px] tracking-[0.14em] text-night uppercase transition hover:bg-[#9df76a] sm:px-4"
          >
            download
          </a>
          <button
            type="button"
            onClick={() => setOpen((v) => !v)}
            aria-expanded={open}
            aria-label="Toggle section menu"
            className="flex h-9 w-9 items-center justify-center rounded-sm border border-leaf/25 text-leaf xl:hidden"
          >
            <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
              <path
                d={open ? "M3 3l10 10M13 3 3 13" : "M2 4h12M2 8h12M2 12h12"}
                stroke="currentColor"
                strokeWidth="1.6"
                strokeLinecap="square"
              />
            </svg>
          </button>
        </div>
      </div>

      {open && (
        <nav
          className="border-t border-leaf/12 bg-night/95 px-5 py-3 backdrop-blur-md xl:hidden"
          aria-label="Sections"
        >
          <ul className="grid grid-cols-2 gap-2">
            {LINKS.map((l) => (
              <li key={l.href}>
                <a
                  href={l.href}
                  onClick={() => setOpen(false)}
                  className="block rounded-sm px-3 py-2.5 font-code text-[11px] tracking-[0.16em] text-bone/60 uppercase transition hover:bg-leaf/10 hover:text-leaf"
                >
                  {l.label}
                </a>
              </li>
            ))}
          </ul>
        </nav>
      )}

      <div className="absolute inset-x-0 bottom-0 h-[2px] bg-leaf/10" aria-hidden="true">
        <div
          className="h-full bg-gradient-to-r from-leaf-deep via-leaf to-wheat"
          style={{ width: `${progress * 100}%` }}
        />
      </div>
    </header>
  );
}

export default function App() {
  return (
    <div className="min-h-screen bg-night">
      <Nav />
      <main>
        <Hero />
        <Stats />
        <Features />
        <Lifecycle />
        <Mutations />
        <Weather />
        <Skills />
        <Progression />
        <Pets />
        <Commands />
        <CodePanels />
        <Source />
        <CodeBrowser />
        <Setup />
        <Finale />
      </main>
      <Footer />
    </div>
  );
}
