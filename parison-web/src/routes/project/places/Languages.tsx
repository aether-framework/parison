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
 * The languages place of a project: the languages its game ships in, which one is the source, and the documents that
 * differ from them.
 *
 * @packageDocumentation
 */

import { Button, Combobox, ErrorMessage, Label, languageName, Loading, StateIcon, type ComboboxOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Languages, PenLine } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getLanguages, profileKeys, setLanguages, type LanguageOverview } from "@/api/profile";
import { hasRole } from "@/api/types";
import { setResource, useResource } from "@/data/resource";
import { DocumentName, useDocumentLocations, useRepeatedNames } from "@/editor/explorer/DocumentName";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { Empty, PlacePage, PlainList, ReadOnlyNote, Section, useProject } from "@/routes/project/places/parts";

/**
 * Languages offered in the picker; any other well-formed tag can be typed.
 */
export const COMMON_LANGUAGES = [
  "en", "de", "fr", "es", "it", "pt", "pt-BR", "nl", "pl", "sv", "da", "fi", "nb", "cs", "hu", "ro", "tr", "el", "ru",
  "uk", "ar", "he", "hi", "th", "vi", "id", "ja", "ko", "zh-Hans", "zh-Hant",
] as const;

/**
 * The shape of a language tag a person may type.
 */
const LANGUAGE_TAG = /^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$/;

/**
 * Reads a typed language tag.
 *
 * @param text - what the person typed
 * @returns the tag, or `null` when it is none
 */
function typedLanguage(text: string): string | null {
  const tag = text.trim();
  return tag.length <= 35 && LANGUAGE_TAG.test(tag) ? tag : null;
}

/**
 * Lists languages in words, in the interface language's way.
 *
 * @param tags - the BCP 47 tags
 * @param language - the interface language
 * @returns the names joined as a list
 */
function namesOf(tags: readonly string[], language: string): string {
  return new Intl.ListFormat(language, { type: "conjunction" }).format(tags.map((tag) => languageName(tag, language)));
}

/**
 * The languages a project's documents already use, for a project that names none yet.
 *
 * @remarks
 * Each language is listed once, in the order it first appears. The source is the language most documents list first,
 * since documents that work in languages put their source first; the first found wins a tie.
 *
 * @param documents - the project's documents as the language overview lists them
 * @returns the source and the languages with the source first, or `null` when no document lists a language
 */
export function documentLanguages(documents: LanguageOverview["documents"]): { readonly source: string; readonly languages: readonly string[] } | null {
  const found: string[] = [];
  const firsts = new Map<string, number>();
  for (const document of documents) {
    for (const [index, tag] of (document.languages ?? []).entries()) {
      const known = found.find((own) => own.toLowerCase() === tag.toLowerCase());
      if (known === undefined) {
        found.push(tag);
      }
      if (index === 0) {
        const key = known ?? tag;
        firsts.set(key, (firsts.get(key) ?? 0) + 1);
      }
    }
  }
  if (found.length === 0) {
    return null;
  }
  const source = found.reduce((best, tag) => ((firsts.get(tag) ?? 0) > (firsts.get(best) ?? 0) ? tag : best), found[0] ?? "");
  return { source, languages: [source, ...found.filter((tag) => tag !== source)] };
}

/**
 * The project's languages: the list with the source marked, a field to add one, and the documents that differ.
 *
 * @remarks
 * Admins and owners add and remove languages and choose the source; everyone else reads. Adding a language adds it
 * to every document whose module works in languages, and the toast says how many took it on. Removing one leaves the
 * documents as they are, so it is undoable from the toast; such documents then appear under "Documents that differ".
 * The source cannot be removed until another language is the source. A project that names no language yet while its
 * documents already use some is offered exactly those, with the source they start from, in one step; that offer is
 * then the page's one filled action, otherwise adding is.
 *
 * @returns the place
 */
