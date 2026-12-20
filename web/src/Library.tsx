import { FolderInput, Inbox, LayoutGrid, Plus, RotateCcw, Settings2, Trash2, X } from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, useSearchParams } from "react-router";
import { AddDialog, EditDialog, ImageViewer, MoveDialog } from "./dialogs";
import { Dialog } from "./Dialog";
import { ItemCard } from "./ItemCard";
import { changeItems, emptyTrash, useChange, useGroups, useItems, type Filter, type Item } from "./items";
import garden from "./pictures/garden.webp";
import { danger, focus, link, primary, Problem, quiet, secondary } from "./ui";

function Places() {
  const { t } = useTranslation();
  const [params] = useSearchParams();
  const { data } = useGroups();
  const here = location.pathname === "/trash" ? "trash" : params.get("q") ? "" : (params.get("group") ?? "all");
  const place = (id: string, to: string, icon: ReactNode, name: string, count?: number) => (
    <li key={id} className="shrink-0">
      <Link
        to={to}
        aria-current={here === id ? "page" : undefined}
        className={`flex min-h-11 items-center gap-2.5 rounded-control px-3 whitespace-nowrap aria-[current=page]:bg-select aria-[current=page]:font-semibold aria-[current=page]:text-select-ink ${
          here === id ? "" : "hover:bg-current/10"
        } ${focus}`}
      >
        {icon}
        <span className="max-w-40 truncate md:max-w-none album:md:max-w-40">{name}</span>
        {count !== undefined && <span className="ml-auto pl-2 text-sm tabular-nums">{count}</span>}
      </Link>
    </li>
  );
  return (
    <nav
      aria-label={t("groups")}
      className="overflow-x-auto bg-bar px-3 pb-2 text-bar-ink md:sticky md:top-15 md:h-[calc(100dvh-3.75rem)] md:w-64 md:shrink-0 md:overflow-y-auto md:border-r md:border-bar-line md:py-3 album:md:static album:md:h-auto album:md:w-full album:md:overflow-x-auto album:md:border-0 album:md:py-0 album:md:pb-2"
    >
      <ul className="flex gap-1 md:flex-col album:md:flex-row">
        {place("all", "/", <LayoutGrid aria-hidden size={18} />, t("all"), data?.all)}
        {place("inbox", "/?group=inbox", <Inbox aria-hidden size={18} />, t("inbox"), data?.inbox)}
        {data?.groups.map((g) => place(g.id, `/?group=${g.id}`, null, g.name, g.count))}
        <li className="shrink-0">
          <Link to="/groups" className={quiet}>
            <Settings2 aria-hidden size={18} />
            {t("manageGroups")}
          </Link>
        </li>
        {place("trash", "/trash", <Trash2 aria-hidden size={18} />, t("trash"), data?.trash)}
      </ul>
    </nav>
  );
}

function TypeFilter() {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const current = params.get("type") ?? "";
  return (
    <div role="group" aria-label={t("type")} className="flex gap-1">
      {["", "url", "image"].map((type) => (
        <button
          key={type}
          type="button"
          aria-pressed={current === type}
          className={`min-h-11 rounded-control px-3 hover:bg-current/10 aria-pressed:bg-select aria-pressed:font-semibold aria-pressed:text-select-ink ${focus}`}
          onClick={() =>
            setParams((p) => {
              if (type) p.set("type", type);
              else p.delete("type");
              return p;
            })
          }
        >
          {t(`type_${type || "all"}`)}
        </button>
      ))}
    </div>
  );
}

function Waiting() {
  const { t } = useTranslation();
  return (
    <div role="status" className="grid grid-cols-2 gap-4 sm:grid-cols-[repeat(auto-fill,minmax(13rem,1fr))] garden:flex garden:flex-col garden:gap-1">
      <span className="sr-only">{t("loading")}</span>
      {Array.from({ length: 8 }, (_, i) => (
        <div key={i} className="h-54 rounded-card bg-surface/60 motion-safe:animate-pulse garden:h-20" />
      ))}
    </div>
  );
}

function Nothing({ filter, onAdd }: { filter: Filter; onAdd: () => void }) {
  const { t } = useTranslation();
  const { data } = useGroups();
  if (filter.trash) return <p className="py-10 text-center text-muted">{t("emptyTrash")}</p>;
  if (filter.q) return <p className="py-10 text-center text-muted">{t("nothingFound", { words: filter.q })}</p>;
  if (data?.all) return <p className="py-10 text-center text-muted">{t(filter.group === "inbox" ? "emptyInbox" : "emptyHere")}</p>;
  return (
    <div className="mx-auto flex max-w-md flex-col items-center gap-4 py-4 text-center">
      <img src={garden} alt={t("gardenAlt")} width={448} height={697} className="w-44 rounded-card" />
      <h2 className="text-xl font-semibold">{t("emptyTitle")}</h2>
      <p className="text-muted">{t("emptyLibrary")}</p>
      <button type="button" className={primary} onClick={onAdd}>
        <Plus aria-hidden size={20} />
        {t("add")}
      </button>
    </div>
  );
}

