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
 * The editor of a conversation: who talks, the outline, what has no place, and where the person is in it.
 *
 * @packageDocumentation
 */

import { stableId, useEditorContext, useShortcuts } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, Tabs } from "@parison/ui";
import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { startDialog } from "../edit/cast.ts";
import { Examples } from "../example/Examples.tsx";
import { messages } from "../messages.ts";
import type { DialogContent } from "../script/document.ts";
import { castOf, isNobody, NOBODY, withTyped } from "../start/choices.ts";
import type { Choices } from "../start/choices.ts";
import type { HeldChoices } from "../start/useChoices.ts";
import { WhoTalks } from "../start/WhoTalks.tsx";
import { TypedTexts } from "../texts/TypedTexts.tsx";
import { CastStrip } from "./CastStrip.tsx";
import { KeptNames } from "./KeptNames.tsx";
import { DIALOG_TABS } from "./tabs.ts";
import { Told, ToldLine } from "./Told.tsx";
import { PlaceContext } from "./tools.ts";
import type { DialogPlace } from "./tools.ts";
import { inLanguage } from "./tree/telling.ts";
import type { TellingOptions } from "./tree/telling.ts";
import { Tree } from "./tree/Tree.tsx";
import { useCharacters } from "./useCast.ts";
import { useDialogPlace } from "./useDialogPlace.ts";
import { say, useFollow } from "./useFollow.ts";

/** The properties of {@link LateChoices}. */
interface LateChoicesProps {
  /** Who the person had chosen. */
  readonly choices: Choices;
  /** Adds them to the conversation. */
  readonly onJoin: () => void;
  /** Forgets them. */
  readonly onLeave: () => void;
}

/**
 * Says that a colleague began the conversation while the person was still choosing who talks.
 *
 * @param props - the choices
 * @returns the sentence with what can be done
 */
function LateChoices({ choices, onJoin, onLeave }: LateChoicesProps): ReactElement {
  const t = messages.useT();
  const characters = useCharacters();
  const { characters: chosen, extras } = withTyped(choices);
  const named = (id: string): string => (characters?.state === "ready" ? characters.value.find((each) => each.id === id)?.name : undefined) ?? t("speaker.unnamed");
  return (
    <div role="status">
      <ToldLine
        buttons={
          <>
            <Button variant="secondary" size="sm" onClick={onJoin}>
              {t("start.join")}
            </Button>
            <Button variant="tertiary" size="sm" onClick={onLeave}>
              {t("start.leave")}
            </Button>
          </>
        }
      >
        {t("start.started", { names: [...chosen.map(named), ...extras].join(", ") })}
      </ToldLine>
    </div>
  );
}

/**
 * The outline with what has no place below it.
 *
 * @param props - the conversation and what its rows read
 * @returns the two trees
 */
function Outlined({ place, telling }: { readonly place: DialogPlace; readonly telling: TellingOptions }): ReactElement {
  const t = messages.useT();
  const id = useId();
  const { rows, loose } = place.outline;
  return (
    <>
      <span id={`${id}label`} hidden>
        {t("outline.label", { name: place.name })}
      </span>
      <Tree rows={rows} labelledBy={`${id}label`} telling={telling} />
      {loose.length === 0 ? null : (
        <section aria-labelledby={`${id}loose`} className="mt-10 flex flex-col gap-3">
          <div className="flex max-w-prose flex-col gap-1">
            <h2 id={`${id}loose`} className="text-heading text-foreground">
              {t("outline.loose")}
            </h2>
            <p className="text-ui text-text-secondary">{t("outline.looseHint")}</p>
          </div>
          <Tree rows={loose} labelledBy={`${id}loose`} telling={telling} />
        </section>
      )}
    </>
  );
}

/** The properties of {@link Views}. */
export interface ViewsProps {
  /** The conversation. */
  readonly place: DialogPlace;
  /** The way of looking at it that is open. */
  readonly tab: string;
  /** Opens another one. */
  readonly onTab: (tab: string) => void;
  /** The language of the person. */
  readonly language: string;
  /** The outline. */
  readonly children: ReactNode;
}

/**
 * The ways of looking at the conversation; only the outline, without tabs, while there are no others.
 *
 * @param props - the conversation and the open way
 * @returns the open way
 */
export function Views({ place, tab, onTab, language, children }: ViewsProps): ReactNode {
  const t = messages.useT();
  if (DIALOG_TABS.length === 0) return children;
  return (
    <Tabs.Root value={DIALOG_TABS.some((each) => each.id === tab) ? tab : "outline"} onValueChange={onTab}>
      <Tabs.List aria-label={t("outline.views")}>
        <Tabs.Trigger value="outline">{t("outline.tab")}</Tabs.Trigger>
        {DIALOG_TABS.map((each) => (
          <Tabs.Trigger key={each.id} value={each.id}>
            <each.icon aria-hidden />
            {inLanguage(each.title, language)}
          </Tabs.Trigger>
        ))}
      </Tabs.List>
      <Tabs.Content value="outline">{children}</Tabs.Content>
      {DIALOG_TABS.map(({ id, View }) => (
        <Tabs.Content key={id} value={id}>
          <View {...place} />
        </Tabs.Content>
      ))}
    </Tabs.Root>
  );
}

