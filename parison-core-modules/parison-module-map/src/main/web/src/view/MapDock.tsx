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
 * The dock beside the map: layers, tilesets, places, the inspector, the history of strokes and the comments, as tabs of one opaque pane that the person can
 * widen, narrow or fold away.
 *
 * @remarks
 * The dock is docked, never floating: a pane over a canvas that redraws would cost a blur on every frame in a browser
 * without a graphics card. Its width and its tab are kept while the document is open.
 *
 * @packageDocumentation
 */

import { useViewState } from "@parison/module-sdk";
import { IconButton, Tabs } from "@parison/ui";
import { PanelBottomClose, PanelBottomOpen, PanelRightClose, PanelRightOpen } from "lucide-react";
import { useEffect, useRef } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, PointerEvent as ReactPointerEvent, ReactElement } from "react";

import { messages } from "../messages.ts";
import { useMapView } from "./context.ts";
import { CommentsPanel } from "../comments/CommentsPanel.tsx";
import { useMapComments } from "../comments/useMapComments.tsx";
import { HistoryPanel } from "../edit/HistoryPanel.tsx";
import { useEditingState } from "../edit/useEditing.ts";
import { Inspector } from "./inspector/Inspector.tsx";
import { LayersPanel } from "./layers/LayersPanel.tsx";
import { PlacesPanel } from "./places/PlacesPanel.tsx";
import { TilesetPanel } from "./tiles/TilesetPanel.tsx";
import { SuggestionsPanel } from "../suggestions/SuggestionsPanel.tsx";
import { useSuggestionReview } from "../suggestions/useSuggestionReview.ts";

/** The dock's tabs. */
type DockTab = "layers" | "tilesets" | "objects" | "inspector" | "history" | "comments" | "suggestions";

/** The narrowest the dock gets, in CSS pixels. */
const MIN_WIDTH = 288;

/** The widest the dock gets. */
const MAX_WIDTH = 560;

/**
 * The box of each tab's panel: it takes the dock's height below the tabs. A panel's long list scrolls inside the
 * panel; when the window is so short that even the panel's fixed rows do not fit, the panel scrolls as a whole, so the
 * editor around it never grows past the window and never scrolls. Positioned, so the hidden labels of a list's rows
 * stay inside it.
 */
const TAB_PANE = "relative flex min-h-0 flex-1 flex-col overflow-y-auto";

/**
 * The dock.
 *
 * @param props - whether the active layer is highlighted and its change, whether the slim face is on (places first,
 *   technical layers folded), and whether the screen is narrow (the dock is then a bottom sheet that starts closed)
 * @returns the dock
 */
