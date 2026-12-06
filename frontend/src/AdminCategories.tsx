import { useState, type SyntheticEvent } from "react";
import {
  ART_OPTIONS,
  visualForArt,
  type Category,
  type CategoryArtName,
} from "./categories";
import { createCategory, deleteCategory } from "./categoriesApi";
import { tr, useLanguage } from "./i18n";
import ObjectArt from "./ObjectArt";

type AdminCategoriesProps = Readonly<{
  categories: Category[];
  onChange: () => Promise<void> | void;
}>;

const MAX_NAME_LENGTH = 60;

export default function AdminCategories({
  categories,
  onChange,
}: AdminCategoriesProps) {
  const { t } = useLanguage();
  const [name, setName] = useState("");
  const [art, setArt] = useState<CategoryArtName>("OTHER");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  async function send(
    request: () => Promise<void>,
    success: string,
  ): Promise<boolean> {
    try {
      await request();

      await onChange();
      setError("");
      setMessage(success);

      return true;
    } catch (requestError: unknown) {
      setMessage("");
      setError(
        requestError instanceof Error
          ? requestError.message
          : tr("errActionFailed"),
      );

      return false;
    }
  }

  async function create(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault();

    const trimmed = name.trim();

    if (trimmed === "") {
      setMessage("");
      setError(t("errCatName"));
      return;
    }

    const created = await send(
      () => createCategory(trimmed, art),
      t("catCreated", { name: trimmed }),
    );

    if (created) {
      setName("");
      setArt("OTHER");
    }
  }

  async function remove(category: Category) {
    if (!window.confirm(t("confirmDeleteCat", { name: category.name }))) {
      return;
    }

    await send(
      () => deleteCategory(category.id),
      t("catDeleted", { name: category.name }),
    );
  }

  return (
    <section aria-label={t("sectionCategories")}>
      {message && <output>{message}</output>}
      {error && <p role="alert">{error}</p>}

      <form className="admin-category-form" onSubmit={create}>
        <label>
          <span>{t("catName")}</span>
          <input
            required
            maxLength={MAX_NAME_LENGTH}
            value={name}
            onChange={(event) => setName(event.target.value)}
          />
        </label>

        <label>
          <span>{t("illustration")}</span>
          <select
            value={art}
            onChange={(event) => setArt(event.target.value as CategoryArtName)}
          >
            {ART_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {t(option.key)}
              </option>
            ))}
          </select>
        </label>

        <button type="submit">{t("addCategory")}</button>
      </form>

      <ul className="admin-category-list">
        {categories.map((category) => {
          const visual = visualForArt(category.art);

          return (
            <li className="admin-category-item" key={category.name}>
              <span className={`admin-category-art ${visual.tone}`} aria-hidden="true">
                <ObjectArt kind={visual.art} size={40} />
              </span>
              <span className="admin-category-name">{category.name}</span>
              {category.id && (
                <button
                  type="button"
                  className="delete-listing-button"
                  aria-label={t("deleteCategory", { name: category.name })}
                  onClick={() => remove(category)}
                >
                  {t("delete")}
                </button>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}
