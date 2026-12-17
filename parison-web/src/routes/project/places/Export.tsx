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
 * The export place of a project: the archive to download, and the formats each kind of content goes out in.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Loading } from "@parison/ui";
import { Check, Download, TriangleAlert } from "lucide-react";
import { useId, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { pathLimitRefusal } from "@/api/folders";
import {
  exportProject,
  getDocuments,
  getExportProfile,
  getExportRefusals,
  getModules,
  keys,
  saveExportFormats,
  type FormatRefusal,
  type RefusedFormat,
  type SkippedContribution,
} from "@/api/parison";
import { hasRole, pickLocalized, type DocumentTypeInfo, type ExportProfile, type LocalizedText } from "@/api/types";
import { PathLimitProblem } from "@/components/pathProblems";
import { invalidate, setResource, useResource } from "@/data/resource";
import { moduleLooks } from "@/lib/modules";
import { NoticeStrip } from "@/modules/bridge/parts";
import { documentTitle } from "@/lib/moduleNames";
import { Empty, formatsOf, ModuleTile, moduleName, PlacePage, Section, typeName, useProject } from "@/routes/project/places/parts";

/**
 * How long a downloaded file's address stays valid after the download started, in milliseconds; some browsers read
 * the file only after the click returned.
 */
const REVOKE_DELAY_MS = 60_000;

/** The format value that adds no file of its own, leaving the content in Parison's data. */
export const DATA_ONLY = "none";

/** The most document names a line about a refusing format spells out before it counts the rest. */
const NAMED_DOCUMENTS = 3;

/**
 * Names documents in a sentence: up to {@link NAMED_DOCUMENTS} by name, joined as the language joins a list, and the
 * rest counted.
 *
 * @param names - the documents' names, in order
 * @param total - how many documents there are, at least `names.length`
 * @param language - the reader's language
 * @param more - phrases the names and the count of the rest
 * @param counted - phrases a count of documents when no name is known
 * @returns the phrase
 */
export function documentList(
  names: readonly string[],
  total: number,
  language: string,
  more: (names: string, count: number) => string,
  counted: (count: number) => string,
): string {
  if (names.length === 0) {
    return counted(total);
  }
  const shown = names.slice(0, NAMED_DOCUMENTS);
  const rest = total - shown.length;
  if (rest <= 0) {
    return new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(shown);
  }
  return more(new Intl.ListFormat(language, { style: "narrow", type: "unit" }).format(shown), rest);
}

/**
 * One format a document type can go out in, as the page offers it.
 */
export interface FormatOption {
  /** The format's name, the key the export settings use. */
  readonly name: string;
  /** The name people choose it by. */
  readonly displayName: LocalizedText;
  /** What it is for, or `null`. */
  readonly description: LocalizedText | null;
  /** The module that contributes it, or `null` for a format of the type's own module. */
  readonly contributor: string | null;
  /** The extension of the one file it writes, with its dot, or `null` when it writes a folder or declares none. */
  readonly extension: string | null;
}

/**
 * Lists the formats a document type offers: its own module's, then those other modules contribute.
 *
 * @param type - the document type
 * @returns the formats in the order an export writes them
 */
export function formatOptions(type: DocumentTypeInfo): FormatOption[] {
  return [
    ...formatsOf(type).map((format) => ({ ...format, contributor: null, extension: format.extension ?? null })),
    ...(type.contributedFormats ?? []).map((format) => ({
      name: format.name,
      displayName: format.displayName,
      description: format.description,
      contributor: format.contributor,
      extension: format.extension ?? null,
    })),
  ];
}

/**
 * The export of the project as an archive, with one or more formats per document type.
 *
 * @remarks
 * Every member can export. The page's one action, the download, sits at its end. Above it each module the project
 * uses has a section with its document types; each type offers the formats its module writes and those other modules
 * contribute, by their human names, what they are for and, for a contributed one, the module it comes from. Several
 * may be checked: each writes its own file beside the others, and none checked leaves Parison's data alone. A
 * contributed format whose module the project does not use is shown, unchecked and unavailable, with what turns it on.
 *
 * Editors and above change the project's export settings here, saved at once, which every later export uses,
 * pipelines too; a refused change (such as two formats that would write the same file) is undone and explained at the
 * type. Viewers choose for their own download only.
 *
 * When a module that adds to another one's files failed while they were written, the download still happens and the
 * page names what is missing from them, in the modules' names; Parison's own data in the archive is complete either
 * way.
 *
 * @returns the place
 */
export function ExportScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const modules = useResource(keys.modules, getModules);
  const profile = useResource(keys.exportProfile(project.id), () => getExportProfile(project.id));
  const look = moduleLooks(modules.data, i18n.language);
  const [choices, setChoices] = useState<Record<string, readonly string[]>>({});
  const [refusals, setRefusals] = useState<Record<string, unknown>>({});
  const [saving, setSaving] = useState<string | null>(null);
  const [announced, setAnnounced] = useState<string | null>(null);
  const queue = useRef<Promise<void>>(Promise.resolve());
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [done, setDone] = useState(false);
  const [skipped, setSkipped] = useState<readonly SkippedContribution[]>([]);
  const [refused, setRefused] = useState<readonly RefusedFormat[]>([]);
  const [refusedOmitted, setRefusedOmitted] = useState(0);
  const refusalsOf = useResource(keys.exportRefusals(project.id), () => getExportRefusals(project.id));
  const language = i18n.language;
  const nameOf = (id: string): string => look(id).name;
  const canSave = hasRole(project.role, "EDITOR");

  const used = (modules.data ?? []).filter((module) => module.id !== null && project.modules.includes(module.id));
  const documents = useResource(keys.documents(project.id), () => getDocuments(project.id));
  // Documents of a module the project turned off travel as Parison's data only; say so instead of leaving them out.
  const kept = [...new Set((documents.data ?? []).map((document) => document.module))]
    .filter((module) => !project.modules.includes(module))
    .map((module) => ({ module, count: (documents.data ?? []).filter((document) => document.module === module).length }));
  const keyOf = (module: string, type: DocumentTypeInfo): string => `${module}:${type.name}`;
  const availableIn = (type: DocumentTypeInfo): FormatOption[] =>
    formatOptions(type).filter((option) => option.contributor === null || project.modules.includes(option.contributor));
  const chosenOf = (key: string, type: DocumentTypeInfo): readonly string[] => {
    const names = availableIn(type).map((option) => option.name);
    const chosen = choices[key] ?? profile.data?.effective[key] ?? names.slice(0, 1);
    return chosen.filter((name) => names.includes(name));
  };

  const change = (key: string, type: DocumentTypeInfo, next: readonly string[]): void => {
    setDone(false);
    setChoices({ ...choices, [key]: next });
    setRefusals(without(refusals, key));
    const saved = profile.data;
    if (!canSave || saved === undefined) {
      return;
    }
    // Saved names of contributors the project does not use now stay saved, so they come back with their module.
    const offered = formatOptions(type).map((option) => option.name);
    const parked = (saved.formats[key] ?? []).filter((name) => offered.includes(name) && !availableIn(type).some((option) => option.name === name));
    const formats = offered.filter((name) => next.includes(name) || parked.includes(name));
    setSaving(key);
    setAnnounced(null);
    // One save at a time, each of one type only, so a quick second change never undoes the first.
    queue.current = queue.current.then(() => saveExportFormats(project.id, key, formats)
      .then((answer: ExportProfile) => {
        setResource(keys.exportProfile(project.id), answer);
        setAnnounced(key);
      })
      .catch((reason: unknown) => {
        setChoices((current) => without(current, key));
        setRefusals((current) => ({ ...current, [key]: reason }));
        invalidate(keys.exportProfile(project.id));
      })
      .finally(() => setSaving((current) => (current === key ? null : current))));
  };

  const download = (): void => {
    if (running) {
      return;
    }
    setFailure(null);
    setDone(false);
    setSkipped([]);
    setRefused([]);
    setRefusedOmitted(0);
    setRunning(true);
    const chosen = Object.fromEntries(
      used.flatMap((module) => module.documents.map((type) => {
        const key = keyOf(module.id ?? "", type);
        return [key, chosenOf(key, type)];
      })),
    );
    exportProject(project.id, chosen)
      .then((file) => {
        const url = URL.createObjectURL(file.blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = file.fileName;
        link.click();
        // Revoking at once can cancel the download in browsers that fetch the file after the click returned.
        window.setTimeout(() => URL.revokeObjectURL(url), REVOKE_DELAY_MS);
        setSkipped(file.skipped);
        setRefused(file.refused);
        setRefusedOmitted(file.refusedOmitted);
        setDone(true);
        // What the formats refuse follows the documents, which may have changed since the page loaded.
        invalidate(keys.exportRefusals(project.id));
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(false));
  };

  const loading = modules.data === undefined || profile.status === "loading";
  const gaps = skipped.length > 0 || refused.length > 0;
  const documentName = (id: string): string | null => {
    const found = (documents.data ?? []).find((each) => each.id === id);
    return found === undefined ? null : documentTitle(found, modules.data, language);
  };
  const formatName = (typeKey: string, format: string): string => {
    const [moduleId, typeName] = [typeKey.slice(0, typeKey.indexOf(":")), typeKey.slice(typeKey.indexOf(":") + 1)];
    const type = used.find((each) => each.id === moduleId)?.documents.find((each) => each.name === typeName);
    const option = type === undefined ? undefined : formatOptions(type).find((each) => each.name === format);
    return option === undefined ? format : pickLocalized(option.displayName, language);
  };

  return (
    <PlacePage
      icon={Download}
      title={t("project.export")}
      purpose={t("export.purpose", { project: project.name })}
    >
      {modules.status === "loading" ? <Loading /> : null}
      {modules.status === "error" ? <ErrorMessage error={modules.error} onRetry={() => invalidate(keys.modules)} /> : null}
      {profile.status === "error" ? <ErrorMessage error={profile.error} onRetry={() => invalidate(keys.exportProfile(project.id))} /> : null}
      {modules.data !== undefined && used.length === 0 ? <Empty title={t("export.noTypes")} /> : null}
      {used.map((module) => {
        const moduleLook = look(module.id ?? "");
        return (
          <Section key={module.file} title={moduleName(module, language)} mark={<ModuleTile icon={moduleLook.icon} color={moduleLook.color} />}>
            {module.documents.length === 0 ? <Empty title={t("export.noFormats")} /> : null}
            {module.documents.map((type) => {
              const key = keyOf(module.id ?? "", type);
              return (
                <FormatChoice
                  key={key}
                  legend={type.displayName === undefined && module.documents.length === 1 ? moduleName(module, language) : typeName(type, language)}
                  legendHidden={type.displayName === undefined && module.documents.length === 1}
                  type={type}
                  enabled={project.modules}
                  chosen={chosenOf(key, type)}
                  busy={saving === key}
                  saved={announced === key}
                  locked={canSave && profile.data === undefined}
                  refusal={refusals[key]}
                  refused={(refusalsOf.data ?? []).filter((each) => each.type === key)}
                  nameOf={nameOf}
                  onChange={(next) => change(key, type, next)}
                />
              );
            })}
          </Section>
        );
      })}
      {kept.map(({ module, count }) => {
        const moduleLook = look(module);
        return (
          <Section key={module} title={nameOf(module)} mark={<ModuleTile icon={moduleLook.icon} color={moduleLook.color} />}>
            <p className="text-ui text-text-secondary">{t("export.keptOff", { count, name: nameOf(module) })}</p>
          </Section>
        );
      })}
      <div className="flex flex-col gap-3 pt-2">
        {failure === null ? null : pathLimitRefusal(failure) === null ? (
          <ErrorMessage error={failure} />
        ) : (
          <PathLimitProblem refusal={pathLimitRefusal(failure) ?? { places: [], more: 0 }} advice={t("problems.path.exportAdvice")} />
        )}
        {done && skipped.length > 0 ? (
          <NoticeStrip icon={TriangleAlert} tone="attention" className="rounded-[8px] border-b-0">
            <p className="font-medium">{t("export.gapsTitle")}</p>
            <ul className="mt-1 flex list-disc flex-col gap-0.5 ps-5">
              {skipped.map((part) => (
                <li key={`${part.contributor} ${part.point}`}>
                  {t("export.gap", { contributor: nameOf(part.contributor), host: nameOf(part.host) })}
                </li>
              ))}
            </ul>
            <p className="mt-1 text-text-secondary">{t("export.gapsHint")}</p>
          </NoticeStrip>
        ) : null}
        {done && refused.length > 0 ? (
          <NoticeStrip icon={TriangleAlert} tone="attention" className="rounded-[8px] border-b-0">
            <span className="block font-medium">{t("export.refusedTitle")}</span>
            <span role="list" className="mt-1 flex flex-col gap-1">
              {refused.map((part) => {
                const names = part.documents.map(documentName).filter((name): name is string => name !== null);
                const documentsText = documentList(names, Math.max(part.count, names.length), language,
                  (listed, count) => t("export.refusedMore", { names: listed, count }),
                  (count) => t("export.refusedCount", { count }));
                return (
                  <span role="listitem" key={`${part.type} ${part.format} ${part.reason.text}`} className="block text-pretty">
                    {t("export.refusedItem", { format: formatName(part.type, part.format), documents: documentsText, reason: pickLocalized(part.reason, language) })}
                    {part.instead === null ? null : ` ${t("export.refusedInstead", { format: formatName(part.type, part.instead) })}`}
                  </span>
                );
              })}
            </span>
            {refusedOmitted > 0 ? <span className="mt-1 block text-text-secondary">{t("export.refusedOmitted", { count: refusedOmitted })}</span> : null}
            <span className="mt-1 block text-text-secondary">{t("export.refusedHint")}</span>
          </NoticeStrip>
        ) : null}
        {used.length > 0 ? (
          <p className="text-ui text-pretty text-text-secondary">{canSave ? t("export.savedForAll") : t("export.forThisDownload")}</p>
        ) : null}
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          <Button
            onClick={download}
            disabled={loading}
            disabledReason={loading ? t("export.waiting") : undefined}
            aria-busy={running}
          >
            <Download aria-hidden className="size-4" />
            {running ? t("export.downloading") : t("export.download")}
          </Button>
          <span role="status" className="inline-flex items-center gap-1.5 text-ui text-text-secondary">
            {done && !gaps ? (
              <>
                <Check aria-hidden className="size-3.5" />
                {t("export.done")}
              </>
            ) : null}
            {done && gaps ? t("export.doneWithGaps") : null}
          </span>
        </div>
      </div>
    </PlacePage>
  );
}

/**
 * Returns a record without one key.
 *
 * @param record - the record
 * @param key - the key to leave out
 * @returns a copy without the key
 */
function without<T>(record: Readonly<Record<string, T>>, key: string): Record<string, T> {
  return Object.fromEntries(Object.entries(record).filter(([other]) => other !== key));
}

/**
 * One reason a format gives for the documents it cannot write, with those documents' names.
 */
interface RefusalLine {
  /** Why, in the module's words. */
  readonly reason: LocalizedText;
  /** The format to choose instead, or `null`. */
  readonly instead: string | null;
  /** The names of the documents, in order. */
  readonly names: readonly string[];
}

/**
 * Groups one format's refusals by reason, so a reason many documents share is said once.
 *
 * @param refused - the format's refusals, by document
 * @returns a line per reason and alternative, in the order they first appear
 */
function refusalLines(refused: readonly FormatRefusal[]): RefusalLine[] {
  const lines: { reason: LocalizedText; instead: string | null; names: string[] }[] = [];
  for (const each of refused) {
    const same = lines.find((line) => line.instead === each.instead && line.reason.text === each.reason.text
      && JSON.stringify(line.reason.translations) === JSON.stringify(each.reason.translations));
    if (same === undefined) {
      lines.push({ reason: each.reason, instead: each.instead, names: [each.name] });
    } else {
      same.names.push(each.name);
    }
  }
  return lines;
}

/**
 * The properties of {@link FormatChoice}.
 */
interface FormatChoiceProps {
  /** The document type's human name, the group's legend. */
  readonly legend: string;
  /** Whether the legend is only read out, as when the type has no human name and is its module's only one. */
  readonly legendHidden: boolean;
  /** The document type. */
  readonly type: DocumentTypeInfo;
  /** The ids of the modules the project uses, which decide whether a contributed format is available. */
  readonly enabled: readonly string[];
  /** The names of the formats checked, in the type's order. */
  readonly chosen: readonly string[];
  /** Whether a change of this type is being saved. */
  readonly busy: boolean;
  /** Whether the last change of this type was saved, which is announced. */
  readonly saved: boolean;
  /** Whether the choice waits for the saved settings to load before it can change. */
  readonly locked: boolean;
  /** Why the last change of this type was refused, or `undefined`. */
  readonly refusal: unknown;
  /** The documents of this type that a format cannot write, as the formats' modules say before an export. */
  readonly refused: readonly FormatRefusal[];
  /** Names a module by its id, in the reader's language. */
  readonly nameOf: (id: string) => string;
  /** Called with the formats to check, in the type's order. */
  readonly onChange: (next: readonly string[]) => void;
}

/**
 * The formats one document type can go out in, as a group of checkboxes: the human name, the file extension the module declares, in
 * caption size, the module a contributed format comes from, and a line on what the format is for. A contributed
 * format of a module the project does not use is unavailable and says what turns it on. A format that cannot write
 * some documents names them under its description with its module's reason and the format to choose instead, before
 * anyone exports. With nothing checked, a line says the content stays in Parison's data. A type with no format at all
 * says so in a sentence instead.
 *
 * @param props - the type, the choice and the callback
 * @returns the group
 */
function FormatChoice({ legend, legendHidden, type, enabled, chosen, busy, saved, locked, refusal, refused, nameOf, onChange }: FormatChoiceProps): ReactElement {
  const { t, i18n } = useTranslation();
  const idBase = useId();
  // A format without a human name shows its name once, in the face of identifiers, and no extension beside it.
  const declared = type.formatDetails !== undefined;
  const options = formatOptions(type);
  if (options.length === 0) {
    return (
      <div className="flex flex-col gap-1">
        <p className={legendHidden ? "sr-only" : "text-ui font-medium text-text-secondary"}>{legend}</p>
        <p className="text-ui text-pretty text-text-secondary">{t("export.dataOnlyFixed")}</p>
      </div>
    );
  }
  const order = options.map((option) => option.name);
  const toggle = (name: string, on: boolean): void => {
    onChange(order.filter((each) => (each === name ? on : chosen.includes(each))));
  };
  return (
    <fieldset className="flex flex-col gap-1" aria-busy={busy}>
      <legend className={legendHidden ? "sr-only" : "mb-1 text-ui font-medium text-text-secondary"}>{legend}</legend>
      {options.map((option) => {
        const contributed = option.contributor !== null;
        const available = option.contributor === null || enabled.includes(option.contributor);
        const named = contributed || declared;
        const extension = option.extension;
        const hintId = `${idBase}-${option.name}-off`;
        const refusedId = `${idBase}-${option.name}-refused`;
        const lines = available ? refusalLines(refused.filter((each) => each.format === option.name)) : [];
        const describedBy = [available ? null : hintId, lines.length === 0 ? null : refusedId].filter((id) => id !== null).join(" ");
        return (
          <label
            key={option.name}
            className={`flex items-start gap-3 rounded-[8px] px-2 py-2 has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring ${available ? "cursor-pointer hover:bg-glass-hover" : "cursor-not-allowed"}`}
          >
            <input
              type="checkbox"
              value={option.name}
              checked={available && chosen.includes(option.name)}
              disabled={!available || locked}
              aria-describedby={describedBy === "" ? undefined : describedBy}
              onChange={(event) => toggle(option.name, event.target.checked)}
              className="size-6 shrink-0 accent-foreground outline-none disabled:opacity-50"
            />
            <span className="flex min-w-0 flex-col gap-0.5">
              <span className={`flex flex-wrap items-baseline gap-x-2 text-ui font-medium ${named ? "" : "font-mono"} ${available ? "" : "text-text-secondary"}`}>
                {pickLocalized(option.displayName, i18n.language)}
                {extension === null ? null : <span className="font-mono text-caption text-muted-foreground">{extension}</span>}
                {option.contributor === null ? null : (
                  <span className="text-caption font-normal text-muted-foreground">{t("export.from", { name: nameOf(option.contributor) })}</span>
                )}
              </span>
              {option.description === null ? null : (
                <span className="text-ui text-pretty text-text-secondary">{pickLocalized(option.description, i18n.language)}</span>
              )}
              {available || option.contributor === null ? null : (
                <span id={hintId} className="text-ui text-pretty text-text-secondary">
                  {t("export.contributorOff", { name: nameOf(option.contributor) })}
                </span>
              )}
              {lines.length === 0 ? null : (
                <span id={refusedId} className="flex flex-col gap-0.5">
                  {lines.map((line) => {
                    const instead = line.instead === null ? undefined : options.find((other) => other.name === line.instead);
                    const documentsText = documentList(line.names, line.names.length, i18n.language,
                      (listed, count) => t("export.refusedMore", { names: listed, count }),
                      (count) => t("export.refusedCount", { count }));
                    return (
                      <span key={`${line.reason.text} ${line.instead ?? ""}`} className="flex items-start gap-1.5 text-ui text-pretty text-text-secondary">
                        <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-outdated-text" />
                        <span>
                          {t("export.refusedBefore", { documents: documentsText, reason: pickLocalized(line.reason, i18n.language) })}
                          {instead === undefined ? null : ` ${t("export.refusedInstead", { format: pickLocalized(instead.displayName, i18n.language) })}`}
                        </span>
                      </span>
                    );
                  })}
                </span>
              )}
            </span>
          </label>
        );
      })}
      {chosen.length === 0 ? <p className="px-2 text-ui text-pretty text-text-secondary">{t("export.dataOnlyChosen")}</p> : null}
      <p role="status" className="px-2 text-caption text-muted-foreground">
        {saved ? t("export.saved") : null}
      </p>
      {refusal === undefined ? null : <ErrorMessage error={refusal} />}
    </fieldset>
  );
}
