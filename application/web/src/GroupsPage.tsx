import { ArrowDown, ArrowLeft, ArrowUp, Pencil, Trash2 } from "lucide-react";
import { useState, type SubmitEvent } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";
import { Dialog } from "./Dialog";
import { addGroup, orderGroups, removeGroup, renameGroup, useChange, useGroups, type Group } from "./items";
import { card, danger, Field, link, primary, Problem, quiet, secondary } from "./ui";

const typedName = (form: HTMLFormElement) => String(new FormData(form).get("name")).trim();

function Rename({ group, onClose }: { group: Group; onClose: () => void }) {
  const { t } = useTranslation();
  const rename = useChange(renameGroup);
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const name = typedName(e.currentTarget);
    if (name) rename.mutate({ id: group.id, name }, { onSuccess: onClose });
  };
  return (
    <Dialog title={t("renameGroup")} onClose={onClose}>
      <form className="flex flex-col items-start gap-4" onSubmit={submit} onChange={() => rename.reset()}>
        <Field label={t("groupName")} name="name" defaultValue={group.name} maxLength={60} autoFocus autoComplete="off" />
        {rename.isError && <Problem error={rename.error} />}
        <button className={primary} disabled={rename.isPending}>
          {t("save")}
        </button>
      </form>
    </Dialog>
  );
}

function Remove({ group, onClose }: { group: Group; onClose: () => void }) {
  const { t } = useTranslation();
  const remove = useChange(removeGroup);
  return (
    <Dialog title={t("deleteGroupNamed", { name: group.name })} onClose={onClose}>
      <p>{group.count ? t("deleteGroupItems", { count: group.count }) : t("deleteGroupEmpty")}</p>
      {remove.isError && <Problem error={remove.error} />}
      <div className="flex flex-wrap gap-3">
        <button type="button" className={danger} disabled={remove.isPending} onClick={() => remove.mutate(group.id, { onSuccess: onClose })}>
          {t("deleteGroup")}
        </button>
        <button type="button" className={secondary} onClick={onClose}>
          {t("cancel")}
        </button>
      </div>
    </Dialog>
  );
}

export function GroupsPage() {
  const { t } = useTranslation();
  const groups = useGroups();
  const create = useChange(addGroup);
  const order = useChange(orderGroups);
  const [renamed, setRenamed] = useState<Group>();
  const [removed, setRemoved] = useState<Group>();
  const all = groups.data?.groups ?? [];

  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = e.currentTarget;
    const name = typedName(form);
    if (name) create.mutate(name, { onSuccess: () => form.reset() });
  };
  const move = (from: number, to: number) => {
    const ids = all.map((g) => g.id);
    ids.splice(to, 0, ...ids.splice(from, 1));
    order.mutate(ids);
  };
  return (
    <main id="content" className="mx-auto flex max-w-xl flex-col gap-5 p-4 md:p-6">
      <div>
        <Link to="/" className={`${link} -ml-2`}>
          <ArrowLeft aria-hidden size={18} />
          {t("back")}
        </Link>
        <h1 className="text-2xl font-semibold">{t("groups")}</h1>
      </div>
      <form className={`flex flex-col items-start gap-3 ${card}`} onSubmit={submit} onChange={() => create.reset()}>
        <Field label={t("newGroup")} name="name" maxLength={60} autoComplete="off" />
        {create.isError && <Problem error={create.error} />}
        <button className={primary} disabled={create.isPending}>
          {t("create")}
        </button>
      </form>
      {groups.isPending && <p role="status">{t("loading")}</p>}
      {groups.isError && <Problem error={groups.error} />}
      {order.isError && <Problem error={order.error} />}
      {groups.isSuccess && all.length === 0 && <p className="text-muted">{t("noGroups")}</p>}
      {all.length > 0 && (
        <ul className="divide-y divide-line rounded-card bg-surface shadow-sm">
          {all.map((g, i) => (
            <li key={g.id} className="flex items-center gap-1 py-1 pr-1 pl-4">
              <Link to={`/?group=${g.id}`} className="mr-auto min-w-0 py-2 font-medium break-words underline-offset-4 hover:underline">
                {g.name} <span className="text-sm font-normal text-muted">({g.count})</span>
              </Link>
              <button type="button" className={quiet} disabled={i === 0 || order.isPending} aria-label={t("moveUp", { name: g.name })} onClick={() => move(i, i - 1)}>
                <ArrowUp aria-hidden size={18} />
              </button>
              <button
                type="button"
                className={quiet}
                disabled={i === all.length - 1 || order.isPending}
                aria-label={t("moveDown", { name: g.name })}
                onClick={() => move(i, i + 1)}
              >
                <ArrowDown aria-hidden size={18} />
              </button>
              <button type="button" className={quiet} aria-label={t("renameNamed", { name: g.name })} onClick={() => setRenamed(g)}>
                <Pencil aria-hidden size={18} />
              </button>
              <button type="button" className={quiet} aria-label={t("deleteGroupNamed", { name: g.name })} onClick={() => setRemoved(g)}>
                <Trash2 aria-hidden size={18} />
              </button>
            </li>
          ))}
        </ul>
      )}
      {renamed && <Rename group={renamed} onClose={() => setRenamed(undefined)} />}
      {removed && <Remove group={removed} onClose={() => setRemoved(undefined)} />}
    </main>
  );
}
