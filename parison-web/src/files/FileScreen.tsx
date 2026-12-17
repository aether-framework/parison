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
 * A file's tab: an image to look at closely, with its details, its revisions and where it is used; any other file to
 * download.
 *
 * @packageDocumentation
 */

import { absoluteTime, Button, ErrorMessage, Loading, PaneError, relativeTime, soundLength, SoundPlayer } from "@parison/ui";
import { Download, File as FileIcon, FileText, Image, Music, Pause, Play, Replace } from "lucide-react";
import { useEffect, useRef, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { useNavigate, useParams, useSearchParams } from "react-router";

import {
  downloadName,
  fileContent,
  filesKey,
  getFileRevisions,
  getFiles,
  getFileUses,
  isImage,
  isSound,
  revisionPreview,
  revisionsKey,
  type FileRevision,
  type FileUses,
  type ProjectFile,
} from "@/api/files";
import { folderKeys, getFolders } from "@/api/folders";
import { PaneNotFound } from "@/components/PaneNotFound";
import { useReducedMotion } from "@/components/illustration/motion";
import { invalidate, useResource } from "@/data/resource";
import { useEditorProject } from "@/editor/Editor";
import { getModules, keys } from "@/api/parison";
import { useNow } from "@/editor/hooks";
import { ModuleMark } from "@/editor/explorer/ModuleMark";
import { moduleLooks } from "@/lib/modules";
import { DocumentPresence, useHoldPresence } from "@/editor/presence";
import { fileSize, locationOf } from "@/editor/explorer/folderTree";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";
import { SECTION_PARAMETER } from "@/files/filePlaces";
import { replaceContent, restoreRevision } from "@/files/fileActions";
import { assetInfoOf } from "@/modules/bridge/assets";
import { ImageStage, type CompareMode, type StageImage } from "@/files/ImageStage";

/** The id of the revisions' heading, which `?show=revisions` brings into view. */
const REVISIONS_HEADING = "file-revisions";

/**
 * Shows the file the address names, or says that it does not exist for the person.
 *
 * @returns the screen
 */
export function FileScreen(): ReactElement {
  const project = useEditorProject();
  const { fileId = "" } = useParams();
  const { t } = useTranslation();
  const files = useResource<ProjectFile[]>(filesKey(project.id), () => getFiles(project.id));
  if (files.data === undefined) {
    return files.status === "error" ? <PaneError error={files.error} onRetry={() => invalidate(filesKey(project.id))} /> : <Loading pane />;
  }
  const file = files.data.find((candidate) => candidate.id === fileId);
  if (file === undefined) {
    // A missing and a hidden file read the same, so the tab never tells which.
    return <PaneNotFound message={t("files.view.notFound")} to={`/projects/${project.id}`} linkLabel={t("editor.toProject")} />;
  }
  // A new revision, by anyone, shows the file as it is now: the view starts afresh.
  return <FileView key={`${file.id}@${String(file.revision)}`} projectId={project.id} file={file} />;
}

/**
 * The tab of one file.
 *
 * @param props - the project and the file
 * @returns the view
 */
function FileView({ projectId, file }: { readonly projectId: string; readonly file: ProjectFile }): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const [search] = useSearchParams();
  // Keyed by the current revision too, so a revision someone else added is read afresh.
  const revisions = useResource<FileRevision[]>(`${revisionsKey(projectId, file.id)}?at=${String(file.revision)}`, () => getFileRevisions(projectId, file.id));
  const folders = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const [shown, setShown] = useState<number | null>(null);
  const [comparing, setComparing] = useState<number | null>(null);
  const [mode, setMode] = useState<CompareMode>("side");
  const [busy, setBusy] = useState(false);
  const replacePicker = useRef<HTMLInputElement>(null);
  const reduced = useReducedMotion();
  useHoldPresence(projectId, file.id);
  const [playing, setPlaying] = useState<boolean | null>(null);

  useEffect(() => {
    if (search.get(SECTION_PARAMETER) === "revisions") {
      document.getElementById(REVISIONS_HEADING)?.scrollIntoView({ block: "start" });
    }
  }, [search]);

  const image = isImage(file);
  const sound = isSound(file);
  const location = folders.data === undefined ? "" : locationOf(file.folder, folders.data.folders);
  const now = useNow();
  const changed = t("files.view.changed", { time: relativeTime(file.updatedAt, i18n.language, now) });
  const viewed = shown ?? file.revision;
  const viewedRevision = revisions.data?.find((revision) => revision.number === viewed);
  const animated = (viewedRevision?.frames ?? file.frames ?? 1) > 1;
  const still = animated && !(playing ?? !reduced);

  /**
   * Turns a revision into what the stage shows.
   *
   * @param revision - the revision
   * @returns the stage's image
   */
  const stageImage = (revision: Pick<FileRevision, "number" | "width" | "height">): StageImage => ({
    src: still ? revisionPreview(projectId, file.id, revision.number, 256) : fileContent(projectId, file, revision.number),
    label: revision.number === file.revision ? t("files.view.currentRevision", { number: revision.number }) : t("files.view.revision", { number: revision.number }),
    width: revision.width ?? 1,
    height: revision.height ?? 1,
  });

  /**
   * Makes the file current again at a revision.
   *
   * @param number - the revision to restore
   */
  const restore = async (number: number): Promise<void> => {
    setBusy(true);
    try {
      await restoreRevision(projectId, file, number);
    } finally {
      setBusy(false);
    }
  };

  /**
   * Sends the content picked to replace the file.
   *
   * @param picked - the content, or none when the person canceled
   */
  const replacePicked = async (picked: File | undefined): Promise<void> => {
    if (picked === undefined) {
      return;
    }
    setBusy(true);
    try {
      await replaceContent(projectId, file, picked);
    } finally {
      setBusy(false);
    }
  };

  const compared = comparing === null ? undefined : revisions.data?.find((revision) => revision.number === comparing);
  // Until the revisions are read, the current one is known from the file itself.
  const base = viewedRevision ?? (viewed === file.revision ? { number: file.revision, width: file.width, height: file.height } : undefined);
  let stageImages: readonly [StageImage] | readonly [StageImage, StageImage] | null = null;
  if (image && base !== undefined && base.width !== null) {
    stageImages =
      compared === undefined || compared.width === null
        ? [stageImage(base)]
        : compared.number < base.number
          ? [stageImage(compared), stageImage(base)]
          : [stageImage(base), stageImage(compared)];
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <header className="flex flex-wrap items-center gap-x-6 gap-y-1 border-b border-border/70 px-4 py-1.5">
        <div className="flex min-w-0 flex-1 basis-48 items-center gap-2.5">
          <span aria-hidden className="flex size-5 shrink-0 items-center justify-center rounded-[6px] bg-muted text-muted-foreground">
            {image ? <Image className="size-3.5" /> : sound ? <Music className="size-3.5" /> : <FileIcon className="size-3.5" />}
          </span>
          <div className="flex min-w-0 flex-col">
            <h1 className="sr-only">{file.name}</h1>
            <p className="flex min-w-0 items-center gap-1.5 text-ui text-text-secondary">
              <span className="shrink-0">{kindName(file, t)}</span>
              <span aria-hidden>·</span>
              <time dateTime={file.updatedAt} title={absoluteTime(file.updatedAt, i18n.language)} className="truncate">
                {changed}
              </time>
            </p>
          </div>
        </div>
        <DocumentPresence projectId={projectId} documentId={file.id} />
        <div className="flex shrink-0 items-center gap-1.5">
          {animated && image ? (
            <Button variant="tertiary" size="sm" onClick={() => setPlaying(still)}>
              {still ? <Play aria-hidden /> : <Pause aria-hidden />}
              {still ? t("files.view.play") : t("files.view.pause")}
            </Button>
          ) : null}
          {file.canChange ? (
            <Button variant="tertiary" size="sm" disabled={busy} onClick={() => replacePicker.current?.click()}>
              <Replace aria-hidden />
              {t("files.view.replace")}
            </Button>
          ) : null}
          {image || sound ? (
            <Button variant="secondary" size="sm" asChild>
              <a href={fileContent(projectId, file)} download={downloadName(file.name, file.mediaType)}>
                <Download aria-hidden />
                {t("folders.file.download")}
              </a>
            </Button>
          ) : null}
          <input
            ref={replacePicker}
            type="file"
            hidden
            tabIndex={-1}
            aria-hidden
            onChange={(event) => {
              const picked = event.currentTarget.files?.[0];
              event.currentTarget.value = "";
              void replacePicked(picked);
            }}
          />
        </div>
      </header>
      <div className="flex min-h-0 flex-1 flex-col lg:flex-row">
        <section aria-label={t(sound ? "files.view.stageSound" : "files.view.stageRegion")} className="flex min-h-72 min-w-0 flex-1 flex-col">
          {(image || sound) && (shown !== null || compared !== undefined) ? (
            <div className="flex min-h-9 shrink-0 flex-wrap items-center gap-2 border-b border-border/70 px-3 py-1 text-ui">
              {compared === undefined ? (
                <p className="me-auto text-text-secondary">{t("files.view.showing", { number: viewed, count: file.revisions })}</p>
              ) : (
                <div role="group" aria-label={t("files.view.compareHow")} className="me-auto flex gap-1">
                  {(["side", "swipe"] as const).map((option) => (
                    <button
                      key={option}
                      type="button"
                      aria-pressed={mode === option}
                      onClick={() => setMode(option)}
                      className="h-7 rounded-[7px] px-2.5 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-pressed:bg-glass-selected aria-pressed:font-medium aria-pressed:text-foreground"
                    >
                      {t(option === "side" ? "files.view.sideBySide" : "files.view.swipeMode")}
                    </button>
                  ))}
                </div>
              )}
              <Button
                variant="tertiary"
                size="sm"
                onClick={() => {
                  setShown(null);
                  setComparing(null);
                }}
              >
                {compared === undefined ? t("files.view.backToCurrent") : t("files.view.endCompare")}
              </Button>
            </div>
          ) : null}
          {image ? (
            stageImages === null ? (
              <Loading pane />
            ) : (
              <ImageStage images={stageImages} compare={mode} name={file.name} />
            )
          ) : sound ? (
            <SoundStage projectId={projectId} file={file} number={viewed} durationMs={viewed === file.revision ? file.durationMs : (viewedRevision?.durationMs ?? null)} location={location} />
          ) : (
            <OtherFile projectId={projectId} file={file} />
          )}
        </section>
        <aside aria-label={t("files.view.aside")} className="flex w-full shrink-0 flex-col gap-6 overflow-y-auto border-t border-border/70 px-4 py-4 lg:w-80 lg:border-t-0 lg:border-l">
          <Details file={file} location={location} />
          <UsedIn projectId={projectId} file={file} onOpen={(id) => void navigate(`/projects/${projectId}/documents/${id}`)} />
          <section aria-labelledby={REVISIONS_HEADING} className="flex flex-col gap-2">
            <h2 id={REVISIONS_HEADING} className="text-heading">
              {t("folders.file.revisions", { count: file.revisions })}
            </h2>
            {revisions.data === undefined ? (
              revisions.status === "error" ? <ErrorMessage error={revisions.error} /> : <p className="text-ui text-text-secondary">{t("files.view.loadingRevisions")}</p>
            ) : (
              <RevisionList
                projectId={projectId}
                file={file}
                revisions={revisions.data}
                viewed={viewed}
                comparing={comparing}
                busy={busy}
                onShow={(number) => {
                  setComparing(null);
                  setShown(number === file.revision ? null : number);
                }}
                onCompare={(number) => {
                  setShown(null);
                  setComparing(number);
                }}
                onRestore={(number) => void restore(number)}
              />
            )}
          </section>
        </aside>
      </div>
    </div>
  );
}

