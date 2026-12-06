import { useState, useSyncExternalStore } from "react";
import "./styles/layout.css";
import "./styles/tones.css";
import "./styles/header.css";
import "./styles/hero.css";
import "./styles/catalogue.css";
import "./styles/catalogue-controls.css";
import "./styles/cards.css";
import "./styles/modal.css";
import "./styles/forms.css";
import "./styles/my-listings.css";
import "./styles/admin.css";
import "./styles/orders.css";
import "./styles/footer.css";
import "./styles/info-page.css";
import AdminPanel from "./AdminPanel";
import { getToken, subscribe, userFromToken } from "./auth";
import { visualForLabel } from "./categories";
import {
  NO_FILTERS,
  type CatalogFilters,
  applyFilters,
  hasActiveFilters,
  pageCount,
  paginate,
  sortListings,
} from "./catalogue";
import { CatalogueControls } from "./CatalogueControls";
import CategoryTabs, { type CatalogueView } from "./CategoryTabs";
import { VISITOR_KEY, useFavorites } from "./favorites";
import HomeHero from "./HomeHero";
import HomeSteps from "./HomeSteps";
import IdleWarning from "./IdleWarning";
import { login, logout } from "./identity";
import { useLanguage } from "./i18n";
import InfoPage from "./InfoPage";
import ListingForm from "./ListingForm";
import ListingGrid from "./ListingGrid";
import ListingPage from "./ListingPage";
import type { Listing } from "./listing";
import { formatEuros } from "./money";
import MyListings from "./MyListings";
import MyOrders from "./MyOrders";
import { Pagination } from "./Pagination";
import PurchaseDialog from "./PurchaseDialog";
import { useRoute } from "./route";
import SellerPage from "./SellerPage";
import SiteFooter from "./SiteFooter";
import SiteHeader from "./SiteHeader";
import { useCatalogue } from "./useCatalogue";
import { useCategories } from "./useCategories";
import { useIdleLogout } from "./useIdleLogout";


/** « Nouveautés » : les annonces les plus récentes d'abord. */
const NEWEST_FILTERS: CatalogFilters = { ...NO_FILTERS, sort: "newest" };

/** « Bonnes affaires » : les annonces à 20 € ou moins, les moins chères d'abord. */
const BARGAIN_FILTERS: CatalogFilters = {
  ...NO_FILTERS,
  maxPrice: "20",
  sort: "price-asc",
};

