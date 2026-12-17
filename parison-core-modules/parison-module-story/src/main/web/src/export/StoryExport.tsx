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
 * The place where the story leaves as a file: what it is for, how it reads, and the download.
 *
 * @packageDocumentation
 */

import { useLanguage, useViewState } from "@parison/module-sdk";
import { Button, ErrorMessage, Loading, Select, StateIcon, cn } from "@parison/ui";
import { Download } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { FilePreview } from "./FilePreview.tsx";
import { download } from "./download.ts";
import { exportMessages } from "./messages.ts";
import { FILE_LANGUAGES, STORY_FILES } from "./requests.ts";
import type { FileLanguage, StoryFileKind } from "./requests.ts";
import { useStoryFile } from "./useStoryFile.ts";

/** The languages of a file, each by its own name. */
const LANGUAGES = [
  { value: "en", label: "English", lang: "en" },
  { value: "de", label: "Deutsch", lang: "de" },
  { value: "ja", label: "日本語", lang: "ja" },
] as const;

/**
 * Finds the file a remembered choice stands for.
 *
 * @param value - what the view remembers
 * @returns the file; the first one for a choice there is not
 */
function kindOf(value: string): StoryFileKind {
  return STORY_FILES.find((kind) => kind === value) ?? "pitch";
}

/**
 * Finds the first language of a file among some.
 *
 * @param values - the remembered choice, then the language of the person
 * @returns the language; English if there is none
 */
function languageOf(...values: readonly string[]): FileLanguage {
  for (const value of values) {
    const found = FILE_LANGUAGES.find((language) => value === language || value.startsWith(`${language}-`));
    if (found !== undefined) return found;
  }
  return "en";
}

/**
 * Lets the person choose a file, shows how it reads and downloads it.
 *
 * @returns the place
 */
export function StoryExport(): ReactElement {
  const t = exportMessages.useT();
  const id = useId();
  const own = useLanguage();
  const [chosenKind, setKind] = useViewState<string>("export.file", "");
  const [chosenLanguage, setLanguage] = useViewState<string>("export.language", "");
  const kind = kindOf(chosenKind);
  const language = languageOf(chosenLanguage, own);
  const { file, writing, error, write } = useStoryFile(kind, language);
  const [saving, setSaving] = useState(false);
  const [outcome, setOutcome] = useState<string | null>(null);
  /** Writes the file once more, so that it holds the latest change, shows it and saves it. */
  const save = (): void => {
    if (saving) return;
    setSaving(true);
    setOutcome(null);
    void write().then((written) => {
      if (written !== null) download(written);
      setOutcome(written === null ? t("export.notDownloaded") : t("export.downloaded", { name: written.name }));
    }).finally(() => setSaving(false));
  };
  return (
    <div className="@container h-full min-h-0 overflow-auto">
      <div className="grid gap-8 px-5 py-6 sm:px-8 @3xl:grid-cols-[19rem_minmax(0,1fr)] @3xl:gap-10">
        <div className="flex flex-col gap-6 self-start @3xl:sticky @3xl:top-6">
          <div className="flex flex-col gap-2">
            <h1 className="text-title text-balance text-foreground">{t("export.title")}</h1>
            <p className="text-ui text-pretty text-text-secondary">{t("export.why")}</p>
          </div>
          <fieldset className="flex flex-col gap-2">
            <legend className="text-ui pb-2 font-medium text-foreground">{t("export.which")}</legend>
            {STORY_FILES.map((each) => (
              <label key={each} className={cn("flex cursor-pointer items-start gap-3 rounded-md border px-3 py-2.5 text-foreground has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ring", each === kind ? "border-primary bg-primary/8" : "border-field-edge hover:bg-glass-hover")}>
                <input
                  type="radio"
                  name={`${id}-file`}
                  value={each}
                  checked={each === kind}
                  aria-labelledby={`${id}-${each}`}
                  aria-describedby={`${id}-${each}-for`}
                  className="mt-0.5 size-4 shrink-0 accent-[var(--primary)] outline-none"
                  onChange={() => {
                    setOutcome(null);
                    setKind(each);
                  }}
                />
                <span className="flex min-w-0 flex-col gap-0.5">
                  <span id={`${id}-${each}`} className="text-ui font-semibold">{t(`export.${each}`)}</span>
                  <span id={`${id}-${each}-for`} className="text-ui text-pretty text-text-secondary">{t(`export.${each}For`)}</span>
                </span>
              </label>
            ))}
          </fieldset>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={`${id}-language`} className="text-ui font-medium text-foreground">{t("export.language")}</label>
            <Select
              id={`${id}-language`}
              value={language}
              onValueChange={(next) => {
                setOutcome(null);
                setLanguage(next);
              }}
              options={LANGUAGES}
              aria-describedby={`${id}-language-hint`}
              className="w-full"
            />
            <p id={`${id}-language-hint`} className="text-ui text-text-secondary">{t("export.languageHint")}</p>
          </div>
          <div className="flex flex-col gap-2">
            <Button className="self-start" disabled={file === null} aria-disabled={saving ? true : undefined} onClick={save}>
              <Download aria-hidden />
              {file === null ? t("export.downloadFirst") : t("export.download", { name: file.name })}
            </Button>
            <p role="status" className="text-ui min-h-[1lh] text-text-secondary">
              {file !== null && writing ? t("export.updating") : outcome}
            </p>
          </div>
        </div>
        <div className="flex min-w-0 flex-col gap-4 border-border max-@3xl:border-t max-@3xl:pt-6 @3xl:border-s @3xl:ps-10">
          {file === null ? null : error !== null ? (
            <div role="alert" className="text-ui flex flex-wrap items-center gap-2 text-foreground">
              <StateIcon state="problem" className="shrink-0" />
              <span>{t("export.stale")}</span>
              <Button variant="secondary" size="sm" onClick={() => void write()}>{t("export.again")}</Button>
            </div>
          ) : file.complete ? null : (
            <p className="text-ui flex items-start gap-2 text-foreground">
              <StateIcon state="problem" className="mt-0.5 shrink-0" />
              {t("export.incomplete")}
            </p>
          )}
          {file !== null ? <FilePreview name={file.name} text={file.text} language={language} />
            : error === null ? <Loading pane /> : <ErrorMessage error={error} onRetry={() => void write()} />}
        </div>
      </div>
    </div>
  );
}
