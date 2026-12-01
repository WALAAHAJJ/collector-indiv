// Test de bout en bout : ouvre le vrai site dans un navigateur, avec une API simulée.
// Lancement : npm run build && npm run e2e
import { spawn } from "node:child_process";
import assert from "node:assert/strict";
import { chromium } from "playwright";

const PORT = 4173;
const BASE = `http://localhost:${PORT}`;

const listings = Array.from({ length: 15 }, (_, i) => ({
  id: `00000000-0000-4000-8000-${String(i + 1).padStart(12, "0")}`,
  ownerId: "11111111-1111-4111-8111-111111111111",
  name: `Objet de collection ${i + 1}`,
  description: "Annonce de test",
  category: "Jouets",
  condition: "GOOD",
  price: 10 + i,
  shippingCost: 5,
  hasPhoto: false,
  status: "APPROVED",
  createdAt: "2026-01-01T10:00:00Z",
}));

async function waitForServer() {
  for (let i = 0; i < 60; i++) {
    try {
      if ((await fetch(BASE)).ok) return;
    } catch {
      // le serveur démarre encore
    }
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  throw new Error("Le serveur de prévisualisation ne répond pas.");
}

async function openSite(browser, viewport, requests) {
  const context = await browser.newContext({ viewport });
  const page = await context.newPage();
  // Keycloak et l'API sont simulés : le test ne dépend d'aucun service.
  await page.route("**/realms/**", (route) => route.abort());
  await page.route("**/api/categories", (route) => route.fulfill({ json: [] }));
  await page.route("**/api/collectibles/catalog*", (route) => {
    requests.push(route.request().url());
    route.fulfill({ json: listings });
  });
  await page.goto(BASE);
  await page.locator(".listing-card").first().waitFor();
  return { context, page };
}

const server = spawn("npx", ["vite", "preview", "--port", String(PORT), "--strictPort"], {
  stdio: "ignore",
});
let failure = null;
const browser = await chromium.launch();

try {
  await waitForServer();

  // 1. Le catalogue affiche 12 annonces par page, puis le reste sur la page suivante.
  const requests = [];
  const desktop = await openSite(browser, { width: 1280, height: 800 }, requests);
  assert.equal(await desktop.page.locator(".listing-card").count(), 12);
  await desktop.page.locator(".pagination button").last().click();
  assert.equal(await desktop.page.locator(".listing-card").count(), 3);

  // 2. La recherche interroge l'API avec le texte saisi.
  await desktop.page.getByRole("searchbox").or(desktop.page.getByPlaceholder(/./).first()).first().fill("Lego");
  await desktop.page.keyboard.press("Enter");
  await desktop.page.waitForTimeout(800);
  assert.ok(
    requests.some((url) => url.includes("search=Lego")),
    "la recherche doit être envoyée à l'API",
  );
  await desktop.context.close();

  // 3. Sur téléphone, la page ne déborde pas en largeur.
  const mobile = await openSite(browser, { width: 390, height: 800 }, []);
  const overflow = await mobile.page.evaluate(
    () => document.documentElement.scrollWidth - window.innerWidth,
  );
  assert.ok(overflow <= 1, `débordement horizontal de ${overflow}px sur mobile`);
  await mobile.context.close();

  console.log("E2E : 3 scénarios réussis");
} catch (error) {
  failure = error;
  console.error(error);
} finally {
  await browser.close();
  server.kill();
}
process.exit(failure ? 1 : 0);
