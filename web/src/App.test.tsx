import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { App } from "./App";
import i18n, { browserLanguage } from "./i18n";
import en from "./locales/en.json";
import fr from "./locales/fr.json";

const answer = (status: number, body: unknown = {}) => new Response(JSON.stringify(body), { status });

function show(fetcher: typeof fetch) {
  vi.stubGlobal("fetch", fetcher);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(<QueryClientProvider client={client}><App /></QueryClientProvider>);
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

test("the saved language is applied, and a new choice is saved", async () => {
  const calls: RequestInit[] = [];
  show(async (_, init) => {
    if (init) calls.push(init);
    return answer(200, { name: "Didine", language: init ? "fr" : "en" });
  });
  await screen.findByText("Hello Didine!");
  fireEvent.click(screen.getByRole("button", { name: "fr" }));
  await screen.findByText("Bonjour Didine !");
  expect(calls[0]).toMatchObject({ method: "PATCH", body: '{"language":"fr"}' });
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
    return answer(200, path === "/me" ? { name: "Didine", language: "fr" } : account);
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
