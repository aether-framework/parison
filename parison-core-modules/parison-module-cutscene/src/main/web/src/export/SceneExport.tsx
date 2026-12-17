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
 * The export of a scene, in the panel about it: the formats, the download, and what was refused or noticed on the way.
 *
 * @packageDocumentation
 */

import { useAction, useLanguage, useViewState } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { focusSoon, focusStep } from "../details/problems/goTo.ts";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import { answerOf, archiveName, download, notesOf } from "./files.ts";
import type { ExportNote } from "./files.ts";
import { EXPORT, FORMATS, OPEN_FORMAT, wordsIn } from "./requests.ts";
import type { ExportFormat } from "./requests.ts";

/** What the export is given. */
export interface SceneExportProps extends Pick<PlaceProps, "id" | "name" | "scene" | "here" | "say"> {
  /** Opens the details of the marked step. */
  readonly openDetails: () => void;
  /** Saves the person's edits; the export reads the stored scene. */
  readonly save: () => Promise<unknown>;
}

/** What the export shows after the last attempt. */
type Shown =
  | { readonly kind: "idle" }
  | { readonly kind: "failed" }
  | { readonly kind: "written"; readonly file: string; readonly notes: readonly ExportNote[] }
  | { readonly kind: "refused"; readonly format: string; readonly reason: string; readonly instead: string | null; readonly steps: readonly string[] }
  | { readonly kind: "flashing"; readonly format: string; readonly token: string; readonly reason: string; readonly again: boolean };

/**
 * Shows the formats and exports the scene in the chosen one.
 *
 * @remarks
 * A refusal names its steps, each a button that goes there. Strong flashing is asked once in words; the yes is kept
 * for the scene while the editor is open and sent with every export, so the server asks again only when the
 * flashing changed. The button stays focusable while it works and does nothing more until the answer is in.
 *
 * @param props - the scene and the ways to its steps
 * @returns the export section
 */
