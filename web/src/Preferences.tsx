import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { savePreferences, type Me } from "./api";
import { LANGUAGES, type Language } from "./i18n";
import { applyTheme, THEMES, type Theme } from "./theme";
import { card, focus, Problem } from "./ui";

export function LanguageChoice({ onChange }: { onChange?: (l: Language) => void }) {
  const { t, i18n } = useTranslation();
  return (
    <div role="group" aria-label={t("language")} className="flex gap-1">
      {LANGUAGES.map((l) => (
        <button
          key={l}
          type="button"
          lang={l}
          aria-pressed={i18n.language === l}
          className={`min-h-11 rounded-control px-3 aria-pressed:bg-select aria-pressed:font-semibold aria-pressed:text-select-ink ${focus}`}
          onClick={() => {
            void i18n.changeLanguage(l);
            onChange?.(l);
          }}
        >
          {l === "fr" ? "Français" : "English"}
        </button>
      ))}
    </div>
  );
}

/** A small drawing of the library in one theme: its own colours and its own arrangement. */
function Sketch({ theme }: { theme: Theme }) {
  const shapes: Record<Theme, string[]> = {
    turquoise: ["h-7", "h-7", "h-7", "h-7", "h-7", "h-7"],
    garden: ["h-2.5", "h-2.5", "h-2.5", "h-2.5"],
    album: ["h-9", "h-5", "h-7", "h-5", "h-9", "h-7"],
  };
  return (
    <span data-theme={theme} aria-hidden className="block overflow-hidden bg-page">
      <span className="block h-3.5 border-b border-bar-line bg-bar" />
      <span className={`h-22 gap-1.5 p-2.5 ${theme === "garden" ? "flex flex-col" : "grid grid-cols-3 items-start"}`}>
        {shapes[theme].map((height, i) => (
          <span key={i} className={`block rounded-xs ${height} ${i === 0 ? "bg-brand" : "bg-surface"}`} />
        ))}
      </span>
    </span>
  );
}

export function Preferences({ me }: { me: Me }) {
  const { t } = useTranslation();
  const client = useQueryClient();
  const save = useMutation({
    mutationFn: savePreferences,
    onSuccess: (updated) => client.setQueryData(["me"], updated),
  });
  const [current, setCurrent] = useState(me.theme ?? "turquoise");
  return (
    <section className={`flex flex-col gap-5 ${card}`}>
      <h2 className="text-xl font-semibold">{t("preferences")}</h2>
      <fieldset>
        <legend className="font-medium">{t("theme")}</legend>
        <p className="mb-3 text-sm text-muted">{t("themeHint")}</p>
        <div className="grid gap-3 sm:grid-cols-3">
          {THEMES.map((theme) => (
            <label
              key={theme}
              className="cursor-pointer overflow-hidden rounded-lg border border-muted has-checked:border-ink has-checked:outline-2 has-checked:outline-ink has-focus-visible:outline-4 has-focus-visible:outline-brand"
            >
              <Sketch theme={theme} />
              <span className="flex items-start gap-2 p-2.5">
                <input
                  type="radio"
                  name="theme"
                  className="mt-1 size-4 outline-none"
                  checked={current === theme}
                  onChange={() => {
                    setCurrent(theme);
                    applyTheme(theme);
                    save.mutate({ theme });
                  }}
                />
                <span>
                  <span className="block font-medium">{t(`theme_${theme}`)}</span>
                  <span className="block text-sm text-muted">{t(`theme_${theme}_hint`)}</span>
                </span>
              </span>
            </label>
          ))}
        </div>
      </fieldset>
      <div>
        <p className="mb-1 font-medium">{t("language")}</p>
        <LanguageChoice onChange={(language) => save.mutate({ language })} />
      </div>
      {save.isError && <Problem error={save.error} />}
    </section>
  );
}
