import { conditionText, type Listing } from "./listing";
import { useLanguage } from "./i18n";
import { formatEuros } from "./money";
import ObjectArt from "./ObjectArt";
import { listingHref } from "./route";

type ListingGridProps = {
  items: Listing[];
  isFavorite: (id: string) => boolean;
  onToggleFavorite: (id: string) => void;
};

/** Grille de cartes du catalogue. */
export default function ListingGrid({
  items,
  isFavorite,
  onToggleFavorite,
}: Readonly<ListingGridProps>) {
  const { t } = useLanguage();

  return (
    <div className="listing-grid">
      {items.map((item) => (
        <article className="listing-card" key={item.id}>
          <div className={`item-visual ${item.tone}`}>
            {item.image ? (
              <img
                className="listing-photo"
                src={item.image}
                alt={item.title}
              />
            ) : (
              <ObjectArt kind={item.art} />
            )}

            <button
              type="button"
              className="favorite"
              aria-pressed={isFavorite(item.id)}
              aria-label={
                isFavorite(item.id)
                  ? t("removeFavorite", { title: item.title })
                  : t("addFavorite", { title: item.title })
              }
              onClick={() => onToggleFavorite(item.id)}
            >
              {isFavorite(item.id) ? "♥" : "♡"}
            </button>
          </div>

          <div className="item-details">
            <span className="item-category">{item.category}</span>
            <h3>{item.title}</h3>

            <div className="item-bottom">
              <span className="condition">
                {conditionText(item.condition, t)}
              </span>
              <strong>{formatEuros(item.price)}</strong>
            </div>

            <p className="shipping-cost">
              {t("shipping", { amount: formatEuros(item.shippingCost) })}
            </p>

            <a className="details-button" href={listingHref(item.id)}>
              {t("seeDetail")} <span>→</span>
            </a>
          </div>
        </article>
      ))}
    </div>
  );
}