/**
 * A sound to listen to: the revision shown, with its player.
 *
 * @param props - the project, the file, the revision shown with its length, and where the file is
 * @returns the panel
 */
function SoundStage({
  projectId,
  file,
  number,
  durationMs,
  location,
}: {
  readonly projectId: string;
  readonly file: ProjectFile;
  readonly number: number;
  readonly durationMs: number | null;
  readonly location: string;
}): ReactElement {
  const { t } = useTranslation();
  const revision = t(number === file.revision ? "files.view.currentRevision" : "files.view.revision", { number });
  return (
    <div className="flex flex-1 items-start justify-center p-6 sm:pt-16">
      <div className="flex w-full max-w-xl flex-col gap-3">
        <Music aria-hidden className="size-8 text-muted-foreground" />
        <div className="flex flex-col gap-0.5">
          <h2 className="text-title text-pretty break-all">{file.name}</h2>
          <p className="text-ui text-text-secondary">{revision}</p>
        </div>
        {durationMs === null ? (
          <p className="text-ui text-text-secondary text-pretty">{t("files.view.notPlayable")}</p>
        ) : (
          <SoundPlayer
            sound={{
              state: "ready",
              value: { url: fileContent(projectId, file, number), durationMs, revision: number, asset: { ...assetInfoOf(file, undefined), location } },
            }}
          />
        )}
      </div>
    </div>
  );
}

