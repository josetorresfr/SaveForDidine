import { readFileSync } from "node:fs";
import { expect, test } from "vitest";

/** WCAG 2.2 AA on the colours really used, read from the style sheet. */
const css = readFileSync("src/index.css", "utf8");
const colours = (start: string) => {
  const block = css.slice(css.indexOf(start)).split("}")[0]!;
  return Object.fromEntries([...block.matchAll(/--c-([\w-]+): (#\w{6})/g)].map((m) => [m[1], m[2]]));
};
const base = colours('[data-theme="turquoise"] {');
const themes = {
  turquoise: base,
  garden: { ...base, ...colours('[data-theme="garden"] {') },
  album: { ...base, ...colours('[data-theme="album"] {') },
};

const light = (hex: string) =>
  [1, 3, 5]
    .map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map((v) => (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4))
    .reduce((sum, v, i) => sum + v * [0.2126, 0.7152, 0.0722][i]!, 0);
const contrast = (a: string, b: string) => {
  const [x, y] = [light(a), light(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
};

const pairs: [string, string, number][] = [
  ["ink", "page", 4.5],
  ["ink", "surface", 4.5],
  ["muted", "page", 4.5],
  ["muted", "surface", 4.5],
  ["bar-ink", "bar", 4.5],
  ["brand-ink", "brand", 4.5],
  ["select-ink", "select", 4.5],
  ["danger", "page", 4.5],
  ["danger", "surface", 4.5],
  ["brand", "surface", 3],
];

test.each(Object.entries(themes))("%s: every text is readable", (_, c) => {
  expect(Object.keys(c)).toHaveLength(13);
  for (const [text, behind, least] of pairs)
    expect(contrast(c[text]!, c[behind]!), `${text} on ${behind}`).toBeGreaterThanOrEqual(least);
});
