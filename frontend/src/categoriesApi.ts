import { CATEGORIES_URL, adminCategoryUrl } from "./api";
import type { Category } from "./categories";
import { authHeaders, jsonAuthHeaders } from "./http";
import { tr } from "./i18n";

/** Lit les catégories ; renvoie `null` si l'API ne répond pas correctement. */
export async function fetchCategories(): Promise<Category[] | null> {
  try {
    const response = await fetch(CATEGORIES_URL);

    if (!response.ok) return null;

    const data = (await response.json()) as Category[];

    return Array.isArray(data) && data.length > 0 ? data : null;
  } catch {
    return null;
  }
}

function failureMessage(status: number, action: "create" | "delete"): string {
  if (status === 401) return tr("errSession");
  if (status === 403) return tr("errAdminOnly");
  if (status === 409) {
    return action === "create" ? tr("errCatExists") : tr("errCatInUse");
  }

  return tr("errActionFailed");
}

export async function createCategory(name: string, art: string): Promise<void> {
  const response = await fetch(adminCategoryUrl(), {
    method: "POST",
    headers: jsonAuthHeaders(),
    body: JSON.stringify({ name, art }),
  });

  if (!response.ok) {
    throw new Error(failureMessage(response.status, "create"));
  }
}

export async function deleteCategory(id: string): Promise<void> {
  const response = await fetch(adminCategoryUrl(id), {
    method: "DELETE",
    headers: authHeaders(),
  });

  if (!response.ok) {
    throw new Error(failureMessage(response.status, "delete"));
  }
}