/**
 * A file that is no image Parison shows: what it is, and its download.
 *
 * @param props - the project and the file
 * @returns the panel
 */
function OtherFile({ projectId, file }: { readonly projectId: string; readonly file: ProjectFile }): ReactElement {
  const { t } = useTranslation();
  const svg = file.name.toLowerCase().endsWith(".svg");
  return (
    <div className="flex flex-1 items-start justify-center p-6 sm:pt-16">
      <div className="flex max-w-md flex-col items-start gap-3">
        <FileText aria-hidden className="size-8 text-muted-foreground" />
        <h2 className="text-title text-pretty break-all">{file.name}</h2>
        <p className="text-ui text-text-secondary text-pretty">{svg ? t("files.view.svgText") : t("files.view.otherText")}</p>
        <Button asChild>
          <a href={fileContent(projectId, file)} download={downloadName(file.name, file.mediaType)}>
            <Download aria-hidden />
            {t("folders.file.download")}
          </a>
        </Button>
      </div>
    </div>
  );
}

/**
 * The facts about a file, as a list of terms.
 *
 * @param props - the file and where it is
 * @returns the details
 */
function Details({ file, location }: { readonly file: ProjectFile; readonly location: string }): ReactElement {
  const { t, i18n } = useTranslation();
  const rows: [string, string, boolean][] = [];
  rows.push([t("files.view.kind"), kindName(file, t), false]);
  rows.push([t("files.view.where"), location === "" ? t("folders.uses.top") : location, false]);
  if (file.width !== null && file.height !== null) {
    rows.push([t("files.view.pixels"), t("folders.sizeChange.pixels", { width: file.width, height: file.height }), true]);
  }
  if (file.frames !== null && file.frames > 1) {
    rows.push([t("files.view.frames"), new Intl.NumberFormat(i18n.language).format(file.frames), true]);
  }
  if (file.durationMs !== null) {
    rows.push([t("files.view.length"), soundLength(file.durationMs), true]);
  }
  rows.push([t("files.view.size"), fileSize(file.size, i18n.language), true]);
  return (
    <section aria-labelledby="file-details" className="flex flex-col gap-2">
      <h2 id="file-details" className="text-heading">
        {t("files.view.details")}
      </h2>
      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-ui">
        {rows.map(([term, value, figures]) => (
          <div key={term} className="contents">
            <dt className="text-text-secondary">{term}</dt>
            <dd className={figures ? "figures min-w-0 break-words" : "min-w-0 break-words"}>{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

/**
 * Names what kind of file it is for people, without the media type's machine name.
 *
 * @param file - the file
 * @param t - the translation function
 * @returns the name, such as "PNG image"
 */
function kindName(file: Pick<ProjectFile, "mediaType" | "name">, t: TFunction): string {
  switch (file.mediaType) {
    case "image/png":
      return t("files.view.kinds.png");
    case "image/jpeg":
      return t("files.view.kinds.jpeg");
    case "image/gif":
      return t("files.view.kinds.gif");
    case "image/webp":
      return t("files.view.kinds.webp");
    case "audio/wav":
      return t("files.view.kinds.wav");
    case "audio/ogg":
      return t("files.view.kinds.ogg");
    case "audio/mpeg":
      return t("files.view.kinds.mp3");
    default: {
      const dot = file.name.lastIndexOf(".");
      const extension = dot > 0 ? file.name.slice(dot + 1).toLowerCase() : "";
      if (extension === "svg") {
        return t("files.view.kinds.svg");
      }
      // A name, not a shouted extension: "Aseprite file".
      return extension === "" ? t("files.view.kinds.other") : t("files.view.kinds.extension", { extension: extension.charAt(0).toUpperCase() + extension.slice(1) });
    }
  }
}

/**
 * Where a file is used: the documents the person sees, opening on a click.
 *
 * @param props - the project, the file and what opening a document does
 * @returns the section
 */
function UsedIn({ projectId, file, onOpen }: { readonly projectId: string; readonly file: ProjectFile; readonly onOpen: (documentId: string) => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const titleOf = useDocumentTitles();
  const modules = useResource(keys.modules, getModules);
  const look = moduleLooks(modules.data, i18n.language);
  const key = `${file.id}@${String(file.revision)}:${String(file.usedBy.length)}`;
  const [answer, setAnswer] = useState<{ readonly key: string; readonly uses: FileUses | null; readonly failure: unknown } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    getFileUses(projectId, file.id, controller.signal).then(
      (found) => setAnswer({ key, uses: found, failure: null }),
      (reason: unknown) => {
        if (!controller.signal.aborted) {
          setAnswer({ key, uses: null, failure: reason });
        }
      },
    );
    return () => controller.abort();
  }, [projectId, file.id, key]);
  // An answer for an earlier revision or list of users counts as none: the uses are on their way again.
  const uses = answer?.key === key ? answer.uses : null;
  const failure = answer?.key === key ? answer.failure : null;
  const sentence =
    uses === null
      ? failure === null
        ? t("folders.uses.loading")
        : null
      : !uses.inUse
        ? t("folders.uses.none")
        : uses.documents.length === 0
          ? t(uses.inTrash ? "folders.uses.trashOnly" : "folders.uses.hiddenOnly")
          : null;
  return (
    <section aria-labelledby="file-uses" className="flex flex-col gap-2">
      <h2 id="file-uses" className="text-heading">
        {t("files.view.usedIn")}
      </h2>
      {failure === null ? null : <ErrorMessage error={failure} />}
      {sentence === null ? null : <p className="text-ui text-text-secondary text-pretty">{sentence}</p>}
      {uses !== null && uses.documents.length > 0 ? (
        <ul className="-mx-2 flex flex-col gap-0.5" aria-label={t("folders.uses.listLabel", { name: file.name })}>
          {uses.documents.map((document) => (
            <li key={document.id}>
              <button
                type="button"
                onClick={() => onOpen(document.id)}
                className="flex min-h-9 w-full items-start gap-2 rounded-[8px] px-2 py-1.5 text-left text-ui outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
              >
                <ModuleMark icon={look(document.module).icon} color={look(document.module).color} className="mt-px" />
                <span className="flex min-w-0 flex-col">
                  <span className="truncate font-medium">{titleOf(document)}</span>
                  <span className="truncate text-caption text-muted-foreground">{document.location === "" ? t("folders.uses.top") : document.location}</span>
                </span>
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {uses !== null && uses.documents.length > 0 && uses.inTrash ? <p className="text-caption text-text-secondary">{t("folders.inUse.alsoTrash")}</p> : null}
    </section>
  );
}

/** What {@link RevisionList} shows and does. */
interface RevisionListProps {
  /** The project. */
  readonly projectId: string;
  /** The file. */
  readonly file: ProjectFile;
  /** Its revisions, newest first. */
  readonly revisions: readonly FileRevision[];
  /** The revision the stage shows. */
  readonly viewed: number;
  /** The revision compared with the current one, if any. */
  readonly comparing: number | null;
  /** Whether a change is under way. */
  readonly busy: boolean;
  /**
   * Shows a revision on the stage.
   *
   * @param number - the revision
   */
  readonly onShow: (number: number) => void;
  /**
   * Compares a revision with the current one.
   *
   * @param number - the revision
   */
  readonly onCompare: (number: number) => void;
  /**
   * Makes a revision current again.
   *
   * @param number - the revision
   */
  readonly onRestore: (number: number) => void;
}

/**
 * The revisions of a file, newest first: each with its preview, who added it and when, and the ways to show, compare
 * and restore it.
 *
 * @param props - the revisions and the actions
 * @returns the list
 */
function RevisionList({ projectId, file, revisions, viewed, comparing, busy, onShow, onCompare, onRestore }: RevisionListProps): ReactElement {
  const { t, i18n } = useTranslation();
  const now = useNow();
  return (
    <ol className="-mx-2 flex flex-col gap-1">
      {revisions.map((revision) => {
        const image = revision.width !== null && revision.height !== null;
        const sound = revision.durationMs !== null && isSound(file);
        const who = revision.createdBy?.displayName ?? t("files.view.someone");
        const when = relativeTime(revision.createdAt, i18n.language, now);
        const name = revision.current ? t("files.view.currentRevision", { number: revision.number }) : t("files.view.revision", { number: revision.number });
        const selected = viewed === revision.number && comparing === null;
        return (
          <li key={revision.number} className={selected ? "rounded-[8px] bg-glass-selected" : "rounded-[8px]"}>
            <div className="flex items-start gap-2.5 px-2 py-2">
              {image ? (
                <button
                  type="button"
                  onClick={() => onShow(revision.number)}
                  aria-current={selected ? "true" : undefined}
                  aria-label={t("files.view.show", { revision: name })}
                  className="checkered size-12 shrink-0 overflow-hidden rounded-[6px] border border-border outline-none focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <img
                    src={revisionPreview(projectId, file.id, revision.number, 64)}
                    alt=""
                    loading="lazy"
                    draggable={false}
                    className="size-full object-contain"
                    style={{ imageRendering: Math.max(revision.width ?? 0, revision.height ?? 0) <= 48 ? "pixelated" : "auto" }}
                  />
                </button>
              ) : sound ? (
                <button
                  type="button"
                  onClick={() => onShow(revision.number)}
                  aria-current={selected ? "true" : undefined}
                  aria-label={t("files.view.show", { revision: name })}
                  className="flex size-12 shrink-0 items-center justify-center rounded-[6px] border border-border text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <Music aria-hidden className="size-4" />
                </button>
              ) : (
                <span aria-hidden className="flex size-12 shrink-0 items-center justify-center rounded-[6px] border border-border text-muted-foreground">
                  <FileIcon className="size-4" />
                </span>
              )}
              <div className="flex min-w-0 flex-1 flex-col gap-0.5">
                <p className="flex flex-wrap items-baseline gap-x-1.5 text-ui">
                  <span className="font-medium">{name}</span>
                  {revision.sameAs === null ? null : <span className="text-caption text-text-secondary">{t("files.view.sameAs", { number: revision.sameAs })}</span>}
                </p>
                <p className="truncate text-caption text-text-secondary" title={absoluteTime(revision.createdAt, i18n.language)}>
                  {t("files.view.addedBy", { name: who, time: when })}
                </p>
                <p className="figures truncate text-caption text-muted-foreground">
                  {image ? `${t("files.picker.px", { width: revision.width, height: revision.height })} · ` : ""}
                  {revision.durationMs === null ? "" : `${soundLength(revision.durationMs)} · `}
                  {fileSize(revision.size, i18n.language)}
                </p>
                <p className="truncate text-caption text-muted-foreground" title={revision.originalName}>
                  {t("files.view.uploadedAs", { name: revision.originalName })}
                </p>
                <div className="mt-1 flex flex-wrap gap-x-1 gap-y-0.5">
                  {image && !revision.current ? (
                    <RowAction onClick={() => onCompare(revision.number)} pressed={comparing === revision.number} label={t("files.view.compareNamed", { number: revision.number })}>
                      {t("files.view.compare")}
                    </RowAction>
                  ) : null}
                  {file.canChange && !revision.current ? (
                    <RowAction onClick={() => onRestore(revision.number)} disabled={busy} label={t("files.view.restoreNamed", { number: revision.number })}>
                      {t("files.view.restore")}
                    </RowAction>
                  ) : null}
                  {!(image || sound) || !revision.current ? (
                    <a
                      href={fileContent(projectId, file, revision.number)}
                      download={downloadName(file.name, revision.mediaType)}
                      aria-label={t("files.view.downloadNamed", { number: revision.number })}
                      title={t("folders.file.download")}
                      className="inline-flex size-6 items-center justify-center rounded-[6px] text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      <Download aria-hidden className="size-3.5" />
                    </a>
                  ) : null}
                </div>
              </div>
            </div>
          </li>
        );
      })}
    </ol>
  );
}

/**
 * A small action under a revision.
 *
 * @param props - what it does, whether it is pressed or disabled, its full name for assistive technology, and its words
 * @returns the button
 */
function RowAction({
  onClick,
  pressed,
  disabled = false,
  label,
  children,
}: {
  readonly onClick: () => void;
  readonly pressed?: boolean;
  readonly disabled?: boolean;
  readonly label: string;
  readonly children: string;
}): ReactElement {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      aria-pressed={pressed}
      aria-label={label}
      className="inline-flex h-6 items-center rounded-[6px] px-1.5 text-caption font-medium text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50 aria-pressed:bg-glass-selected"
    >
      {children}
    </button>
  );
}
