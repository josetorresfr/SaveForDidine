import { useId, type ComponentProps } from "react";
import { useTranslation } from "react-i18next";
import { ApiError } from "./api";

export const focus = "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-current";
const button = `inline-flex min-h-11 items-center justify-center gap-2 rounded-control px-4 font-semibold transition-colors disabled:opacity-60 ${focus}`;
export const primary = `${button} bg-brand text-brand-ink hover:bg-ink focus-visible:outline-ink`;
export const secondary = `${button} border border-muted bg-surface text-ink hover:bg-page`;
export const danger = `${button} bg-danger text-white hover:bg-ink focus-visible:outline-ink`;
export const quiet = `${button} px-3 hover:bg-current/10`;
export const link = `inline-flex min-h-11 items-center gap-1.5 rounded-control px-2 font-medium underline-offset-4 hover:underline ${focus}`;
export const field = `min-h-11 w-full rounded-control border border-muted bg-surface px-3 text-ink read-only:bg-page ${focus}`;
export const card = "rounded-card bg-surface p-6 shadow-sm";

export function Field({ label, hint, ...input }: { label: string; hint?: string } & ComponentProps<"input">) {
  const id = useId();
  const hintId = hint && `${id}-hint`;
  return (
    <div className="flex w-full flex-col gap-1">
      <label htmlFor={id} className="font-medium">
        {label}
      </label>
      <input id={id} required aria-describedby={hintId} className={field} {...input} />
      {hint && (
        <p id={hintId} className="text-sm text-muted">
          {hint}
        </p>
      )}
    </div>
  );
}

/** A failure, in the person's language. */
export function Problem({ error }: { error: unknown }) {
  const { t, i18n } = useTranslation();
  const key = error instanceof ApiError ? `error_${error.code}` : "";
  return (
    <p role="alert" className="font-medium text-danger">
      {i18n.exists(key) ? t(key) : t("error")}
    </p>
  );
}
