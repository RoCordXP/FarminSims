# Pet Items And Progression Balance V2

## Pet Heads

Open `/petinv` and use these controls:

| Action | Result |
| --- | --- |
| Left-click | Equip or unequip |
| Right-click | Sell for Farm Coins, with the existing confirmation |
| Shift + left-click | Withdraw one unlocked, unequipped pet as a player-head item |
| Shift + right-click | Lock or unlock |

The head keeps the pet's skin, species, line, identity and original acquisition time.
Players can give or trade it as a normal inventory item. A buyer right-clicks it in
their main hand to deposit it into `/petinv`, then equips it normally or sells it for
Farm Coins. This adds transferable items, not a separate auction-house plugin.

- Withdrawal requires a free main-inventory slot. Nothing is dropped when the bag is full.
- Deposit requires room in the 50-pet collection; a refused deposit keeps the item.
- Heads cannot be placed as blocks. Offhand events cannot redeem a second copy.
- Each head references an active, random receipt in `pets.json`. Names and lore are not trusted.
- A receipt can be redeemed only once. Copied or replayed heads do not produce extra pets.
- Receipt creation/removal and pet ownership are saved in the same atomic file update.
- Failed file writes roll ownership back. Pending physical deliveries retry on login or `/petinv`.

Back up and keep `pets.json` when updating or restoring the server: outstanding pet
items need the matching receipt records. Do not roll player inventory data and
`pets.json` back to unrelated points in time. External shops must preserve item PDC.

## Rebirth Costs

Level 100 remains mandatory. The next cost is:

`base * (1 + completedRebirths * requirementGrowth)`

| Rebirth transition | Money | Farm Coins |
| --- | ---: | ---: |
| 0 to 1 | 50,000 | 5,000 |
| 1 to 2 | 100,000 | 10,000 |
| 2 to 3 | 150,000 | 15,000 |
| 3 to 4 | 200,000 | 20,000 |

Relevant config keys are `rebirth.required-money`, `rebirth.required-coins` and
`rebirth.requirement-growth` (default `1.0`; `0` restores flat requirements).
The GUI, validation and new placeholders all read the player's next cost:

- `%farmingsim_rebirth_required_money%`
- `%farmingsim_rebirth_required_coins%`

The previous reset policy is unchanged: rebirth clears money, Farm Coins, farm
level, farm XP and temporary multipliers while retaining permanent bonuses and pets.
Without Vault, the existing no-money-provider exemption remains in effect.

## Slower Leveling

| Setting | Previous stock value | Balance V2 |
| --- | ---: | ---: |
| `levels.xp-base` | 100 | 250 |
| `levels.xp-growth` | 0.12 | 0.18 |
| `levels.xp-per-harvest` | 10 | 5 |
| `levels.xp-rarity-cap` | 5 | 2 |

The curve stays `xpBase * (1 + xpGrowth * currentLevel)`. It now takes 247,750 XP,
or 49,550 ordinary harvests before skill bonuses, to reach level 100. That is
approximately 7.1 times the previous ordinary-harvest count. Yield multipliers
do not multiply farm XP.

On startup or `/farm reload`, the one-time V2 migration backs up existing config
as `config.before-progression-v2.yml`, upgrades only matching previous stock values,
and records `balance.progression-version: 2`. Custom settings and existing player
levels are preserved. Edit the new values and reload to tune the pacing yourself.

## Verification

- `python3 scripts/build_plugins.py`: compile both plugins, test rules, actual portable-head
  interaction events, real file round trips, concurrent redemption and failed writes; generate
  the downloadable JAR data URIs and embedded source browser.
- `node scripts/tests/web-balance.mjs`: compare web calculations with the compiled Java rules
  and run 10,000 invariant checks on the web trading demo.
- `npm run build`: production website build.
- `scripts/tests/browser-trade.mjs`: Playwright desktop/mobile interactions. Requires an
  installed Playwright runtime; `PLAYWRIGHT_MODULE` can point to an isolated installation.

These checks do not replace a live Minecraft test with your economy and trading plugins.