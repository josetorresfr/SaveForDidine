import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { BrowserRouter } from "react-router";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { App } from "./App";
import i18n, { browserLanguage } from "./i18n";
import en from "./locales/en.json";
import fr from "./locales/fr.json";

const answer = (status: number, body: unknown = {}) => new Response(JSON.stringify(body), { status });

function show(fetcher: typeof fetch) {
  vi.stubGlobal("fetch", fetcher);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(<QueryClientProvider client={client}><BrowserRouter><App /></BrowserRouter></QueryClientProvider>);
}

beforeEach(() => i18n.changeLanguage("fr"));
afterEach(() => {
  cleanup();
  window.history.pushState({}, "", "/");
  vi.unstubAllGlobals();
});

test("both languages have the same texts, none empty", () => {
  expect(Object.keys(en).sort()).toEqual(Object.keys(fr).sort());
  expect([...Object.values(en), ...Object.values(fr)].every((v) => v.trim())).toBe(true);
});

test("the browser language is followed, French otherwise", () => {
  expect(browserLanguage(["en-GB", "fr"])).toBe("en");
  expect(browserLanguage(["de", "fr-CA"])).toBe("fr");
  expect(browserLanguage(["de"])).toBe("fr");
});

test("a visitor is invited to sign in", async () => {
  show(async () => answer(401));
  expect((await screen.findByRole("link", { name: "Se connecter" })).getAttribute("href")).toBe("/oauth2/start?rd=/");
});

test("a server fault is not shown as a sign-out", async () => {
  show(async () => answer(503));
  await screen.findByRole("button", { name: "Réessayer" });
  expect(screen.queryByRole("link", { name: "Se connecter" })).toBeNull();
});

const account = { username: "didine", first_name: "Didine", last_name: "Torres" };

function showAccount(change: (path: string, body: Record<string, unknown>) => Response) {
  window.history.pushState({}, "", "/account");
  show(async (url, init) => {
    const path = String(url).replace("/webapi/v1", "");
    if (init?.method) return change(path, JSON.parse(String(init.body)));
    return answer(200, path === "/me" ? { name: "Didine", language: "fr", theme: "garden" } : account);
  });
}

const type = async (label: string, value: string) =>
  fireEvent.change(await screen.findByLabelText(label), { target: { value } });

async function fillPasswords(confirmation = "a brand new password") {
  await type("Mot de passe actuel", "old password");
  await type("Nouveau mot de passe", "a brand new password");
  await type("Confirmer le nouveau mot de passe", confirmation);
  fireEvent.click(screen.getByRole("button", { name: "Changer le mot de passe" }));
}

test("first and last names are changed from the account page", async () => {
  const sent: unknown[] = [];
  showAccount((path, body) => {
    sent.push([path, body]);
    return answer(200, { ...account, ...body });
  });
  await type("Prénom", "Claudine");
  fireEvent.click(screen.getByRole("button", { name: "Enregistrer" }));
  await screen.findByText("Votre nom a été enregistré.");
  expect(sent).toEqual([["/me/account", { first_name: "Claudine", last_name: "Torres" }]]);
});

test("the password is changed, then the fields are emptied", async () => {
  const sent: unknown[] = [];
  showAccount((path, body) => {
    sent.push([path, body]);
    return new Response(null, { status: 204 });
  });
  await fillPasswords();
  await screen.findByText("Votre mot de passe a été modifié.");
  expect(sent).toEqual([["/me/password", { current: "old password", new: "a brand new password" }]]);
  expect(screen.getByLabelText<HTMLInputElement>("Mot de passe actuel").value).toBe("");
});

test("a typing mistake in the new password is caught before sending", async () => {
  const change = vi.fn(() => answer(500));
  showAccount(change);
  await fillPasswords("another password");
  await screen.findByText("Les deux nouveaux mots de passe sont différents.");
  expect(change).not.toHaveBeenCalled();
});

test("a refusal is explained", async () => {
  showAccount(() => answer(400, { code: "CURRENT_PASSWORD_REFUSED" }));
  await fillPasswords();
  expect((await screen.findByRole("alert")).textContent).toMatch(/mot de passe actuel est incorrect/);
});

test("the saved look is applied, and new choices are saved one by one", async () => {
  const sent: unknown[] = [];
  let me = { name: "Didine", language: "fr", theme: "garden" };
  showAccount((path, body) => {
    sent.push([path, body]);
    me = { ...me, ...body };
    return answer(200, me);
  });
  expect((await screen.findByLabelText<HTMLInputElement>(/Jardin/)).checked).toBe(true);
  expect(document.documentElement.dataset.theme).toBe("garden");
  fireEvent.click(screen.getByLabelText(/Album photo/));
  expect(document.documentElement.dataset.theme).toBe("album");
  fireEvent.click(screen.getByRole("button", { name: "English" }));
  await screen.findByText("Preferences");
  await waitFor(() => expect(sent).toEqual([["/me", { theme: "album" }], ["/me", { language: "en" }]]));
  expect(screen.getByLabelText<HTMLInputElement>(/Photo album/).checked).toBe(true);
});

test("the About window shows the versions, the credits and Didine's picture", async () => {
  // jsdom has no modal dialogs: just open it
  HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
    this.open = true;
  };
  HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
    this.open = false;
  };
  window.history.pushState({}, "", "/account");
  const about = {
    version: "0.1.0",
    android: "0.4",
    components: [{ name: "Keycloak", version: "26.8.3" }],
    libraries: [{ name: "fastapi", version: "0.168.2" }],
  };
  show(async (url) => {
    const path = String(url).replace("/webapi/v1", "");
    if (path === "/about") return answer(200, about);
    return answer(200, path === "/me" ? { name: "Didine", language: "fr", theme: "garden" } : account);
  });
  fireEvent.click(await screen.findByRole("button", { name: "À propos" }));
  const dialog = await screen.findByRole("dialog", { name: "À propos de SaveForDidine" });
  expect(dialog.textContent).toContain(`Version ${__WEB_VERSION__}`);
  expect(dialog.textContent).toContain("Réalisé par José Torres");
  await screen.findByText("fastapi");
  expect(dialog.textContent).toContain("26.8.3");
  expect(dialog.textContent).toContain("Application Android0.4");
  expect(screen.getByText("react").nextSibling?.textContent).toBe(__WEB_LIBRARIES__.find((x) => x.name === "react")?.version);
  expect(screen.getByAltText(fr.gardenAlt).getAttribute("src")).toContain("didine");
});
