import {
  catalogUrl,
  collectibleUrl,
  myCollectiblesUrl,
  publicListingUrl,
} from "./api";
import { authHeaders, jsonAuthHeaders } from "./http";
import { tr } from "./i18n";
import type { ApiListing } from "./listing";

/** Champs envoyés pour créer ou modifier une annonce. */
export type ListingPayload = {
  name: string;
  category: string;
  description: string;
  price: number;
  shippingCost: number;
  condition: string;
};

/** Réponse de l'API après création ou correction d'une annonce. */
export type CreatedListing = {
  id: string;
  status: "PENDING_REVIEW" | "APPROVED" | "REJECTED";
  moderationReason: string | null;
};

/** Catalogue public (filtre par catégorie et recherche, tous deux facultatifs). */
export async function fetchCatalog(
  category: string,
  search: string,
): Promise<ApiListing[]> {
  const response = await fetch(catalogUrl(category, search));

  if (!response.ok) {
    throw new Error("catalogue");
  }

  return (await response.json()) as ApiListing[];
}

/** Une annonce publique ; `null` si elle n'existe pas (404). */
export async function fetchPublicListing(
  id: string,
): Promise<ApiListing | null> {
  const response = await fetch(publicListingUrl(id));

  if (response.status === 404) {
    return null;
  }

  if (!response.ok) {
    throw new Error("indisponible");
  }

  return (await response.json()) as ApiListing;
}

/** Annonces de l'utilisateur connecté, tous statuts confondus. */
export async function fetchMyListings<T>(ownerId: string): Promise<T[]> {
  const response = await fetch(myCollectiblesUrl(ownerId), {
    headers: authHeaders(),
  });

  if (!response.ok) {
    throw new Error(tr("errLoadListings"));
  }

  return (await response.json()) as T[];
}

/** Crée une annonce, ou corrige celle qui vient d'être refusée (`refusedId`). */
export async function submitListing(
  payload: ListingPayload,
  ownerId: string,
  refusedId: string | null,
): Promise<CreatedListing> {
  const response = await fetch(
    refusedId ? collectibleUrl(refusedId) : "/api/collectibles",
    {
      method: refusedId ? "PUT" : "POST",
      headers: jsonAuthHeaders(),
      body: JSON.stringify({
        ...(refusedId ? {} : { ownerId }),
        ...payload,
      }),
    },
  );

  if (!response.ok) {
    throw new Error(tr("errListingSend"));
  }

  return (await response.json()) as CreatedListing;
}

export async function updateListing(
  id: string,
  payload: ListingPayload,
): Promise<void> {
  const response = await fetch(collectibleUrl(id), {
    method: "PUT",
    headers: jsonAuthHeaders(),
    body: JSON.stringify(payload),
  });

  if (!response.ok) {
    throw new Error(tr("errEditFailed"));
  }
}

export async function deleteListing(id: string): Promise<void> {
  const response = await fetch(collectibleUrl(id), {
    method: "DELETE",
    headers: authHeaders(),
  });

  if (!response.ok) {
    throw new Error(tr("errDelete"));
  }
}
