/** What the library pages ask of the server, and what they refresh afterwards. */
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ApiError, request, send } from "./api";

export interface Media {
  mime: string;
  size: number;
  width: number;
  height: number;
}

export interface Item {
  id: string;
  type: string;
  title: string | null;
  note: string | null;
  group_id: string | null;
  url: string | null;
  image: Media | null;
  video: (Media & { duration: number }) | null;
  thumbnail: boolean;
  created_at: string;
  deleted_at: string | null;
}

export interface Group {
  id: string;
  name: string;
  count: number;
}

export interface Groups {
  groups: Group[];
  all: number;
  inbox: number;
  trash: number;
}

export interface Saved {
  outcome: "created" | "exists" | "restored";
  item: Item;
}

export interface Filter {
  group?: string;
  type?: string;
  q?: string;
  trash?: boolean;
}

export const MAX_IMAGE_BYTES = 20 * 1024 * 1024;
export const IMAGE_TYPES = "image/jpeg,image/png,image/webp,image/gif,image/avif";

export const MAX_VIDEO_BYTES = 100 * 1024 * 1024;
export const VIDEO_TYPES = "video/mp4,video/quicktime,video/webm";

export const mediaOf = (item: Item): Media | null => item.image ?? item.video;
/** The image or the video itself. */
export const fileUrl = (item: Item) => `/webapi/v1/items/${item.id}/${item.video ? "video" : "image"}`;
export const thumbnailUrl = (item: Item) => `/webapi/v1/items/${item.id}/thumbnail`;

export const site = (item: Item) => (item.url ? new URL(item.url).hostname.replace(/^www\./, "") : null);

/** The title, or the address without its technical parts. */
export function nameOf(item: Item): string | null {
  if (item.title || !item.url) return item.title;
  const { pathname } = new URL(item.url);
  let path = pathname.replace(/\/$/, "");
  try {
    path = decodeURIComponent(path);
  } catch {
    // an address can contain anything: it is then shown as it is
  }
  return `${site(item)}${path}`;
}

export const useItems = (filter: Filter) =>
  useInfiniteQuery({
    queryKey: ["items", filter],
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams();
      for (const [name, value] of Object.entries(filter)) if (value) params.set(name, String(value));
      if (pageParam) params.set("cursor", pageParam);
      return request<{ items: Item[]; next: string | null }>(`/items?${params}`);
    },
    initialPageParam: "",
    getNextPageParam: (page) => page.next,
    placeholderData: (previous) => previous,
  });

export const useGroups = () => useQuery({ queryKey: ["groups"], queryFn: () => request<Groups>("/groups") });

/** A change, after which the lists and the counts are read again. */
export function useChange<In, Out>(change: (input: In) => Promise<Out>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: change,
    onSettled: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: ["items"] }),
        client.invalidateQueries({ queryKey: ["groups"] }),
      ]),
  });
}

export const saveLink = (link: { url: string; group_id: string | null }) =>
  send<Saved>("PUT", `/items/${crypto.randomUUID()}`, link);

/** An image or a video. */
export async function saveFile({ file, group_id }: { file: File; group_id: string | null }): Promise<Saved> {
  const video = file.type.startsWith("video/");
  if (file.size > (video ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES)) throw new ApiError(413, video ? "VIDEO_TOO_BIG" : "IMAGE_TOO_BIG");
  const path = `/items/${crypto.randomUUID()}/${video ? "video" : "image"}`;
  const saved = await request<Saved>(path, { method: "PUT", body: file });
  if (group_id) await editItem({ id: saved.item.id, group_id });
  return saved;
}

export const editItem = ({ id, ...change }: { id: string } & Partial<Pick<Item, "title" | "note" | "group_id">>) =>
  send<Item>("PATCH", `/items/${id}`, change);

type Batch = { ids: string[] } & ({ action: "delete" | "restore" } | { action: "move"; group_id: string | null });

export async function changeItems({ ids, ...change }: Batch) {
  // the server accepts 500 at a time
  for (let i = 0; i < ids.length; i += 500) {
    await send<void>("POST", "/items/batch", { ...change, ids: ids.slice(i, i + 500) });
  }
}

export const emptyTrash = () => request<void>("/trash", { method: "DELETE" });
export const addGroup = (name: string) => send<Group>("POST", "/groups", { name });
export const renameGroup = ({ id, name }: { id: string; name: string }) => send<Group>("PATCH", `/groups/${id}`, { name });
export const removeGroup = (id: string) => request<void>(`/groups/${id}`, { method: "DELETE" });
export const orderGroups = (ids: string[]) => send<void>("PUT", "/groups/order", { ids });
