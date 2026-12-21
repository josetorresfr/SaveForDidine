import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, type ComponentProps, type SubmitEvent } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, changePassword, getAccount, saveNames, type Account } from "./api";
import { focus, link, primary } from "./ui";

const card = "flex flex-col items-start gap-4 rounded-2xl border border-line bg-white p-6";

function Field({ label, hint, ...input }: { label: string; hint?: string } & ComponentProps<"input">) {
  const hintId = hint && `${input.name}-hint`;
  return (
    <div className="flex w-full flex-col gap-1">
      <label htmlFor={input.name} className="font-medium">
        {label}
      </label>
      <input
        id={input.name}
        required
        aria-describedby={hintId}
        className={`min-h-11 w-full rounded-lg border border-muted px-3 read-only:bg-page ${focus}`}
        {...input}
      />
      {hint && (
        <p id={hintId} className="text-sm text-muted">
          {hint}
        </p>
      )}
    </div>
  );
}

function Problem({ error }: { error: unknown }) {
  const { t, i18n } = useTranslation();
  const key = error instanceof ApiError ? `error_${error.code}` : "";
  return (
    <p role="alert" className="font-medium text-danger">
      {i18n.exists(key) ? t(key) : t("error")}
    </p>
  );
}

const values = (form: HTMLFormElement) => {
  const data = new FormData(form);
  return (name: string) => String(data.get(name) ?? "");
};

function Names({ account }: { account: Account }) {
  const { t } = useTranslation();
  const client = useQueryClient();
  const save = useMutation({
    mutationFn: saveNames,
    onSuccess: (updated) => {
      client.setQueryData(["account"], updated);
      void client.invalidateQueries({ queryKey: ["me"] });
    },
  });
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const value = values(e.currentTarget);
    save.mutate({ first_name: value("first_name"), last_name: value("last_name") });
  };
  return (
    <form className={card} onSubmit={submit} onChange={() => save.reset()}>
      <h2 className="text-xl font-semibold">{t("identity")}</h2>
      <Field label={t("username")} name="login" defaultValue={account.username} readOnly hint={t("usernameHint")} />
      <Field label={t("firstName")} name="first_name" defaultValue={account.first_name} maxLength={100} autoComplete="given-name" />
      <Field label={t("lastName")} name="last_name" defaultValue={account.last_name} maxLength={100} autoComplete="family-name" />
      {save.isError && <Problem error={save.error} />}
      {save.isSuccess && <p role="status">{t("namesSaved")}</p>}
      <button className={primary} disabled={save.isPending}>
        {t("save")}
      </button>
    </form>
  );
}

function Password({ account }: { account: Account }) {
  const { t } = useTranslation();
  const [mismatch, setMismatch] = useState(false);
  const change = useMutation({ mutationFn: changePassword });
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = e.currentTarget;
    const value = values(form);
    const different = value("new") !== value("confirmation");
    setMismatch(different);
    if (different) return;
    change.mutate(
      { current: value("current"), new: value("new") },
      { onSuccess: () => form.reset() },
    );
  };
  return (
    <form
      className={card}
      onSubmit={submit}
      onChange={() => {
        setMismatch(false);
        change.reset();
      }}
    >
      <h2 className="text-xl font-semibold">{t("password")}</h2>
      {/* tells password managers which account this is */}
      <input type="text" name="username" autoComplete="username" value={account.username} readOnly hidden />
      <Field label={t("currentPassword")} name="current" type="password" maxLength={256} autoComplete="current-password" />
      <Field label={t("newPassword")} name="new" type="password" maxLength={256} autoComplete="new-password" />
      <Field label={t("confirmPassword")} name="confirmation" type="password" maxLength={256} autoComplete="new-password" />
      {mismatch && (
        <p role="alert" className="font-medium text-danger">
          {t("passwordMismatch")}
        </p>
      )}
      {change.isError && <Problem error={change.error} />}
      {change.isSuccess && <p role="status">{t("passwordSaved")}</p>}
      <button className={primary} disabled={change.isPending}>
        {t("changePassword")}
      </button>
    </form>
  );
}

export function AccountPage() {
  const { t } = useTranslation();
  const account = useQuery({ queryKey: ["account"], queryFn: getAccount });
  return (
    <main className="mx-auto flex max-w-xl flex-col gap-6 p-6">
      <div>
        <a href="/" className={`${link} -ml-2`}>
          {t("back")}
        </a>
        <h1 className="text-2xl font-semibold">{t("account")}</h1>
      </div>
      {account.isPending && <p role="status">{t("loading")}</p>}
      {account.isError && (
        <>
          <Problem error={account.error} />
          <button type="button" className={`${primary} self-start`} onClick={() => void account.refetch()}>
            {t("retry")}
          </button>
        </>
      )}
      {account.data && (
        <>
          <Names account={account.data} />
          <Password account={account.data} />
        </>
      )}
    </main>
  );
}
