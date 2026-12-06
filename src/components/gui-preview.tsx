import { useState } from "react";
import { GUI_LAYOUTS, type GuiLayout } from "../gui-layouts";
import chick from "../assets/pets/chick.png";
import piglet from "../assets/pets/piglet.png";
import fox from "../assets/pets/fox.png";
import unicorn from "../assets/pets/unicorn.png";
import bee from "../assets/pets/bee.png";
import mooshroom from "../assets/pets/mooshroom.png";
import panda from "../assets/pets/panda.png";
import dragon from "../assets/pets/dragon.png";

const FACES = [chick, piglet, fox, unicorn, bee, mooshroom, panda, dragon];

/** Cells that hold a pet's head. */
const PET_CELLS = new Set(["p", "e", "L", "I", "v"]);

/** A button or marker, drawn as a small glyph. */
const GLYPHS: Record<string, { text: string; label: string; tone: string }> = {
  i: { text: "i", label: "information", tone: "border-[#7fd8ff]/60 text-[#7fd8ff]" },
  t: { text: "✿", label: "statistics", tone: "border-wheat/60 text-wheat" },
  b: { text: "◉", label: "the roll button", tone: "border-leaf text-leaf" },
  m: { text: "⚙", label: "the machine", tone: "border-wheat/60 text-wheat" },
  f: { text: "⚒", label: "the fuse button", tone: "border-leaf text-leaf" },
  x: { text: "⌫", label: "clear", tone: "border-white/30 text-bone/70" },
  P: { text: "◀", label: "previous page", tone: "border-white/30 text-bone/70" },
  N: { text: "▶", label: "next page", tone: "border-white/30 text-bone/70" },
  g: { text: "▤", label: "page", tone: "border-white/30 text-bone/70" },
  "<": { text: "↩", label: "back", tone: "border-white/30 text-bone/70" },
};

/** Panes of glass. The first two are the NEW design; the rest only ever existed in the old one. */
const PANES: Record<string, { cls: string; label: string }> = {
  "#": { cls: "border-black bg-[#0a0a0a]", label: "corner accent" },
  s: { cls: "border-[#8cee4f] bg-[#8cee4f]/75", label: "state bracket" },
  l: { cls: "border-[#8cee4f]/50 bg-[#8cee4f]/50", label: "lime pane" },
  y: { cls: "border-[#8b8b8b]/60 bg-[#8b8b8b]/55", label: "gray pane" },
  q: { cls: "border-[#d4d4d4]/50 bg-[#d4d4d4]/40", label: "empty-slot pane" },
};

function Cell({ ch, n }: { ch: string; n: number }) {
  const base = "aspect-square rounded-[3px] border";
  if (ch === ".") {
    return <div className={`${base} border-white/[0.06] bg-white/[0.02]`} aria-hidden="true" />;
  }
  const pane = PANES[ch];
  if (pane) {
    return <div className={`${base} ${pane.cls}`} aria-hidden="true" />;
  }
  if (PET_CELLS.has(ch)) {
    return (
      <div className={`${base} flex items-center justify-center border-white/15 bg-white/[0.05] p-[2px]`} aria-hidden="true">
        <img
          src={FACES[n % FACES.length]}
          alt=""
          className="h-full w-full rounded-[2px]"
          style={{ imageRendering: "pixelated" }}
        />
      </div>
    );
  }
  const glyph = GLYPHS[ch];
  return (
    <div
      className={`${base} flex items-center justify-center bg-white/[0.04] font-code text-[11px] leading-none ${
        glyph ? glyph.tone : "border-white/15 text-bone/50"
      }`}
      aria-hidden="true"
    >
      {glyph ? glyph.text : ch}
    </div>
  );
}

