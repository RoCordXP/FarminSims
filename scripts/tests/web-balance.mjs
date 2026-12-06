import assert from "node:assert/strict";
import { build } from "esbuild";
import { execFileSync } from "node:child_process";
import { readdirSync } from "node:fs";

const bundle = await build({
  stdin: { contents: 'export * from "./src/data.ts"; export * from "./src/pet-trade-demo.ts";', resolveDir: process.cwd() },
  bundle: true, write: false, platform: "node", format: "esm",
});
const web = await import(`data:text/javascript;base64,${Buffer.from(bundle.outputFiles[0].text).toString("base64")}`);
const classpath = ["/tmp/out/lib", "/tmp/out/sim", "/tmp/out/test",
  ...readdirSync("/tmp/deps").filter((f) => f.endsWith(".jar")).map((f) => `/tmp/deps/${f}`)].join(":");
const java = JSON.parse(execFileSync("/tmp/jdk/bin/java", ["-cp", classpath, "BalanceDump"], { encoding: "utf8" }));
const ts = {
  costs: java.costs.map(([r]) => { const c = web.rebirthRequirements(r); return [r, c.money, c.coins]; }),
  needs: java.needs.map(([level]) => [level, web.xpToNext(level)]),
  totalXp: web.totalXpToMax(),
  gains: java.gains.map(([xp]) => { const g = web.addXp(0, 0, xp); return [xp, g.level, g.xp]; }),
};
assert.deepEqual(ts, java);
console.log("PASS web/Java parity: 9 rebirth prices, 6 XP thresholds, 8 XP rollovers and total XP");

// Property check: arbitrary clicks may move or sell a pet, but must never copy it.
let state = web.initialTrade();
let seed = 42;
const random = (n) => { seed = (Math.imul(seed, 1664525) + 1013904223) | 0; return (seed >>> 0) % n; };
for (let i = 0; i < 10000; i++) {
  const owner = state.active;
  const pets = state.storage[owner];
  const heads = state.bags[owner];
  const action = random(7);
  if (action === 0) state = web.tradeReducer(state, { type: "actor", actor: owner === "a" ? "b" : "a" });
  else if (action <= 3 && pets.length) state = web.tradeReducer(state, { type: ["withdraw", "lock", "equip"][action - 1], id: pets[random(pets.length)].id });
  else if (heads.length) state = web.tradeReducer(state, { type: action % 2 ? "give" : "deposit", token: heads[random(heads.length)].token });
  const ids = [...state.storage.a, ...state.storage.b, ...state.bags.a.map((h) => h.pet), ...state.bags.b.map((h) => h.pet)].map((p) => p.id);
  assert.equal(ids.length, 3);
  assert.equal(new Set(ids).size, 3);
  const liveHeads = [...state.bags.a, ...state.bags.b].map((h) => h.token).sort();
  assert.deepEqual(liveHeads, [...state.liveTokens].sort());
}
console.log("PASS 10,000 demo actions preserve exactly three pets with no duplicated or orphaned live serials");