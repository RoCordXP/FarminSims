import assert from "node:assert/strict";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const browser = await chromium.launch({ headless: true, args: ["--no-sandbox"] });
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 }, reducedMotion: "reduce" });
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
let checks = 0;
const check = (label, ok) => { assert.ok(ok, label); checks++; console.log("PASS " + label); };

try {
  await page.goto(process.env.TEST_URL || "http://127.0.0.1:4173/", { waitUntil: "networkidle" });
  const trade = page.getByTestId("pet-trade");
  await trade.scrollIntoViewIfNeeded();
  await trade.getByTestId("stored-pet-dragon").getByRole("button", { name: "Shift + L.Click", exact: true }).click();
  check("locked pet withdrawal is refused", (await trade.getByRole("status").textContent()).includes("Unlock this pet"));
  await trade.getByLabel("Simulate a full backpack", { exact: true }).check();
  await trade.getByTestId("stored-pet-fox").getByRole("button", { name: "Shift + L.Click", exact: true }).click();
  check("full bag leaves the pet in storage and drops no head", await trade.getByTestId("stored-pet-fox").count() === 1 && await trade.getByTestId("portable-head").count() === 0);
  await trade.getByLabel("Simulate a full backpack", { exact: true }).uncheck();
  await trade.getByTestId("stored-pet-fox").getByRole("button", { name: "Equip", exact: true }).click();
  await trade.getByTestId("stored-pet-fox").getByRole("button", { name: "Shift + L.Click", exact: true }).click();
  check("equipped pet cannot be withdrawn", (await trade.getByRole("status").textContent()).includes("Unequip this pet"));
  await trade.getByTestId("stored-pet-fox").getByRole("button", { name: "Unequip", exact: true }).click();
  await trade.getByTestId("stored-pet-fox").getByText("Fox", { exact: true }).click({ modifiers: ["Shift"] });
  check("actual Shift + left-click moves pet to a head item", await trade.getByTestId("stored-pet-fox").count() === 0 && await trade.getByTestId("portable-head").count() === 1);
  await trade.getByRole("button", { name: "Give to Player B", exact: true }).click();
  check("head changes owner without depositing a second pet", await trade.getByRole("button", { name: "Player B", exact: true }).getAttribute("aria-pressed") === "true" && await trade.getByTestId("portable-head").count() === 1);
  await trade.getByLabel("Simulate full pet storage (50/50)", { exact: true }).check();
  await trade.getByRole("button", { name: "Right-click to deposit", exact: true }).click();
  check("full storage keeps the head unconsumed", await trade.getByTestId("portable-head").count() === 1 && await trade.getByTestId("stored-pet-fox").count() === 0);
  await trade.getByLabel("Simulate full pet storage (50/50)", { exact: true }).uncheck();
  await trade.getByRole("button", { name: "Right-click to deposit", exact: true }).click();
  check("buyer redeems the same golden fox and spends the head", await trade.getByTestId("portable-head").count() === 0 && await trade.getByTestId("stored-pet-fox").getByText("golden / +0.8 multiplier").count() === 1);
  await trade.getByTestId("stored-pet-fox").getByRole("button", { name: "Sell for coins", exact: true }).click();
  check("buyer can sell deposited pet for Farm Coins", (await trade.getByRole("status").textContent()).includes("1,400 Farm Coins"));

  const progression = page.locator("#progression");
  await progression.scrollIntoViewIfNeeded();
  check("slower leveling is explained with the correct harvest count", (await progression.textContent()).includes("49,550 ordinary harvests"));
  for (let i = 0; i < 5; i++) await progression.getByRole("button", { name: "harvest ×10000", exact: true }).click();
  check("level 100 alone does not unlock rebirth", await progression.getByRole("button", { name: "Rebirth locked - meet all three requirements", exact: true }).count() === 0
    && await progression.locator("button").filter({ hasText: "Rebirth locked" }).isDisabled());
  await progression.getByRole("slider", { name: "money", exact: true }).press("End");
  await progression.getByRole("slider", { name: "Farm Coins", exact: true }).press("End");
  const reborn = progression.getByRole("button", { name: "★ Be reborn", exact: true });
  check("all three requirements unlock the first rebirth", await reborn.isEnabled());
  await reborn.click();
  check("rebirth increments the next requirement", await progression.getByText("Rebirth #2", { exact: true }).count() === 1
    && (await progression.textContent()).includes("next rebirth needs 100,000")
    && (await progression.textContent()).includes("next rebirth needs 10,000"));
  check("rebirth resets money and Farm Coins", await progression.getByRole("slider", { name: "money", exact: true }).inputValue() === "0"
    && await progression.getByRole("slider", { name: "Farm Coins", exact: true }).inputValue() === "0");

  await page.setViewportSize({ width: 390, height: 844 });
  await trade.scrollIntoViewIfNeeded();
  check("mobile page has no horizontal overflow", await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
  await trade.getByRole("button", { name: "Reset demo", exact: true }).click();
  check("mobile demo controls still work", await trade.getByTestId("stored-pet-fox").count() === 1);
  check("no browser runtime errors", errors.length === 0);
  console.log(`${checks} browser checks passed`);
} finally {
  await browser.close();
}