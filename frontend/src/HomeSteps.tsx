import { useLanguage } from "./i18n";
import { infoHref } from "./route";

/** « Comment ça marche » en trois étapes, sous le catalogue. */
export default function HomeSteps() {
  const { t } = useLanguage();

  return (
    <section className="home-steps" aria-labelledby="home-steps-title">
      <span className="eyebrow">{t("stepsEyebrow")}</span>
      <h2 id="home-steps-title">{t("stepsTitle")}</h2>
      <ol>
        <li>
          <strong>{t("stepFindTitle")}</strong>
          <span>{t("stepFindText")}</span>
        </li>
        <li>
          <strong>{t("stepBuyTitle")}</strong>
          <span>{t("stepBuyText")}</span>
        </li>
        <li>
          <strong>{t("stepReceiveTitle")}</strong>
          <span>{t("stepReceiveText")}</span>
        </li>
      </ol>
      <a className="details-button" href={infoHref("comment-ca-marche")}>
        {t("readGuide")} <span>→</span>
      </a>
    </section>
  );
}
