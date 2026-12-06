import { useCallback, useEffect, useState } from "react";
import { fallbackCategories, type Category } from "./categories";
import { fetchCategories } from "./categoriesApi";

/**
 * Charge les catégories depuis l'API. En cas d'échec, la liste par défaut
 * reste affichée pour que le site continue de fonctionner.
 */
export function useCategories() {
  const [categories, setCategories] = useState<Category[]>(fallbackCategories);

  const reload = useCallback(async () => {
    const data = await fetchCategories();

    if (data) {
      setCategories(data);
    }
  }, []);

  useEffect(() => {
    let cancelled = false;

    void fetchCategories().then((data) => {
      if (!cancelled && data) {
        setCategories(data);
      }
    });

    return () => {
      cancelled = true;
    };
  }, []);

  return { categories, reload };
}
