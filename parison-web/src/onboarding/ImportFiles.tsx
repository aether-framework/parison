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
 * Bringing a team's existing files into a new project: choose a folder or a ZIP, see what Parison recognizes and
 * where everything lands, settle what needs a choice, and create the project.
 *
 * @packageDocumentation
 */

import { Button, Checkbox, Input, Label, Loading, Select, StateLabel, type SelectOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { FileArchive, Files, FileText, Folder, FolderOpen, OctagonX } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState, type DragEvent, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router";

import { AS_FOLDER, importFiles, KEEP, previewFiles, SKIP, type LayoutImported, type LayoutItem, type LayoutPreview } from "@/api/importFiles";
import { getModules, importProject, keys } from "@/api/parison";
import type { ImportResult, ModuleInfo } from "@/api/types";
import { pickLocalized } from "@/api/types";
import { MotionProvider } from "@/components/illustration/motion";
import { ImportNotes, PathLimitProblem } from "@/components/pathProblems";
import { WelcomeFrame } from "@/components/welcome";
import { invalidate, useResource } from "@/data/resource";
import { zipFolder } from "@/lib/zip";
import { formatsOf, moduleName, typeName } from "@/routes/project/places/parts";

/** The address of the screen. */
export const IMPORT_FILES_PATH = "/new-project/files";

/**
 * What a page that leads here may hand on in the router's state.
 */
export interface ImportFilesState {
  /** A file the person already chose elsewhere, such as a ZIP the archive import found to be no Parison archive. */
  readonly file?: File;
}

/**
 * The screen that brings files into a new project, at {@link IMPORT_FILES_PATH}.
 *
 * @remarks
 * The person chooses a folder (the browser turns it into a ZIP here) or a ZIP file, or drops one. The preview shows
 * first what needs them, the files several areas can read, then what comes in, grouped by the folder it lands in,
 * then the files no area reads, left out unless kept. Every choice asks the server for the preview again, so what is
 * shown is always what the import will do. A Parison project archive is recognized and offered to the archive import.
 *
 * @returns the page
 */
export function ImportFilesScreen(): ReactElement {
  return (
    <MotionProvider>
      <ImportFiles />
    </MotionProvider>
  );
}

/**
 * The steps of the file import.
 *
 * @returns the current step
 */
function ImportFiles(): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const handed = (location.state as ImportFilesState | null)?.file ?? null;
  const modules = useResource(keys.modules, getModules);
  const nameId = useId();
  const folderInput = useRef<HTMLInputElement>(null);
  const zipInput = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(handed);
  const [preview, setPreview] = useState<LayoutPreview | null>(null);
  const [choices, setChoices] = useState<Readonly<Record<string, string>>>({});
  const [name, setName] = useState("");
  const [nameProblem, setNameProblem] = useState(false);
  const [busy, setBusy] = useState(handed !== null);
  const [failure, setFailure] = useState<unknown>(null);
  const [imported, setImported] = useState<ImportResult | LayoutImported | null>(null);
  const asked = useRef(0);

  // Asks for the preview; only the answer to the latest question counts, so quick choices never show an older one.
  const fetchPreview = useCallback((upload: File, wanted: Readonly<Record<string, string>>, fresh: boolean): void => {
    const turn = ++asked.current;
    previewFiles(upload, wanted)
      .then((answer) => {
        if (turn !== asked.current) {
          return;
        }
        setPreview(answer);
        if (fresh) {
          setName(answer.suggestedName ?? upload.name.replace(/\.zip$/i, ""));
        }
        setBusy(false);
      })
      .catch((reason: unknown) => {
        if (turn === asked.current) {
          setFailure(reason);
          setBusy(false);
        }
      });
  }, []);

  const ask = (upload: File, wanted: Readonly<Record<string, string>>, fresh: boolean): void => {
    setBusy(true);
    setFailure(null);
    fetchPreview(upload, wanted, fresh);
  };

  const take = (upload: File): void => {
    setFile(upload);
    setPreview(null);
    setChoices({});
    ask(upload, {}, true);
  };

  useEffect(() => {
    if (handed !== null) {
      fetchPreview(handed, {}, true);
    }
  }, [handed, fetchPreview]);

  const choose = (path: string, choice: string): void => {
    const next = { ...choices, [path]: choice };
    setChoices(next);
    if (file !== null) {
      ask(file, next, false);
    }
  };

  const chooseAll = (items: readonly LayoutItem[], choice: string): void => {
    const next = { ...choices };
    items.forEach((item) => (next[item.path] = choice));
    setChoices(next);
    if (file !== null) {
      ask(file, next, false);
    }
  };

  const leave = (): void => {
    if (window.history.length > 1) {
      void navigate(-1);
    } else {
      void navigate("/new-project");
    }
  };

  const pickFolder = (picked: FileList | null): void => {
    const files = picked === null ? [] : Array.from(picked);
    if (files.length > 0) {
      setBusy(true);
      void zipFolder(files).then(take, (reason: unknown) => {
        setFailure(reason);
        setBusy(false);
      });
    }
  };

  const drop = (event: DragEvent<HTMLDivElement>): void => {
    event.preventDefault();
    const dropped = Array.from(event.dataTransfer.files);
    const zip = dropped.find((each) => /\.zip$/i.test(each.name));
    if (zip !== undefined) {
      take(zip);
    }
  };

  const create = (): void => {
    if (file === null || preview === null) {
      return;
    }
    if (preview.kind === "parison-archive") {
      setBusy(true);
      setFailure(null);
      importProject(file)
        .then((result) => {
          invalidate(keys.projects);
          if (result.notes.length === 0) {
            void navigate(`/projects/${result.id}`, { replace: true });
          } else {
            setImported(result);
            setBusy(false);
          }
        })
        .catch((reason: unknown) => {
          setFailure(reason);
          setBusy(false);
        });
      return;
    }
    if (name.trim() === "") {
      setNameProblem(true);
      return;
    }
    setBusy(true);
    setFailure(null);
    importFiles(file, choices, name.trim())
      .then((result) => {
        invalidate(keys.projects);
        if (result.notes.length === 0) {
          // Nothing changed on the way in: one sentence says the project is there, and its own page opens.
          toastStore.show({ kind: "success", message: t("importFiles.doneTitle", { project: result.name }) });
          void navigate(`/projects/${result.id}`, { replace: true });
        } else {
          setImported(result);
          setBusy(false);
        }
      })
      .catch((reason: unknown) => {
        setFailure(reason);
        setBusy(false);
      });
  };

  const hiddenInputs = (
    <>
      <input
        ref={folderInput}
        type="file"
        className="hidden"
        tabIndex={-1}
        aria-hidden
        // A directory picker; the attribute is not in React's types.
        {...({ webkitdirectory: "", directory: "" } as Record<string, string>)}
        multiple
        onChange={(event) => {
          pickFolder(event.target.files);
          event.target.value = "";
        }}
      />
      <input
        ref={zipInput}
        type="file"
        accept=".zip,application/zip"
        className="hidden"
        tabIndex={-1}
        aria-hidden
        onChange={(event) => {
          const picked = event.target.files?.[0];
          event.target.value = "";
          if (picked !== undefined) {
            take(picked);
          }
        }}
      />
    </>
  );

  if (imported !== null) {
    // This step shows only when the import changed something; it then also says once more what was left out, which
    // the preview named before anything was created. An archive has no such preview; it comes in whole.
    const leftOut = preview?.kind === "layout" ? preview.counts.skipped : 0;
    return (
      <WelcomeFrame
        context={t("importFiles.context")}
        stepKey="done"
        title={t("importFiles.doneTitle", { project: imported.name })}
        intro={t("importFiles.doneIntro")}
        primary={{ label: t("importFiles.openProject") }}
        onSubmit={() => void navigate(`/projects/${imported.id}`, { replace: true })}
      >
        <div className="flex flex-col gap-3">
          <ImportNotes notes={imported.notes} />
          {leftOut === 0 ? null : <p className="text-sm leading-6 text-pretty text-muted-foreground">{t("importFiles.doneLeftOut", { count: leftOut })}</p>}
        </div>
      </WelcomeFrame>
    );
  }

  if (preview === null) {
    return (
      <WelcomeFrame
        context={t("importFiles.context")}
        stepKey="source"
        wide
        title={t("importFiles.sourceTitle")}
        intro={t("importFiles.sourceIntro")}
        primary={null}
        onLater={leave}
        laterLabel={t("importFiles.cancel")}
        failure={failure}
      >
        <div
          className="flex flex-col items-start gap-4 rounded-[14px] border border-dashed border-foreground/20 bg-background/35 p-5"
          onDragOver={(event) => event.preventDefault()}
          onDrop={drop}
        >
          {busy ? (
            <div className="flex items-center gap-3 text-sm leading-6 text-muted-foreground" role="status">
              <Loading />
              <span>{t("importFiles.reading", { name: file?.name ?? "" })}</span>
            </div>
          ) : (
            <>
              <div className="flex flex-wrap gap-2">
                <Button type="button" variant="secondary" onClick={() => folderInput.current?.click()}>
                  <FolderOpen aria-hidden />
                  {t("importFiles.chooseFolder")}
                </Button>
                <Button type="button" variant="secondary" onClick={() => zipInput.current?.click()}>
                  <FileArchive aria-hidden />
                  {t("importFiles.chooseZip")}
                </Button>
              </div>
              <p className="text-[0.8125rem] leading-5 text-muted-foreground">{t("importFiles.dropHint")}</p>
            </>
          )}
          {hiddenInputs}
        </div>
      </WelcomeFrame>
    );
  }

  if (preview.kind === "parison-archive") {
    return (
      <WelcomeFrame
        context={t("importFiles.context")}
        stepKey="archive"
        title={t("importFiles.archiveTitle")}
        intro={t("importFiles.archiveIntro")}
        primary={{ label: t("importFiles.importArchive"), busy }}
        onSubmit={create}
        onBack={() => setPreview(null)}
        failure={failure}
      />
    );
  }

  return (
    <Preview
      preview={preview}
      modules={modules.data ?? []}
      name={name}
      nameId={nameId}
      nameProblem={nameProblem}
      busy={busy}
      failure={failure}
      onName={(value) => {
        setName(value);
        setNameProblem(false);
      }}
      onChoose={choose}
      onChooseAll={chooseAll}
      onCreate={create}
      onBack={() => {
        setPreview(null);
        setFile(null);
      }}
    />
  );
}

