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
 * What a person typed into a legal draft that somebody else published or deleted meanwhile, and how to go on with it.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Input, Textarea } from "@parison/ui";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { createDraft, legalKeys, type AdminDocument } from "@/api/legal";
import { invalidate } from "@/data/resource";
import { Field } from "@/routes/account/agents/parts";
import { Section } from "@/routes/project/places/parts";
import { carried, changes, savedTexts, type Editing } from "@/routes/server/legal/draftEditing";
import { fieldName } from "@/routes/server/legal/DraftEditor";
import { forgetEditing, keepEditing, keptEditing, keptLabels, unsaved } from "@/routes/server/legal/draftStore";

/** What a version label may look like, as the server takes it. */
const LABEL = /^[\p{L}\p{N}][\p{L}\p{M}\p{N} ._+,()-]{0,63}$/u;

/**
 * Tells whether a text can be a version's label.
 *
 * @param label - the text, without white space around it
 * @returns `true` when the server takes it
 */
export function isLabel(label: string): boolean {
  return LABEL.test(label) && label.toLowerCase() !== "current";
}

/**
 * The unsaved texts of a document whose draft is gone, one section per draft.
 *
 * @param props - the document's slug, the document (absent once it is deleted), and what to do after a text was
 *   moved or discarded
 * @returns the sections, or `null` when nothing is left
 */
export function LeftTexts({ slug, document, onChange }: { slug: string; document?: AdminDocument; onChange: () => void }): ReactElement | null {
  const draft = document?.versions.find((version) => version.state === "DRAFT");
  const left = keptLabels(slug).filter((label) => label !== draft?.label).flatMap((label) => {
    const editing = keptEditing(slug, label);
    return editing === null || !unsaved(editing) ? [] : [{ label, editing }];
  });
  return left.length === 0 ? null : (
    <>
      {left.map(({ label, editing }) => (
        <LeftText key={label} slug={slug} label={label} editing={editing} document={document} draftLabel={draft?.label ?? null} onChange={onChange} />
      ))}
    </>
  );
}

/**
 * One unsaved text whose draft is gone: what the person changed, to read and copy, and the ways on: a new draft with
 * it, the draft there is now, or giving it up.
 *
 * @param props - the document, the label the text was written for, the text, the draft there is now and what to do
 *   after a change
 * @returns the section
 */
function LeftText({ slug, label, editing, document, draftLabel, onChange }: {
  slug: string;
  label: string;
  editing: Editing;
  document: AdminDocument | undefined;
  draftLabel: string | null;
  onChange: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const published = document?.versions.some((version) => version.label === label) ?? false;
  const [next, setNext] = useState(published ? "" : label);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const [asking, setAsking] = useState(false);
  const move = (to: string): void => {
    // First kept at the new place, then forgotten at the old one.
    const moved = carried(editing, !published);
    const stored = keepEditing(slug, to, moved);
    if (to !== label) {
      forgetEditing(slug, label);
      // A full storage has room for it now that the old copy is gone.
      if (!stored) keepEditing(slug, to, moved);
    }
    onChange();
  };
  const create = (): void => {
    const to = next.trim();
    setRunning(true);
    setFailure(null);
    createDraft(slug, published ? { label: to, copyFrom: label } : { label: to }).then(() => {
      move(to);
      invalidate(legalKeys.admin);
    }, setFailure).finally(() => setRunning(false));
  };
  const add = (to: string): void => {
    if (keptEditing(slug, to) !== null) {
      setBusy(true);
      return;
    }
    move(to);
  };
  const typed = next.trim();
  // The text saved by somebody else, where the person had not decided yet, is nowhere else any more.
  const texts = [
    ...changes(editing).map((change) => ({ ...change, theirs: false, index: 0 })),
    ...editing.conflicts.flatMap((conflict) => savedTexts(conflict).map((value, index) => ({ language: conflict.language, field: conflict.field, value, theirs: true, index }))),
  ];
  const title = t("legal.left.title", { label });
  return (
    <>
      <Section title={title} hint={document === undefined ? t("legal.left.documentGone") : published ? t("legal.left.published") : t("legal.left.deleted")}>
        <div className="flex flex-col gap-4">
          {texts.map(({ language, field, value, theirs, index }) => {
            const key = `${id}-${language}-${field}-${theirs ? `saved${index}` : "own"}`;
            const name = fieldName(language, field, t, i18n.language);
            return (
              <Field key={key} id={key} label={theirs ? t("legal.left.theirs", { field: name }) : name}>
                <Textarea id={key} readOnly lang={language || undefined} value={value} className={field === "body" ? "min-h-40 font-mono text-ui" : "min-h-9 text-ui"} rows={field === "body" ? 10 : 2} />
              </Field>
            );
          })}
          {document !== undefined && draftLabel === null ? (
            <form className="flex flex-wrap items-end gap-3" onSubmit={(event) => { event.preventDefault(); if (isLabel(typed) && !running) create(); }}>
              <div className="w-64">
                <Field id={`${id}-label`} label={t("legal.editor.label")} {...(typed === "" || isLabel(typed) ? {} : { hint: t("legal.editor.labelRule") })}>
                  <Input id={`${id}-label`} className="h-9 font-mono text-ui" maxLength={64} value={next} aria-invalid={typed !== "" && !isLabel(typed)}
                    onChange={(event) => setNext(event.target.value)} />
                </Field>
              </div>
              <Button type="submit" variant="secondary" disabled={running || !isLabel(typed)}>{t("legal.left.continue")}</Button>
            </form>
          ) : null}
          <div className="flex flex-wrap gap-3">
            {draftLabel === null ? null : <Button type="button" variant="secondary" onClick={() => add(draftLabel)}>{t("legal.left.add", { label: draftLabel })}</Button>}
            <Button type="button" variant="ghost" onClick={() => setAsking(true)}>{t("legal.left.discard")}</Button>
          </div>
          {busy ? <p role="status" className="text-ui text-pretty">{t("legal.left.saveFirst", { label: draftLabel ?? "" })}</p> : null}
          {failure === null ? null : <ErrorMessage error={failure} />}
        </div>
      </Section>
      <ConfirmDialog
        request={asking ? { title: t("legal.left.discardTitle", { label }), description: t("legal.left.discardText"), confirmLabel: t("legal.left.discard"), destructive: true } : null}
        onResolve={(confirmed) => {
          setAsking(false);
          if (confirmed) {
            forgetEditing(slug, label);
            onChange();
          }
        }}
      />
    </>
  );
}
