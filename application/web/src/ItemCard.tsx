import { Check, ImageOff, Pencil, Play } from "lucide-react";
import { memo, useState, type RefObject } from "react";
import { useTranslation } from "react-i18next";
import { mediaOf, nameOf, site, thumbnailUrl, type Item } from "./items";
import { focus } from "./ui";

/** Photo album: prints of three heights. Each height goes with the number of 4-pixel rows it takes. */
function shape(item: Item) {
  const media = mediaOf(item);
  const ratio = media ? media.width / media.height : 1.6;
  if (ratio > 1.2) return { card: "album:row-span-60", picture: "album:h-32" };
  if (ratio > 0.8) return { card: "album:row-span-72", picture: "album:h-44" };
  return { card: "album:row-span-86", picture: "album:h-58" };
}

function Picture({ item, className }: { item: Item; className: string }) {
  const [failed, setFailed] = useState(false);
  const box = `shrink-0 ${className}`;
  if (item.thumbnail && !failed)
    return (
      <img
        src={thumbnailUrl(item)}
        alt=""
        loading="lazy"
        decoding="async"
        className={`${box} object-cover`}
        onError={() => setFailed(true)}
      />
    );
  return (
    <span aria-hidden className={`${box} flex items-center justify-center bg-select/30 text-4xl font-semibold text-ink garden:text-2xl`}>
      {site(item)?.[0]?.toUpperCase() ?? <ImageOff size={28} />}
    </span>
  );
}

interface Props {
  item: Item;
  group: string;
  selected: boolean;
  /** something is selected: a click then selects instead of opening. A ref, so the whole list is not drawn again */
  selecting: RefObject<boolean>;
  onSelect: (item: Item, range: boolean) => void;
  onOpenFile: (item: Item) => void;
  /** not offered in the Trash */
  onEdit?: (item: Item) => void;
}

export const ItemCard = memo(function ItemCard({ item, group, selected, selecting, onSelect, onOpenFile, onEdit }: Props) {
  const { t, i18n } = useTranslation();
  const date = new Intl.DateTimeFormat(i18n.language, { dateStyle: "medium" }).format(new Date(item.created_at));
  const name = nameOf(item) ?? t(item.video ? "videoOf" : "imageOf", { date });
  const { card, picture } = shape(item);
  // the whole card opens the item
  const title = `line-clamp-2 text-left font-semibold wrap-anywhere after:absolute after:inset-0 after:rounded-card focus-visible:outline-none focus-visible:after:outline-3 focus-visible:after:-outline-offset-3 focus-visible:after:outline-ink`;
  return (
    <li
      className={`group relative overflow-hidden rounded-card bg-surface contain-intrinsic-size-[auto_14rem] [content-visibility:auto] ${card} ${
        selected ? "outline-3 -outline-offset-3 outline-brand" : ""
      } garden:flex garden:items-center garden:gap-4 garden:rounded-none garden:border-b garden:border-line garden:bg-transparent garden:p-2 garden:contain-intrinsic-size-[auto_5rem] garden:hover:bg-select/50 album:mb-4 album:p-2 album:shadow-md`}
    >
      <div className={`relative h-32 w-full shrink-0 garden:h-16 garden:w-24 ${picture}`}>
        <Picture item={item} className={`size-full garden:rounded-card ${selected ? "opacity-60" : ""}`} />
        {item.video && (
          <span aria-hidden className="absolute inset-0 m-auto flex size-10 items-center justify-center rounded-full bg-black/60 text-white">
            <Play size={20} fill="currentColor" />
          </span>
        )}
      </div>
      <div className="flex h-22 items-start gap-1 py-2 pl-3 garden:h-auto garden:min-w-0 garden:grow garden:items-center garden:p-0 album:h-20 album:pl-1">
        <div className="min-w-0 grow leading-snug">
          {item.url ? (
            <a
              href={item.url}
              target="_blank"
              rel="noopener noreferrer"
              className={title}
              onClick={(e) => {
                if (!selecting.current) return;
                e.preventDefault();
                onSelect(item, e.shiftKey);
              }}
            >
              {name}
              <span className="sr-only"> {t("newTab")}</span>
            </a>
          ) : (
            <button type="button" className={title} onClick={(e) => (selecting.current ? onSelect(item, e.shiftKey) : onOpenFile(item))}>
              {name}
            </button>
          )}
          <p className="truncate text-sm text-muted">
            {[site(item) ?? t(item.video ? "video" : "image"), group, date].filter(Boolean).join(" · ")}
          </p>
        </div>
        {onEdit && (
          <button
            type="button"
            className={`relative z-1 flex size-11 shrink-0 items-center justify-center rounded-control text-muted hover:text-ink ${focus}`}
            aria-label={t("editNamed", { name })}
            title={t("edit")}
            onClick={() => onEdit(item)}
          >
            <Pencil aria-hidden size={18} />
          </button>
        )}
      </div>
      <label
        className={`absolute top-0 left-0 z-1 flex size-11 cursor-pointer items-center justify-center transition-opacity has-focus-visible:opacity-100 pointer-coarse:opacity-100 garden:top-3 garden:left-2 ${
          selected ? "" : "opacity-0 group-hover:opacity-100 group-data-selecting/list:opacity-100"
        }`}
      >
        <input
          type="checkbox"
          className="peer absolute inset-0 opacity-0"
          checked={selected}
          aria-label={t("selectNamed", { name })}
          onChange={(e) => onSelect(item, (e.nativeEvent as MouseEvent).shiftKey)}
        />
        <span className="flex size-6 items-center justify-center rounded border-2 border-ink bg-surface text-transparent peer-checked:bg-brand peer-checked:text-brand-ink peer-focus-visible:outline-3 peer-focus-visible:outline-ink">
          <Check aria-hidden size={16} strokeWidth={3} />
        </span>
      </label>
    </li>
  );
});