export function MapDock(props: {
  readonly highlight: boolean;
  readonly onHighlight: (highlight: boolean) => void;
  readonly slim: boolean;
  readonly narrow: boolean;
}): ReactElement {
  const t = messages.useT();
  const { selection, inspectLayer } = useMapView();
  const comments = useMapComments();
  const openComments = comments?.view.status === "ready" ? comments.view.open : 0;
  const review = useSuggestionReview();
  const suggestionCount = review?.items.length ?? 0;
  const lookedAt = review?.focused?.key ?? null;
  const [tab, setTab] = useViewState<DockTab | null>("dockTab", null);
  const [width, setWidth] = useViewState("dockWidth", 360);
  const [openChoice, setOpen] = useViewState<boolean | null>("dockOpen", null);
  const resizing = useRef<{ x: number; width: number } | null>(null);
  // On a narrow screen the dock starts closed, so the map is what a person sees first; their choice holds after.
  const open = openChoice ?? !props.narrow;
  // The suggestions' tab is there while there are suggestions, and while it is the one shown.
  const shownTab: DockTab = tab === "suggestions" && suggestionCount === 0 ? (props.slim ? "objects" : "layers") : (tab ?? (props.slim ? "objects" : "layers"));

  const objects = useEditingState().objects.selection;
  // What the person picks on the map itself shows in the inspector, several objects too; a pick from the places list
  // keeps the list.
  const several = objects.size > 1 ? objects.refs().map((ref) => `${ref.layerId}/${ref.id}`).join(" ") : null;
  const picked =
    several ?? (selection === null || selection.source === "list" ? null : selection.kind === "cell" ? `${String(selection.cell.x)},${String(selection.cell.y)}` : `${selection.layerId}/${selection.id}`);
  const lastPicked = useRef(picked);
  // Once the person goes back from the inspector to the layers or the tilesets, they work there: a pick on the map
  // then leaves that tab in front, until they open the inspector again.
  const [follows, setFollows] = useViewState("dockFollowsPicks", true);
  useEffect(() => {
    if (picked !== null && picked !== lastPicked.current) {
      // What is picked on the map takes the inspector's place from a layer's properties.
      inspectLayer(null);
      if (follows) {
        setTab("inspector");
      }
    }
    lastPicked.current = picked;
  }, [picked, setTab, follows, inspectLayer]);
  // Closing the comments, or the dock with them, ends the look at a comment: the panel that said what the veil is
  // about is gone, so the map shows whole again.
  const commentsShownHere = open && shownTab === "comments";
  const unfocusComment = comments?.unfocus;
  useEffect(() => {
    if (!commentsShownHere) {
      unfocusComment?.();
    }
  }, [commentsShownHere, unfocusComment]);
  // A proposal opened for review, on the map or by N, shows its place in the list.
  const lastLookedAt = useRef(lookedAt);
  useEffect(() => {
    if (lookedAt !== null && lookedAt !== lastLookedAt.current && follows) {
      setTab("suggestions");
    }
    lastLookedAt.current = lookedAt;
  }, [lookedAt, follows, setTab]);
  const chooseTab = (next: DockTab): void => {
    if (next === "inspector") {
      setFollows(true);
    } else if (shownTab === "inspector" && (next === "layers" || next === "tilesets")) {
      setFollows(false);
    }
    setTab(next);
  };

  if (!open) {
    return props.narrow ? (
      <div className="absolute end-3 top-3 z-10 rounded-[10px] border border-border bg-card shadow-[0_8px_20px_-12px_rgb(0_0_0/0.5)]">
        <IconButton label={t("dock.expand")} icon={<PanelBottomOpen />} tooltip onClick={() => setOpen(true)} />
      </div>
    ) : (
      <div className="flex w-10 shrink-0 flex-col items-center border-s border-border/70 bg-card py-2">
        <IconButton label={t("dock.expand")} icon={<PanelRightOpen />} tooltip onClick={() => setOpen(true)} />
      </div>
    );
  }

  const clamp = (value: number): number => Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, Math.round(value)));
  const onHandleKey = (event: ReactKeyboardEvent<HTMLDivElement>): void => {
    const step = event.shiftKey ? 48 : 16;
    if (event.key === "ArrowLeft") {
      event.preventDefault();
      setWidth(clamp(width + step));
    } else if (event.key === "ArrowRight") {
      event.preventDefault();
      setWidth(clamp(width - step));
    } else if (event.key === "Home") {
      event.preventDefault();
      setWidth(MIN_WIDTH);
    } else if (event.key === "End") {
      event.preventDefault();
      setWidth(MAX_WIDTH);
    }
  };
  const onHandleDown = (event: ReactPointerEvent<HTMLDivElement>): void => {
    event.currentTarget.setPointerCapture?.(event.pointerId);
    resizing.current = { x: event.clientX, width };
  };
  const onHandleMove = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const start = resizing.current;
    if (start !== null) {
      setWidth(clamp(start.width + (start.x - event.clientX)));
    }
  };

  const tabs = (
    <Tabs.Root value={shownTab} onValueChange={(value) => chooseTab(value as DockTab)} className="flex min-h-0 flex-1 flex-col">
      <div className="flex items-center gap-1 pe-1">
        {/* The tabs wrap onto a second row rather than scroll out of sight, so every one stays in view in every
            language; the comments come right after the places, before the tools only editors use. */}
        <Tabs.List aria-label={t("dock.label")} className="h-auto min-w-0 flex-1 flex-wrap gap-0 px-1 [&>button]:shrink-0 [&>button]:px-1.5">
          {props.slim ? <Tabs.Trigger value="objects">{t("dock.objects")}</Tabs.Trigger> : null}
          <Tabs.Trigger value="layers">{t("dock.layers")}</Tabs.Trigger>
          {props.slim ? null : <Tabs.Trigger value="objects">{t("dock.objects")}</Tabs.Trigger>}
          <Tabs.Trigger value="comments">
            {t("comments.tab")}
            {openComments > 0 ? (
              <span aria-hidden className="figures ms-1 text-caption text-text-secondary">
                {openComments}
              </span>
            ) : null}
          </Tabs.Trigger>
          {suggestionCount > 0 ? (
            <Tabs.Trigger value="suggestions">
              {t("review.tab")}
              <span aria-hidden className="figures ms-1 text-caption text-state-progress-text">
                {suggestionCount}
              </span>
            </Tabs.Trigger>
          ) : null}
          <Tabs.Trigger value="inspector">{t("dock.inspector")}</Tabs.Trigger>
          <Tabs.Trigger value="tilesets">{t("dock.tilesets")}</Tabs.Trigger>
          <Tabs.Trigger value="history">{t("edit.history.tab")}</Tabs.Trigger>
        </Tabs.List>
        <IconButton label={t("dock.collapse")} icon={props.narrow ? <PanelBottomClose /> : <PanelRightClose />} tooltip onClick={() => setOpen(false)} />
      </div>
      <Tabs.Content value="layers" className={TAB_PANE}>
        <LayersPanel highlight={props.highlight} onHighlight={props.onHighlight} slim={props.slim} />
      </Tabs.Content>
      <Tabs.Content value="tilesets" className={TAB_PANE}>
        <TilesetPanel />
      </Tabs.Content>
      <Tabs.Content value="objects" className={TAB_PANE}>
        <PlacesPanel />
      </Tabs.Content>
      <Tabs.Content value="inspector" className={TAB_PANE}>
        <Inspector />
      </Tabs.Content>
      <Tabs.Content value="history" className={TAB_PANE}>
        <HistoryPanel active={shownTab === "history"} />
      </Tabs.Content>
      <Tabs.Content value="comments" className={TAB_PANE}>
        <CommentsPanel />
      </Tabs.Content>
      <Tabs.Content value="suggestions" className={TAB_PANE}>
        <SuggestionsPanel />
      </Tabs.Content>
    </Tabs.Root>
  );

  if (props.narrow) {
    // A bottom sheet over at most half the view, opaque, so the map stays in sight above it.
    return (
      <aside aria-label={t("dock.label")} className="absolute inset-x-0 bottom-0 z-10 flex max-h-[50%] min-h-[40%] flex-col rounded-t-[12px] border-t border-border bg-card shadow-[0_-12px_24px_-16px_rgb(0_0_0/0.5)]">
        {tabs}
      </aside>
    );
  }

  return (
    <aside aria-label={t("dock.label")} className="relative flex shrink-0 flex-col border-s border-border/70 bg-card" style={{ width }}>
      <div
        role="separator"
        aria-orientation="vertical"
        aria-label={t("dock.resize")}
        aria-valuemin={MIN_WIDTH}
        aria-valuemax={MAX_WIDTH}
        aria-valuenow={width}
        tabIndex={0}
        onKeyDown={onHandleKey}
        onPointerDown={onHandleDown}
        onPointerMove={onHandleMove}
        onPointerUp={() => {
          resizing.current = null;
        }}
        className="absolute inset-y-0 -start-1 z-10 w-2 cursor-col-resize touch-none outline-none hover:bg-primary/20 focus-visible:bg-primary/30 focus-visible:ring-2 focus-visible:ring-ring"
      />
      {tabs}
    </aside>
  );
}
