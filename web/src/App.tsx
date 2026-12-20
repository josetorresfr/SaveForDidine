import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { useTranslation } from "react-i18next";
import icon from "@pictures/didine-favicon.webp";
import portrait from "@pictures/didine-portrait.webp";
import garden from "@pictures/didine.webp";
import { AccountPage } from "./Account";
import { getMe, saveLanguage, type Me } from "./api";
import { LANGUAGES, type Language } from "./i18n";
import { focus, link, primary } from "./ui";


function LanguageChoice({ onChange }: { onChange?: (l: Language) => void }) {
  const { t, i18n } = useTranslation();
  return (
    <div role="group" aria-label={t("language")} className="flex">
      {LANGUAGES.map((l) => (
        <button
          key={l}
          type="button"
          lang={l}
          aria-pressed={i18n.language === l}
          className={`min-h-11 min-w-11 rounded uppercase aria-pressed:font-bold aria-pressed:text-brand ${focus}`}
          onClick={() => {
            void i18n.changeLanguage(l);
            onChange?.(l);
          }}
        >
          {l}
        </button>
      ))}
    </div>
  );
}

function SignIn() {
  const { t } = useTranslation();
  return (
    <main className="mx-auto flex min-h-dvh max-w-4xl flex-col items-center justify-center gap-8 p-6 md:flex-row md:gap-14">
      <img src={portrait} alt={t("portraitAlt")} width={800} height={1244} className="w-44 rounded-2xl md:w-72" />
      <div className="flex flex-col items-start gap-5">
        <h1 className="text-3xl font-semibold md:text-4xl">SaveForDidine</h1>
        <p className="max-w-prose text-lg text-muted">{t("tagline")}</p>
        <a href="/oauth2/start?rd=/" className={primary}>
          {t("signIn")}
        </a>
        <LanguageChoice />
      </div>
    </main>
  );
}

function Header() {
  const { t } = useTranslation();
  const client = useQueryClient();
  const language = useMutation({
    mutationFn: saveLanguage,
    onSuccess: (updated) => client.setQueryData(["me"], updated),
  });
  return (
    <>
      <header className="border-b border-line bg-white">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-4 px-4 py-2">
          <img src={icon} alt="" width={40} height={40} className="rounded-full" />
          <a href="/" className={`mr-auto rounded font-semibold ${focus}`}>
            SaveForDidine
          </a>
          <LanguageChoice onChange={(l) => language.mutate(l)} />
          <a href="/account" className={link}>
            {t("account")}
          </a>
          <a href="/oauth2/sign_out?rd=/" className={link}>
            {t("signOut")}
          </a>
        </div>
      </header>
      {language.isError && <p role="alert" className="p-4 text-center">{t("languageError")}</p>}
    </>
  );
}

function Library({ me }: { me: Me }) {
  const { t } = useTranslation();
  return (
      <main className="mx-auto flex max-w-5xl flex-col items-center gap-5 p-6 text-center">
        <h1 className="text-2xl font-semibold">{me.name ? t("welcome", { name: me.name }) : t("welcomeNoName")}</h1>
        <img src={garden} alt={t("gardenAlt")} width={800} height={1244} className="w-56 rounded-2xl" />
        <p className="text-muted">{t("emptyLibrary")}</p>
      </main>
  );
}

export function App() {
  const { t, i18n } = useTranslation();
  const me = useQuery({ queryKey: ["me"], queryFn: getMe });
  const saved = me.data?.language;

  useEffect(() => {
    if (saved) void i18n.changeLanguage(saved);
  }, [saved, i18n]);

  if (me.isPending) return <p role="status" className="p-6">{t("loading")}</p>;
  if (me.isError)
    return (
      <main className="flex min-h-dvh flex-col items-center justify-center gap-4 p-6">
        <p role="alert">{t("error")}</p>
        <button type="button" className={primary} onClick={() => void me.refetch()}>
          {t("retry")}
        </button>
      </main>
    );
  if (!me.data) return <SignIn />;
  return (
    <>
      <Header />
      {window.location.pathname === "/account" ? <AccountPage /> : <Library me={me.data} />}
    </>
  );
}
