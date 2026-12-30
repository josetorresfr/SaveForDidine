import { Download, ExternalLink, Minus, Plus, Trash2, X } from "lucide-react";
import { useEffect, useRef, useState, type ReactNode, type SubmitEvent } from "react";
import { useTranslation } from "react-i18next";
import { Dialog } from "./Dialog";
import {
  addGroup,
  editItem,
  fileUrl,
  IMAGE_TYPES,
  mediaOf,
  nameOf,
  saveFile,
  saveLink,
  thumbnailUrl,
  useChange,
  useGroups,
  type Item,
  type Saved,
  VIDEO_TYPES,
} from "./items";
import { field, Field, link, primary, Problem, quiet, secondary } from "./ui";

function GroupChoice({ value, onChange }: { value: string; onChange: (id: string) => void }) {
  const { t } = useTranslation();
  const groups = useGroups();
  return (
    <div className="flex w-full flex-col gap-1">
      <label htmlFor="group" className="font-medium">
        {t("group")}
      </label>
      <select id="group" className={field} value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">{t("inbox")}</option>
        {groups.data?.groups.map((g) => (
          <option key={g.id} value={g.id}>
            {g.name}
          </option>
        ))}
      </select>
    </div>
  );
}

/** Adds a link, images or videos from the website. */
export function AddDialog({ group, onClose, onSaved }: { group: string; onClose: () => void; onSaved: (text: string) => void }) {
  const { t } = useTranslation();
  const [url, setUrl] = useState("");
  const [files, setFiles] = useState<File[]>([]);
  const [into, setInto] = useState(group);
  const add = useChange(async () => {
    const group_id = into || null;
    const saved: Saved[] = [];
    if (url.trim()) {
      const typed = url.trim();
      saved.push(await saveLink({ url: /^[a-z][a-z\d+.-]*:/i.test(typed) ? typed : `https://${typed}`, group_id }));
      setUrl("");
    }
    for (const file of files) {
      saved.push(await saveFile({ file, group_id }));
      setFiles((all) => all.filter((f) => f !== file)); // after a failure, only the rest is sent again
    }
    return saved;
  });
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    add.mutate(undefined, {
      onSuccess: (saved) => {
        const [first] = saved;
        const key = saved.length === 1 && first && first.outcome !== "created" ? first.outcome : "added";
        onSaved(t(`saved_${key}`, { count: saved.length }));
        onClose();
      },
    });
  };
  return (
    <Dialog title={t("add")} onClose={onClose}>
      <form className="flex flex-col items-start gap-4" onSubmit={submit}>
        <Field
          label={t("link")}
          name="url"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
          required={false}
          autoFocus
          inputMode="url"
          autoComplete="off"
          placeholder="https://"
        />
        <div className="flex w-full flex-col gap-1">
          <label htmlFor="files" className="font-medium">
            {t("orFiles")}
          </label>
          <input
            id="files"
            type="file"
            multiple
            accept={`${IMAGE_TYPES},${VIDEO_TYPES}`}
            aria-describedby="files-hint"
            className={`${field} py-1.5 file:mr-3 file:min-h-8 file:rounded file:border-0 file:bg-select file:px-3 file:font-medium file:text-select-ink`}
            onChange={(e) => setFiles([...(e.target.files ?? [])])}
          />
          <p id="files-hint" className="text-sm text-muted">
            {t("filesHint")}
          </p>
        </div>
        <GroupChoice value={into} onChange={setInto} />
        {add.isError && <Problem error={add.error} />}
        <button className={primary} disabled={add.isPending || (!url.trim() && !files.length)}>
          {add.isPending ? t("saving") : t("add")}
        </button>
      </form>
    </Dialog>
  );
}

const fileName = (item: Item, name: string) => `${name}.${mediaOf(item)?.mime.split("/")[1]}`;

