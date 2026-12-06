import { adminCollectibleUrl, adminListUrl, type AdminStatus } from "./api";
import { authHeaders, jsonAuthHeaders } from "./http";
import { tr } from "./i18n";

/** Annonces d'un statut donné, réservées aux administrateurs. */
export async function fetchAdminListings<T>(status: AdminStatus): Promise<T[]> {
  const response = await fetch(adminListUrl(status), {
    headers: authHeaders(),
  });

  if (response.status === 401) {
    throw new Error(tr("errSession"));
  }

  if (response.status === 403) {
    throw new Error(tr("errAdminOnly"));
  }

  if (!response.ok) {
    throw new Error(tr("errAdminLoad"));
  }

  return (await response.json()) as T[];
}

async function checkAction(response: Response): Promise<void> {
  if (response.status === 401) {
    throw new Error(tr("errSession"));
  }

  if (!response.ok) {
    throw new Error(tr("errActionFailed"));
  }
}

export async function approveListing(id: string): Promise<void> {
  await checkAction(
    await fetch(adminCollectibleUrl(id, "approve"), {
      method: "POST",
      headers: authHeaders(),
    }),
  );
}

export async function rejectListing(id: string, reason: string): Promise<void> {
  await checkAction(
    await fetch(adminCollectibleUrl(id, "reject"), {
      method: "POST",
      headers: jsonAuthHeaders(),
      body: JSON.stringify({ reason }),
    }),
  );
}

export async function deleteAnyListing(id: string): Promise<void> {
  await checkAction(
    await fetch(adminCollectibleUrl(id), {
      method: "DELETE",
      headers: authHeaders(),
    }),
  );
}