/**
 * The preview of an upload and the choices on it.
 *
 * @param props - the preview, the installed modules, the project name and its field, the state, and the actions
 * @returns the step
 */
function Preview({
  preview,
  modules,
  name,
  nameId,
  nameProblem,
  busy,
  failure,
  onName,
  onChoose,
  onChooseAll,
  onCreate,
  onBack,
}: {
  readonly preview: LayoutPreview;
  readonly modules: readonly ModuleInfo[];
  readonly name: string;
  readonly nameId: string;
  readonly nameProblem: boolean;
  readonly busy: boolean;
  readonly failure: unknown;
  readonly onName: (name: string) => void;
  readonly onChoose: (path: string, choice: string) => void;
  readonly onChooseAll: (items: readonly LayoutItem[], choice: string) => void;
  readonly onCreate: () => void;
  readonly onBack: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const conflicts = preview.items.filter((item) => item.choice === null);
  const unknown = preview.items.filter((item) => item.status === "unknown" && item.problem !== "name");
  const comesIn = preview.items.filter((item) => item.status !== "unknown" && item.choice !== null);
  const left = preview.items.filter((item) => item.problem === "name");
  const groups = useMemo(() => {
    const byFolder = new Map<string, LayoutItem[]>();
    for (const item of comesIn) {
      byFolder.set(item.folder, [...(byFolder.get(item.folder) ?? []), item]);
    }
    return [...byFolder.entries()].sort(([a], [b]) => a.localeCompare(b));
  }, [comesIn]);
  const counts = preview.counts;
  const blocked = preview.problem !== null || counts.documents + counts.kept === 0;
  const unreadable = preview.items.some((item) => item.problem !== null && item.problem !== "name" && item.choice !== SKIP && item.choice !== KEEP);
  const summary = [
    t("importFiles.summary", { count: counts.documents }),
    preview.folders.length > 0 ? t("importFiles.summaryFolders", { count: preview.folders.length }) : null,
    counts.kept > 0 ? t("importFiles.summaryKept", { count: counts.kept }) : null,
    counts.skipped > 0 ? t("importFiles.summarySkipped", { count: counts.skipped }) : null,
  ].filter((part): part is string => part !== null);
  const label = (claimKey: string): string => claimLabel(claimKey, modules, language, t);
  const options = (item: LayoutItem): SelectOption[] => [
    ...item.claims.map((claim) => ({ value: claim.key, label: label(claim.key) })),
    ...(item.directory ? [{ value: AS_FOLDER, label: t("importFiles.asFolder") }] : [{ value: KEEP, label: t("importFiles.asKept") }]),
    { value: SKIP, label: t("importFiles.asSkipped") },
  ];

  return (
    <WelcomeFrame
      context={t("importFiles.context")}
      stepKey="preview"
      wide
      title={t("importFiles.previewTitle")}
      intro={summary.map((part) => t("importFiles.sentence", { text: part })).join(language.startsWith("ja") ? "" : " ")}
      primary={{ label: t("importFiles.create"), busy, disabled: conflicts.length > 0 || blocked || unreadable }}
      onSubmit={onCreate}
      onBack={onBack}
      failure={failure}
    >
      <div className="flex flex-col gap-8" aria-busy={busy ? true : undefined}>
        <div className="flex flex-col gap-2">
          <Label htmlFor={nameId} className="text-[0.8125rem] text-foreground">
            {t("importFiles.name")}
          </Label>
          <Input
            id={nameId}
            autoComplete="off"
            maxLength={100}
            value={name}
            aria-invalid={nameProblem ? true : undefined}
            aria-describedby={nameProblem ? `${nameId}-problem` : undefined}
            className="h-11 rounded-[12px] bg-background/45 px-3.5"
            onChange={(event) => onName(event.target.value)}
          />
          {nameProblem ? (
            <p id={`${nameId}-problem`} className="text-[0.8125rem] leading-5 text-state-problem-text">
              {t("importFiles.nameMissing")}
            </p>
          ) : null}
        </div>

        {preview.problem === null ? null : preview.problemType?.endsWith(":path-limit") === true && preview.problemPlaces.length > 0 ? (
          <PathLimitProblem refusal={{ places: preview.problemPlaces, more: 0 }} advice={t("importFiles.pathLimit")} />
        ) : (
          <p role="alert" className="flex gap-2 text-sm leading-6 text-state-problem-text">
            <OctagonX aria-hidden className="mt-1 size-4 shrink-0" />
            <span>
              <strong className="font-semibold">{t("importFiles.blocked")}. </strong>
              {preview.problemType?.endsWith(":path-limit") === true ? t("importFiles.pathLimit") : <span lang="en">{preview.problem}</span>}
            </span>
          </p>
        )}
        {preview.problem === null && counts.documents + counts.kept === 0 && conflicts.length === 0 ? (
          <p className="text-sm leading-6 text-muted-foreground">{t("importFiles.nothing")}</p>
        ) : null}

        {conflicts.length === 0 ? null : (
          <Section title={t("importFiles.chooseTitle")} hint={t("importFiles.chooseHint")}>
            <ul className="flex flex-col">
              {conflicts.map((item) => (
                <Row key={item.path} item={item} mark={<StateLabel state="missing" label={t("importFiles.choose")} />}>
                  <Select
                    className="w-full"
                    value=""
                    placeholder={t("importFiles.choose")}
                    aria-label={t("importFiles.takesAs", { name: item.name })}
                    options={options(item)}
                    onValueChange={(value) => onChoose(item.path, value)}
                  />
                </Row>
              ))}
            </ul>
          </Section>
        )}

        {groups.length === 0 ? null : (
          <Section title={t("importFiles.comesInTitle")} hint={t("importFiles.comesInHint")}>
            <div className="flex flex-col gap-5">
              {groups.map(([folder, items]) => (
                <div key={folder} className="flex flex-col gap-1">
                  <p className="flex items-center gap-2 text-[0.8125rem] leading-5 text-text-secondary">
                    <Folder aria-hidden className="size-4 shrink-0" />
                    {folder === "" ? t("importFiles.top") : <span className="font-mono break-all">{folder}</span>}
                  </p>
                  <ul className="flex flex-col">
                    {items.map((item) => (
                      <Row
                        key={item.path}
                        item={item}
                        mark={
                          item.problem === null ? null : <StateLabel state="problem" label={t("importFiles.cannotRead")} />
                        }
                        problem={item.problem}
                      >
                        <Select
                          className="w-full"
                          value={item.choice ?? ""}
                          aria-label={t("importFiles.takesAs", { name: item.name })}
                          options={options(item)}
                          onValueChange={(value) => onChoose(item.path, value)}
                        />
                      </Row>
                    ))}
                  </ul>
                </div>
              ))}
            </div>
          </Section>
        )}

        {unknown.length === 0 ? null : (
          <Section
            title={t("importFiles.unknownTitle")}
            hint={t("importFiles.unknownHint")}
            actions={
              <>
                <Button type="button" size="sm" variant="tertiary" disabled={busy} onClick={() => onChooseAll(unknown, KEEP)}>
                  {t("importFiles.keepAll")}
                </Button>
                <Button type="button" size="sm" variant="tertiary" disabled={busy} onClick={() => onChooseAll(unknown, SKIP)}>
                  {t("importFiles.keepNone")}
                </Button>
              </>
            }
          >
            <ul className="flex flex-col">
              {unknown.map((item) => (
                <li key={item.path} className="flex min-h-11 items-center gap-3 border-b border-foreground/8 py-1.5 last:border-b-0">
                  <Checkbox
                    id={`keep-${item.path}`}
                    checked={item.choice === KEEP}
                    aria-label={t("importFiles.keep", { name: item.name })}
                    onCheckedChange={(checked) => onChoose(item.path, checked ? KEEP : SKIP)}
                  />
                  <label htmlFor={`keep-${item.path}`} className="min-w-0 flex-1 cursor-pointer">
                    <span className="block truncate text-sm leading-6">{item.name}</span>
                    {item.path === item.name ? null : (
                      <span className="block truncate font-mono text-[0.75rem] leading-5 text-muted-foreground">{item.path}</span>
                    )}
                  </label>
                </li>
              ))}
            </ul>
          </Section>
        )}

        {preview.folders.length === 0 ? null : (
          <Section title={t("importFiles.folderTitle")}>
            <ul className="flex flex-col gap-1 text-[0.8125rem] leading-5">
              {preview.folders.map((folder) => (
                <li key={folder} className="flex items-center gap-2" style={{ paddingInlineStart: `${(folder.split("/").length - 1) * 1.25}rem` }}>
                  <Folder aria-hidden className="size-4 shrink-0 text-text-secondary" />
                  <span className="truncate">{folder.split("/").at(-1)}</span>
                </li>
              ))}
            </ul>
          </Section>
        )}

        {left.length === 0 && preview.skipped.length === 0 && preview.systemFiles === 0 ? null : (
          <div className="flex flex-col gap-1 text-[0.8125rem] leading-5 text-muted-foreground">
            {left.map((item) => (
              <p key={item.path}>
                <span className="font-mono break-all">{item.path}</span>: {t("importFiles.badName")}
              </p>
            ))}
            {preview.skipped.length === 0 ? null : <p>{t("importFiles.skippedLinks", { count: preview.skipped.length })}</p>}
            {preview.systemFiles === 0 ? null : <p>{t("importFiles.systemFiles", { count: preview.systemFiles })}</p>}
          </div>
        )}
      </div>
    </WelcomeFrame>
  );
}

/**
 * A titled part of the preview.
 *
 * @param props - the title, the hint under it, actions at its end, and the content
 * @returns the section
 */
function Section({
  title,
  hint,
  actions,
  children,
}: {
  readonly title: string;
  readonly hint?: string;
  readonly actions?: ReactElement;
  readonly children: ReactElement;
}): ReactElement {
  const id = useId();
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-1">
        <div className="flex min-w-0 flex-col gap-1">
          <h2 id={id} className="text-base leading-6 font-semibold">
            {title}
          </h2>
          {hint === undefined ? null : <p className="max-w-prose text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{hint}</p>}
        </div>
        {actions === undefined ? null : <div className="-me-2 flex gap-1">{actions}</div>}
      </div>
      {children}
    </section>
  );
}

/**
 * One file or directory of the preview with what becomes of it.
 *
 * @param props - the candidate, a state mark, a problem to show, and the control that chooses
 * @returns the row
 */
function Row({
  item,
  mark,
  problem = null,
  children,
}: {
  readonly item: LayoutItem;
  readonly mark: ReactElement | null;
  readonly problem?: string | null;
  readonly children: ReactElement;
}): ReactElement {
  const Icon = item.directory ? Files : FileText;
  return (
    <li className="flex flex-col gap-2 border-b border-foreground/8 py-2.5 last:border-b-0 sm:flex-row sm:items-center sm:gap-4">
      <div className="flex min-w-0 flex-1 items-start gap-3">
        <Icon aria-hidden className="mt-1 size-4 shrink-0 text-text-secondary" />
        <div className="min-w-0">
          <p className="flex flex-wrap items-center gap-x-2 text-sm leading-6">
            <span className="font-medium break-words">{item.name}</span>
            {mark}
          </p>
          {item.path === item.name ? null : <p className="truncate font-mono text-[0.75rem] leading-5 text-muted-foreground">{item.path}</p>}
          {problem === null ? null : (
            <p className="text-[0.8125rem] leading-5 text-state-problem-text" lang="en">
              {problem}
            </p>
          )}
        </div>
      </div>
      <div className="w-full min-w-0 shrink-0 sm:w-72">{children}</div>
    </li>
  );
}

/**
 * Names a claim the way people know it: the document type and the format, in the interface language.
 *
 * @param key - the claim's key, `<module>:<type>:<format>`
 * @param modules - the installed modules
 * @param language - the interface language
 * @param t - the translation function
 * @returns for example `Translation table, CSV (one table)`; the module's name where the type has none
 */
export function claimLabel(
  key: string,
  modules: readonly ModuleInfo[],
  language: string,
  t: TFunction,
): string {
  const [moduleId = "", type = "", format = ""] = key.split(":");
  const module = modules.find((each) => each.id === moduleId);
  const info = module?.documents.find((each) => each.name === type);
  if (module === undefined || info === undefined) {
    return t("importFiles.asType", { type: `${moduleId} ${type}`, format });
  }
  // A format another module contributes to the type is named the same way as the type's own formats.
  const formatInfo = [...formatsOf(info), ...(info.contributedFormats ?? [])].find((each) => each.name === format);
  const typeLabel = info.displayName === undefined ? moduleName(module, language) : typeName(info, language);
  return t("importFiles.asType", { type: typeLabel, format: formatInfo === undefined ? format : pickLocalized(formatInfo.displayName, language) });
}
