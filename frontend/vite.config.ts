import { loadEnv, type ProxyOptions } from "vite";
import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, ".", "");

  const collectionUrl = env.VITE_COLLECTION_SERVICE_URL;
  const notificationUrl = env.VITE_NOTIFICATION_SERVICE_URL;
  const direct = (target: string): ProxyOptions => ({ target, changeOrigin: true });

  // Par défaut, toute l'API passe par la gateway (docker compose, http://localhost:8090).
  // Si une adresse de service est fournie (Kubernetes, service lancé seul), la requête va directement au service.
  const proxy: Record<string, ProxyOptions> =
    collectionUrl || notificationUrl
      ? {
          "/api/collectibles": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/categories": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/orders": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/reviews": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/sellers": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/admin": direct(collectionUrl || "http://127.0.0.1:8081"),
          "/api/notifications": direct(notificationUrl || "http://127.0.0.1:8083"),
        }
      : { "/api": direct(env.VITE_GATEWAY_URL || "http://127.0.0.1:8090") };

  return {
    plugins: [react()],
    server: {
      host: "0.0.0.0",
      // Keycloak ne renvoie vers le site que depuis http://localhost:5173 : pas de changement de port silencieux.
      port: 5173,
      strictPort: true,
      proxy,
    },
    test: {
      environment: "jsdom",
      setupFiles: ["./tests/setup.ts"],
      include: ["tests/**/*.test.{ts,tsx}"],
      css: false,
      coverage: {
        provider: "v8",
        reporter: ["text", "lcov"],
        include: ["src/**/*.{ts,tsx}"],
        exclude: ["src/main.tsx"],
        // Seuils bloquants (mesure du moment : 98 % des lignes, 90 % des branches) : la CI échoue si la couverture baisse.
        thresholds: { lines: 95, statements: 95, functions: 95, branches: 85 },
      },
    },
  };
});
