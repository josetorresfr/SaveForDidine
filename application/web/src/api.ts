import type { Language } from "./i18n";
import type { Theme } from "./theme";

export interface Me {
  name: string | null;
  language: Language | null;
  theme: Theme | null;
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
  ) {
    super(`HTTP ${status}`);
  }
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`/webapi/v1${path}`, init);
  if (!response.ok) {
    const body = (await response.json().catch(() => null)) as { code?: string } | null;
    throw new ApiError(response.status, response.status === 401 ? "UNAUTHENTICATED" : (body?.code ?? ""));
  }
  return (response.status === 204 ? undefined : await response.json()) as T;
}

/** The signed-in person, or null when nobody is signed in. */
export async function getMe(): Promise<Me | null> {
  try {
    return await request<Me>("/me");
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return null;
    throw e;
  }
}

export const send = <T>(method: string, path: string, body: unknown) =>
  request<T>(path, { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

export const savePreferences = (change: { language?: Language; theme?: Theme }) => send<Me>("PATCH", "/me", change);

export interface Version {
  version_code: number;
  version_name: string;
  size: number;
  sha256: string;
  notes: Record<Language, string>;
}

export const getVersion = () => request<Version>("/app/version");

export interface Part {
  name: string;
  version: string;
}

/** What the server really runs, for the About window. */
export interface About {
  version: string;
  android: string | null;
  components: Part[];
  libraries: Part[];
}

export const getAbout = () => request<About>("/about");

export interface Names {
  first_name: string;
  last_name: string;
}

export interface Account extends Names {
  username: string;
}

export const getAccount = () => request<Account>("/me/account");
export const saveNames = (names: Names) => send<Account>("PUT", "/me/account", names);
export const changePassword = (change: { current: string; new: string }) =>
  send<void>("PUT", "/me/password", change);
