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
 * The undo of an agent's work: a preview per document of what goes back and what stays because someone built on it,
 * then one confirmation.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage, Label, Loading, relativeTime, Select, type SelectOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { ArchiveRestore, Ban, FolderInput, History, PencilLine, RotateCcw, Trash2, type LucideIcon } from "lucide-react";
import { useEffect, useId, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { previewRevert, runRevert, type RevertDocument, type RevertLeft, type RevertPreview, type RevertStep, type RevertStepKind, type RevertWindow, type RevertWriter } from "@/api/agents";
import { useNamesById } from "@/editor/explorer/DocumentName";

/** The windows, the default first. */
const WINDOWS: readonly RevertWindow[] = ["LAST_RUN", "TODAY", "ALL"];

/** How many places a document lists before "and N more". */
const SHOWN_LEFT = 5;

/**
 * Names a place an undo leaves alone: a tile by its coordinates, an object by its id, a value by its path.
 *
 * @param left - the place
 * @param t - translates
 * @returns the name
 */
export function placeName(left: Pick<RevertLeft, "part" | "path">, t: TFunction): string {
  const cell = /^\/cells\/(-?\d+),(-?\d+)$/.exec(left.path);
  if (cell !== null) {
    return t("agents.undo.tile", { x: cell[1], y: cell[2] });
  }
  if (left.part != null && /^\/[^/]+$/.test(left.path)) {
    return t("agents.undo.object", { id: left.path.slice(1) });
  }
  return left.path;
}

/**
 * Names who changed a place since: the person, or the agent with its person the way it appears.
 *
 * @param writer - who changed it
 * @returns the name
 */
export function writerName(writer: RevertWriter): string {
  if (writer.agent === undefined) {
    return writer.name;
  }
  return writer.agent.ownParticipant ? `${writer.agent.name} (${writer.agent.personName})` : `${writer.agent.personName} (${writer.agent.name})`;
}

/** The icon of what an undo does about each thing an agent did to a document. */
const STEP_ICONS: Record<RevertStepKind, LucideIcon> = {
  CREATED: Trash2,
  DELETED: ArchiveRestore,
  RENAMED: PencilLine,
  MOVED: FolderInput,
};

/**
 * Counts what an undo takes back: the values, tiles and objects, and what the agent did to documents as a whole.
 *
 * @example
 * ```ts
 * undoneCount([{ undone: 3, steps: [{ kind: "RENAMED", undone: true }, { kind: "MOVED", undone: false }] }]); // 4
 * ```
 *
 * @param documents - the documents of a preview or a result
 * @returns how many changes go back
 */
export function undoneCount(documents: readonly Pick<RevertDocument, "undone" | "steps">[]): number {
  return documents.reduce((sum, one) => sum + one.undone + one.steps.filter((step) => step.undone).length, 0);
}

/**
 * Says what an undo does about one thing an agent did to a document, or why it leaves it.
 *
 * @param step - what the agent did and what the undo does about it
 * @param t - translates
 * @param language - the interface language, for "how long ago"
 * @returns what the agent did, and what happens to it
 */
export function stepSentences(step: RevertStep, t: TFunction, language: string): { did: string; outcome: string } {
  const did = t(`agents.undo.step.did.${step.kind}`);
  if (step.undone) {
    if (step.kind === "RENAMED" && step.name !== undefined) {
      return { did, outcome: t("agents.undo.step.back.RENAMED", { name: step.name }) };
    }
    if (step.kind === "MOVED" && step.folder !== undefined) {
      return { did, outcome: step.folder === "" ? t("agents.undo.step.back.MOVED_TOP") : t("agents.undo.step.back.MOVED", { folder: step.folder }) };
    }
    return { did, outcome: t(`agents.undo.step.back.${step.kind}_PLAIN`) };
  }
  const reason = step.reason ?? "CHANGED_SINCE";
  if (reason.endsWith("_SINCE")) {
    return {
      did,
      outcome: step.by === undefined
        ? t(`agents.undo.step.stays.${reason}_SOMEONE`)
        : t(`agents.undo.step.stays.${reason}`, { who: writerName(step.by), when: relativeTime(step.by.at, language) }),
    };
  }
  return { did, outcome: t(`agents.undo.step.stays.${reason}`) };
}

/**
 * The properties of {@link UndoDialog}.
 */
export interface UndoDialogProps {
  /** The agent whose work is undone, or `null` while the dialog is closed. */
  readonly agent: { id: string; name: string } | null;
  /** Only this document; absent for every document the agent changed. */
  readonly document?: string;
  /** Called when the dialog closes, after an undo or without one. */
  readonly onClose: () => void;
}

/**
 * Previews and runs an undo of an agent's work.
 *
 * @remarks
 * The person picks how far back (the last run by default). The preview names, per document, how many values go back
 * and which stay because someone changed them since, with who and when, and what the agent did to documents as a
 * whole: a document it created goes to the trash, one it deleted comes back, one it renamed or moved gets its name or
 * folder back, each unless someone changed it since, with who and when or another reason. A document in which the
 * server or its module refused a planned change is left as it is as a whole, with the server's reason; the rest of
 * the undo runs. Confirming runs exactly the preview; when
 * anything changed meanwhile the server stores nothing and sends what it would do now, which the dialog shows in
 * place of the old preview. Open suggestions of the agent are not part of the undo.
 *
 * @param props - the agent, the document if only one, and what closing does
 * @returns the dialog
 */
export function UndoDialog({ agent, document, onClose }: UndoDialogProps): ReactElement {
  const { t } = useTranslation();
  const [running, setRunning] = useState(false);
  const close = (): void => {
    if (!running) {
      onClose();
    }
  };
  return (
    <Dialog open={agent !== null} onOpenChange={(open) => (open ? undefined : close())} size="lg"
      title={t("agents.undo.title", { name: agent?.name ?? "" })}>
      {agent === null ? null : (
        <UndoBody key={`${agent.id}/${document ?? ""}`} agentId={agent.id} document={document} running={running}
          onRunning={setRunning} onClose={onClose} />
      )}
    </Dialog>
  );
}

/** What the server answered for one window: the preview, or why there is none. */
interface Answer {
  /** The window it answers. */
  readonly reach: RevertWindow;
  /** The preview, or `null` when loading failed. */
  readonly preview: RevertPreview | null;
  /** Why loading or running failed, or `null`. */
  readonly failure: unknown;
  /** Whether the preview replaced one that went stale while the person looked at it. */
  readonly changed: boolean;
}

/**
 * The content of the undo: the window, the preview and the two actions. It lives as long as the dialog is open for
 * one agent, so a new opening starts on the last run again.
 *
 * @param props - the agent, the document if only one, whether the undo runs and what changes that, and what closing does
 * @returns the content
 */
function UndoBody({ agentId, document, running, onRunning, onClose }: {
  agentId: string;
  document: string | undefined;
  running: boolean;
  onRunning: (running: boolean) => void;
  onClose: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const [reach, setReach] = useState<RevertWindow>("LAST_RUN");
  const [answer, setAnswer] = useState<Answer | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    previewRevert(agentId, reach, document).then((preview) => {
      if (!controller.signal.aborted) {
        setAnswer({ reach, preview, failure: null, changed: false });
      }
    }, (failure: unknown) => {
      if (!controller.signal.aborted) {
        setAnswer({ reach, preview: null, failure, changed: false });
      }
    });
    return () => controller.abort();
  }, [agentId, reach, document]);

  const current = answer?.reach === reach ? answer : null;
  const preview = current?.preview ?? null;
  const confirm = (): void => {
    if (preview === null) {
      return;
    }
    onRunning(true);
    runRevert(agentId, reach, preview.token, document).then((result) => {
      if (result.ran) {
        const count = undoneCount(result.documents);
        const refused = result.documents.filter((one) => one.refused !== undefined).length;
        toastStore.show(refused === 0
          ? { kind: "success", message: t("agents.undo.done", { count }) }
          : { kind: "info", message: `${t("agents.undo.done", { count })} ${t("agents.undo.doneRefused", { count: refused })}` });
        onClose();
        return;
      }
      setAnswer({ reach, preview: result.fresh ?? null, failure: null, changed: true });
    }, (failure: unknown) => setAnswer({ reach, preview, failure, changed: false })).finally(() => onRunning(false));
  };
  const options: SelectOption[] = WINDOWS.map((value) => ({
    value,
    label: t(`agents.undo.windows.${value}.name`),
    description: t(`agents.undo.windows.${value}.text`),
  }));
  const undone = preview === null ? 0 : undoneCount(preview.documents);
  const stays = preview !== null && preview.documents.some((one) => one.left.length > 0 || one.steps.some((step) => !step.undone));
  const deleted = preview !== null && preview.documents.some((one) => one.left.some((left) => left.reason === "DOCUMENT_DELETED"));
  return (
    <div className="flex flex-col gap-4">
      <div className="flex max-w-[22rem] flex-col gap-1.5">
        <Label htmlFor={`${id}-window`} className="text-ui font-medium">{t("agents.undo.window")}</Label>
        <Select id={`${id}-window`} value={reach} options={options} onValueChange={(value) => setReach(value as RevertWindow)} />
      </div>
      {current?.changed === true ? (
        <p role="status" className="flex items-start gap-2 text-ui text-pretty text-state-outdated-text">
          <History aria-hidden className="mt-0.5 size-4 shrink-0" />
          {t("agents.undo.changed")}
        </p>
      ) : null}
      {current === null ? <Loading /> : null}
      {current?.failure == null ? null : <ErrorMessage error={current.failure} />}
      {preview === null ? null : (
        <div aria-live="polite" className="flex flex-col gap-3">
          <p className="text-ui text-pretty">{undone > 0 ? t("agents.undo.lead", { count: undone }) : deleted ? t("agents.undo.nothingBackMixed") : stays ? t("agents.undo.nothingBack") : t("agents.undo.nothing")}</p>
          {preview.documents.length === 0 ? null : (
            <ul aria-label={t("agents.undo.documents")} className="flex max-h-[50vh] flex-col divide-y divide-border/70 overflow-y-auto border-y border-border/70">
              {preview.documents.map((one) => <DocumentLine key={one.document} document={one} language={i18n.language} onOpen={onClose} />)}
            </ul>
          )}
          <p className="text-caption text-pretty text-text-secondary">{t("agents.undo.suggestions")}</p>
        </div>
      )}
      <div className="flex flex-wrap justify-end gap-3 pt-2">
        <Button variant="secondary" disabled={running} onClick={onClose}>{t("agents.undo.cancel")}</Button>
        <Button aria-busy={running} disabled={running || preview === null || undone === 0} onClick={confirm}>
          <RotateCcw aria-hidden className="size-4" />
          {t("agents.undo.confirm", { count: undone })}
        </Button>
      </div>
    </div>
  );
}