/** Everything about one item: title, note, group. */
export function EditDialog({ item, onClose, onDelete }: { item: Item; onClose: () => void; onDelete: (item: Item) => void }) {
  const { t, i18n } = useTranslation();
  const [group, setGroup] = useState(item.group_id ?? "");
  const save = useChange(editItem);
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const text = (name: string) => String(data.get(name)).trim() || null;
    save.mutate({ id: item.id, title: text("title"), note: text("note"), group_id: group || null }, { onSuccess: onClose });
  };
  const media = mediaOf(item);
  const size = new Intl.NumberFormat(i18n.language, { maximumFractionDigits: 1 });
  return (
    <Dialog title={t("edit")} onClose={onClose}>
      <form className="flex flex-col items-start gap-4" onSubmit={submit}>
        <p className="text-sm text-muted">
          {t("savedOn", { date: new Intl.DateTimeFormat(i18n.language, { dateStyle: "long", timeStyle: "short" }).format(new Date(item.created_at)) })}
          {media && ` · ${media.width} × ${media.height} · ${size.format(media.size / 1048576)} ${t("megabytes")}`}
        </p>
        {item.url ? (
          <a href={item.url} target="_blank" rel="noopener noreferrer" className={`-mx-2 max-w-full text-sm ${link}`}>
            <ExternalLink aria-hidden size={16} className="shrink-0" />
            <span className="line-clamp-2 wrap-anywhere">{item.url}</span>
            <span className="sr-only"> {t("newTab")}</span>
          </a>
        ) : (
          <a href={fileUrl(item)} download={fileName(item, nameOf(item) ?? t(item.video ? "video" : "image"))} className={`-mx-2 ${link}`}>
            <Download aria-hidden size={16} />
            {t(item.video ? "downloadVideo" : "download")}
          </a>
        )}
        <Field label={t("title")} name="title" defaultValue={item.title ?? ""} maxLength={500} required={false} placeholder={nameOf(item) ?? ""} />
        <div className="flex w-full flex-col gap-1">
          <label htmlFor="note" className="font-medium">
            {t("note")}
          </label>
          <textarea id="note" name="note" rows={4} maxLength={10000} defaultValue={item.note ?? ""} className={`${field} py-2`} />
        </div>
        <GroupChoice value={group} onChange={setGroup} />
        {save.isError && <Problem error={save.error} />}
        <div className="flex w-full flex-wrap gap-3">
          <button className={primary} disabled={save.isPending}>
            {t("save")}
          </button>
          <button type="button" className={`ml-auto text-danger ${quiet}`} onClick={() => onDelete(item)}>
            <Trash2 aria-hidden size={18} />
            {t("delete")}
          </button>
        </div>
      </form>
    </Dialog>
  );
}

/** Moves the selection to a group, which can be created on the way. */
export function MoveDialog({ count, onClose, onMove }: { count: number; onClose: () => void; onMove: (group: string | null, name: string) => void }) {
  const { t } = useTranslation();
  const groups = useGroups();
  const create = useChange(addGroup);
  const submit = (e: SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    const name = String(new FormData(e.currentTarget).get("name")).trim();
    if (name) create.mutate(name, { onSuccess: (g) => onMove(g.id, g.name) });
  };
  const choice = `${secondary} w-full justify-start`;
  return (
    <Dialog title={t("moveCount", { count })} onClose={onClose}>
      <ul className="flex flex-col gap-2">
        <li>
          <button type="button" className={choice} onClick={() => onMove(null, t("inbox"))}>
            {t("inbox")}
          </button>
        </li>
        {groups.data?.groups.map((g) => (
          <li key={g.id}>
            <button type="button" className={choice} onClick={() => onMove(g.id, g.name)}>
              {g.name}
            </button>
          </li>
        ))}
      </ul>
      <form className="flex flex-col gap-3 border-t border-line pt-4" onSubmit={submit}>
        <Field label={t("newGroup")} name="name" maxLength={60} autoComplete="off" onChange={() => create.reset()} />
        {create.isError && <Problem error={create.error} />}
        <button className={`self-start ${primary}`} disabled={create.isPending}>
          {t("createAndMove")}
        </button>
      </form>
    </Dialog>
  );
}

