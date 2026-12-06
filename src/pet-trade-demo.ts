import { PETS, petSell, type PetTierKey } from "./data";

export type Trader = "a" | "b";
export type DemoPet = { id: string; type: string; tier: PetTierKey; locked: boolean; worn: boolean };
export type DemoHead = { token: string; pet: DemoPet };
export type TradeDemo = {
  active: Trader;
  storage: Record<Trader, DemoPet[]>;
  bags: Record<Trader, DemoHead[]>;
  liveTokens: string[];
  serial: number;
  bagFull: boolean;
  storageFull: boolean;
  coins: Record<Trader, number>;
  message: string;
};

export const initialTrade = (): TradeDemo => ({
  active: "a",
  storage: {
    a: [
      { id: "pet-fox", type: "fox", tier: "golden", locked: false, worn: false },
      { id: "pet-chick", type: "chick", tier: "normal", locked: false, worn: false },
      { id: "pet-dragon", type: "dragon", tier: "rainbow", locked: true, worn: false },
    ],
    b: [],
  },
  bags: { a: [], b: [] },
  liveTokens: [], serial: 0, bagFull: false, storageFull: false,
  coins: { a: 0, b: 0 },
  message: "Shift + left-click an unlocked pet to withdraw its head.",
});

export type TradeAction =
  | { type: "withdraw" | "lock" | "equip" | "sell"; id: string }
  | { type: "deposit" | "give"; token: string }
  | { type: "actor"; actor: Trader }
  | { type: "bagFull" | "storageFull"; value: boolean }
  | { type: "reset" };

/** Local demo only. The Minecraft plugin uses the durable PetTransferBook, not this state. */
export function tradeReducer(state: TradeDemo, action: TradeAction): TradeDemo {
  if (action.type === "reset") return initialTrade();
  if (action.type === "actor") return { ...state, active: action.actor, message: `Now viewing Player ${action.actor.toUpperCase()}.` };
  if (action.type === "bagFull" || action.type === "storageFull") return { ...state, [action.type]: action.value };

  const who = state.active;
  const storage = state.storage[who];
  const bag = state.bags[who];
  const notice = (message: string): TradeDemo => ({ ...state, message });

  if (action.type === "deposit" || action.type === "give") {
    const head = bag.find((h) => h.token === action.token);
    if (!head || !state.liveTokens.includes(action.token)) return notice("This serial is invalid or already used.");
    if (action.type === "give") {
      const other = who === "a" ? "b" : "a";
      return {
        ...state,
        bags: { ...state.bags, [who]: bag.filter((h) => h !== head), [other]: [...state.bags[other], head] },
        active: other,
        message: `Head transferred to Player ${other.toUpperCase()}. Its pet and line are unchanged.`,
      };
    }
    if (state.storageFull || storage.length >= 50) return notice("Pet storage is full. The head is not consumed.");
    return {
      ...state,
      storage: { ...state.storage, [who]: [...storage, head.pet] },
      bags: { ...state.bags, [who]: bag.filter((h) => h !== head) },
      liveTokens: state.liveTokens.filter((t) => t !== head.token),
      message: "Pet deposited. This head's serial is now spent, including any copies.",
    };
  }

  if (!("id" in action)) return state;
  const pet = storage.find((p) => p.id === action.id);
  if (!pet) return notice("That pet is no longer in storage.");
  if (action.type === "lock" || action.type === "equip") {
    const field = action.type === "lock" ? "locked" : "worn";
    return {
      ...state,
      storage: { ...state.storage, [who]: storage.map((p) => p === pet ? { ...p, [field]: !p[field] } : p) },
      message: `${field === "locked" ? "Lock" : "Equip"} state updated.`,
    };
  }
  if (pet.locked) return notice("Unlock this pet with Shift + right-click first.");
  if (pet.worn) return notice("Unequip this pet before withdrawing or selling it.");
  if (action.type === "sell") {
    const kind = PETS.find((p) => p.key === pet.type)!;
    const value = petSell(kind, pet.tier);
    return {
      ...state,
      storage: { ...state.storage, [who]: storage.filter((p) => p !== pet) },
      coins: { ...state.coins, [who]: state.coins[who] + value },
      message: `Pet sold for ${value.toLocaleString("en-US")} Farm Coins.`,
    };
  }
  if (state.bagFull) return notice("Your bag is full. The pet stays in storage; nothing drops.");
  const serial = state.serial + 1;
  const token = `receipt-${serial.toString().padStart(4, "0")}`;
  return {
    ...state, serial,
    storage: { ...state.storage, [who]: storage.filter((p) => p !== pet) },
    bags: { ...state.bags, [who]: [...bag, { token, pet }] },
    liveTokens: [...state.liveTokens, token],
    message: "Head withdrawn. Trade it, or right-click it to store the same pet again.",
  };
}