/**
 * One document of the preview: its name as a link, how many go back, and what stays and why.
 *
 * @param props - the document, the interface language and what opening it does
 * @returns the line
 */
function DocumentLine({ document, language, onOpen }: { document: RevertDocument; language: string; onOpen: () => void }): ReactElement {
  const { t } = useTranslation();
  const name = useNamesById(document.project)(document.document, document.name);
  const changed = document.left.filter((left) => left.reason === "CHANGED_SINCE");
  const shown = changed.slice(0, SHOWN_LEFT);
  const more = changed.length - shown.length;
  // Nobody changed these places, so nobody is named for them.
  const deleted = document.left.filter((left) => left.reason === "DOCUMENT_DELETED");
  // A document the agent deleted is in the trash until the undo brings it back: there is nothing to open yet.
  const inTrash = document.steps.some((step) => step.kind === "DELETED" && step.undone);
  return (
    <li className="flex flex-col gap-1.5 py-2.5">
      <div className="flex flex-wrap items-baseline gap-x-3 gap-y-0.5">
        {document.project === null || inTrash ? <span className="text-ui font-medium">{name}</span> : (
          <Link to={`/projects/${document.project}/documents/${document.document}`} onClick={onOpen}
            aria-label={t("agents.undo.openDocument", { name })}
            className="rounded-[3px] text-ui font-medium underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
            {name}
          </Link>
        )}
        {document.undone === 0 ? null : <span className="text-caption text-text-secondary">{t("agents.undo.goes", { count: document.undone })}</span>}
      </div>
      {document.refused === undefined ? null : (
        <div className="flex flex-col gap-0.5">
          <p className="flex items-start gap-1.5 text-caption text-pretty text-state-outdated-text">
            <Ban aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            {t("agents.undo.refused")}
          </p>
          <p lang="en" className="ps-5 text-caption text-pretty text-text-secondary">{document.refused}</p>
        </div>
      )}
      {document.steps.length === 0 ? null : (
        <ul aria-label={t("agents.undo.step.label", { name })} className="flex flex-col gap-1">
          {document.steps.map((step, index) => <StepLine key={`${step.kind}${index}`} step={step} language={language} />)}
        </ul>
      )}
      {changed.length === 0 ? null : (
        <div className="flex flex-col gap-1">
          <p className="flex items-center gap-1.5 text-caption text-state-outdated-text">
            <History aria-hidden className="size-3.5 shrink-0" />
            {t("agents.undo.stays", { count: changed.length })}
          </p>
          <ul className="flex flex-col gap-0.5">
            {shown.map((left, index) => (
              <li key={`${left.part ?? ""}${left.path}${index}`} className="flex flex-wrap items-baseline gap-x-2 text-caption">
                <span className="figures text-foreground">{placeName(left, t)}</span>
                <span className="text-text-secondary">{t("agents.undo.by", { who: writerName(left.by), when: relativeTime(left.by.at, language) })}</span>
              </li>
            ))}
          </ul>
          {more > 0 ? <p className="text-caption text-text-secondary">{t("agents.undo.more", { count: more })}</p> : null}
        </div>
      )}
      {deleted.length === 0 ? null : (
        <div className="flex flex-col gap-1 text-caption">
          <p className="flex items-start gap-1.5 text-pretty text-state-outdated-text">
            <History aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            {t("agents.undo.staysDeleted", { count: deleted.length })}
          </p>
          <ul className="flex flex-col gap-0.5">
            {deleted.map((left, index) => <li key={`${left.path}${index}`} className="figures text-foreground">{placeName(left, t)}</li>)}
          </ul>
        </div>
      )}
    </li>
  );
}

/**
 * One thing the agent did to a document as a whole: what it did, then what the undo does about it, or why it stays.
 *
 * @remarks
 * What goes back reads in the quiet secondary ink beside its own icon; what stays carries the outdated state's icon,
 * word and color, as the places that stay do.
 *
 * @param props - the step and the interface language
 * @returns the line
 */
function StepLine({ step, language }: { step: RevertStep; language: string }): ReactElement {
  const { t } = useTranslation();
  const { did, outcome } = stepSentences(step, t, language);
  const Icon = step.undone ? STEP_ICONS[step.kind] : History;
  return (
    <li className={step.undone ? "flex items-start gap-1.5 text-caption text-text-secondary" : "flex items-start gap-1.5 text-caption text-state-outdated-text"}>
      <Icon aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      <span className="text-pretty">
        <span className="text-foreground">{did}</span> {outcome}
      </span>
    </li>
  );
}