/** The properties of {@link Editor}. */
export interface EditorProps {
  /** The conversation's document. */
  readonly document: DocumentHandle<DialogContent>;
  /** Who the person chose before the conversation began. */
  readonly held: HeldChoices;
}

/**
 * Shows a conversation the person may change.
 *
 * @param props - the conversation's document and who was chosen to talk
 * @returns the editor
 */
export function Editor({ document, held }: EditorProps): ReactElement {
  const t = messages.useT();
  const { id: documentId } = useEditorContext().document;
  const { content: dialog, canEdit, history } = document;
  const { view, setView, here, notices, outline, telling, tools, place, known, happened } = useDialogPlace(document);
  const said = useFollow({ dialog, outline, telling, here, notices, knownRef: known, happenedRef: happened, history });
  const { partName } = telling;
  const root = useRef<HTMLDivElement>(null);
  const left = useRef(view.at);
  useLayoutEffect(() => {
    const at = left.current;
    if (at === null || here.state().at !== null) return;
    const row = root.current?.querySelector(`[data-row="${CSS.escape(at)}"]`);
    if (row === null || row === undefined) return;
    here.go(at);
    row.scrollIntoView({ block: "nearest" });
  }, [here]);
  useEffect(() => here.subscribe(() => setView({ at: here.state().at })), [here, setView]);

  const { choices, choose } = held;
  const chose = !isNobody(choices);
  const [naming, setNaming] = useState<string | null>(null);
  const line = useRef<string | null>(null);
  const start = (): void => {
    line.current = stableId();
    const refusal = tools.edit(startDialog(castOf(choices, stableId), line.current));
    if (refusal !== null && refusal !== "nothing") return;
    choose(() => NOBODY);
    here.go(line.current);
    here.settle(true);
  };
  const join = (): void => {
    const refusal = tools.edit(startDialog(castOf(choices, stableId), stableId()));
    if (refusal === null || refusal === "nothing") choose(() => NOBODY);
  };

  useShortcuts([
    {
      title: t("keys.title"),
      shortcuts: [
        { keys: "↑ ↓", action: t("keys.walk") },
        { keys: "Enter", action: t("keys.next") },
        { keys: "Alt+Enter", action: t("keys.add") },
        { keys: "F2", action: t("keys.name") },
        { keys: "Shift+F10", action: t("keys.more") },
        { keys: "Tab, Shift+Tab", action: t("keys.enter") },
        { keys: "← →", action: t("keys.fold") },
        { keys: "Alt+↑ ↓", action: t("keys.move") },
        { keys: "Delete", action: t("keys.remove") },
        { keys: "Ctrl+C / Ctrl+V", action: t("keys.clip") },
      ],
    },
  ]);

  const asks = dialog.nodes.length === 0 && dialog.cast.length === 0;
  // The examples go away with the copy; the lasting region says it, and the keyboard waits on the first copied step.
  const copied = (title: string, nodes: readonly string[]): void => {
    say(said, t("example.done", { title }));
    const first = nodes[0];
    if (first === undefined) return;
    here.go(first);
    here.settle();
  };
  return (
    <PlaceContext value={place}>
      <div ref={root} className="flex h-full min-h-0 flex-col overflow-auto px-6 pt-6 pb-10">
        <TypedTexts document={document}>
        <header className="flex flex-col gap-1 pb-4">
          <h1 className="text-title truncate text-foreground">{place.name}</h1>
          {asks ? null : <p className="text-ui max-w-prose text-text-secondary">{t("outline.hint")}</p>}
        </header>
        <div className="flex flex-col gap-3 pb-4 empty:hidden">
          <KeptNames />
          {chose && !asks ? <LateChoices choices={choices} onJoin={join} onLeave={() => choose(() => NOBODY)} /> : null}
          <Told notices={notices} tools={tools} partName={partName} />
        </div>
        {asks ? (
          <>
            <WhoTalks choices={choices} onChoose={choose} onStart={start} />
            {canEdit ? <Examples dialog={documentId} onCopied={copied} /> : null}
          </>
        ) : (
          <>
            <CastStrip naming={naming} setNaming={setNaming} />
            <div className="pt-3">
              <Views place={place} tab={view.tab} onTab={(tab) => setView({ tab })} language={telling.language}>
                <Outlined place={place} telling={telling} />
              </Views>
            </div>
          </>
        )}
        <div ref={said} role="status" className="sr-only" />
        </TypedTexts>
      </div>
    </PlaceContext>
  );
}
