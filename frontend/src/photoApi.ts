import { photoUrl } from "./api";
import { authHeaders } from "./http";
import { tr } from "./i18n";

function failure(status: number, fallback: string): Error {
  if (status === 401) return new Error(tr("errSession"));
  if (status === 403) return new Error(tr("errPhoto403"));
  if (status === 413) return new Error(tr("errPhoto413"));
  if (status === 400) {
    return new Error(tr("errPhotoFormat"));
  }

  return new Error(fallback);
}

/** Envoie (ou remplace) la photo d'une annonce de l'utilisateur connecté. */
export async function uploadPhoto(listingId: string, file: File): Promise<void> {
  const body = new FormData();
  body.append("file", file);

  const response = await fetch(photoUrl(listingId), {
    method: "POST",
    headers: authHeaders(),
    body,
  });

  if (!response.ok) {
    throw failure(response.status, tr("errPhotoSend"));
  }
}

export async function removePhoto(listingId: string): Promise<void> {
  const response = await fetch(photoUrl(listingId), {
    method: "DELETE",
    headers: authHeaders(),
  });

  if (!response.ok) {
    throw failure(response.status, tr("errPhotoDelete"));
  }
}

/** Contenu de la photo d'une annonce ; `null` si elle n'en a pas. */
export async function fetchPhoto(listingId: string): Promise<Blob | null> {
  const response = await fetch(photoUrl(listingId), {
    headers: authHeaders(),
  });

  return response.ok ? await response.blob() : null;
}
