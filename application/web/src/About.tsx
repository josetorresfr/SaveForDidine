import { useQuery } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { getAbout, type Part } from "./api";
import { Dialog } from "./Dialog";
import didine from "./pictures/didine.webp";
import { Problem } from "./ui";

function Parts({ title, parts }: { title: string; parts: Part[] }) {
  return (
    <section className="flex flex-col gap-1">
      <h3 className="font-semibold">{title}</h3>
      <dl className="grid grid-cols-[1fr_auto] gap-x-4 text-sm">
        {parts.map((part) => (
          <div key={part.name} className="contents">
            <dt className="break-all">{part.name}</dt>
            <dd className="text-right text-muted tabular-nums">{part.version}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

/** Version, credits, the libraries and components really in use, and Didine's whole picture. */
export function AboutDialog({ onClose }: { onClose: () => void }) {
  const { t } = useTranslation();
  const about = useQuery({ queryKey: ["about"], queryFn: getAbout, staleTime: Infinity });
  const server = about.data;
  return (
    <Dialog title={t("about_title")} onClose={onClose}>
      <div className="flex flex-col gap-1">
        <p className="text-lg font-semibold">{t("about_version", { version: server?.version ?? __WEB_VERSION__ })}</p>
        <p>{t("about_credits", { name: "José Torres" })}</p>
      </div>
      <img src={didine} alt={t("gardenAlt")} width={800} height={1244} className="h-auto w-full rounded-card" />
      {about.isPending && <p role="status">{t("loading")}</p>}
      {about.isError && <Problem error={about.error} />}
      {server && (
        <Parts
          title={t("about_components")}
          parts={[
            { name: t("about_website"), version: __WEB_VERSION__ },
            { name: t("about_server"), version: server.version },
            { name: t("about_android"), version: server.android ?? t("about_noAndroid") },
            ...server.components,
          ]}
        />
      )}
      <Parts title={t("about_webLibraries")} parts={__WEB_LIBRARIES__} />
      {server && <Parts title={t("about_serverLibraries")} parts={server.libraries} />}
    </Dialog>
  );
}
