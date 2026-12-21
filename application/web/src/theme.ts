export const THEMES = ["turquoise", "garden", "album"] as const;
export type Theme = (typeof THEMES)[number];

const KEY = "theme";

export function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme;
  try {
    localStorage.setItem(KEY, theme);
  } catch {
    // storage can be refused: the theme then comes from the server, a moment later
  }
}

/** The last theme used in this browser, so that the page does not change colour while it loads. */
export function rememberedTheme(): Theme {
  try {
    return THEMES.find((t) => t === localStorage.getItem(KEY)) ?? "turquoise";
  } catch {
    return "turquoise";
  }
}
