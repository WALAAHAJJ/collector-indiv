import { getToken } from "./auth";

/** En-tête d'authentification : vide si personne n'est connecté. */
export function authHeaders(): Record<string, string> {
  const token = getToken();
  return token ? { Authorization: `Bearer ${token}` } : {};
}

/** En-têtes d'une requête JSON authentifiée. */
export function jsonAuthHeaders(): Record<string, string> {
  return { "Content-Type": "application/json", ...authHeaders() };
}
