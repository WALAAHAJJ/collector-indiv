import { afterEach, describe, expect, it } from "vitest";
import config from "../vite.config";

type ResolvedConfig = {
  server: { port: number; strictPort: boolean; proxy: Record<string, { target: string }> };
};

function resolve(): ResolvedConfig {
  return config({ command: "serve", mode: "test" }) as ResolvedConfig;
}

afterEach(() => {
  delete process.env.VITE_COLLECTION_SERVICE_URL;
  delete process.env.VITE_NOTIFICATION_SERVICE_URL;
  delete process.env.VITE_GATEWAY_URL;
});

describe("port du serveur de développement", () => {
  it("reste le 5173, le seul que Keycloak autorise, sans en changer en silence", () => {
    const { server } = resolve();

    expect(server.port).toBe(5173);
    expect(server.strictPort).toBe(true);
  });
});

describe("proxy par défaut : la gateway", () => {
  it("envoie toute l'API à la gateway du port 8090", () => {
    const { proxy } = resolve().server;

    expect(Object.keys(proxy)).toEqual(["/api"]);
    expect(proxy["/api"].target).toBe("http://127.0.0.1:8090");
  });

  it("accepte une autre adresse de gateway", () => {
    process.env.VITE_GATEWAY_URL = "http://gateway:8080";

    expect(resolve().server.proxy["/api"].target).toBe("http://gateway:8080");
  });

  it("ne redirige plus la connexion : elle passe par Keycloak", () => {
    expect(resolve().server.proxy["/api/auth"]).toBeUndefined();
  });
});

describe("proxy direct, quand une adresse de service est fournie (Kubernetes)", () => {
  it.each([
    "/api/collectibles",
    "/api/categories",
    "/api/admin",
    "/api/orders",
  ])("envoie %s au collection-service", (route) => {
    process.env.VITE_COLLECTION_SERVICE_URL = "http://collection-service:8080";

    expect(resolve().server.proxy[route].target).toBe("http://collection-service:8080");
  });

  it("envoie /api/notifications au notification-service", () => {
    process.env.VITE_NOTIFICATION_SERVICE_URL = "http://notification-service:8080";

    expect(resolve().server.proxy["/api/notifications"].target).toBe(
      "http://notification-service:8080",
    );
  });

  it("ne redirige que les routes de l’API", () => {
    process.env.VITE_COLLECTION_SERVICE_URL = "http://collection-service:8080";
    const { proxy } = resolve().server;

    expect(Object.keys(proxy).every((route) => route.startsWith("/api/"))).toBe(true);
  });
});
