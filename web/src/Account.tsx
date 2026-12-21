import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Smartphone } from "lucide-react";
import { useState, type SubmitEvent } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";
import { changePassword, getAccount, saveNames, type Account, type Me } from "./api";
import { Preferences } from "./Preferences";
import { card, Field, link, primary, Problem, secondary } from "./ui";

const form = `flex flex-col items-start gap-4 ${card}`;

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
    <form className={form} onSubmit={submit} onChange={() => save.reset()}>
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
      className={form}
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

export function AccountPage({ me }: { me: Me }) {
  const { t } = useTranslation();
  const account = useQuery({ queryKey: ["account"], queryFn: getAccount });
  return (
    <main id="content" className="mx-auto flex max-w-xl flex-col gap-6 p-4 md:p-6">
      <div>
        <Link to="/" className={`${link} -ml-2`}>
          <ArrowLeft aria-hidden size={18} />
          {t("back")}
        </Link>
        <h1 className="text-2xl font-semibold">{t("account")}</h1>
      </div>
      <Preferences me={me} />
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
      <section className={`flex flex-col items-start gap-3 ${card}`}>
        <h2 className="text-xl font-semibold">{t("download_application")}</h2>
        <p className="max-w-prose">{t("download_intro")}</p>
        <Link to="/download" className={secondary}>
          <Smartphone aria-hidden size={20} />
          {t("download_title")}
        </Link>
      </section>
      {/* on a phone the top of the page has no room for it */}
      <a href="/oauth2/sign_out?rd=/" className={`self-start md:hidden ${secondary}`}>
        {t("signOut")}
      </a>
    </main>
  );
}
