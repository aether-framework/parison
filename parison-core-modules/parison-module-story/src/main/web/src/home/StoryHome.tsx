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
 * A story as it opens: its idea, its shape, who is in it, what happens in it, the graph of it, its threads, and
 * the files it leaves as.
 *
 * @packageDocumentation
 */

import { useDocument, useProjectWork, useViewIntent, useViewState } from "@parison/module-sdk";
import { Loading, Tabs } from "@parison/ui";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";

import { CastView } from "../cast/CastView.tsx";
import { ExampleStory } from "../example/ExampleStory.tsx";
import { StoryExport } from "../export/StoryExport.tsx";
import { StoryGraph } from "../graph/StoryGraph.tsx";
import { MomentList } from "../points/MomentList.tsx";
import { useMoments } from "../points/useMoments.ts";
import { STORY_DOCUMENT } from "../service/documents.ts";
import { ShapeView } from "../shape/ShapeView.tsx";
import { StoryView } from "../start/StoryView.tsx";
import { StoryStatus } from "../status/StoryStatus.tsx";
import { ThreadList } from "../threads/ThreadList.tsx";

import { homeMessages } from "./messages.ts";
import "../module.css";

/** The places of a story, in the order they are shown. */
const PLACES = ["idea", "shape", "cast", "moments", "graph", "threads", "status", "example", "export"] as const;

/** A place of a story. */
type Place = (typeof PLACES)[number];

/**
 * Reads a place from outside.
 *
 * @param value - what the link or the view's memory holds
 * @returns the place, or `null` for none there is
 */
function placeOf(value: unknown): Place | null {
  return PLACES.find((place) => place === value) ?? null;
}

/**
 * Shows the story. One without moments opens on its idea, one with moments on them; where the person went stays.
 *
 * @returns the view
 */
export function StoryHome(): ReactElement {
  const t = homeMessages.useT();
  const story = useDocument(STORY_DOCUMENT);
  const moments = useMoments();
  const work = useProjectWork();
  const intent = useViewIntent();
  const wished = placeOf(intent?.["tab"]);
  const [chosen, setChosen] = useViewState<string>("place", "");
  // Kept with the view, so that a link is followed once and not again when the person comes back.
  const [followed, setFollowed] = useViewState<unknown>("followed", null);
  // Decided once: a colleague's first moment must not take away what the person is reading.
  const [opened, setOpened] = useState<Place | null>(null);
  if (opened === null && work.status !== "loading") setOpened(work.documents.some((document) => document.module === "core.story" && document.type === "point") ? "moments" : "idea");
  const fresh = intent !== followed ? wished : null;
  const shown = fresh ?? placeOf(chosen) ?? opened;
  useEffect(() => {
    if (fresh === null) return;
    setFollowed(intent);
    setChosen(fresh);
  }, [fresh, intent, setFollowed, setChosen]);
  if (shown === null) return <Loading pane />;
  return (
    <Tabs.Root value={shown} onValueChange={setChosen} className="flex h-full min-h-0 flex-col">
      <Tabs.List aria-label={t("home.label")} className="shrink-0 px-3 sm:px-5">
        {PLACES.map((place) => <Tabs.Trigger key={place} value={place}>{t(`home.${place}`)}</Tabs.Trigger>)}
      </Tabs.List>
      <Tabs.Content value="idea" className="min-h-0 flex-1"><StoryView onPlace={setChosen} /></Tabs.Content>
      <Tabs.Content value="shape" className="min-h-0 flex-1"><ShapeView story={story} moments={moments} onList={() => setChosen("moments")} /></Tabs.Content>
      <Tabs.Content value="cast" className="min-h-0 flex-1"><CastView story={story} moments={moments} /></Tabs.Content>
      <Tabs.Content value="moments" className="min-h-0 flex-1"><MomentList story={story.content} moments={moments} canEdit={story.canEdit} /></Tabs.Content>
      <Tabs.Content value="graph" className="min-h-0 flex-1"><StoryGraph /></Tabs.Content>
      <Tabs.Content value="threads" className="min-h-0 flex-1"><ThreadList story={story} moments={moments} /></Tabs.Content>
      <Tabs.Content value="status" className="min-h-0 flex-1"><StoryStatus /></Tabs.Content>
      <Tabs.Content value="example" className="min-h-0 flex-1"><ExampleStory story={story} points={moments.points} onMoments={() => setChosen("moments")} /></Tabs.Content>
      <Tabs.Content value="export" className="min-h-0 flex-1"><StoryExport /></Tabs.Content>
    </Tabs.Root>
  );
}
