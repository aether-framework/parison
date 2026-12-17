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
 * The editor of a legal draft: its texts per language with a preview, what to do when somebody else saved it
 * meanwhile, saving, deleting and publishing.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Input, languageName, Tabs, Textarea, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import type { TFunction } from "i18next";
import { Check, Info, RefreshCw, TriangleAlert } from "lucide-react";
import { useCallback, useEffect, useId, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { deleteDraft, legalKeys, publishDraft, saveDraft, type AdminDocument, type AdminVersion, type PublishError } from "@/api/legal";
import { invalidate } from "@/data/resource";
import { LANGUAGES } from "@/i18n/i18n";
import { Field } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { Section } from "@/routes/project/places/parts";
import { changes, discarded, edit, fieldOf, present, receive, resolve, saved, seen, sending, start, textsOf, type Conflict, type DraftField, type Editing } from "@/routes/server/legal/draftEditing";
import { forgetEditing, keepEditing, keptEditing, putVersion, staleVersionOf, unsaved } from "@/routes/server/legal/draftStore";
import { LegalPreview } from "@/routes/server/legal/Preview";
import { PublishDialog, type PublishChoice } from "@/routes/server/legal/PublishDialog";
import { publishErrorsOf, publishReason } from "@/routes/server/legal/publishProblems";
import { SaveRow, useUnsaved } from "@/routes/server/signIn/unsaved";

/**
 * Thrown when a save or a publish stopped because somebody else changed the draft; the editor already shows what
 * changed, so there is no further failure to show.
 */
class ChangedMeanwhile extends Error {}

/**
 * Names a field of a draft, such as "English: Text".
 *
 * @param language - the language, empty for the change note
 * @param field - the field
 * @param t - the translation
 * @param shown - the interface language
 * @returns the name
 */
export function fieldName(language: string, field: DraftField, t: TFunction, shown: string): string {
  return field === "note" ? t("legal.editor.noteName") : t("legal.conflict.field", { language: languageName(language, shown), field: t(`legal.editor.${field}`) });
}

/**
 * The languages a draft is written in: those of the interface, then any other it has.
 *
 * @param editing - the editing
 * @returns the codes
 */
function languagesOf(editing: Editing): string[] {
  return [...new Set([...LANGUAGES.map((language) => language.code), ...Object.keys(editing.base.texts), ...Object.keys(editing.mine.texts)])];
}

/**
 * The draft: a tab per language with title, summary and text beside its preview, the change note, saving, deleting
 * and publishing.
 *
 * @remarks
 * What is typed is kept in the browser with every change, so a reload or an expired session gives it back. A save,
 * a delete and a publish name the revision the person has on screen; when the server holds another one, its text is
 * merged in, and a field both changed waits for the person's decision.
 *
 * @param props - the document, the draft and whether it would be the first published version
 * @returns the section
 */
export function DraftEditor({ document, draft, firstVersion }: { document: AdminDocument; draft: AdminVersion; firstVersion: boolean }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const { slug } = document;
  const { label } = draft;
  const [editing, setEditing] = useState<Editing>(() => {
    const kept = keptEditing(slug, label);
    return kept === null ? start(draft) : receive(kept, draft);
  });
  const [restored, setRestored] = useState(() => unsaved(editing));
  // The same editing, known at once: an answer that arrives decides on what is typed by then.
  const latest = useRef(editing);
  const here = useRef(false);
  const [lost, setLost] = useState(false);
  const [tab, setTab] = useState(() => languagesOf(editing).find((code) => present(editing.mine.texts[code])) ?? "en");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [publishing, setPublishing] = useState(false);
  const [problems, setProblems] = useState<PublishError[]>([]);
  // The revision the person was asked about deleting.
  const [deleting, setDeleting] = useState<{ revision: string; request: ConfirmDialogRequest } | null>(null);
  const { guard, dialog } = useConfirmIdentity();

  const update = useCallback((step: (before: Editing) => Editing): Editing => {
    // An editor that is gone must not write over what its successor keeps; that one learns of a late save by itself.
    if (!here.current) {
      return latest.current;
    }
    const before = latest.current;
    const next = step(before);
    if (next === before) {
      return next;
    }
    latest.current = next;
    setEditing(next);
    setLost(!keepEditing(slug, label, next));
    if (next.news !== before.news && next.news.length > 0) {
      // Nobody publishes or deletes a text that changed behind the question.
      setPublishing(false);
      setDeleting(null);
    }
    return next;
  }, [slug, label]);
  useEffect(() => {
    here.current = true;
    setLost(!keepEditing(slug, label, latest.current));
    return () => {
      here.current = false;
    };
  }, [slug, label]);
  useEffect(() => {
    update((before) => receive(before, draft));
  }, [update, draft]);

  const { mine, conflicts } = editing;
  const languages = languagesOf(editing);
  const dirty = unsaved(editing);
  const name = t("legal.editor.draft", { label });
  useUnsaved(name, dirty, () => {
    here.current = false;
    // Only the person's text is given up; what others changed is still to be seen.
    keepEditing(slug, label, discarded(latest.current));
  });
  const untitled = textsOf(mine).filter((text) => text.title === "").map((text) => languageName(text.language, i18n.language));
  const blocked = conflicts.length > 0 ? t("legal.conflict.decideFirst")
    : untitled.length > 0 ? t("legal.editor.needsTitle", { languages: untitled.join(", ") })
    : null;
  const unseen = editing.news.length > 0;
  const changed = new Intl.ListFormat(i18n.language, { type: "conjunction" })
    .format(editing.news.map((place) => fieldName(place.language, place.field, t, i18n.language)));

  const type = (language: string, field: DraftField, value: string): void => {
    update((before) => edit(before, language, field, value));
    // A reason given for this language no longer describes what is written once it is edited.
    setProblems((before) => (before.some((problem) => problem.language === language) ? before.filter((problem) => problem.language !== language) : before));
  };

  /**
   * Takes in what a refusal says the draft is now.
   *
   * @param error - the failure
   * @returns the editing with it; any other failure is thrown on
   */
  const takeIn = (error: unknown): Editing => {
    const now = staleVersionOf(error);
    if (now === null) {
      throw error;
    }
    if (now.state !== "DRAFT") {
      toastStore.show({ kind: "info", message: t("legal.editor.publishedMeanwhile", { label }) });
      setPublishing(false);
      invalidate(legalKeys.admin);
      throw new ChangedMeanwhile();
    }
    const next = update((before) => receive(before, now, true));
    putVersion(slug, now);
    return next;
  };

  /**
   * Saves what is typed over the revision on screen.
   *
   * @returns the revision it became
   */
  const save = async (): Promise<string> => {
    const { news } = latest.current;
    for (let again = false; ; again = true) {
      const { revision: over, mine: sent } = latest.current;
      update(sending);
      try {
        const answer = await saveDraft(slug, label, { revision: over, changeNote: sent.note.trim(), texts: textsOf(sent) });
        const revision = answer.revision ?? "";
        update((before) => saved(before, over, sent, revision));
        putVersion(slug, answer);
        return revision;
      } catch (error) {
        const next = takeIn(error);
        // Only an earlier save of this editor, whose answer was lost, is in between: nothing new to be shown.
        if (again || next.news !== news || next.conflicts.length > 0) {
          throw new ChangedMeanwhile();
        }
        if (changes(next).length === 0) {
          return next.revision;
        }
      }
    }
  };
  const fail = (error: unknown): void => {
    if (!(error instanceof ChangedMeanwhile)) {
      setFailure(shownFailure(error));
      // The draft may be gone; the page then shows what was typed on its own.
      invalidate(legalKeys.adminDocuments);
    }
  };
  const onSave = (): void => {
    if (blocked !== null) return;
    setRunning(true);
    setFailure(null);
    save().then(() => {
      setRestored(false);
      toastStore.show({ kind: "success", message: t("legal.editor.saved") });
    }, fail).finally(() => setRunning(false));
  };
  const onDelete = (revision: string): void => {
    setFailure(null);
    guard(() => deleteDraft(slug, label, revision)).then(() => {
      here.current = false;
      forgetEditing(slug, label);
      invalidate(legalKeys.admin);
    }, (error: unknown) => {
      try {
        takeIn(error);
      } catch (other) {
        fail(other);
      }
    });
  };
  const onPublish = async (choice: PublishChoice): Promise<void> => {
    setProblems([]);
    try {
      const revision = changes(latest.current).length > 0 ? await save() : latest.current.revision;
      try {
        await guard(() => publishDraft(slug, label, { ...choice, revision }));
      } catch (error) {
        const reasons = publishErrorsOf(error);
        if (reasons === null) {
          takeIn(error);
          throw new ChangedMeanwhile();
        }
        setProblems(reasons);
        const first = reasons.find((reason) => reason.language && languages.includes(reason.language));
        if (first?.language) setTab(first.language);
        throw error;
      }
    } catch (error) {
      if (!(error instanceof ChangedMeanwhile)) {
        // The draft may be gone; the page then shows what was typed on its own.
        if (publishErrorsOf(error) === null) invalidate(legalKeys.adminDocuments);
        throw error;
      }
      setPublishing(false);
      return;
    }
    invalidate(legalKeys.admin);
    invalidate(legalKeys.root);
    setPublishing(false);
    toastStore.show({ kind: "success", message: t("legal.editor.published", { label }) });
  };
  const discard = (): void => {
    setRestored(false);
    setProblems([]);
    update(discarded);
  };
  const problemsIn = (code: string): PublishError[] => problems.filter((problem) => problem.language === code);
  return (
    <Section title={name} hint={t("legal.editor.draftHint")}>
      <form className="flex flex-col gap-5" noValidate onSubmit={(event) => { event.preventDefault(); onSave(); }}>
        {restored && dirty ? (
          <Notice action={<Button type="button" variant="secondary" size="sm" onClick={discard}>{t("legal.editor.discardRestored")}</Button>}>
            {t("legal.editor.restored")}
          </Notice>
        ) : null}
        {lost ? <Notice problem action={null}>{t("legal.editor.notKept")}</Notice> : null}
        {unseen || conflicts.length > 0 ? (
          <Notice action={conflicts.length > 0 ? null
            : <Button type="button" variant="secondary" size="sm" onClick={() => update(seen)}>{t("legal.conflict.seen")}</Button>}>
            {unseen ? t("legal.conflict.news", { fields: changed }) : null} {conflicts.length > 0 ? t("legal.conflict.decide", { count: conflicts.length }) : t("legal.conflict.merged")}
          </Notice>
        ) : null}
        {conflicts.map((conflict) => (
          <ConflictChoice key={`${conflict.language}/${conflict.field}`} conflict={conflict} mine={fieldOf(mine, conflict.language, conflict.field)}
            onChoose={(choice) => update((before) => resolve(before, conflict, choice))} />
        ))}
        <Tabs.Root value={tab} onValueChange={setTab}>
          <Tabs.List aria-label={t("legal.editor.languages")}>
            {languages.map((code) => (
              <Tabs.Trigger key={code} value={code} className="gap-1.5">
                {languageName(code, i18n.language)}
                {problemsIn(code).length > 0 || conflicts.some((conflict) => conflict.language === code)
                  ? <TriangleAlert aria-label={t("legal.editor.hasProblems")} className="size-3.5 text-state-problem" />
                  : editing.news.some((place) => place.language === code)
                  ? <RefreshCw aria-label={t("legal.editor.hasNews")} className="size-3.5 text-accent-text" />
                  : present(mine.texts[code]) ? <Check aria-label={t("legal.editor.hasText")} className="size-3.5 text-text-secondary" />
                  : null}
              </Tabs.Trigger>
            ))}
          </Tabs.List>
          {languages.map((code) => {
            const text = mine.texts[code] ?? { title: "", summary: "", body: "" };
            const own = problemsIn(code);
            return (
              <Tabs.Content key={code} value={code} className="flex flex-col gap-4 pt-4">
                {!present(text) ? <p className="text-ui text-pretty text-text-secondary">{t("legal.editor.emptyLanguage", { language: languageName(code, i18n.language) })}</p> : null}
                <div className="grid gap-4 sm:grid-cols-2">
                  <Field id={`${id}-${code}-title`} label={t("legal.editor.title")}>
                    <Input id={`${id}-${code}-title`} lang={code} className="h-9 text-ui" maxLength={120} value={text.title}
                      aria-invalid={present(text) && text.title.trim() === ""} onChange={(event) => type(code, "title", event.target.value)} />
                  </Field>
                  <Field id={`${id}-${code}-summary`} label={t("legal.editor.summary")} hint={t("legal.editor.summaryHint")}>
                    <Input id={`${id}-${code}-summary`} lang={code} className="h-9 text-ui" maxLength={600} value={text.summary}
                      aria-describedby={`${id}-${code}-summary-hint`} onChange={(event) => type(code, "summary", event.target.value)} />
                  </Field>
                </div>
                <div className="grid gap-4 lg:grid-cols-2">
                  <div className="flex min-w-0 flex-col gap-1.5">
                    <Field id={`${id}-${code}-body`} label={t("legal.editor.body")} hint={t("legal.editor.bodyHint")}>
                      <Textarea id={`${id}-${code}-body`} lang={code} className="min-h-[24rem] font-mono text-ui" value={text.body}
                        aria-invalid={own.length > 0} aria-describedby={own.length > 0 ? `${id}-${code}-problems` : `${id}-${code}-body-hint`}
                        onChange={(event) => type(code, "body", event.target.value)} />
                    </Field>
                    {own.length > 0 ? (
                      <ul id={`${id}-${code}-problems`} className="flex flex-col gap-1">
                        {own.map((problem) => (
                          <li key={problem.code + problem.message} className="flex items-start gap-2 text-caption text-state-problem-text">
                            <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
                            {publishReason(problem, t)}
                          </li>
                        ))}
                      </ul>
                    ) : null}
                  </div>
                  <div className="flex min-w-0 flex-col gap-1.5">
                    <p className="text-ui font-medium">{t("legal.editor.preview")}</p>
                    <div aria-label={t("legal.editor.preview")} role="region" className="min-h-[24rem] overflow-auto rounded-[8px] border border-border/70 px-4 py-3">
                      <LegalPreview source={text.body} lang={code} />
                    </div>
                  </div>
                </div>
              </Tabs.Content>
            );
          })}
        </Tabs.Root>
        {!firstVersion ? (
          <Field id={`${id}-note`} label={t("legal.editor.changeNote")} hint={t("legal.editor.changeNoteHint")}>
            <Textarea id={`${id}-note`} className="min-h-20 text-ui" maxLength={500} value={mine.note} aria-describedby={`${id}-note-hint`}
              onChange={(event) => type("", "note", event.target.value)} />
          </Field>
        ) : null}
        {problems.filter((problem) => !problem.language || !languages.includes(problem.language)).map((problem) => (
          <p key={problem.code + problem.message} className="flex items-start gap-2 text-ui text-state-problem-text">
            <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            {publishReason(problem, t)}
          </p>
        ))}
        <div className="flex flex-wrap items-start gap-3">
          <div className="flex-1">
            <SaveRow label={t("legal.editor.save")} running={running} busy={running || publishing} dirty={dirty} blocked={blocked}
              failure={failure === null ? null : <ErrorMessage error={failure} />} />
          </div>
          <Button type="button" variant="ghost" disabled={running} onClick={() => setDeleting({
            revision: latest.current.revision,
            request: {
              title: t("legal.editor.deleteDraft", { label }),
              description: t("legal.editor.deleteDraftHint"),
              confirmLabel: t("legal.editor.deleteDraftConfirm"),
              destructive: true,
            },
          })}>
            {t("legal.editor.deleteDraftConfirm")}
          </Button>
          <Button type="button" variant="primary" disabled={blocked !== null || unseen || running}
            aria-describedby={blocked === null && unseen ? `${id}-unseen` : undefined} onClick={() => setPublishing(true)}>
            {t("legal.editor.publish")}
          </Button>
        </div>
        {blocked === null && unseen ? <p id={`${id}-unseen`} className="text-caption text-pretty text-muted-foreground">{t("legal.conflict.seeFirst")}</p> : null}
      </form>
      <ConfirmDialog request={deleting?.request ?? null} onResolve={(confirmed) => {
        setDeleting(null);
        if (confirmed && deleting !== null) onDelete(deleting.revision);
      }} />
      {publishing ? (
        <PublishDialog label={label} firstVersion={firstVersion} needsAgreement={document.needsAgreement} problems={problems}
          onClose={() => setPublishing(false)} onPublish={onPublish} />
      ) : null}
      {dialog}
    </Section>
  );
}

/**
 * A sentence about the draft that the person has to know before they go on, with what they can do about it.
 *
 * @param props - the sentence, the action, `null` for none, and whether the sentence warns of a problem
 * @returns the notice
 */
function Notice({ children, action, problem = false }: { children: ReactNode; action: ReactNode; problem?: boolean }): ReactElement {
  return (
    <div role="status" className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-[8px] border border-border px-3 py-2.5">
      {problem ? <TriangleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" /> : <Info aria-hidden className="size-4 shrink-0 text-accent-text" />}
      <p className="min-w-0 flex-1 basis-64 text-ui text-pretty">{children}</p>
      {action}
    </div>
  );
}

/**
 * A field both people changed: the two texts side by side, and which one stays.
 *
 * @param props - the field, the person's own text and what to do with the choice
 * @returns the question
 */
function ConflictChoice({ conflict, mine, onChoose }: { conflict: Conflict; mine: string; onChoose: (choice: "mine" | "theirs" | number) => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const sides = [
    { choice: "mine", title: t("legal.conflict.yours"), text: mine, button: t("legal.conflict.keepMine") },
    { choice: "theirs", title: t("legal.conflict.saved"), text: conflict.theirs, button: t("legal.conflict.useSaved") },
    ...(conflict.later ?? []).map((text, index) => ({ choice: index, title: t("legal.conflict.savedLater"), text, button: t("legal.conflict.useLater") })),
  ] as const;
  return (
    <div role="group" aria-labelledby={`${id}-field`} className="flex flex-col gap-3 border-y border-border/70 py-4">
      <h3 id={`${id}-field`} className="flex items-center gap-2 text-ui font-semibold">
        <TriangleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" />
        {fieldName(conflict.language, conflict.field, t, i18n.language)}
      </h3>
      <div className="grid gap-4 lg:grid-cols-2">
        {sides.map((side) => (
          <div key={side.choice} className="flex min-w-0 flex-col items-start gap-2">
            <p id={`${id}-${side.choice}`} className="text-ui font-medium">{side.title}</p>
            <div role="region" aria-labelledby={`${id}-${side.choice}`} tabIndex={0} lang={conflict.language || undefined}
              className="max-h-72 w-full overflow-auto rounded-[8px] border border-border/70 px-3 py-2 font-mono text-ui break-words whitespace-pre-wrap outline-none focus-visible:ring-2 focus-visible:ring-ring">
              {side.text.trim() === "" ? <span className="text-text-secondary">{t("legal.conflict.empty")}</span> : side.text}
            </div>
            <Button type="button" variant="secondary" size="sm" onClick={() => onChoose(side.choice)}>{side.button}</Button>
          </div>
        ))}
      </div>
    </div>
  );
}