export function LanguagesScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const key = profileKeys.languages(project.id);
  const overview = useResource(key, () => getLanguages(project.id));
  const repeated = useRepeatedNames(project.id);
  const locations = useDocumentLocations(project.id);
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [adding, setAdding] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const canManage = hasRole(project.role, "ADMIN");
  const language = i18n.language;
  const fieldId = useId();
  const hintId = useId();
  const data = overview.data;

  const save = (action: string, source: string | null, tags: readonly string[], after: (result: LanguageOverview) => void): void => {
    if (data === undefined) {
      return;
    }
    setFailure(null);
    setRunning(action);
    setLanguages(project.id, source, tags, data.languages.version)
      .then((result) => {
        setResource(key, result);
        moduleRuntime().bridge.refreshProjectLanguages(project.id);
        after(result);
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(null));
  };

  const add = (event: FormEvent): void => {
    event.preventDefault();
    if (data === undefined || adding === null) {
      return;
    }
    const tag = adding;
    if (data.languages.languages.some((own) => own.toLowerCase() === tag.toLowerCase())) {
      setProblem(t("languages.duplicate", { language: languageName(tag, language) }));
      return;
    }
    setProblem(null);
    save("add", data.languages.source ?? tag, [...data.languages.languages, tag], (result) => {
      setAdding(null);
      const name = languageName(tag, language);
      toastStore.show({
        kind: "success",
        message: result.changed === 0 ? t("languages.addedNone", { language: name }) : t("languages.added", { language: name, count: result.changed }),
      });
    });
  };

  const remove = (tag: string): void => {
    if (data === undefined) {
      return;
    }
    const before = data.languages;
    const rest = before.languages.filter((own) => own !== tag);
    save(`remove:${tag}`, rest.length === 0 ? null : before.source, rest, (result) => {
      toastStore.show({
        kind: "info",
        message: t("languages.removed", { language: languageName(tag, language) }),
        action: {
          label: t("languages.undo"),
          run: () =>
            void setLanguages(project.id, before.source, before.languages, result.languages.version)
              .then((restored) => {
                setResource(key, restored);
                moduleRuntime().bridge.refreshProjectLanguages(project.id);
              })
              .catch((reason: unknown) => setFailure(reason)),
        },
      });
    });
  };

  const makeSource = (tag: string): void => {
    if (data === undefined) {
      return;
    }
    save(`source:${tag}`, tag, data.languages.languages, () =>
      toastStore.show({ kind: "info", message: t("languages.sourceChanged", { language: languageName(tag, language) }) }));
  };

  const options: ComboboxOption[] = COMMON_LANGUAGES.map((tag) => ({
    value: tag,
    label: languageName(tag, language),
    description: tag,
    keywords: [tag, languageName(tag, "en"), languageName(tag, tag)],
    disabled: data?.languages.languages.some((own) => own.toLowerCase() === tag.toLowerCase()) ?? false,
  }));
  const busy = running === null ? undefined : t("languages.busy");
  const suggested = data !== undefined && data.languages.languages.length === 0 ? documentLanguages(data.documents) : null;
  const adopt = (): void => {
    if (suggested === null) {
      return;
    }
    save("adopt", suggested.source, suggested.languages, () =>
      toastStore.show({ kind: "success", message: t("languages.adopted", { languages: namesOf(suggested.languages, language) }) }));
  };
  const differing = data?.documents.filter((document) => document.missing.length > 0 || document.extra.length > 0 || document.problem !== null) ?? [];

  return (
    <PlacePage icon={Languages} title={t("project.languages")} purpose={t("languages.purpose")}>
      {canManage ? null : <ReadOnlyNote>{t("languages.readOnly")}</ReadOnlyNote>}
      {failure === null ? null : <ErrorMessage error={failure} onRetry={() => setFailure(null)} />}
      <Section title={t("languages.title")} count={data?.languages.languages.length}>
        {overview.status === "loading" ? <Loading /> : null}
        {overview.status === "error" ? <ErrorMessage error={overview.error} /> : null}
        {data !== undefined && data.languages.languages.length === 0 && suggested === null ? (
          <Empty title={t("languages.none")} hint={canManage ? t("languages.noneHint") : undefined} />
        ) : null}
        {suggested === null ? null : (
          <div className="flex flex-col gap-3 py-1">
            <p className="text-ui text-text-secondary">
              {t("languages.suggestion", { languages: namesOf(suggested.languages, language), source: languageName(suggested.source, language) })}
            </p>
            {canManage ? (
              <div>
                <Button aria-busy={running === "adopt"} disabled={running !== null} disabledReason={busy} onClick={adopt}>
                  {t("languages.adopt")}
                </Button>
              </div>
            ) : null}
          </div>
        )}
        {data !== undefined && data.languages.languages.length > 0 ? (
          <PlainList>
            {data.languages.languages.map((tag) => {
              const source = tag === data.languages.source;
              return (
                <li key={tag} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-2.5">
                  <div className="flex min-w-0 flex-1 basis-56 flex-col">
                    <span className="flex items-center gap-2 text-ui font-medium" lang={tag}>
                      {languageName(tag, language)}
                      <span className="figures text-caption font-normal text-muted-foreground">{tag}</span>
                    </span>
                    {source ? (
                      <span className="flex items-center gap-1.5 text-caption text-text-secondary">
                        <PenLine aria-hidden className="size-3" />
                        {t("languages.source")} · {t("languages.sourceHint")}
                      </span>
                    ) : null}
                  </div>
                  {canManage && !source ? (
                    <div className="flex shrink-0 items-center gap-1">
                      <Button variant="tertiary" size="sm" disabled={running !== null} disabledReason={busy} onClick={() => makeSource(tag)}>
                        {t("languages.makeSource")}
                      </Button>
                      <Button
                        variant="destructive-inline"
                        size="sm"
                        aria-label={t("languages.removeLabel", { language: languageName(tag, language) })}
                        disabled={running !== null}
                        disabledReason={busy}
                        onClick={() => remove(tag)}
                      >
                        {t("languages.remove")}
                      </Button>
                    </div>
                  ) : null}
                </li>
              );
            })}
          </PlainList>
        ) : null}
        {canManage && data !== undefined ? (
          <form onSubmit={add} className="flex flex-col gap-1.5 pt-1">
            <Label htmlFor={fieldId}>{t("languages.field")}</Label>
            <div className="flex flex-wrap items-center gap-2">
              <Combobox
                id={fieldId}
                value={adding}
                options={options}
                onValueChange={(tag) => {
                  setAdding(tag);
                  setProblem(null);
                }}
                acceptTyped={typedLanguage}
                placeholder={t("languages.placeholder")}
                aria-invalid={problem === null ? undefined : true}
                aria-describedby={problem === null ? undefined : hintId}
                className="w-72 max-w-full"
              />
              <Button
                type="submit"
                variant={suggested === null ? "primary" : "secondary"}
                aria-busy={running === "add"} disabled={adding === null || running !== null} disabledReason={running === null ? undefined : busy}>
                {t("languages.add")}
              </Button>
            </div>
            {problem === null ? null : (
              <p id={hintId} role="alert" className="text-caption text-destructive">
                {problem}
              </p>
            )}
          </form>
        ) : null}
      </Section>
      {differing.length === 0 ? null : (
        <Section title={t("languages.differ")} count={differing.length} hint={t("languages.differHint")}>
          <PlainList>
            {differing.map((document) => (
              <li key={document.id} className="flex flex-wrap items-baseline gap-x-4 gap-y-1 py-2.5">
                <Link to={`/projects/${project.id}/documents/${document.id}`} className="flex min-w-0 flex-1 basis-48 text-ui font-medium underline-offset-4 hover:underline">
                  <DocumentName document={{ module: document.module, type: document.type, name: document.name, location: locations.get(document.id) ?? "" }} repeated={repeated} />
                </Link>
                <div className="flex flex-col gap-0.5 text-caption">
                  {document.missing.length > 0 ? (
                    <span className="flex items-center gap-1.5">
                      <StateIcon state="ATTENTION" />
                      {t("languages.lacks", { languages: namesOf(document.missing, language) })}
                    </span>
                  ) : null}
                  {document.extra.length > 0 ? (
                    <span className="text-text-secondary">{t("languages.extra", { languages: namesOf(document.extra, language) })}</span>
                  ) : null}
                  {document.problem !== null ? (
                    <span className="flex items-center gap-1.5">
                      <StateIcon state="PROBLEM" />
                      {document.languages === null ? t("languages.couldNot") : t("languages.notAdded")}
                    </span>
                  ) : null}
                </div>
              </li>
            ))}
          </PlainList>
        </Section>
      )}
    </PlacePage>
  );
}