function Plan({ layout, old }: { layout: GuiLayout; old: boolean }) {
  const rows = old ? layout.oldRows : layout.rows;
  const glass = old ? layout.oldGlass : layout.glass;
  return (
    <div
      role="img"
      aria-label={`${layout.title}, ${old ? "before" : "now"}: ${glass} panes of glass in ${layout.slots} slots`}
      className="grid grid-cols-9 gap-[3px] rounded-sm border border-leaf/15 bg-[#12150f] p-2"
    >
      {rows.flatMap((row, r) => row.split("").map((ch, c) => <Cell key={`${r}-${c}`} ch={ch} n={r * 9 + c} />))}
    </div>
  );
}

const ORDER = ["crate", "inventory", "machine"] as const;

export function GuiPreview() {
  const [old, setOld] = useState(false);
  const total = ORDER.reduce((n, k) => n + (old ? GUI_LAYOUTS[k].oldGlass : GUI_LAYOUTS[k].glass), 0);
  const was = ORDER.reduce((n, k) => n + GUI_LAYOUTS[k].oldGlass, 0);
  const now = ORDER.reduce((n, k) => n + GUI_LAYOUTS[k].glass, 0);

  return (
    <div className="glass rounded-sm p-5 md:p-7">
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex gap-2" role="group" aria-label="Which design">
          {[false, true].map((isOld) => (
            <button
              key={String(isOld)}
              type="button"
              onClick={() => setOld(isOld)}
              aria-pressed={old === isOld}
              className={`rounded-full border px-4 py-1.5 font-code text-[10.5px] tracking-[0.16em] uppercase transition ${
                old === isOld
                  ? isOld
                    ? "border-[#ff6b6b] bg-[#ff6b6b] text-night"
                    : "border-leaf bg-leaf text-night"
                  : "border-leaf/20 text-bone/55 hover:border-leaf/50 hover:text-bone"
              }`}
            >
              {isOld ? "before" : "now"}
            </button>
          ))}
        </div>
        <p className="tabular font-code text-[12px] text-bone/70">
          <span className={old ? "text-[#ff9b9b]" : "text-leaf"}>{total}</span> panes of glass across the three panels
          <span className="text-bone/40">
            {" "}
            · was {was}, now {now}
          </span>
        </p>
      </div>

      <div className="mt-5 grid gap-6 md:grid-cols-3">
        {ORDER.map((key) => {
          const layout = GUI_LAYOUTS[key];
          return (
            <figure key={key}>
              <Plan layout={layout} old={old} />
              <figcaption className="mt-2 flex items-baseline justify-between font-code text-[11px]">
                <span className="text-bone/80">{layout.title}</span>
                <span className="tabular text-bone/45">
                  <span className={old ? "text-[#ff9b9b]" : "text-leaf"}>{old ? layout.oldGlass : layout.glass}</span> glass ·{" "}
                  {layout.slots} slots
                </span>
              </figcaption>
            </figure>
          );
        })}
      </div>

      <ul className="mt-5 flex flex-wrap items-center gap-x-5 gap-y-2 font-code text-[10.5px] text-bone/55">
        <li className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded-[2px] border border-black bg-[#0a0a0a]" aria-hidden="true" /> corner accent
        </li>
        <li className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded-[2px] border border-[#8cee4f] bg-[#8cee4f]/75" aria-hidden="true" /> state bracket
          (lime · orange · red · gray, hover says why)
        </li>
        {old && (
          <li className="flex items-center gap-1.5">
            <span className="h-3 w-3 rounded-[2px] border border-[#8b8b8b]/60 bg-[#8b8b8b]/55" aria-hidden="true" /> the old
            lime / gray frame
          </li>
        )}
        <li className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded-[2px] border border-white/10 bg-white/[0.02]" aria-hidden="true" /> empty
        </li>
      </ul>

      <p className="mt-4 max-w-3xl text-[13px] leading-relaxed text-bone/55">
        No frame any more. Every panel is the same left and right, leaves its borders empty, and keeps glass for things that
        mean something — four corners on the crate, and two brackets either side of the main button whose colour is the
        state. The inventory has none at all; an empty worn slot is a dim dye, not a pane. These grids are generated from the
        same floor plan the plugin builds its slot numbers from, so they cannot disagree with it.
      </p>
    </div>
  );
}