/** Asks for the next page a little before the end of the list is reached. */
function Next({ onVisible }: { onVisible: () => void }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const observer = new IntersectionObserver((entries) => entries.at(-1)?.isIntersecting && onVisible(), { rootMargin: "1200px" });
    observer.observe(ref.current!);
    return () => observer.disconnect();
  }, [onVisible]);
  return <div ref={ref} className="h-px" />;
}

interface Message {
  text: string;
  undo?: () => void;
}

export function LibraryPage({ trash = false, adding = false, onAdd }: { trash?: boolean; adding?: boolean; onAdd: (open: boolean) => void }) {
  const { t } = useTranslation();
  const [params] = useSearchParams();
  const filter: Filter = trash
    ? { trash }
    : { group: params.get("group") ?? "", type: params.get("type") ?? "", q: params.get("q") ?? "" };
  const key = JSON.stringify(filter);

  const list = useItems(filter);
  const groups = useGroups().data?.groups;
  const items = useMemo(() => list.data?.pages.flatMap((p) => p.items) ?? [], [list.data]);
  const names = useMemo(() => new Map(groups?.map((g) => [g.id, g.name])), [groups]);

  const [chosen, setChosen] = useState<ReadonlySet<string>>(new Set());
  const last = useRef<string>(undefined);
  const [edited, setEdited] = useState<Item>();
  const [viewed, setViewed] = useState<Item>();
  const [asking, setAsking] = useState<"move" | "empty">();
  const [message, setMessage] = useState<Message>();
  const change = useChange(changeItems);
  const empty = useChange(emptyTrash);

  useEffect(() => setChosen(new Set()), [key]);
  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(undefined), 8000);
    return () => clearTimeout(timer);
  }, [message]);

  const order = useRef<Item[]>([]);
  order.current = items;
  const selecting = useRef(false);
  selecting.current = chosen.size > 0;
  const select = useCallback((item: Item, range: boolean) => {
    const ids = order.current.map((i) => i.id);
    const from = last.current ? ids.indexOf(last.current) : -1;
    const to = ids.indexOf(item.id);
    last.current = item.id;
    setChosen((old) => {
      const next = new Set(old);
      if (range && from >= 0) for (const id of ids.slice(Math.min(from, to), Math.max(from, to) + 1)) next.add(id);
      else if (!next.delete(item.id)) next.add(item.id);
      return next;
    });
  }, []);

  const remove = (ids: string[]) =>
    change.mutate(
      { ids, action: "delete" },
      {
        onSuccess: () => {
          setChosen(new Set());
          setMessage({
            text: t("deletedCount", { count: ids.length }),
            undo: () => change.mutate({ ids, action: "restore" }, { onSuccess: () => setMessage(undefined) }),
          });
        },
      },
    );
  const restore = (ids: string[]) =>
    change.mutate(
      { ids, action: "restore" },
      {
        onSuccess: () => {
          setChosen(new Set());
          setMessage({ text: t("restoredCount", { count: ids.length }) });
        },
      },
    );

  const { fetchNextPage, isFetchingNextPage } = list;
  const more = useCallback(() => void (isFetchingNextPage || fetchNextPage()), [fetchNextPage, isFetchingNextPage]);

  const title = trash
    ? t("trash")
    : filter.q
      ? t("resultsFor", { words: filter.q })
      : filter.group === "inbox"
        ? t("inbox")
        : filter.group
          ? (names.get(filter.group) ?? "…")
          : t("all");

  return (
    <div className="md:flex album:md:block">
      <Places />
      <main id="content" className="min-w-0 grow px-4 pt-3 pb-28 md:px-6 md:pt-5">
        <div className="mb-3 flex flex-wrap items-center gap-x-4 gap-y-1">
          <h1 className="mr-auto min-w-0 truncate text-2xl font-semibold">{title}</h1>
          {trash ? (
            items.length > 0 && (
              <button type="button" className={`text-danger ${quiet}`} onClick={() => setAsking("empty")}>
                <Trash2 aria-hidden size={18} />
                {t("emptyTheTrash")}
              </button>
            )
          ) : (
            <TypeFilter />
          )}
        </div>
        {trash && <p className="mb-4 text-muted">{t("trashHint")}</p>}
        {change.isError && <Problem error={change.error} />}
        {list.isError && (
          <div className="flex items-center gap-3">
            <Problem error={list.error} />
            <button type="button" className={link} onClick={() => void list.refetch()}>
              {t("retry")}
            </button>
          </div>
        )}
        {list.isPending && <Waiting />}
        {list.isSuccess && items.length === 0 && <Nothing filter={filter} onAdd={() => onAdd(true)} />}
        {items.length > 0 && (
          <ul
            aria-label={title}
            aria-busy={list.isPlaceholderData}
            data-selecting={chosen.size > 0 || undefined}
            className="group/list grid grid-cols-2 gap-3 aria-busy:opacity-60 sm:grid-cols-[repeat(auto-fill,minmax(13rem,1fr))] sm:gap-4 garden:flex! garden:flex-col garden:gap-0! album:auto-rows-[4px] album:gap-y-0!"
          >
            {items.map((item) => (
              <ItemCard
                key={item.id}
                item={item}
                group={filter.group ? "" : (names.get(item.group_id ?? "") ?? "")}
                selected={chosen.has(item.id)}
                selecting={selecting}
                onSelect={select}
                onOpenImage={setViewed}
                onEdit={trash ? undefined : setEdited}
              />
            ))}
          </ul>
        )}
        {list.hasNextPage && <Next key={items.length} onVisible={more} />}
      </main>

      {(chosen.size > 0 || message) && (
        <div className="pointer-events-none fixed inset-x-0 bottom-0 z-10 flex justify-center p-3">
          <div className="pointer-events-auto flex max-w-full flex-wrap items-center gap-2 rounded-card bg-ink p-2 pl-4 text-page shadow-xl">
            {chosen.size > 0 ? (
              <>
                <p role="status" className="mr-2 font-semibold">
                  {t("selectedCount", { count: chosen.size })}
                </p>
                {trash ? (
                  <button type="button" className={quiet} disabled={change.isPending} onClick={() => restore([...chosen])}>
                    <RotateCcw aria-hidden size={18} />
                    {t("restore")}
                  </button>
                ) : (
                  <>
                    <button type="button" className={quiet} onClick={() => setAsking("move")}>
                      <FolderInput aria-hidden size={18} />
                      {t("move")}
                    </button>
                    <button type="button" className={quiet} disabled={change.isPending} onClick={() => remove([...chosen])}>
                      <Trash2 aria-hidden size={18} />
                      {t("delete")}
                    </button>
                  </>
                )}
                <button type="button" className={quiet} onClick={() => setChosen(new Set(items.map((i) => i.id)))}>
                  {t("selectAll")}
                </button>
                <button type="button" className={quiet} aria-label={t("clearSelection")} onClick={() => setChosen(new Set())}>
                  <X aria-hidden size={20} />
                </button>
              </>
            ) : (
              <>
                <p role="status">{message?.text}</p>
                {message?.undo && (
                  <button type="button" className={quiet} onClick={message.undo}>
                    <RotateCcw aria-hidden size={18} />
                    {t("undo")}
                  </button>
                )}
                <button type="button" className={quiet} aria-label={t("close")} onClick={() => setMessage(undefined)}>
                  <X aria-hidden size={20} />
                </button>
              </>
            )}
          </div>
        </div>
      )}

      {adding && (
        <AddDialog
          group={names.has(filter.group ?? "") ? filter.group! : ""}
          onClose={() => onAdd(false)}
          onSaved={(text) => setMessage({ text })}
        />
      )}
      {edited && (
        <EditDialog
          item={edited}
          onClose={() => setEdited(undefined)}
          onDelete={(item) => {
            setEdited(undefined);
            remove([item.id]);
          }}
        />
      )}
      {viewed && <ImageViewer item={viewed} onClose={() => setViewed(undefined)} />}
      {asking === "move" && (
        <MoveDialog
          count={chosen.size}
          onClose={() => setAsking(undefined)}
          onMove={(group_id, name) => {
            const ids = [...chosen];
            setAsking(undefined);
            change.mutate(
              { ids, action: "move", group_id },
              {
                onSuccess: () => {
                  setChosen(new Set());
                  setMessage({ text: t("movedCount", { count: ids.length, name }) });
                },
              },
            );
          }}
        />
      )}
      {asking === "empty" && (
        <Dialog title={t("emptyTheTrash")} onClose={() => setAsking(undefined)}>
          <p>{t("emptyTrashQuestion")}</p>
          {empty.isError && <Problem error={empty.error} />}
          <div className="flex flex-wrap gap-3">
            <button
              type="button"
              className={danger}
              disabled={empty.isPending}
              onClick={() => empty.mutate(undefined, { onSuccess: () => setAsking(undefined) })}
            >
              {t("deleteForEver")}
            </button>
            <button type="button" className={secondary} onClick={() => setAsking(undefined)}>
              {t("cancel")}
            </button>
          </div>
        </Dialog>
      )}
    </div>
  );
}
