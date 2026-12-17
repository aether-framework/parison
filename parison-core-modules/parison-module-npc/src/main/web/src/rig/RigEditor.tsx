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
 * The rig editor: the frames, directions, animations and look slots every character on a rig is drawn from, with a
 * random look beside them that follows every change.
 *
 * @packageDocumentation
 */

import { useDocument, useDraftPlaces, useEditorContext, useProblems, useViewIntent, useViewState } from "@parison/module-sdk";
import { Button, Tabs } from "@parison/ui";
import { Shuffle } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import type { ReactElement } from "react";

import type { RigJson } from "../appearance/compose/compose.ts";
import { canTryAnother } from "../appearance/studio/model/appearance.ts";
import { Preview } from "../appearance/studio/Preview.tsx";

import { RIG_DOCUMENT } from "./document.ts";
import { rigMessages } from "./messages.ts";
import { placeOfPath, rigProblems } from "./model/problems.ts";
import { tryOnLook } from "./model/tryOn.ts";
import type { RigPlace } from "./model/problems.ts";
import { ProblemNotes, shown } from "./ui/fields.tsx";
import type { ShownProblem } from "./ui/fields.tsx";
import { FrameSection } from "./ui/FrameSection.tsx";
import { LookSection } from "./ui/LookSection.tsx";
import { MotionSection } from "./ui/MotionSection.tsx";
import type { RigSectionProps } from "./ui/props.ts";
import { useRigChange } from "./useRigChange.ts";
import "../module.css";

/** The codes of the server's rig check, which the editor finds itself and shows in the person's language. */
const OWN_CODES = new Set(["foot-outside", "rig-unknown"]);

/** The parts of the editor. */
type Section = "frame" | "motion" | "look";

/** The parts of the editor, in order. */
const SECTIONS: readonly Section[] = ["frame", "motion", "look"];

/**
 * Edits a rig document.
 *
 * @returns the editor
 */
export function RigEditor(): ReactElement {
  const t = rigMessages.useT();
  const handle = useDocument(RIG_DOCUMENT);
  const context = useEditorContext();
  const rigId = context.document.id;
  const rig = handle.content;
  const change = useRigChange(handle);
  const readOnly = !handle.canEdit;
  // With the entries someone else deleted while they were typed in among them, until the person decided.
  const { held } = handle;
  useDraftPlaces("direction:", readOnly ? null : held.directions.map((each) => `${each.key}:name`));
  useDraftPlaces("animation:", readOnly ? null : held.animations.flatMap((each) => ["name", "first", "frames", "duration"].map((field) => `${each.key}:${field}`)));
  useDraftPlaces("slot:", readOnly ? null : held.slots.map((each) => `${each.key}:name`));
  useDraftPlaces("part:", readOnly ? null : held.parts.map((each) => `${each.id}:name`));
  const [section, setSection] = useViewState<Section>("section", "frame");
  // A link from elsewhere (a character's look that has nothing to draw yet) asks for the section where the missing
  // piece is added; every opening brings a new intent, so the same link works again after the person moved on.
  const intent = useViewIntent();
  useEffect(() => {
    const wanted = intent?.["section"];
    if (wanted === "frame" || wanted === "motion" || wanted === "look") setSection(wanted);
  }, [intent, setSection]);
  const listing = useProblems(rigId);
  const local = useMemo(() => rigProblems(rig), [rig]);
  const { placed, loose } = useMemo(() => {
    const at = new Map<RigPlace, ShownProblem[]>();
    const rest: ShownProblem[] = [];
    for (const problem of listing.problems) {
      if (OWN_CODES.has(problem.code)) continue;
      const shownProblem: ShownProblem = { severity: problem.severity === "error" ? "problem" : "notice", text: problem.message };
      const place = placeOfPath(problem.path);
      if (place === undefined) rest.push(shownProblem);
      else at.set(place, [...(at.get(place) ?? []), shownProblem]);
    }
    return { placed: at, loose: rest };
  }, [listing.problems]);
  const problemsAt = useCallback(
    (place: RigPlace): readonly ShownProblem[] => [...local.filter((each) => each.place === place).map((each) => shown(each, t)), ...(placed.get(place) ?? [])],
    [local, placed, t],
  );
  const name = context.document.name;
  const props: RigSectionProps = { rigId, handle, rig, change, readOnly, problemsAt };
  return (
    <div className="flex h-full min-h-0 flex-col overflow-auto">
      <header className="flex flex-col gap-1 px-6 pt-6 pb-4">
        <h1 className="text-title truncate text-foreground">{name}</h1>
        <p className="text-ui max-w-prose text-text-secondary">{t("intro")}</p>
        {readOnly ? <p className="text-ui text-text-secondary">{t("readOnly")}</p> : null}
        {readOnly || rig.parts.length > 0 || section === "look" ? null : (
          <div className="mt-3 flex max-w-prose flex-col gap-2 rounded-xl border border-border p-4">
            <h2 className="text-ui font-medium text-foreground">{t("next.title")}</h2>
            <p className="text-ui text-text-secondary">{t("next.body")}</p>
            <Button variant="secondary" className="self-start" onClick={() => setSection("look")}>
              {t("next.go")}
            </Button>
          </div>
        )}
      </header>
      {loose.length === 0 ? null : (
        <div className="flex flex-col gap-1 px-6 pb-4">
          <p className="text-ui font-medium text-foreground">{t("problem.server")}</p>
          <ProblemNotes problems={loose} />
        </div>
      )}
      <div className="grid min-h-0 flex-1 gap-8 px-6 pb-6 lg:grid-cols-[minmax(0,1fr)_18rem]">
        <Tabs.Root value={section} onValueChange={(next) => setSection(next as Section)} className="flex min-w-0 flex-col">
          <Tabs.List aria-label={t("sections", { name })}>
            {SECTIONS.map((entry) => (
              <Tabs.Trigger key={entry} value={entry}>
                {t(`tabs.${entry}`)}
              </Tabs.Trigger>
            ))}
          </Tabs.List>
          <Tabs.Content value="frame" className="py-6">
            <FrameSection {...props} />
          </Tabs.Content>
          <Tabs.Content value="motion" className="py-6">
            <MotionSection {...props} />
          </Tabs.Content>
          <Tabs.Content value="look" className="py-6">
            <LookSection {...props} />
          </Tabs.Content>
        </Tabs.Root>
        <TryOn rigId={rigId} rig={rig} />
      </div>
    </div>
  );
}

