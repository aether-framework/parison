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
 * The example scene as a person reads it, with the one way to copy it into the project.
 *
 * @packageDocumentation
 */

import { actionRef, stableId, useAction, useLanguage, useViewState } from "@parison/module-sdk";
import { Button, Dialog, StateIcon, useDescribeError } from "@parison/ui";
import { useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

import { EXAMPLE_WORDS, inLanguage } from "./example.ts";

/** Copies the example scene. */
const COPY_EXAMPLE = actionRef<{ readonly language: string; readonly attempt: string }, { readonly scene: string; readonly added: boolean }>("core.cutscene.copy_example", 1);

/** Keeps the words of a copied example in its three languages; a text that is there already stays as it is. */
const EXAMPLE_TEXTS = actionRef<{ readonly scene: string }, { readonly texts: number }>("core.cutscene.example_texts", 1);

/** What an unfinished copy keeps, so that trying again continues it instead of starting a second one. */
interface Open {
  /** The mark of the copy. */
  readonly attempt: string;
  /** The scene, once the server has made it. */
  readonly scene: string | null;
}

/** Where a copy stands. */
type Copying =
  | { readonly state: "running" }
  | { readonly state: "done"; readonly scene: string }
  | { readonly state: "failed" | "unsure" | "wordsFailed"; readonly reason: string };

/** The properties of {@link ExampleEntry}. */
export interface ExampleEntryProps {
  /** Whether the person may change the project, and so may copy. */
  readonly canEdit: boolean;
  /** Opens a scene of the project. */
  readonly onOpen?: (scene: string) => void;
}

/**
 * Offers the example scene: a button that opens a dialog to read it and, for those who may edit, to copy it. Nothing is
 * in the project before the person presses the copy button.
 *
 * @param props - the properties
 * @returns the entry
 */
export function ExampleEntry({ canEdit, onOpen }: ExampleEntryProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const describe = useDescribeError();
  const copyScene = useAction(COPY_EXAMPLE);
  const fill = useAction(EXAMPLE_TEXTS);
  const [shown, setShown] = useState(false);
  const [copying, setCopying] = useState<Copying | null>(null);
  // Kept across leaving the view, so asking again after a lost answer finds what the first try made.
  const [open, setOpen] = useViewState<Open | null>("example.open", null);
  const running = copying?.state === "running";
  const copy = async (): Promise<void> => {
    if (running) return;
    let kept: Open = open ?? { attempt: stableId(), scene: null };
    setOpen(kept);
    setCopying({ state: "running" });
    let stage: "failed" | "unsure" | "wordsFailed" = "unsure";
    try {
      if (kept.scene === null) {
        const made = await copyScene.run({ language, attempt: kept.attempt });
        kept = { ...kept, scene: made.scene };
        setOpen(kept);
      }
      // Also after a repeated copy: its first answer may have got lost before the words were kept, and keeping them
      // again changes nothing.
      stage = "wordsFailed";
      await fill.run({ scene: kept.scene ?? "" });
      setOpen(null);
      setCopying({ state: "done", scene: kept.scene ?? "" });
    } catch (error: unknown) {
      setCopying({ state: stage, reason: describe(error) });
    }
  };
  const label = running ? t("example.copying") : copying === null || copying.state === "done" ? t("example.copy") : t("example.again");
  return (
    <>
      <Button variant="link" size="sm" className="self-start" onClick={() => setShown(true)}>{t("example.open")}</Button>
      <Dialog
        open={shown}
        onOpenChange={setShown}
        title={t("example.title")}
        description={t("example.why")}
        size="lg"
        footer={<Button variant="secondary" onClick={() => setShown(false)}>{t("example.close")}</Button>}
      >
        <div className="flex flex-col gap-4">
          <section aria-label={t("example.steps")} className="flex flex-col gap-2">
            <h3 className="text-ui font-medium text-foreground">{t("example.steps")}</h3>
            <ol className="flex flex-col gap-2">
              {EXAMPLE_WORDS.steps.map((step) => {
                const who = EXAMPLE_WORDS.people.find((person) => person.id === step.who);
                const text = inLanguage(step.says, language);
                return (
                  <li key={step.id} className="text-ui text-pretty text-foreground">
                    {who === undefined ? t("example.wait", { text }) : (
                      <>
                        <span className="block text-caption font-medium text-text-secondary">{inLanguage(who.name, language)}</span>
                        {text}
                      </>
                    )}
                  </li>
                );
              })}
            </ol>
          </section>
          {canEdit ? (
            <section className="flex flex-col gap-3 border-t border-border pt-4">
              <p className="text-ui text-pretty text-text-secondary">{t("example.what")}</p>
              <div>
                {copying?.state === "done" && onOpen !== undefined ? (
                  <Button onClick={() => onOpen(copying.scene)}>{t("example.show")}</Button>
                ) : <Button onClick={() => void copy()} aria-disabled={running ? true : undefined}>{label}</Button>}
              </div>
            </section>
          ) : <p className="text-ui text-pretty text-text-secondary">{t("example.readOnly")}</p>}
          <div role="status" className="text-ui text-pretty text-foreground">
            {copying?.state === "done" ? (
              <p>{t("example.done")}</p>
            ) : copying !== null && copying.state !== "running" ? (
              <p className="flex items-start gap-2"><StateIcon state="problem" className="mt-0.5 shrink-0" />{t(`example.${copying.state}`, { reason: copying.reason })}</p>
            ) : null}
          </div>
        </div>
      </Dialog>
    </>
  );
}
