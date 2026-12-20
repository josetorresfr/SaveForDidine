import { useQuery } from "@tanstack/react-query";
import { CircleUserRound, LogOut } from "lucide-react";
import { useEffect } from "react";
import { useTranslation } from "react-i18next";
import { Link, Route, Routes } from "react-router";
import { AccountPage } from "./Account";
import { getMe } from "./api";
import garden from "./pictures/garden.webp";
import icon from "./pictures/icon.webp";
import portrait from "./pictures/portrait.webp";
import { LanguageChoice } from "./Preferences";
import { applyTheme } from "./theme";
import { focus, link, primary, quiet } from "./ui";

function SignIn() {
  const { t } = useTranslation();
  return (
    <main className="mx-auto flex min-h-dvh max-w-4xl flex-col items-center justify-center gap-8 p-6 md:flex-row md:gap-14">
      <img src={portrait} alt={t("portraitAlt")} width={576} height={896} className="w-44 rounded-card md:w-72" />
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
  return (
    <header className="sticky top-0 z-10 border-b border-bar-line bg-bar text-bar-ink">
      <a href="#content" className={`sr-only focus:not-sr-only ${link}`}>
        {t("skip")}
      </a>
      <div className="flex items-center gap-2 px-3 py-2 md:px-5">
        <Link to="/" className={`mr-auto flex items-center gap-2.5 rounded-control text-lg font-semibold ${focus}`}>
          <img src={icon} alt="" width={40} height={40} className="rounded-full" />
          SaveForDidine
        </Link>
        <Link to="/account" className={quiet} title={t("account")}>
          <CircleUserRound aria-hidden size={22} />
          <span className="max-md:sr-only">{t("account")}</span>
        </Link>
        <a href="/oauth2/sign_out?rd=/" className={quiet} title={t("signOut")}>
          <LogOut aria-hidden size={22} />
          <span className="max-md:sr-only">{t("signOut")}</span>
        </a>
      </div>
    </header>
  );
}

function Empty() {
  const { t } = useTranslation();
  return (
    <main id="content" className="mx-auto flex max-w-xl flex-col items-center gap-4 p-6 text-center">
      <img src={garden} alt={t("gardenAlt")} width={448} height={697} className="w-52 rounded-card" />
      <h1 className="text-2xl font-semibold">{t("emptyTitle")}</h1>
      <p className="text-muted">{t("emptyLibrary")}</p>
    </main>
  );
}

function NotFound() {
  const { t } = useTranslation();
  return (
    <main id="content" className="flex flex-col items-center gap-4 p-10">
      <h1 className="text-xl font-semibold">{t("notFound")}</h1>
      <Link to="/" className={link}>
        {t("back")}
      </Link>
    </main>
  );
}

export function App() {
  const { t, i18n } = useTranslation();
  const me = useQuery({ queryKey: ["me"], queryFn: getMe });
  const { language, theme } = me.data ?? {};

  useEffect(() => {
    if (language) void i18n.changeLanguage(language);
  }, [language, i18n]);
  useEffect(() => {
    if (theme) applyTheme(theme);
  }, [theme]);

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
      <Routes>
        <Route path="/" element={<Empty />} />
        <Route path="/account" element={<AccountPage me={me.data} />} />
        <Route path="*" element={<NotFound />} />
      </Routes>
    </>
  );
}
