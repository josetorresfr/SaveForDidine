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

/** The Google Play logo, to recognise the Android application, although it is downloaded from here and not from the Play Store. */
export const PlayLogo = ({ className = "" }: { className?: string }) => (
  <svg viewBox="0 0 24 24" aria-hidden="true" className={`size-6 shrink-0 ${className}`}>
    <path fill="#4285f4" d="M1.337.924a1.486 1.486 0 0 0-.112.568v21.017c0 .217.045.419.124.6l11.155-11.087z" />
    <path fill="#ea4335" d="M13.544 10.989l3.258-3.238L3.45.195a1.466 1.466 0 0 0-.946-.179z" />
    <path fill="#34a853" d="M13.544 13.056l-11 10.933c.298.036.612-.016.906-.183l13.324-7.54z" />
    <path fill="#fbbc04" d="M22.018 13.298l-3.919 2.218-3.515-3.493 3.543-3.521 3.891 2.202a1.49 1.49 0 0 1 0 2.594z" />
  </svg>
);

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
