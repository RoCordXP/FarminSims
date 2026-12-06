import { useReducer } from "react";
import { PETS, formatMult, petMultiplier, type PetTierKey } from "../data";
import { initialTrade, tradeReducer } from "../pet-trade-demo";
import fox from "../assets/pets/fox.png";
import chick from "../assets/pets/chick.png";
import dragon from "../assets/pets/dragon.png";

const FACES: Record<string, string> = { fox, chick, dragon };
const actionClass = "rounded-sm border border-leaf/25 px-2.5 py-1.5 font-code text-[10px] tracking-wide text-bone/70 transition hover:border-leaf hover:text-leaf";

function PetHead({ type, tier }: { type: string; tier: PetTierKey }) {
  return (
    <img src={FACES[type]} alt={`${tier} ${type} head`} width={48} height={48}
      className={`h-12 w-12 rounded-sm ${tier === "rainbow" ? "ring-rainbow" : tier === "golden" ? "ring-1 ring-wheat" : "ring-1 ring-white/30"}`}
      style={{ imageRendering: "pixelated" }} />
  );
}

export function PetTrade() {
  const [state, dispatch] = useReducer(tradeReducer, undefined, initialTrade);
  const who = state.active;
  const stored = state.storage[who];
  const bag = state.bags[who];
  return (
    <div className="glass overflow-hidden rounded-sm" data-testid="pet-trade">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-leaf/15 px-5 py-4 md:px-7">
        <div>
          <p className="font-code text-[10px] tracking-[0.2em] text-leaf uppercase">Portable pets</p>
          <h4 className="mt-1 font-display text-xl font-semibold text-bone">From collection to tradeable head.</h4>
        </div>
        <div className="flex items-center gap-2" role="group" aria-label="Trade participant">
          {(["a", "b"] as const).map((actor) => (
            <button key={actor} type="button" aria-pressed={who === actor}
              onClick={() => dispatch({ type: "actor", actor })}
              className={`rounded-sm border px-3 py-2 font-code text-[11px] transition ${who === actor ? "border-leaf bg-leaf text-night" : "border-leaf/20 text-bone/60 hover:text-leaf"}`}>
              Player {actor.toUpperCase()}
            </button>
          ))}
          <button type="button" className={actionClass} onClick={() => dispatch({ type: "reset" })}>Reset demo</button>
        </div>
      </div>

      <div className="grid md:grid-cols-2">
        <div className="min-w-0 border-b border-leaf/10 p-5 md:border-r md:border-b-0 md:p-7">
          <div className="mb-4 flex items-center justify-between font-code text-[11px]">
            <span className="text-bone/70">/petinv <span className="text-bone/40">{stored.length}/50</span></span>
            <span className="tabular text-wheat">{state.coins[who].toLocaleString("en-US")} Farm Coins</span>
          </div>
          <div className="min-h-64 space-y-3">
            {stored.map((pet) => {
              const type = PETS.find((p) => p.key === pet.type)!;
              return (
                <div key={pet.id} data-testid={`stored-${pet.id}`} className="rounded-sm border border-white/10 bg-night/50 p-3"
                  onClick={(event) => { if (event.shiftKey) dispatch({ type: "withdraw", id: pet.id }); }}
                  onContextMenu={(event) => { event.preventDefault(); if (event.shiftKey) dispatch({ type: "lock", id: pet.id }); }}>
                  <div className="flex items-center gap-3">
                    <PetHead type={pet.type} tier={pet.tier} />
                    <div className="min-w-0">
                      <p className="font-display text-[15px] font-medium text-bone">{type.name}</p>
                      <p className="font-code text-[10px] text-bone/50">{pet.tier} / +{formatMult(petMultiplier(type, pet.tier))} multiplier</p>
                      <p className="mt-0.5 font-code text-[10px] text-wheat">{pet.locked ? "LOCKED" : pet.worn ? "EQUIPPED" : "READY TO WITHDRAW"}</p>
                    </div>
                  </div>
                  <div className="mt-3 flex flex-wrap gap-1.5">
                    <button type="button" className={actionClass} onClick={(event) => { event.stopPropagation(); dispatch({ type: "withdraw", id: pet.id }); }}>Shift + L.Click</button>
                    <button type="button" className={actionClass} onClick={(event) => { event.stopPropagation(); dispatch({ type: "lock", id: pet.id }); }}>{pet.locked ? "Unlock" : "Lock"}</button>
                    <button type="button" className={actionClass} onClick={(event) => { event.stopPropagation(); dispatch({ type: "equip", id: pet.id }); }}>{pet.worn ? "Unequip" : "Equip"}</button>
                    <button type="button" className={actionClass} onClick={(event) => { event.stopPropagation(); dispatch({ type: "sell", id: pet.id }); }}>Sell for coins</button>
                  </div>
                </div>
              );
            })}
            {stored.length === 0 && <p className="py-14 text-center font-code text-[11px] leading-relaxed text-bone/40">No stored pets.<br />Deposit a head from the backpack.</p>}
          </div>
        </div>

        <div className="min-w-0 p-5 md:p-7">
          <p className="mb-4 font-code text-[11px] text-bone/70">Player {who.toUpperCase()}'s backpack</p>
          <div className="min-h-64 space-y-3">
            {bag.map((head) => (
              <div key={head.token} data-testid="portable-head" className="rounded-sm border border-wheat/25 bg-wheat/[0.04] p-4">
                <div className="flex items-center gap-3">
                  <PetHead type={head.pet.type} tier={head.pet.tier} />
                  <div>
                    <p className="font-display text-[15px] text-bone">{PETS.find((p) => p.key === head.pet.type)!.name}</p>
                    <p className="font-code text-[10px] text-wheat">{head.pet.tier} / {head.token}</p>
                    <p className="mt-1 font-code text-[10px] text-bone/45">Same pet. One live serial.</p>
                  </div>
                </div>
                <div className="mt-4 flex flex-wrap gap-2">
                  <button type="button" onClick={() => dispatch({ type: "deposit", token: head.token })}
                    className="rounded-sm bg-leaf px-3 py-2 font-code text-[11px] text-night transition hover:bg-[#9df76a]">Right-click to deposit</button>
                  <button type="button" className={actionClass} onClick={() => dispatch({ type: "give", token: head.token })}>Give to Player {who === "a" ? "B" : "A"}</button>
                </div>
              </div>
            ))}
            {bag.length === 0 && <div className="flex min-h-64 flex-col items-center justify-center border border-dashed border-white/10 px-6 text-center">
              <svg className="mb-3 h-9 w-9 text-wheat/45" viewBox="0 0 32 32" fill="none" aria-hidden="true"><path d="M8 10V5h16v5M5 11h22v18H5zM12 17h8v6h-8z" stroke="currentColor" strokeWidth="1.5" /></svg>
              <p className="font-code text-[11px] leading-relaxed text-bone/45">Withdraw a pet to see its head here.<br />Trade the item, not a copy of your pet.</p>
            </div>}
          </div>
          <div className="mt-5 space-y-2 border-t border-white/10 pt-4 font-code text-[10px] text-bone/50">
            <label className="flex items-center gap-2"><input type="checkbox" className="accent-[#8cee4f]" checked={state.bagFull} onChange={(e) => dispatch({ type: "bagFull", value: e.target.checked })} />Simulate a full backpack</label>
            <label className="flex items-center gap-2"><input type="checkbox" className="accent-[#8cee4f]" checked={state.storageFull} onChange={(e) => dispatch({ type: "storageFull", value: e.target.checked })} />Simulate full pet storage (50/50)</label>
          </div>
        </div>
      </div>
      <div className="border-t border-leaf/15 px-5 py-4 md:px-7">
        <p role="status" aria-live="polite" className="font-code text-[11px] leading-relaxed text-leaf">{state.message}</p>
        <p className="mt-2 text-[11px] leading-relaxed text-bone/45">Local web demo, not connected to a Minecraft server. In-game: Shift + left-click withdraws; Shift + right-click locks. Heads can be given, traded or sold through your server's item-trading system.</p>
      </div>
    </div>
  );
}