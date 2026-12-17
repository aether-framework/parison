/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The shell's file picker, which a module opens with `pickAsset`: the person's visible files in their folders, with
 * previews, a search across the project, and an upload into the folder it shows.
 *
 * @packageDocumentation
 */

import type { AssetRef, PickAssetOptions } from "@parison/module-sdk/host";
import { Button, cn, Dialog, ErrorMessage, Input, soundLength } from "@parison/ui";
import { ChevronRight, File as FileIcon, Folder as FolderClosed, Music, Search, Upload } from "lucide-react";
import { useId, useMemo, useRef, useState, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { filePreview, filesKey, getFiles, isImage, isSound, type ProjectFile } from "@/api/files";
import { folderKeys, getFolders, type Folder } from "@/api/folders";
import { useResource } from "@/data/resource";
import { fileSize, folderChain, locationOf } from "@/editor/explorer/folderTree";
import { startUpload } from "@/files/fileTasks";
import { UploadStatus } from "@/files/UploadStatus";

/** A side no larger than this is pixel art, drawn with sharp pixels in a tile. */
const PIXEL_ART_SIDE = 128;

/** What the picker says and offers to upload for each kind of file a module asks for. */
const WORDS = {
  image: { title: "files.picker.titleImage", description: "files.picker.descriptionImage", accept: ["image/png", "image/jpeg", "image/gif", "image/webp"] },
  // Systems disagree on the types of Ogg files, so the endings stand beside them.
  sound: { title: "files.picker.titleSound", description: "files.picker.descriptionSound", accept: ["audio/wav", "audio/ogg", "audio/mpeg", ".wav", ".ogg", ".oga", ".opus", ".mp3"] },
  any: { title: "files.picker.titleFile", description: "files.picker.descriptionFile", accept: undefined },
} as const;

/** One entry of the picker: a folder to open or a file to choose. */
type PickerEntry =
  | {
      /** A folder. */
      readonly kind: "folder";
      /** The folder. */
      readonly folder: Folder;
    }
  | {
      /** A file. */
      readonly kind: "file";
      /** The file. */
      readonly file: ProjectFile;
      /** Why it cannot be chosen, or `null` when it can. */
      readonly refused: string | null;
    };

/**
 * Tells why a file cannot be picked under the options, or `null` when it can.
 *
 * @param file - the file
 * @param options - what the module accepts
 * @returns the reason's message key, or `null`
 */
export function pickRefusal(
  file: Pick<ProjectFile, "width" | "durationMs" | "mediaType" | "name">,
  options: Pick<PickAssetOptions, "kind" | "mediaTypes">,
): "files.picker.svg" | "files.picker.notImage" | "files.picker.notSound" | "files.picker.wrongType" | null {
  if ((options.kind ?? "image") === "image" && !isImage(file)) {
    // An SVG is an image to the person, but Parison offers it as a download only, so this field cannot show it.
    return file.name.toLowerCase().endsWith(".svg") ? "files.picker.svg" : "files.picker.notImage";
  }
  if (options.kind === "sound" && !isSound(file)) {
    return "files.picker.notSound";
  }
  if (options.mediaTypes !== undefined && !options.mediaTypes.includes(file.mediaType)) {
    return "files.picker.wrongType";
  }
  return null;
}

/** The properties of {@link AssetPicker}. */
export interface AssetPickerProps {
  /** The project. */
  readonly projectId: string;
  /** What the module asked for. */
  readonly options: PickAssetOptions;
  /** The name of the module that asks, as people read it. */
  readonly moduleName: string;
  /**
   * Called with the picked file, or `null` when the person canceled.
   *
   * @param picked - the file, unpinned
   */
  readonly onDone: (picked: AssetRef | null) => void;
}

/**
 * Lets the person choose a file of the project.
 *
 * @remarks
 * The picker shows one folder at a time, its subfolders first, then its files as tiles with their previews; a search
 * looks through every folder the person sees and names each file's place. Files the module does not accept stay
 * visible, dimmed, with the reason, so nothing seems to be missing. The tiles form a list box: the arrow keys move
 * through it, Enter opens a folder or chooses a file, and a double click does the same. With `upload` and a folder the
 * person may change, "Upload…" adds files to the folder shown and selects the first that can be chosen.
 *
 * @param props - the project, the module's options and what to do with the answer
 * @returns the dialog
 */
export function AssetPicker({ projectId, options, moduleName, onDone }: AssetPickerProps): ReactElement {
  const { t, i18n } = useTranslation();
  const files = useResource<ProjectFile[]>(filesKey(projectId), () => getFiles(projectId));
  const tree = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const folders = useMemo(() => tree.data?.folders ?? [], [tree.data]);
  const current = options.current === undefined || options.current === null ? undefined : files.data?.find((file) => file.id === options.current?.asset);
  const [folder, setShownFolder] = useState<string | null>(() => options.folder ?? current?.folder ?? null);
  const [query, setShownQuery] = useState("");
  const [selected, setSelected] = useState<string | null>(options.current?.asset ?? null);
  const [active, setActive] = useState(0);
  const uploadPicker = useRef<HTMLInputElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const listId = useId();
  const kind = options.kind ?? "image";
  // The element that had the focus when the module asked, which takes it back when the picker closes.
  const [opener] = useState(() => (typeof document === "undefined" ? null : (document.activeElement as HTMLElement | null)));

  const entries = useMemo<PickerEntry[]>(() => {
    const all = files.data ?? [];
    const term = query.trim().toLocaleLowerCase(i18n.language);
    const ofFile = (file: ProjectFile): PickerEntry => {
      const refusal = pickRefusal(file, options);
      return { kind: "file", file, refused: refusal === null ? null : t(refusal) };
    };
    const byName = (left: { readonly name: string }, right: { readonly name: string }): number => left.name.localeCompare(right.name, i18n.language, { numeric: true });
    if (term !== "") {
      return all.filter((file) => file.name.toLocaleLowerCase(i18n.language).includes(term)).sort(byName).map(ofFile);
    }
    const subfolders = folders.filter((candidate) => candidate.parent === folder).sort(byName);
    return [...subfolders.map((entry): PickerEntry => ({ kind: "folder", folder: entry })), ...all.filter((file) => file.folder === folder).sort(byName).map(ofFile)];
  }, [files.data, folders, folder, query, options, t, i18n.language]);

  /**
   * Opens a folder, with the keyboard on its first entry.
   *
   * @param next - the folder, `null` for the top
   */
  const setFolder = (next: string | null): void => {
    setShownFolder(next);
    setActive(0);
  };
  /**
   * Searches, with the keyboard on the first result.
   *
   * @param next - the search
   */
  const setQuery = (next: string): void => {
    setShownQuery(next);
    setActive(0);
  };
  const picked = files.data?.find((file) => file.id === selected);
  const pickable = picked !== undefined && pickRefusal(picked, options) === null;
  const canUpload = options.upload !== false && (folder === null ? tree.data?.canChange === true : folders.find((candidate) => candidate.id === folder)?.canChange === true);
  const chain = folderChain(folder, folders);

  /**
   * Opens a folder or chooses a file.
   *
   * @param entry - the entry
   */
  const activate = (entry: PickerEntry): void => {
    if (entry.kind === "folder") {
      setFolder(entry.folder.id);
      setQuery("");
      return;
    }
    if (entry.refused === null) {
      onDone({ asset: entry.file.id });
    }
  };

  const onListKey = (event: KeyboardEvent<HTMLDivElement>): void => {
    const tiles = [...(listRef.current?.querySelectorAll<HTMLElement>("[role=option]") ?? [])];
    const top = tiles[0]?.offsetTop;
    const columns = Math.max(1, tiles.filter((tile) => tile.offsetTop === top).length);
    const move = (to: number): void => {
      const next = Math.max(0, Math.min(entries.length - 1, to));
      setActive(next);
      const entry = entries[next];
      // Walking over a file that cannot be chosen keeps the choice the person made.
      if (entry?.kind === "file" && entry.refused === null) {
        setSelected(entry.file.id);
      }
      tiles[next]?.scrollIntoView({ block: "nearest" });
    };
    switch (event.key) {
      case "ArrowRight":
        move(active + 1);
        break;
      case "ArrowLeft":
        move(active - 1);
        break;
      case "ArrowDown":
        move(active + columns);
        break;
      case "ArrowUp":
        move(active - columns);
        break;
      case "Home":
        move(0);
        break;
      case "End":
        move(entries.length - 1);
        break;
      case "Enter": {
        const entry = entries[active];
        if (entry !== undefined) {
          activate(entry);
        }
        break;
      }
      case "Backspace":
        if (query === "" && chain.length > 0) {
          setFolder(chain[chain.length - 2]?.id ?? null);
          break;
        }
        return;
      default:
        return;
    }
    event.preventDefault();
  };

  /**
   * Uploads the picked files into the folder shown, then selects the first that can be chosen.
   *
   * @param chosen - the files
   */
  const upload = (chosen: readonly File[]): void => {
    if (chosen.length === 0) {
      return;
    }
    const where = chain.at(-1)?.name ?? t("files.upload.top");
    startUpload(projectId, chosen, folder, where).then(
      (added) => {
        const first = added.find((file) => pickRefusal(file, options) === null);
        if (first !== undefined) {
          setQuery("");
          setSelected(first.id);
        }
      },
      () => undefined,
    );
  };

  const title = options.title ?? t(WORDS[kind].title);
  const searching = query.trim() !== "";
  const activeEntry = entries[Math.min(active, entries.length - 1)];
  return (
    <Dialog
      open
      size="lg"
      returnFocus={() => (opener?.isConnected === true ? opener : null)}
      onOpenChange={(open) => (open ? null : onDone(null))}
      title={title}
      description={t(WORDS[kind].description, { module: moduleName })}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={() => onDone(null)}>
            {t("files.picker.cancel")}
          </Button>
          <Button type="button" disabled={!pickable} onClick={() => (picked === undefined ? undefined : onDone({ asset: picked.id }))}>
            {picked === undefined || !pickable ? t("files.picker.choose") : t("files.picker.chooseNamed", { name: picked.name })}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-3">
        <div className="flex items-center gap-2">
          <label className="relative min-w-0 flex-1">
            <span className="sr-only">{t("files.picker.search")}</span>
            <Search aria-hidden className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input type="search" value={query} onChange={(event) => setQuery(event.currentTarget.value)} placeholder={t("files.picker.searchPlaceholder")} className="ps-8" />
          </label>
          {canUpload ? (
            <Button type="button" variant="secondary" onClick={() => uploadPicker.current?.click()} className="max-sm:px-2.5">
              <Upload aria-hidden />
              <span className="max-sm:sr-only">{t("files.picker.upload")}</span>
            </Button>
          ) : null}
          <input
            ref={uploadPicker}
            type="file"
            multiple
            hidden
            tabIndex={-1}
            aria-hidden
            accept={(options.mediaTypes ?? WORDS[kind].accept)?.join(",")}
            onChange={(event) => {
              const chosen = [...(event.currentTarget.files ?? [])];
              event.currentTarget.value = "";
              upload(chosen);
            }}
          />
        </div>
        {query.trim() === "" ? (
          <nav aria-label={t("files.picker.where")} className="flex min-h-7 flex-wrap items-center gap-0.5 text-ui">
            {[null, ...chain].map((step, index) => {
              const last = index === chain.length;
              const label = step === null ? t("files.picker.top") : step.name;
              return (
                <span key={step?.id ?? "top"} className="flex items-center gap-0.5">
                  {index > 0 ? <ChevronRight aria-hidden className="size-3.5 text-muted-foreground" /> : null}
                  {last ? (
                    <span aria-current="location" className="px-1.5 font-medium">
                      {label}
                    </span>
                  ) : (
                    <button type="button" onClick={() => setFolder(step?.id ?? null)} className="h-7 rounded-[7px] px-1.5 text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
                      {label}
                    </button>
                  )}
                </span>
              );
            })}
          </nav>
        ) : (
          <p className="min-h-7 text-ui text-text-secondary" aria-live="polite">
            {/* At zero the empty box below says it once. */}
            {entries.length === 0 ? "" : t("files.picker.found", { count: entries.length, query: query.trim() })}
          </p>
        )}
        {files.status === "error" ? <ErrorMessage error={files.error} /> : null}
        {entries.length === 0 && files.data !== undefined ? (
          <p className="flex min-h-40 items-center justify-center rounded-[10px] border border-dashed border-border px-6 text-center text-ui text-text-secondary text-pretty">
            {query.trim() !== "" ? t("files.picker.noMatch", { query: query.trim() }) : canUpload ? t("files.picker.emptyUpload") : t("files.picker.empty")}
          </p>
        ) : (
          <div
            ref={listRef}
            id={listId}
            role="listbox"
            tabIndex={0}
            aria-label={t("files.picker.listLabel", { place: query.trim() === "" ? (chain.at(-1)?.name ?? t("files.picker.top")) : t("files.picker.results") })}
            aria-activedescendant={activeEntry === undefined ? undefined : `${listId}-${String(Math.min(active, entries.length - 1))}`}
            onKeyDown={onListKey}
            className={cn(
              "group/list grid max-h-[min(26rem,55dvh)] gap-2 overflow-y-auto rounded-[10px] p-1 outline-none",
              // Search results come from every folder: a list with the full name and place tells them apart.
              searching ? "grid-cols-1 gap-1" : "grid-cols-[repeat(auto-fill,minmax(7.5rem,1fr))]",
            )}
          >
            {entries.map((entry, index) => (
              <PickerTile
                key={entry.kind === "folder" ? `f:${entry.folder.id}` : entry.file.id}
                id={`${listId}-${String(index)}`}
                projectId={projectId}
                entry={entry}
                row={searching}
                active={index === Math.min(active, entries.length - 1)}
                selected={entry.kind === "file" && entry.file.id === selected}
                current={entry.kind === "file" && entry.file.id === options.current?.asset}
                location={query.trim() === "" || entry.kind === "folder" ? null : locationOf(entry.file.folder, folders) || t("files.picker.top")}
                language={i18n.language}
                onSelect={() => {
                  setActive(index);
                  if (entry.kind === "file" && entry.refused === null) {
                    setSelected(entry.file.id);
                  }
                }}
                onActivate={() => activate(entry)}
              />
            ))}
          </div>
        )}
        <UploadStatus projectId={projectId} />
      </div>
    </Dialog>
  );
}

/** The properties of {@link PickerTile}. */
interface PickerTileProps {
  /** The option's id, for the list box's active descendant. */
  readonly id: string;
  /** The project. */
  readonly projectId: string;
  /** The folder or file. */
  readonly entry: PickerEntry;
  /** Whether the keyboard is on it. */
  readonly active: boolean;
  /** Whether it is the chosen file. */
  readonly selected: boolean;
  /** Whether it is the file the reference shows now. */
  readonly current: boolean;
  /** Where the file is, in search results; `null` otherwise. */
  readonly location: string | null;
  /** Whether the tile is a row of search results, with a small preview, the full name and the full place. */
  readonly row: boolean;
  /** The interface language. */
  readonly language: string;
  /** Called on a click. */
  readonly onSelect: () => void;
  /** Called on a double click. */
  readonly onActivate: () => void;
}

/**
 * One tile of the picker: a folder, or a file with its preview, name and size.
 *
 * @param props - the entry, its state and what clicking does
 * @returns the tile
 */
function PickerTile({ id, projectId, entry, active, selected, current, location, row, language, onSelect, onActivate }: PickerTileProps): ReactElement {
  const { t } = useTranslation();
  const file = entry.kind === "file" ? entry.file : null;
  const refused = entry.kind === "file" ? entry.refused : null;
  const name = entry.kind === "folder" ? entry.folder.name : (file?.name ?? "");
  const facts =
    file === null
      ? t("files.picker.folder")
      : (refused ??
        (file.width !== null && file.height !== null
          ? t("files.picker.px", { width: file.width, height: file.height })
          : file.durationMs !== null
            ? `${soundLength(file.durationMs)} · ${fileSize(file.size, language)}`
            : fileSize(file.size, language)));
  const small = file !== null && file.width !== null && file.height !== null && Math.max(file.width, file.height) <= PIXEL_ART_SIDE;
  return (
    <div
      id={id}
      role="option"
      aria-selected={selected}
      aria-disabled={refused !== null ? true : undefined}
      onClick={onSelect}
      onDoubleClick={onActivate}
      className={cn(
        "group flex cursor-default gap-1.5 rounded-[9px] p-1.5 text-left select-none",
        row ? "flex-row items-center gap-3" : "flex-col",
        selected ? "bg-glass-selected" : "hover:bg-glass-hover",
        active && "group-focus-visible/list:ring-2 group-focus-visible/list:ring-ring",
        refused !== null && "opacity-55",
      )}
    >
      <span
        className={cn(
          "relative flex shrink-0 items-center justify-center overflow-hidden rounded-[7px] border border-border",
          row ? "size-10" : "aspect-square",
          entry.kind === "file" && "checkered",
        )}
      >
        {entry.kind === "folder" ? (
          <FolderClosed aria-hidden className={row ? "size-5 text-muted-foreground" : "size-8 text-muted-foreground"} />
        ) : file !== null && isImage(file) ? (
          <img
            src={filePreview(projectId, file, row ? 64 : 256)}
            alt=""
            loading="lazy"
            draggable={false}
            className="size-full object-contain"
            style={{ imageRendering: small ? "pixelated" : "auto" }}
          />
        ) : file !== null && isSound(file) ? (
          <Music aria-hidden className={row ? "size-5 text-muted-foreground" : "size-8 text-muted-foreground"} />
        ) : (
          <FileIcon aria-hidden className={row ? "size-5 text-muted-foreground" : "size-8 text-muted-foreground"} />
        )}
        {current && !row ? <span className="absolute top-1 left-1 rounded-[5px] bg-glass-solid px-1.5 text-caption font-medium">{t("files.picker.current")}</span> : null}
      </span>
      <span className="flex min-w-0 flex-1 flex-col">
        <span className={cn("text-ui font-medium", row ? "break-all" : "truncate")} title={name}>
          {name}
          {current && row ? <span className="ms-2 text-caption font-normal text-text-secondary">{t("files.picker.current")}</span> : null}
        </span>
        <span className={cn("text-caption", row ? "" : "truncate", file !== null && refused === null && "figures", refused !== null ? "text-text-secondary" : "text-muted-foreground")}>{facts}</span>
        {location === null ? null : <span className={cn("text-caption text-muted-foreground", row ? "" : "truncate")}>{location}</span>}
      </span>
    </div>
  );
}