const tool = `${quiet} text-white focus-visible:outline-white`;

interface FullScreenProps {
  item: Item;
  name: string;
  tools?: ReactNode;
  onKey?: (key: string) => void;
  onClose: () => void;
  children: ReactNode;
}

/** The whole screen, in black: the name and the tools, then the image or the video. */
function FullScreen({ item, name, tools, onKey, onClose, children }: FullScreenProps) {
  const { t } = useTranslation();
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      aria-label={name}
      onClose={onClose}
      onKeyDown={(e) => onKey?.(e.key)}
      className="size-full max-h-none max-w-none overflow-hidden bg-black text-white"
    >
      <div className="flex h-full flex-col">
        <div className="flex items-center gap-1 px-2 py-1">
          <p className="mr-auto truncate px-2">{name}</p>
          {tools}
          <a href={fileUrl(item)} download={fileName(item, name)} className={tool} aria-label={t(item.video ? "downloadVideo" : "download")}>
            <Download aria-hidden size={20} />
          </a>
          <button type="button" className={tool} aria-label={t("close")} onClick={onClose}>
            <X aria-hidden size={22} />
          </button>
        </div>
        {children}
      </div>
    </dialog>
  );
}

const ZOOMS = [1, 1.5, 2, 3, 4, 6];

/** Click, wheel or buttons to zoom; scroll to move around. */
function ImageViewer({ item, onClose }: { item: Item; onClose: () => void }) {
  const { t } = useTranslation();
  const [level, setLevel] = useState(0);
  const zoom = (step: number) => setLevel((l) => Math.min(ZOOMS.length - 1, Math.max(0, l + step)));
  const scale = ZOOMS[level]!;
  const name = nameOf(item) ?? t("image");
  return (
    <FullScreen
      item={item}
      name={name}
      onClose={onClose}
      onKey={(key) => {
        if (key === "+") zoom(1);
        if (key === "-") zoom(-1);
      }}
      tools={
        <>
          <button type="button" className={tool} aria-label={t("zoomOut")} disabled={level === 0} onClick={() => zoom(-1)}>
            <Minus aria-hidden size={20} />
          </button>
          <button type="button" className={tool} aria-label={t("zoomIn")} disabled={level === ZOOMS.length - 1} onClick={() => zoom(1)}>
            <Plus aria-hidden size={20} />
          </button>
        </>
      }
    >
      <div className="grid min-h-0 grow overflow-auto" onWheel={(e) => e.ctrlKey || zoom(e.deltaY < 0 ? 1 : -1)}>
        <img
          src={fileUrl(item)}
          alt={name}
          className={`m-auto object-contain ${level ? "max-w-none cursor-zoom-out" : "cursor-zoom-in"}`}
          style={{ width: `${scale * 100}%`, height: `${scale * 100}%` }}
          onClick={() => setLevel(level ? 0 : 2)}
        />
      </div>
    </FullScreen>
  );
}

/** The browser's own player. Some browsers cannot read every video, such as the HEVC of recent phones. */
function VideoViewer({ item, onClose }: { item: Item; onClose: () => void }) {
  const { t } = useTranslation();
  const [failed, setFailed] = useState(false);
  const name = nameOf(item) ?? t("video");
  return (
    <FullScreen item={item} name={name} onClose={onClose}>
      {failed ? (
        <p role="alert" className="m-auto max-w-md p-6 text-center">
          {t("videoUnreadable")}
        </p>
      ) : (
        <video
          src={fileUrl(item)}
          poster={thumbnailUrl(item)}
          controls
          autoPlay
          playsInline
          aria-label={name}
          className="min-h-0 w-full grow bg-black object-contain"
          onError={() => setFailed(true)}
        />
      )}
    </FullScreen>
  );
}

/** An image or a video on the whole screen. */
export const Viewer = (props: { item: Item; onClose: () => void }) =>
  props.item.video ? <VideoViewer {...props} /> : <ImageViewer {...props} />;