/**
 * Finds the next seed that draws a look other than the one shown, trying a few; a rig with a single possible look keeps
 * it.
 *
 * @param rigId - the rig document's id
 * @param rig - the rig as it is now
 * @param seed - the seed shown
 * @returns the next seed
 */
function nextSeed(rigId: string, rig: RigJson, seed: number): number {
  const shown = JSON.stringify(tryOnLook(rigId, rig, seed).appearance.look);
  let next = seed;
  for (let attempt = 0; attempt < 16; attempt += 1) {
    next = (next + 0x9e3779b9) >>> 0;
    if (JSON.stringify(tryOnLook(rigId, rig, next).appearance.look) !== shown) return next;
  }
  return next;
}

/** The properties of {@link TryOn}. */
interface TryOnProps {
  /** The rig's document id. */
  readonly rigId: string;
  /** The rig as it is now. */
  readonly rig: RigJson;
}

/**
 * Shows a random look from the rig's parts, drawn the way a new character on it gets one, and draws another on
 * request. It follows every change of the rig; nothing of it is stored.
 *
 * @param props - the properties
 * @returns the panel
 */
function TryOn({ rigId, rig }: TryOnProps): ReactElement {
  const t = rigMessages.useT();
  // The look is drawn anew from the rig on every change; only the draw's seed is kept, so the same look stays while
  // the rig changes around it and the rig's first parts show at once.
  const [seed, setSeed] = useState(() => Math.floor(Math.random() * 0x100000000));
  const shownState = useMemo(() => tryOnLook(rigId, rig, seed), [rigId, rig, seed]);
  const env = useMemo(() => ({ rig: (id: string) => (id === rigId ? rig : undefined) }), [rigId, rig]);
  const usable = rig.bodyTypes.length > 0 && rig.parts.length > 0;
  return (
    <aside aria-labelledby="rig-try-title" className="flex flex-col gap-3 lg:sticky lg:top-4 lg:self-start">
      <h2 id="rig-try-title" className="text-heading text-foreground">
        {t("tryOn.title")}
      </h2>
      {usable ? (
        <>
          <p className="text-caption text-text-secondary">{t("tryOn.hint")}</p>
          <Preview appearance={shownState.appearance} target={null} rig={rig} />
          <div>
            <Button variant="secondary" disabled={!canTryAnother(shownState, null, env)} onClick={() => setSeed(nextSeed(rigId, rig, seed))}>
              <Shuffle aria-hidden />
              {t("tryOn.another")}
            </Button>
          </div>
        </>
      ) : (
        <p className="text-ui text-text-secondary">{t("tryOn.none")}</p>
      )}
    </aside>
  );
}