export function SceneExport({ id, name, scene, here, say, openDetails, save }: SceneExportProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const key = useId();
  const exporter = useAction(EXPORT);
  const lister = useAction(FORMATS);
  const [listed, setListed] = useState<readonly ExportFormat[] | "loading" | "failed">("loading");
  const [chosen, setChosen] = useViewState("exportFormat", OPEN_FORMAT);
  const [confirmed, setConfirmed] = useViewState<string | null>("exportFlashing", null);
  const [shown, setShown] = useState<Shown>({ kind: "idle" });
  const [busy, setBusy] = useState(false);
  const working = useRef(false);
  const asking = useRef<HTMLElement>(null);
  const listRun = lister.run;

  useEffect(() => {
    let current = true;
    listRun({}).then(
      (answer) => current && setListed(answer.formats.length === 0 ? "failed" : answer.formats),
      () => current && setListed("failed"),
    );
    return () => {
      current = false;
    };
  }, [listRun]);

  const opened: ExportFormat = { name: OPEN_FORMAT, title: { [language]: t("export.open") }, description: { [language]: t("export.openHint") } };
  const formats = Array.isArray(listed) ? listed : [opened];
  const format = formats.some((each) => each.name === chosen) ? chosen : OPEN_FORMAT;
  const titleOf = (named: string): string => wordsIn(formats.find((each) => each.name === named)?.title, language) || named;

  const exportAs = async (named: string, flashing: string | null): Promise<void> => {
    if (working.current) return;
    working.current = true;
    setBusy(true);
    setShown({ kind: "idle" });
    try {
      await save();
      const answered = await exporter.run({ scene: id, format: named, ...(flashing === null ? {} : { flashing }) });
      const answer = answerOf(answered);
      if (answer.kind === "written") {
        const file = archiveName(scene.key.trim() === "" ? name : scene.key, answered.format);
        download(file, answer.files);
        setShown({ kind: "written", file, notes: notesOf(answer.files, language) });
      } else if (answer.kind === "flashing") {
        setShown({ kind: "flashing", format: named, token: answer.token, reason: wordsIn(answer.reason, language), again: flashing !== null });
        focusSoon(() => asking.current);
      } else {
        setShown({ kind: "refused", format: named, reason: wordsIn(answer.reason, language), instead: answer.instead, steps: answer.steps });
      }
    } catch {
      setShown({ kind: "failed" });
    } finally {
      working.current = false;
      setBusy(false);
    }
  };

  const labelOf = (step: string): string | null => {
    const found = scene.steps.find((each) => isObject(each) && each.id === step);
    return found === undefined ? null : say(found) || step;
  };
  const goTo = (step: string): void => {
    here.mark([step]);
    openDetails();
    focusStep(step);
  };
  const stepButtons = (steps: readonly string[]): ReactElement | null => {
    const known = steps.filter((step) => labelOf(step) !== null);
    const gone = steps.length > known.length;
    if (steps.length === 0) return null;
    return (
      <ul className="flex flex-col items-start">
        {known.map((step) => (
          <li key={step}>
            <Button type="button" variant="link" size="sm" className="h-auto min-h-6 max-w-full py-1 text-start whitespace-normal" onClick={() => goTo(step)}>
              {t("export.step", { step: labelOf(step) ?? step })}
            </Button>
          </li>
        ))}
        {gone ? <li className="text-ui py-1 text-text-secondary">{t("export.step", { step: t("export.gone") })}</li> : null}
      </ul>
    );
  };

  return (
    <section aria-labelledby={`${key}-heading`} className="flex flex-col gap-3 border-t border-border pt-4">
      <h3 id={`${key}-heading`} className="text-ui font-semibold text-foreground">
        {t("export.heading")}
      </h3>
      <p className="text-caption max-w-prose text-text-secondary">{t("export.intro")}</p>
      <fieldset className="flex flex-col gap-2">
        <legend className="text-ui mb-1 text-foreground">{t("export.format")}</legend>
        {formats.map((each) => {
          const description = wordsIn(each.description, language);
          return (
            <label key={each.name} className="flex cursor-pointer items-start gap-2">
              <input type="radio" name={`${key}-format`} value={each.name} checked={format === each.name} onChange={() => setChosen(each.name)} aria-describedby={description === "" ? undefined : `${key}-${each.name}`} className="mt-1 accent-[var(--primary)]" />
              <span className="flex flex-col gap-0.5">
                <span className="text-ui text-foreground">{titleOf(each.name)}</span>
                {description === "" ? null : (
                  <span id={`${key}-${each.name}`} className="text-caption max-w-prose text-text-secondary">
                    {description}
                  </span>
                )}
              </span>
            </label>
          );
        })}
        {listed === "loading" ? <p className="text-caption text-text-secondary">{t("export.loading")}</p> : null}
        {listed === "failed" ? <p className="text-caption text-text-secondary">{t("export.noList")}</p> : null}
      </fieldset>
      <div>
        <Button type="button" variant="secondary" aria-disabled={busy} onClick={() => void exportAs(format, confirmed)}>
          {busy ? t("export.running") : t("export.run")}
        </Button>
      </div>
      {shown.kind === "flashing" ? (
        <section
          ref={asking}
          tabIndex={-1}
          role="group"
          aria-labelledby={`${key}-flashing`}
          className="flex flex-col gap-2 rounded-md border border-border px-4 py-3 outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <h4 id={`${key}-flashing`} className="text-ui font-semibold text-foreground">
            {t("export.flashing")}
          </h4>
          {shown.again ? <p className="text-ui text-foreground">{t("export.flashingAgain")}</p> : null}
          {shown.reason === "" ? null : <p className="text-ui text-foreground">{shown.reason}</p>}
          <p className="text-caption max-w-prose text-text-secondary">{t("export.flashingWhy")}</p>
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="secondary"
              aria-disabled={busy}
              onClick={() => {
                setConfirmed(shown.token);
                void exportAs(shown.format, shown.token);
              }}
            >
              {t("export.flashingYes")}
            </Button>
            <Button type="button" variant="ghost" onClick={() => setShown({ kind: "idle" })}>
              {t("export.flashingNo")}
            </Button>
          </div>
          <p className="text-caption text-text-secondary">{t("export.flashingKept")}</p>
        </section>
      ) : null}
      {shown.kind === "refused" ? (
        <div role="alert" className="flex flex-col gap-1">
          <p className="text-ui font-semibold text-foreground">{t("export.refused", { format: titleOf(shown.format) })}</p>
          {shown.reason === "" ? null : <p className="text-ui max-w-prose text-foreground">{shown.reason}</p>}
          {stepButtons(shown.steps)}
          {shown.instead === null ? null : (
            <div>
              <Button type="button" variant="secondary" aria-disabled={busy} onClick={() => void exportAs(shown.instead ?? OPEN_FORMAT, confirmed)}>
                {t("export.instead", { format: titleOf(shown.instead) })}
              </Button>
            </div>
          )}
        </div>
      ) : null}
      <div role="status" className="flex flex-col gap-1">
        {shown.kind === "failed" ? <p className="text-ui text-foreground">{t("export.failed")}</p> : null}
        {shown.kind === "written" ? (
          <>
            <p className="text-ui text-foreground">{t("export.downloading", { file: shown.file })}</p>
            <p className="text-ui text-foreground">{shown.notes.length === 0 ? t("export.noNotes") : t("export.notes")}</p>
          </>
        ) : null}
      </div>
      {shown.kind === "written" && shown.notes.length > 0 ? (
        <ul className="flex flex-col gap-2">
          {shown.notes.map((note, index) => (
            <li key={`${note.code} ${String(index)}`} className="flex flex-col">
              <p className="text-ui max-w-prose text-foreground">{note.text === "" ? note.code : note.text}</p>
              {stepButtons(note.steps)}
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}
