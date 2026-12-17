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
 * The question before a legal draft is published.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage, Input, languageName } from "@parison/ui";
import { useId, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { PublishError, PublishRequest } from "@/api/legal";
import { Field, TickRow } from "@/routes/account/agents/parts";
import { shownFailure } from "@/routes/account/security/ConfirmIdentity";
import { publishErrorsOf, publishReason } from "@/routes/server/legal/publishProblems";

/** How a draft is to be published, as the dialog collects it; the editor adds the text it is about. */
export type PublishChoice = Omit<PublishRequest, "revision">;

/**
 * The dialog that publishes a draft: whether everyone agrees again, the day it applies from and whether it becomes the
 * current version. Publishing cannot be undone, and the dialog says so.
 *
 * @param props - the draft and what to do
 * @returns the dialog
 */
export function PublishDialog({ label, firstVersion, needsAgreement, problems, onClose, onPublish }: {
  label: string;
  firstVersion: boolean;
  needsAgreement: boolean;
  problems: readonly PublishError[];
  onClose: () => void;
  onPublish: (publish: PublishChoice) => Promise<void>;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const [reagree, setReagree] = useState(true);
  const [effective, setEffective] = useState("");
  const [makeCurrent, setMakeCurrent] = useState(true);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const day = useRef<HTMLInputElement>(null);
  const submit = (): void => {
    // A half-typed day reads as none; it must not be dropped without a word.
    if (running || day.current?.reportValidity() === false) return;
    setRunning(true);
    setFailure(null);
    const choice: PublishChoice = { reagree, makeCurrent, ...(effective === "" ? {} : { effectiveAt: effective }) };
    onPublish(choice).catch((error: unknown) => {
      if (publishErrorsOf(error) === null) setFailure(shownFailure(error));
    }).finally(() => setRunning(false));
  };
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? undefined : onClose())}
      title={t("legal.publish.title", { label })}
      description={t("legal.publish.description")}
      onSubmit={submit}
      footer={(
        <>
          <Button type="button" variant="ghost" onClick={onClose}>{t("common.cancel")}</Button>
          <Button type="submit" variant="primary" disabled={running}>{running ? t("legal.publish.running") : t("legal.publish.confirm")}</Button>
        </>
      )}
    >
      <div className="flex flex-col gap-5">
        {needsAgreement && !firstVersion ? (
          <TickRow id={`${id}-reagree`} label={t("legal.publish.reagree")} hint={reagree ? t("legal.publish.reagreeOn") : t("legal.publish.reagreeOff")}
            checked={reagree} onChange={setReagree} />
        ) : null}
        <Field id={`${id}-effective`} label={t("legal.publish.effective")} hint={t("legal.publish.effectiveHint")}>
          <Input ref={day} id={`${id}-effective`} type="date" min="0001-01-01" max="9999-12-31" className="h-9 w-48 text-ui" value={effective} aria-describedby={`${id}-effective-hint`}
            onChange={(event) => setEffective(event.target.value)} />
        </Field>
        {!firstVersion ? (
          <TickRow id={`${id}-current`} label={t("legal.publish.makeCurrent")} hint={t("legal.publish.makeCurrentHint")} checked={makeCurrent} onChange={setMakeCurrent} />
        ) : null}
        {problems.length > 0 ? (
          <div role="alert" className="flex flex-col gap-1.5 rounded-[8px] border border-state-problem/40 bg-state-problem-wash px-3 py-2">
            <p className="text-ui font-medium text-state-problem-text">{t("legal.publish.refused")}</p>
            <ul className="flex flex-col gap-1">
              {problems.map((problem) => (
                <li key={problem.code + problem.message} className="text-ui text-pretty text-state-problem-text">
                  {problem.language ? <span className="font-medium">{languageName(problem.language, i18n.language)}: </span> : null}
                  {publishReason(problem, t)}
                </li>
              ))}
            </ul>
          </div>
        ) : null}
        {failure === null ? null : <ErrorMessage error={failure} />}
        <p className="text-ui text-pretty text-text-secondary">{t("legal.publish.final")}</p>
      </div>
    </Dialog>
  );
}
