import { useQuery } from "@tanstack/react-query";
import { CircleUserRound, Info, LogOut, Plus, Search } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { Link, Route, Routes, useLocation, useNavigate, useSearchParams } from "react-router";
import { AboutDialog } from "./About";
import { AccountPage } from "./Account";
import { DownloadPage } from "./Download";
import { getMe } from "./api";
import { GroupsPage } from "./GroupsPage";
import { LibraryPage } from "./Library";
import icon from "./pictures/icon.webp";
import portrait from "./pictures/portrait.webp";
import { LanguageChoice } from "./Preferences";
import { applyTheme } from "./theme";
import { field, focus, link, primary, quiet } from "./ui";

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

/** Searches while typing, in the whole library. The words are in the address, so Back works. */
function SearchBox() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const words = params.get("q") ?? "";
  const [typed, setTyped] = useState(words);
  const timer = useRef(0);
  useEffect(() => setTyped(words), [words]);
  const search = (text: string, delay: number) => {
    setTyped(text);
    clearTimeout(timer.current);
    timer.current = window.setTimeout(() => {
      const q = text.trim();
      if (q !== words) void navigate(q ? `/?${new URLSearchParams({ q })}` : "/", { replace: words !== "" });
    }, delay);
  };
  return (
    <form
      role="search"
      className="relative order-last w-full md:order-none md:mx-auto md:max-w-md md:min-w-0 md:flex-1"
      onSubmit={(e) => {
        e.preventDefault();
        search(typed, 0);
      }}
    >
      <Search aria-hidden size={18} className="pointer-events-none absolute top-3.5 left-3 text-muted" />
      <input
        type="search"
        value={typed}
        onChange={(e) => search(e.target.value, 250)}
        aria-label={t("search")}
        placeholder={t("search")}
        maxLength={200}
        className={`pl-10 ${field}`}
      />
    </form>
  );
}

function Header({ name, onAdd }: { name: string | null; onAdd: () => void }) {
  const { t } = useTranslation();
  const [about, setAbout] = useState(false);
  return (
    <header className="sticky top-0 z-10 border-b border-bar-line bg-bar text-bar-ink">
      <a href="#content" className={`sr-only focus:not-sr-only ${link}`}>
        {t("skip")}
      </a>
      <div className="flex flex-wrap items-center gap-x-1 gap-y-2 px-3 py-2 md:flex-nowrap md:px-5">
        <Link to="/" className={`mr-auto flex shrink-0 items-center gap-2.5 rounded-control md:pr-3 text-lg font-semibold ${focus}`}>
          <img src={icon} alt="" width={40} height={40} className="rounded-full" />
          <span className="max-[24rem]:sr-only">SaveForDidine</span>
        </Link>
        <SearchBox />
        <button type="button" className={`mr-1 md:ml-3 ${primary}`} onClick={onAdd}>
          <Plus aria-hidden size={20} />
          {t("add")}
        </button>
        <Link to="/account" className={quiet} title={t("account")}>
          <CircleUserRound aria-hidden size={22} />
          <span className="max-lg:sr-only">{t("account")}</span>
          {name && <span className="max-w-40 truncate font-normal max-md:sr-only">{name}</span>}
        </Link>
        <button type="button" className={quiet} title={t("about")} onClick={() => setAbout(true)}>
          <Info aria-hidden size={22} />
          <span className="sr-only">{t("about")}</span>
        </button>
        <a href="/oauth2/sign_out?rd=/" className={`max-md:hidden ${quiet}`} title={t("signOut")}>
          <LogOut aria-hidden size={22} />
          <span className="max-lg:sr-only">{t("signOut")}</span>
        </a>
      </div>
      {about && <AboutDialog onClose={() => setAbout(false)} />}
    </header>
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
  const [adding, setAdding] = useState(false);
  const { pathname } = useLocation();
  const navigate = useNavigate();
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
      <Header
        name={me.data.name}
        onAdd={() => {
          if (pathname !== "/") void navigate("/");
          setAdding(true);
        }}
      />
      <Routes>
        <Route path="/" element={<LibraryPage key="library" adding={adding} onAdd={setAdding} />} />
        <Route path="/trash" element={<LibraryPage key="trash" trash onAdd={setAdding} />} />
        <Route path="/groups" element={<GroupsPage />} />
        <Route path="/account" element={<AccountPage me={me.data} />} />
        <Route path="/download" element={<DownloadPage />} />
        <Route path="*" element={<NotFound />} />
      </Routes>
    </>
  );
}
