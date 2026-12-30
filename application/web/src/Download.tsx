import { useQuery } from "@tanstack/react-query";
import { ArrowLeft } from "lucide-react";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router";
import { ApiError, getVersion } from "./api";
import type { Language } from "./i18n";
import { card, link, PlayLogo, primary, Problem } from "./ui";

/** The Android application and how to install it (APK-1, APK-2). Only signed-in people reach this page. */
export function DownloadPage() {
  const { t, i18n } = useTranslation();
  const version = useQuery({ queryKey: ["version"], queryFn: getVersion, retry: false });
  const none = version.error instanceof ApiError && version.error.code === "NO_APK";
  const megabytes = (bytes: number) =>
    new Intl.NumberFormat(i18n.language, { maximumFractionDigits: 1 }).format(bytes / 1024 / 1024);
  return (
    <main id="content" className="mx-auto flex max-w-2xl flex-col gap-6 p-4 md:p-6">
      <div>
        <Link to="/" className={`${link} -ml-2`}>
          <ArrowLeft aria-hidden size={18} />
          {t("back")}
        </Link>
        <h1 className="text-2xl font-semibold">{t("download_title")}</h1>
      </div>
      <section className={`flex flex-col items-start gap-4 ${card}`} aria-labelledby="version">
        <h2 id="version" className="text-xl font-semibold">
          {version.data ? t("download_version", { name: version.data.version_name }) : t("download_application")}
        </h2>
        {version.isPending && <p role="status">{t("loading")}</p>}
        {none && <p>{t("download_none")}</p>}
        {version.isError && !none && <Problem error={version.error} />}
        {version.data && (
          <>
            {version.data.notes[i18n.language as Language] && (
              <p className="max-w-prose">{version.data.notes[i18n.language as Language]}</p>
            )}
            <a href="/webapi/v1/app/apk" className={primary} download>
              {/* on white: its red would be lost on the raspberry button */}
              <PlayLogo className="rounded-sm bg-white p-0.5" />
              {t("download_button", { size: megabytes(version.data.size) })}
            </a>
            <p className="text-sm break-all text-muted">
              {t("download_checksum")} <code>{version.data.sha256}</code>
            </p>
          </>
        )}
      </section>
      <section className={card} aria-labelledby="steps">
        <h2 id="steps" className="mb-3 text-xl font-semibold">
          {t("download_howTitle")}
        </h2>
        <ol className="flex max-w-prose list-decimal flex-col gap-3 pl-6">
          <li>{t("download_step1")}</li>
          <li>{t("download_step2")}</li>
          <li>{t("download_step3")}</li>
          <li>{t("download_step4")}</li>
          <li>
            <Trans
              i18nKey="download_step5"
              values={{ server: window.location.origin }}
              components={{ server: <strong className="break-all" /> }}
            />
          </li>
        </ol>
        <p className="mt-4 max-w-prose text-muted">{t("download_update")}</p>
      </section>
    </main>
  );
}
