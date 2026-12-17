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
 * A graph as a picture that a person moves about in.
 *
 * @packageDocumentation
 */

import type { GraphBox, GraphLayout, GraphMarks, GraphModel, GraphNode } from "@parison/module-sdk";
import { ChevronDown, ChevronRight, CircleAlert, CornerUpLeft, Maximize, Minus, Plus } from "lucide-react";
import { memo, useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { IconButton } from "../../controls/icon-button.tsx";
import { cn } from "../../lib/cn.ts";
import { FOCUS_RING } from "../../lib/classes.ts";
import { useUiT } from "../../lib/messages.ts";

import { countInView, fitPicture, laneNameTop, nextNode, stepZoom, zoomAbout } from "./camera.ts";
import type { GraphCamera, GraphSize, MoveKey } from "./camera.ts";
import { GraphLegend, GraphLines, GraphWords, LaneName } from "./graph-lines.tsx";
import type { GraphLine } from "./graph-lines.tsx";
import { markWords } from "./marks.ts";
import { useGraphMotion } from "./use-graph-motion.ts";
import type { GraphMemory } from "./use-graph-motion.ts";

/** How high the name of a row is, in pixels at every zoom. */
const LANE_NAME = 18;

/** How far down the names of the stretches reach, in pixels at every zoom. */
const SECTION_NAME = 26;

/** The properties of {@link GraphView}. */
export interface GraphViewProps {
  /** What the picture is called for somebody who does not see it. */
  readonly label: string;
  /** The graph. */
  readonly model: GraphModel;
  /** Its places, from `layoutFlow` or `layoutTimeline`; compute it once per model with `useMemo`. */
  readonly layout: GraphLayout;
  /** Opens what a node stands for. */
  readonly onOpen: (id: string) => void;
  /**
   * The ids of the nodes a filter keeps. The others stay in their places as empty outlines, so the picture keeps its
   * shape; every node without it.
   */
  readonly shown?: ReadonlySet<string>;
  /** The id of the current node, such as the line of a dialog that is open: it is marked, and the Tab key reaches it. */
  readonly current?: string | null;
  /** Folds or unfolds a group of a flow; without it the frames have no button. */
  readonly onFold?: (group: string) => void;
  /**
   * Where the person left the picture before, such as from a preference of the document: it opens there instead of at its
   * beginning. Read once, when the picture appears.
   */
  readonly camera?: GraphCamera | null;
  /** Told where the person left the picture after they moved or zoomed it, so that it can be kept; never for a move the picture made itself. */
  readonly onCamera?: GraphMemory["onCamera"];
  /** More classes for the outer element, which fills its parent. */
  readonly className?: string;
}

/** The keys that move from node to node. */
const MOVES: ReadonlySet<string> = new Set<MoveKey>(["ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown", "Home", "End"]);

/** The properties of one node of the picture. */
interface NodeCardProps {
  /** The node. */
  readonly node: GraphNode;
  /** Its rectangle. */
  readonly box: GraphBox;
  /** Whether the Tab key reaches it. */
  readonly stop: boolean;
  /** Whether a filter hides it. */
  readonly hidden: boolean;
  /** Whether it is the current node. */
  readonly current: boolean;
  /** Opens it. */
  readonly onOpen: (id: string) => void;
}

/** How many names a node shows before it says how many more there are. */
const MARKS_SHOWN = 2;

/**
 * Shows the names a node carries as colored dots with their words, as many as fit and a count for the rest. Its parent
 * carries the accessible name, so this is hidden from a screen reader.
 *
 * @param props - the names
 * @returns the line
 */
function Marks({ marks }: { readonly marks: GraphMarks }): ReactElement {
  const more = marks.items.length - MARKS_SHOWN;
  return (
    <span aria-hidden className="flex min-w-0 items-center gap-2 text-caption text-text-secondary">
      {marks.items.slice(0, MARKS_SHOWN).map((mark, index) => (
        <span key={index} className="flex min-w-0 items-center gap-1">
          <span className="size-2 shrink-0 rounded-full bg-text-secondary forced-color-adjust-none" style={mark.color === undefined ? undefined : { backgroundColor: mark.color }} />
          <span className="truncate">{mark.label}</span>
        </span>
      ))}
      {more > 0 && <span className="shrink-0">+{more}</span>}
    </span>
  );
}

/**
 * Shows one node: what it is called, a line about it, and what asks for attention with an icon.
 *
 * @param props - the properties
 * @returns the node
 */
const NodeCard = memo(function NodeCard({ node, box, stop, hidden, current, onOpen }: NodeCardProps): ReactElement {
  const place = { left: box.x, top: box.y, width: box.width, height: box.height };
  if (hidden) return <div aria-hidden className="absolute rounded-[8px] border border-dashed border-border" style={place} />;
  const lines = [node.label, node.marks === undefined ? undefined : markWords(node.marks), node.detail, node.note].filter((line) => line !== undefined && line !== "");
  return (
    <button
      type="button"
      data-node={node.id}
      aria-current={current ? "true" : undefined}
      tabIndex={stop ? 0 : -1}
      aria-label={lines.join(". ")}
      title={lines.join("\n")}
      onClick={() => onOpen(node.id)}
      className={cn(
        "absolute flex flex-col justify-center gap-0.5 overflow-hidden rounded-[8px] border bg-glass-solid px-3 py-2 text-start",
        "transition-colors duration-150 hover:border-foreground/45 motion-reduce:transition-none",
        node.quiet === true ? "border-dashed border-field-edge text-text-secondary" : "border-field-edge text-foreground",
        current && "border-foreground/70 ring-1 ring-foreground/40",
        FOCUS_RING,
      )}
      style={place}
    >
      <span className={cn("text-ui font-medium break-words", node.detail === undefined && node.note === undefined && node.marks === undefined ? "line-clamp-3" : (node.detail !== undefined ? 1 : 0) + (node.note !== undefined ? 1 : 0) + (node.marks === undefined ? 0 : 1) > 1 ? "line-clamp-1" : "line-clamp-2")}>{node.label}</span>
      {node.marks !== undefined && <Marks marks={node.marks} />}
      {node.detail !== undefined && <span className="truncate text-caption text-text-secondary">{node.detail}</span>}
      {node.note !== undefined && (
        <span className="flex min-w-0 items-center gap-1 text-caption text-state-outdated-text">
          <CircleAlert aria-hidden className="size-3 shrink-0" />
          <span className="truncate">{node.note}</span>
        </span>
      )}
    </button>
  );
});

/**
 * Draws a laid out graph and lets a person move in it.
 *
 * @remarks
 * The picture fills its parent, which therefore needs a height of its own; in a parent without one the picture has none. Dragging moves it with any mouse button, the right one above
 * all, as everywhere in Parison; the wheel and two fingers zoom. Every node is a button that opens what it stands for.
 * The Tab key reaches one node, the arrow keys go on to the nearest one in their direction, Home and End to the first
 * and last, `+`, `-` and `0` zoom and show everything. The node under the pointer or with the focus brings its edges
 * forward with their words.
 *
 * The picture alone is never enough: offer `GraphList` beside it, which says the same in words.
 *
 * @example
 * ```tsx
 * const layout = useMemo(() => layoutFlow(model), [model]);
 * return <GraphView label={t("graph")} model={model} layout={layout} onOpen={openDocument} />;
 * ```
 *
 * @param props - the graph, its layout and what opening a node does
 * @returns the picture with its buttons and legend
 */
export function GraphView({ label, model, layout, onOpen, shown, current = null, onFold, camera: remembered, onCamera, className }: GraphViewProps): ReactElement {
  const t = useUiT();
  const [active, setActive] = useState<string | null>(null);
  const [last, setLast] = useState<string | null>(null);
  const [lastCurrent, setLastCurrent] = useState(current);
  // A `current` that changes later wins over the node last focused: the Tab key enters at where the person is now.
  if (lastCurrent !== current) {
    setLastCurrent(current);
    setLast(null);
  }
  const names = useRef<HTMLDivElement>(null);
  const inView = useRef<HTMLSpanElement>(null);
  const open = useRef(onOpen);
  useEffect(() => {
    open.current = onOpen;
  }, [onOpen]);
  const onOpenNode = useCallback((id: string): void => open.current(id), []);

  const groups = useMemo(() => new Map(model.groups.map((group) => [group.id, group] as const)), [model]);
  const nodes = useMemo(() => new Map(model.nodes.map((node) => [node.id, node] as const)), [model]);
  const lines = useMemo(() => {
    const kinds = new Map(model.kinds.map((kind) => [kind.id, kind] as const));
    const routes = new Map(layout.routes.map((route) => [route.edge, route] as const));
    return model.edges.flatMap((edge): GraphLine[] => {
      const route = routes.get(edge.id);
      if (route === undefined || (shown !== undefined && !(shown.has(edge.from) && shown.has(edge.to)))) return [];
      return [{ edge, route, kind: kinds.get(edge.kind), color: groups.get(edge.lane ?? "")?.color }];
    });
  }, [model, layout, shown, groups]);
  const near = useMemo(() => (active === null ? [] : lines.filter(({ edge }) => edge.from === active || edge.to === active)), [lines, active]);
  const used = useMemo(() => model.kinds.filter((kind) => lines.some((line) => line.edge.kind === kind.id)), [model, lines]);
  const reachable = useMemo(() => new Map([...layout.nodes].filter(([id]) => shown === undefined || shown.has(id))), [layout, shown]);
  const stop = last !== null && reachable.has(last) ? last : current !== null && reachable.has(current) ? current : reachable.keys().next().value ?? null;

  // How far below the top of its row a node begins; the same in every row.
  const head = useMemo(() => {
    let least = Infinity;
    for (const box of layout.nodes.values()) for (const lane of layout.lanes) if (box.y - lane.box.y >= 0 && box.y - lane.box.y < least) least = box.y - lane.box.y;
    return least;
  }, [layout]);

  const floor = layout.sections.some((frame) => groups.has(frame.group)) ? SECTION_NAME : 0;
  const draw = useCallback((camera: GraphCamera, view: GraphSize): void => {
    for (const element of names.current?.children ?? []) {
      if (!(element instanceof HTMLElement)) continue;
      const [at, size] = [Number(element.dataset.at), Number(element.dataset.size) * camera.zoom];
      const section = element.dataset.axis === "x";
      const from = at * camera.zoom + (section ? camera.x : camera.y);
      // The name of a stretch stays in sight as long as any of it does.
      const top = from + head * camera.zoom;
      // That of a row stands with clear room right above its nodes, and gives way where there is none.
      const above = section ? null : laneNameTop(top, LANE_NAME, floor);
      const held = section ? Math.max(8, Math.min(from + 8, view.width)) : above ?? 0;
      element.style.transform = section ? `translate(${held}px, 6px)` : `translate(8px, ${held}px)`;
      element.style.maxWidth = section ? `${Math.max(0, from + size - held - 4)}px` : `${view.width - 16}px`;
      element.style.visibility = (section ? from + size < 48 || from > view.width : above === null || held > view.height) ? "hidden" : "";
    }
    // Where the picture is larger than the view, say how much of it is in sight.
    const status = inView.current;
    if (status === null) return;
    const count = reachable.size;
    const seen = countInView(reachable.values(), camera, view);
    status.hidden = seen >= count;
    status.textContent = seen >= count ? "" : t("graphInView", { shown: seen, count });
  }, [head, floor, reachable, t]);
  const { view, world, move, show } = useGraphMotion(layout, draw, { camera: remembered ?? null, ...(onCamera === undefined ? {} : { onCamera }) });

  const first = shown === undefined ? null : reachable.keys().next().value ?? null;
  useEffect(() => {
    // A filter shows what it found, even if that lies far away.
    if (first !== null) show(first);
  }, [first, show]);

  /**
   * Zooms about the middle of the view.
   *
   * @param direction - 1 for larger, -1 for smaller
   */
  const zoom = (direction: 1 | -1): void => {
    move((camera, room) => zoomAbout(camera, stepZoom(camera.zoom, direction), { x: room.width / 2, y: room.height / 2 }));
  };
  /** Shows the whole picture. */
  const fit = (): void => {
    move((camera, room) => fitPicture(layout, room, camera));
  };
  /**
   * Answers the keys on the picture.
   *
   * @param event - the key
   */
  const onKeyDown = (event: KeyboardEvent): void => {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    if (event.key === "+" || event.key === "=") zoom(1);
    else if (event.key === "-") zoom(-1);
    else if (event.key === "0") fit();
    else if (MOVES.has(event.key) && stop !== null) {
      const next = nextNode(reachable, stop, event.key as MoveKey);
      if (next !== null) view.current?.querySelector<HTMLElement>(`[data-node="${CSS.escape(next)}"]`)?.focus({ preventScroll: true });
    } else return;
    event.preventDefault();
  };
  /**
   * Reads which node an event happened on.
   *
   * @param target - where it happened
   * @returns the id; `null` for none
   */
  const nodeOf = (target: EventTarget): string | null => (target instanceof Element ? target.closest<HTMLElement>("[data-node]")?.dataset.node ?? null : null);

  if (model.nodes.length === 0) return <p className="p-4 text-ui text-text-secondary">{t("graphEmpty")}</p>;
  return (
    <section aria-label={label} className={cn("flex h-full min-h-0 min-w-0 flex-col", className)}>
      <div
        ref={view}
        className="relative min-h-0 flex-1 cursor-grab touch-none overflow-clip select-none data-[dragging]:cursor-grabbing"
        onKeyDown={onKeyDown}
        onPointerOver={(event) => setActive(nodeOf(event.target))}
        onPointerLeave={() => setActive(null)}
        onFocus={(event) => {
          const id = nodeOf(event.target);
          if (id === null) return;
          setLast(id);
          setActive(id);
          if (event.target.matches(":focus-visible")) show(id);
        }}
        onBlur={() => setActive(null)}
      >
        <div ref={world} className="absolute top-0 left-0 origin-top-left transition-transform ease-out will-change-transform motion-reduce:transition-none" style={{ width: layout.width, height: layout.height, transitionDuration: "var(--graph-glide, 0ms)" }}>
          <Bands layout={layout} />
          {layout.frames.map((frame) => {
            const group = groups.get(frame.group);
            const name = group?.label ?? "";
            const place = { left: frame.box.x, top: frame.box.y, width: frame.box.width, height: frame.box.height };
            const fold = onFold === undefined ? null : <IconButton label={t(frame.collapsed ? "graphUnfold" : "graphFold", { name })} icon={frame.collapsed ? <ChevronRight /> : <ChevronDown />} size="default" onClick={() => onFold(frame.group)} />;
            return (
              <div key={frame.group} className={cn("absolute rounded-[12px] border", frame.collapsed ? "border-field-edge bg-glass-solid" : "border-border")} style={place}>
                <div className={cn("flex items-center gap-1 px-2 text-ui font-medium", frame.collapsed ? "h-full" : "h-9")}>
                  {fold}
                  <span className="min-w-0 truncate">{name}</span>
                </div>
              </div>
            );
          })}
          <svg aria-hidden width={layout.width} height={layout.height} className="pointer-events-none absolute inset-0">
            <g className={cn("transition-opacity duration-150 motion-reduce:transition-none", near.length > 0 && "opacity-35")}>
              <GraphLines lines={lines} />
            </g>
            <GraphLines lines={near} active />
          </svg>
          <div aria-hidden className="pointer-events-none">
            <GraphWords lines={lines} backMark={<CornerUpLeft />} />
          </div>
          {[...layout.nodes].map(([id, box]) => {
            const node = nodes.get(id);
            return node === undefined ? null : <NodeCard key={id} node={node} box={box} stop={id === stop} hidden={!reachable.has(id)} current={id === current} onOpen={onOpenNode} />;
          })}
          <div aria-hidden className="pointer-events-none">
            <GraphWords lines={near} active backMark={<CornerUpLeft />} />
          </div>
        </div>
        <div ref={names} aria-hidden className="pointer-events-none absolute inset-0">
          {[...layout.lanes.map((frame) => ({ frame, axis: "y" })), ...layout.sections.map((frame) => ({ frame, axis: "x" }))].map(({ frame, axis }) => {
            const group = groups.get(frame.group);
            return group === undefined ? null : (
              <span
                key={`${axis}:${frame.group}`}
                data-axis={axis}
                data-at={axis === "x" ? frame.box.x : frame.box.y}
                data-size={axis === "x" ? frame.box.width : frame.box.height}
                className={cn("absolute top-0 left-0 flex w-max items-center gap-2 overflow-hidden rounded-[6px] bg-glass-solid px-1.5 text-caption", axis === "x" ? "z-10 py-0.5 font-medium text-foreground" : "text-text-secondary")}
                style={axis === "x" ? undefined : { height: LANE_NAME }}
              >
                <LaneName group={group} />
              </span>
            );
          })}
        </div>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-t border-border px-3 py-1.5">
        <GraphLegend kinds={used} />
        <span ref={inView} hidden className="text-caption text-text-secondary" />
        <div className="ms-auto flex items-center gap-1">
          <IconButton label={t("graphZoomOut")} icon={<Minus />} onClick={() => zoom(-1)} />
          <IconButton label={t("graphZoomIn")} icon={<Plus />} onClick={() => zoom(1)} />
          <IconButton label={t("graphFit")} icon={<Maximize />} onClick={fit} />
        </div>
      </div>
    </section>
  );
}

/**
 * Draws the hairlines between the rows and between the stretches of a timeline.
 *
 * @param props - the layout
 * @returns the hairlines
 */
function Bands({ layout }: { readonly layout: GraphLayout }): ReactElement {
  return (
    <>
      {layout.lanes.slice(1).map(({ group, box }) => <div key={`y:${group}`} className="absolute border-t border-border/60" style={{ left: 0, top: box.y, width: box.width }} />)}
      {layout.sections.slice(1).map(({ group, box }) => <div key={`x:${group}`} className="absolute border-s border-border/60" style={{ left: box.x, top: 0, height: box.height }} />)}
    </>
  );
}
