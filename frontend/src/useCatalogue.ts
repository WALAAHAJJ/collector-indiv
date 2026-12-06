import { useEffect, useState } from "react";
import { toCatalogListing, type CatalogListing } from "./listing";
import { fetchCatalog } from "./listingsApi";

/**
 * Charge le catalogue public selon la catégorie et la recherche. `version` sert à forcer
 * un rechargement (après un achat, l'objet vendu doit disparaître de la liste).
 */
export function useCatalogue(
  category: string,
  search: string,
  version: number,
) {
  const [listings, setListings] = useState<CatalogListing[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let cancelled = false;

    fetchCatalog(category === "Tout" ? "" : category, search.trim())
      .then((data) => {
        if (cancelled) return;

        setListings(data.map(toCatalogListing));
        setError("");
      })
      .catch(() => {
        if (!cancelled) {
          setError("unavailable");
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [category, search, version]);

  /** À appeler quand la catégorie ou la recherche change : affiche le chargement et efface l'erreur. */
  function startReload(changed: boolean) {
    if (changed) {
      setLoading(true);
    }

    setError("");
  }

  return { listings, loading, error, startReload };
}
