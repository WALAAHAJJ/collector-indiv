import { visualForLabel, type Category } from "./categories";
import { useLanguage } from "./i18n";
import ObjectArt from "./ObjectArt";

export type CatalogueView = "all" | "newest" | "bargains" | "favorites";

type CategoryTabsProps = {
  categories: Category[];
  catalogueActive: boolean;
  newestActive: boolean;
  bargainsActive: boolean;
  categoryActive: (name: string) => boolean;
  onSelect: (view: CatalogueView, category?: string) => void;
};

/** Petites icônes des deux premiers onglets (les autres utilisent les illustrations des catégories). */
function TabGlyph({ kind }: Readonly<{ kind: "grid" | "tag" | "new" }>) {
  return (
    <svg
      viewBox="0 0 34 34"
      width="46"
      height="46"
      aria-hidden="true"
      fill="none"
      stroke="currentColor"
      strokeWidth="2.2"
      strokeLinejoin="round"
      strokeLinecap="round"
    >
      {kind === "grid" ? (
        <>
          <rect x="5" y="5" width="10" height="10" rx="2" />
          <rect x="19" y="5" width="10" height="10" rx="2" />
          <rect x="5" y="19" width="10" height="10" rx="2" />
          <rect x="19" y="19" width="10" height="10" rx="2" />
        </>
      ) : kind === "new" ? (
        <path d="m17 4 3.6 8.4 9 .8-6.8 5.9 2 8.9L17 23.4 9.2 28l2-8.9L4.4 13.2l9-.8L17 4Z" />
      ) : (
        <>
          <path d="M5 17 17 5h12v12L17 29 5 17Z" />
          <circle cx="23" cy="11" r="1.8" />
        </>
      )}
    </svg>
  );
}

/** Barre d'onglets sous l'en-tête : catalogue, nouveautés, bonnes affaires puis une entrée par catégorie. */
export default function CategoryTabs({
  categories,
  catalogueActive,
  newestActive,
  bargainsActive,
  categoryActive,
  onSelect,
}: Readonly<CategoryTabsProps>) {
  const { t } = useLanguage();

  return (
    <nav className="category-tabs" aria-label={t("mainNav")}>
      <a
        className={catalogueActive ? "active" : undefined}
        aria-current={catalogueActive ? "page" : undefined}
        href="#catalogue"
        onClick={() => onSelect("all")}
      >
        <TabGlyph kind="grid" />
        <span>{t("catalogue")}</span>
      </a>
      <a
        className={newestActive ? "active" : undefined}
        aria-current={newestActive ? "page" : undefined}
        href="#catalogue"
        onClick={() => onSelect("newest")}
      >
        <TabGlyph kind="new" />
        <span>{t("newest")}</span>
      </a>
      <a
        className={bargainsActive ? "active" : undefined}
        aria-current={bargainsActive ? "page" : undefined}
        href="#catalogue"
        onClick={() => onSelect("bargains")}
      >
        <TabGlyph kind="tag" />
        <span>{t("bargains")}</span>
      </a>
      {categories.map((item) => (
        <a
          key={item.name}
          className={categoryActive(item.name) ? "active" : undefined}
          aria-current={categoryActive(item.name) ? "page" : undefined}
          href="#catalogue"
          onClick={() => onSelect("all", item.name)}
        >
          <ObjectArt
            kind={visualForLabel(item.name, categories).art}
            size={46}
          />
          <span>{item.name}</span>
        </a>
      ))}
    </nav>
  );
}
