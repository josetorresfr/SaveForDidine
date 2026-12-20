import i18next from "i18next";
import { initReactI18next } from "react-i18next";
import en from "./locales/en.json";
import fr from "./locales/fr.json";

export const LANGUAGES = ["fr", "en"] as const;
export type Language = (typeof LANGUAGES)[number];

/** Language of the browser if we have it, otherwise French. */
export function browserLanguage(preferred: readonly string[] = navigator.languages): Language {
  for (const tag of preferred) {
    const match = LANGUAGES.find((l) => tag.toLowerCase().startsWith(l));
    if (match) return match;
  }
  return "fr";
}

i18next.on("languageChanged", (l) => (document.documentElement.lang = l));

void i18next.use(initReactI18next).init({
  lng: browserLanguage(),
  fallbackLng: "fr",
  resources: { fr: { translation: fr }, en: { translation: en } },
  interpolation: { escapeValue: false },
});

export default i18next;
