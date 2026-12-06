import { useEffect, useRef, useState } from "react";
import type { SessionUser } from "./auth";
import { LANGUAGES, setLanguage, useLanguage } from "./i18n";
import { login, register } from "./identity";
import NotificationBell from "./NotificationBell";
import { infoHref, type Route } from "./route";

type SiteHeaderProps = {
  route: Route;
  search: string;
  onSearch: (value: string) => void;
  user: SessionUser | null;
  favoritesCount: number;
  favoritesActive: boolean;
  onShowFavorites: () => void;
  onOpenMyListings: () => void;
  onOpenMyOrders: () => void;
  onOpenAdmin: () => void;
  onLogout: () => void;
};

/** En-tête du site : recherche, liens d'information, langue et compte. */
export default function SiteHeader({
  route,
  search,
  onSearch,
  user: sessionUser,
  favoritesCount,
  favoritesActive,
  onShowFavorites,
  onOpenMyListings,
  onOpenMyOrders,
  onOpenAdmin,
  onLogout,
}: Readonly<SiteHeaderProps>) {
  const { language, t } = useLanguage();
  const [accountMenuOpen, setAccountMenuOpen] = useState(false);
  const [languageMenuOpen, setLanguageMenuOpen] = useState(false);
  const accountMenuRef = useRef<HTMLDivElement>(null);
  const languageMenuRef = useRef<HTMLDivElement>(null);

  // Les menus déroulants (compte, langue) se ferment avec Échap ou un clic en dehors.
  const anyMenuOpen = accountMenuOpen || languageMenuOpen;
  useEffect(() => {
    if (!anyMenuOpen) {
      return;
    }

    const close = (event: Event) => {
      if (event instanceof KeyboardEvent && event.key !== "Escape") {
        return;
      }
      if (event instanceof MouseEvent) {
        const target = event.target as Node;
        if (
          accountMenuRef.current?.contains(target) ||
          languageMenuRef.current?.contains(target)
        ) {
          return;
        }
      }
      setAccountMenuOpen(false);
      setLanguageMenuOpen(false);
    };

    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", close);
    return () => {
      document.removeEventListener("mousedown", close);
      document.removeEventListener("keydown", close);
    };
  }, [anyMenuOpen]);

  return (
    <header className="topbar">
      <a className="brand" href="/" aria-label={t("brandLabel")}>
        <span className="brand-word">
          collector<span className="brand-dot">.</span>
        </span>
      </a>

      <label className="search header-search">
        <span aria-hidden="true">⌕</span>
        <input
          value={search}
          onChange={(event) => onSearch(event.target.value)}
          placeholder={t("search")}
          aria-label={t("searchLabel")}
        />
      </label>

      <nav className="navigation" aria-label={t("infoNav")}>
        <a
          className={
            route.name === "info" && route.slug === "comment-ca-marche"
              ? "info-link active"
              : "info-link"
          }
          aria-current={
            route.name === "info" && route.slug === "comment-ca-marche"
              ? "page"
              : undefined
          }
          href={infoHref("comment-ca-marche")}
        >
          {t("howItWorks")}
        </a>
        <a
          className={
            route.name === "info" && route.slug === "faq" ? "active" : undefined
          }
          aria-current={
            route.name === "info" && route.slug === "faq" ? "page" : undefined
          }
          href={infoHref("faq")}
        >
          {t("help")}
        </a>
        <a
          className={favoritesActive ? "heart active" : "heart"}
          aria-current={favoritesActive ? "page" : undefined}
          aria-label={`${t("favorites")} (${favoritesCount})`}
          href="#catalogue"
          onClick={onShowFavorites}
        >
          ♡
        </a>
      </nav>

      <div className="language-menu" ref={languageMenuRef}>
        <button
          type="button"
          className="language-toggle"
          aria-haspopup="true"
          aria-expanded={languageMenuOpen}
          aria-label={t("language")}
          onClick={() => setLanguageMenuOpen((open) => !open)}
        >
          <span aria-hidden="true">🌐</span> {language.toUpperCase()}
        </button>

        <div
          className={
            languageMenuOpen ? "account-dropdown open" : "account-dropdown"
          }
          aria-label={t("language")}
        >
          {LANGUAGES.map((item) => (
            <button
              key={item.code}
              type="button"
              aria-pressed={language === item.code}
              onClick={() => {
                setLanguage(item.code);
                setLanguageMenuOpen(false);
              }}
            >
              {item.label}
            </button>
          ))}
        </div>
      </div>

      <div className="account-actions">
        {sessionUser ? (
          <>
            <div className="account-menu" ref={accountMenuRef}>
              <button
                type="button"
                className="account-toggle"
                aria-haspopup="true"
                aria-expanded={accountMenuOpen}
                onClick={() => setAccountMenuOpen((open) => !open)}
              >
                <span className="account-greeting">
                  {t("hello")}, {sessionUser.username}
                </span>
              </button>

              <div
                className={
                  accountMenuOpen ? "account-dropdown open" : "account-dropdown"
                }
                aria-label={t("myAccount")}
              >
                <button
                  type="button"
                  onClick={() => {
                    setAccountMenuOpen(false);
                    onOpenMyListings();
                  }}
                >
                  {t("myListings")}
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setAccountMenuOpen(false);
                    onOpenMyOrders();
                  }}
                >
                  {t("myOrders")}
                </button>
                {sessionUser.role === "ADMIN" && (
                  <button
                    type="button"
                    onClick={() => {
                      setAccountMenuOpen(false);
                      onOpenAdmin();
                    }}
                  >
                    {t("admin")}
                  </button>
                )}
              </div>
            </div>

            <NotificationBell />

            <button type="button" className="login-button" onClick={onLogout}>
              {t("logout")}
            </button>
          </>
        ) : (
          <>
            <button
              type="button"
              className="login-button"
              onClick={() => void login()}
            >
              {t("login")}
            </button>

            <button
              type="button"
              className="sell-button"
              onClick={() => void register()}
            >
              {t("register")}
            </button>
          </>
        )}
      </div>
    </header>
  );
}