function App() {
  const { categories: apiCategories, reload: reloadCategories } =
    useCategories();
  const [category, setCategory] = useState("Tout");
  const [search, setSearch] = useState("");
  const [filters, setFilters] = useState<CatalogFilters>(NO_FILTERS);
  const [page, setPage] = useState(1);
  const route = useRoute();
  const { t } = useLanguage();
  const [showListingForm, setShowListingForm] = useState(false);
  const [showMyListings, setShowMyListings] = useState(false);
  const [showAdmin, setShowAdmin] = useState(false);
  const [showMyOrders, setShowMyOrders] = useState(false);
  const [purchaseTarget, setPurchaseTarget] = useState<Listing | null>(null);
  // Incrémenté après un achat pour recharger le catalogue : l'objet vendu doit en disparaître.
  const [catalogVersion, setCatalogVersion] = useState(0);
  const [registrationMessage, setRegistrationMessage] = useState("");
  // L'identité vient du jeton de Keycloak : elle apparaît dès que la connexion est établie.
  const sessionUser = userFromToken(useSyncExternalStore(subscribe, getToken));
  const favorites = useFavorites(sessionUser?.id ?? VISITOR_KEY);
  const [onlyFavorites, setOnlyFavorites] = useState(false);
  const { listings, loading, error, startReload } = useCatalogue(
    category,
    search,
    catalogVersion,
  );

  const matchingListings = listings
    .map((item) => ({
      ...item,
      ...visualForLabel(item.category, apiCategories),
    }))
    .filter((item) => {
      const matchesCategory = category === "Tout" || item.category === category;
      const matchesSearch = item.title
        .toLowerCase()
        .includes(search.toLowerCase());

      return (
        matchesCategory &&
        matchesSearch &&
        (!onlyFavorites || favorites.isFavorite(item.id))
      );
    });
  const featured = listings[0]
    ? { ...listings[0], ...visualForLabel(listings[0].category, apiCategories) }
    : undefined;
  const favoritesCount = listings.filter((item) =>
    favorites.isFavorite(item.id),
  ).length;
  const filteredListings = sortListings(
    applyFilters(matchingListings, filters),
    filters.sort,
  );
  const totalPages = pageCount(filteredListings.length);
  const currentPage = Math.min(page, totalPages);
  const pageListings = paginate(filteredListings, currentPage);

  function handleToggleFavorites() {
    setOnlyFavorites((current) => !current);
    setPage(1);
  }

  function handleFiltersChange(value: CatalogFilters) {
    setFilters(value);
    setPage(1);
  }

  function handlePageChange(value: number) {
    setPage(value);
    document.getElementById("catalogue")?.scrollIntoView?.({ block: "start" });
  }

  function handleSearchChange(value: string) {
    startReload(value !== search);
    setPage(1);
    setSearch(value);
  }

  function handleCategoryChange(value: string) {
    startReload(value !== category);
    setPage(1);
    setCategory(value);
  }

  /** Entrées de l'en-tête : une même page, plusieurs façons de regarder le catalogue. */
  function showCatalogueView(view: CatalogueView, nextCategory = "Tout") {
    handleCategoryChange(nextCategory);
    setFilters(
      view === "bargains"
        ? BARGAIN_FILTERS
        : view === "newest"
          ? NEWEST_FILTERS
          : NO_FILTERS,
    );
    setOnlyFavorites(view === "favorites");
    setPage(1);
  }

  /** La recherche de l'en-tête fonctionne depuis n'importe quelle page. */
  function handleHeaderSearch(value: string) {
    if (route.name !== "home") {
      window.location.hash = "#catalogue";
    }
    handleSearchChange(value);
  }

  function handleLogout() {
    setShowMyListings(false);
    setShowMyOrders(false);
    setShowAdmin(false);
    void logout();
  }

  const idle = useIdleLogout(Boolean(sessionUser), handleLogout);

  /** Bouton d'achat du détail : connexion pour un visiteur, rien à acheter pour le vendeur lui-même. */
  function renderBuyAction(listing: Listing) {
    if (!sessionUser) {
      return (
        <button
          type="button"
          className="sell-button buy-button"
          onClick={() => void login()}
        >
          {t("loginToBuy")}
        </button>
      );
    }

    if (sessionUser.id === listing.ownerId) {
      return <p className="purchase-note">{t("yourListing")}</p>;
    }

    return (
      <button
        type="button"
        className="sell-button buy-button"
        onClick={() => setPurchaseTarget(listing)}
      >
        {t("buy")}
      </button>
    );
  }

  function renderCatalogue() {
    if (loading) {
      return <p className="empty-state">{t("loadingCatalogue")}</p>;
    }

    if (error) {
      return <p className="empty-state">{t("catalogueUnavailable")}</p>;
    }

    if (filteredListings.length === 0 && onlyFavorites && favoritesCount === 0) {
      return <p className="empty-state">{t("noFavorites")}</p>;
    }

    if (filteredListings.length === 0) {
      return (
        <p className="empty-state">
          {listings.length === 0 ? t("noListings") : t("noMatch")}
        </p>
      );
    }

    return (
      <ListingGrid
        items={pageListings}
        isFavorite={favorites.isFavorite}
        onToggleFavorite={favorites.toggle}
      />
    );
  }

  const onCatalogue = route.name !== "info";
  const bargainsActive =
    onCatalogue &&
    !onlyFavorites &&
    filters.maxPrice === BARGAIN_FILTERS.maxPrice &&
    filters.sort === BARGAIN_FILTERS.sort;
  const newestActive =
    onCatalogue &&
    !onlyFavorites &&
    !bargainsActive &&
    filters.sort === NEWEST_FILTERS.sort &&
    category === "Tout";
  const favoritesActive = onCatalogue && onlyFavorites;
  const catalogueActive =
    onCatalogue &&
    !bargainsActive &&
    !newestActive &&
    !favoritesActive &&
    category === "Tout" &&
    !hasActiveFilters(filters);
  const categoryActive = (name: string) =>
    onCatalogue &&
    !bargainsActive &&
    !newestActive &&
    !favoritesActive &&
    category === name;

  return (
    <main className="app">
      <SiteHeader
        route={route}
        search={search}
        onSearch={handleHeaderSearch}
        user={sessionUser}
        favoritesCount={favoritesCount}
        favoritesActive={favoritesActive}
        onShowFavorites={() => showCatalogueView("favorites")}
        onOpenMyListings={() => setShowMyListings(true)}
        onOpenMyOrders={() => setShowMyOrders(true)}
        onOpenAdmin={() => setShowAdmin(true)}
        onLogout={handleLogout}
      />

      <div className="trust-band">
        <span>🔒 {t("trustPayment")}</span>
        <span>✔ {t("trustModeration")}</span>
        <span>★ {t("trustReviews")}</span>
      </div>

      <CategoryTabs
        categories={apiCategories}
        catalogueActive={catalogueActive}
        newestActive={newestActive}
        bargainsActive={bargainsActive}
        categoryActive={categoryActive}
        onSelect={showCatalogueView}
      />

      {sessionUser && (
        <div className="sell-row">
          <button
            type="button"
            className="sell-button"
            onClick={() => setShowListingForm(true)}
          >
            {t("sell")}
          </button>
        </div>
      )}

      {idle.warning && (
        <IdleWarning
          secondsLeft={idle.secondsLeft}
          onStay={idle.stay}
          onLogout={handleLogout}
        />
      )}

      {registrationMessage && (
        <output className="registration-message">{registrationMessage}</output>
      )}

      {route.name === "home" && (
        <>
          <HomeHero
            listingCount={listings.length}
            categoryCount={apiCategories.length}
            featured={featured}
          />

          <section className="catalogue" id="catalogue">
            <div className="section-heading">
              <div>
                <span className="eyebrow">{t("catalogueEyebrow")}</span>
                <h2>{t("catalogueTitle")}</h2>
              </div>
            </div>

            <CatalogueControls
              filters={filters}
              onChange={handleFiltersChange}
              count={filteredListings.length}
              favorites={{
                count: favoritesCount,
                active: onlyFavorites,
                onToggle: handleToggleFavorites,
              }}
            />

            {renderCatalogue()}

            <Pagination
              page={currentPage}
              pages={totalPages}
              onChange={handlePageChange}
            />
          </section>

          <HomeSteps />
        </>
      )}

      {route.name === "info" && <InfoPage slug={route.slug} />}

      {route.name === "seller" && (
        <SellerPage key={route.id} id={route.id} categories={apiCategories} />
      )}

      {route.name === "listing" && (
        <ListingPage
          id={route.id}
          categories={apiCategories}
          refreshKey={catalogVersion}
          renderBuyAction={renderBuyAction}
        />
      )}

      <SiteFooter />

      {showListingForm && sessionUser && (
        <ListingForm
          ownerId={sessionUser.id}
          categories={apiCategories}
          onClose={() => setShowListingForm(false)}
          onSubmitted={(message) => {
            setShowListingForm(false);
            setRegistrationMessage(
              message ?? t("listingSaved"),
            );
          }}
        />
      )}

      {showAdmin && sessionUser?.role === "ADMIN" && (
        <AdminPanel
          categories={apiCategories}
          onCategoriesChange={reloadCategories}
          onClose={() => setShowAdmin(false)}
        />
      )}

      {showMyListings && sessionUser && (
        <MyListings
          ownerId={sessionUser.id}
          categories={apiCategories}
          onClose={() => setShowMyListings(false)}
        />
      )}

      {showMyOrders && sessionUser && (
        <MyOrders onClose={() => setShowMyOrders(false)} />
      )}

      {purchaseTarget && (
        <PurchaseDialog
          listing={purchaseTarget}
          onClose={() => setPurchaseTarget(null)}
          onPurchased={(order) => {
            setPurchaseTarget(null);
            setCatalogVersion((version) => version + 1);
            setRegistrationMessage(
              t("purchaseConfirmed", { name: order.listingName, amount: formatEuros(order.buyerTotal) }),
            );
          }}
        />
      )}
    </main>
  );
}

export default App;