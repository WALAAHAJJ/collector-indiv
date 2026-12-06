import { conditionText, type Listing } from "./listing";
import { useLanguage } from "./i18n";
import { formatEuros } from "./money";
import ObjectArt from "./ObjectArt";
import { listingHref } from "./route";

type HomeHeroProps = {
  listingCount: number;
  categoryCount: number;
  featured: Listing | undefined;
};

/** Bandeau d'accueil : accroche, chiffres clés et annonce mise en avant. */
export default function HomeHero({
  listingCount,
  categoryCount,
  featured,
}: Readonly<HomeHeroProps>) {
  const { t } = useLanguage();

  return (
    <section className="hero">
      <div className="hero-copy">
        <span className="eyebrow">{t("heroEyebrow")}</span>

        <h1>
          {t("heroTitleBefore")}
          <em className="marker">{t("heroTitleEm")}</em>
          {t("heroTitleAfter")}
        </h1>

        <p>{t("heroText")}</p>

        <a className="hero-link" href="#catalogue">
          {t("heroExplore")} <span>→</span>
        </a>

        <dl className="hero-stats">
          <div>
            <dt>{t("statListings")}</dt>
            <dd>{listingCount}</dd>
          </div>
          <div>
            <dt>{t("statCategories")}</dt>
            <dd>{categoryCount}</dd>
          </div>
          <div>
            <dt>{t("statPayment")}</dt>
            <dd>{t("statSecure")}</dd>
          </div>
        </dl>
      </div>

      {featured && (
        <a
          className="hero-featured"
          href={listingHref(featured.id)}
          aria-label={t("featuredLabel", { title: featured.title })}
        >
          <span className="eyebrow">{t("featuredEyebrow")}</span>
          <span className={`hero-featured-visual ${featured.tone}`}>
            {featured.image ? (
              <img src={featured.image} alt="" />
            ) : (
              <ObjectArt kind={featured.art} />
            )}
          </span>
          <span className="hero-featured-title">{featured.title}</span>
          <span className="hero-featured-bottom">
            <span>{conditionText(featured.condition, t)}</span>
            <strong>{formatEuros(featured.price)}</strong>
          </span>
        </a>
      )}
    </section>
  );
}
