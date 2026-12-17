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
 * The tools other modules contribute (`core.map/tools@1`): their place in the rail and their key, and the runner that
 * takes them into the view's object session, where the map's own object tools live.
 *
 * @remarks
 * A contributed tool is a behavior of the object session under the name `ext:<key>`, so it gets the same input the
 * map's own object tools get: snapped points of object space, the keyboard cursor's Enter, a double click or Enter
 * that ends a gesture, Escape. The right button never reaches it. Its preview is drawn through the painter on every
 * frame while it is chosen. A tool that throws, in its load, `init`, `onInput`, `drawPreview` or `describe`, is
 * switched off for the session, reported against its module, and the person is back on the tool chosen before.
 *
 * @packageDocumentation
 */

import { useContributionT, useReportContributionFailure, useSlot } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import type {
  IconStyle,
  ImageFrame,
  ImageStyle,
  LabelStyle,
  MapIconName,
  MapInputEvent,
  MapInputKind,
  MapPainter,
  MapToolActions,
  MapToolContribution,
  MapToolImplementation,
  PaintIcon,
  PaintImage,
  ShapeStyle,
  SpriteStyle,
  TileStyle,
  WorldPoint,
  WorldRect,
} from "../api.ts";
import { TOOL_KEYS } from "../edit/session.ts";
import type { MapTool } from "../edit/session.ts";
import { messages } from "../messages.ts";
import { OBJECT_TOOL_KEYS } from "../edit/objects/session.ts";
import type { ContributedTool, ObjectInput, ObjectSession, ObjectToolBehavior } from "../edit/objects/session.ts";
import type { ObjectSpace } from "../edit/objects/shapes.ts";
import type { MapStage } from "../view/canvas/stage.ts";
import type { ObjectKindInfo } from "../view/inspector/kinds.ts";
import { loadOnce } from "./loaded.tsx";

/** The single keys the view itself answers to, which a contributed tool never takes. */
const VIEW_KEYS: readonly string[] = ["a", "c", "d", "h", "i", "k", "v", "x", "y", "z", "0", "1", "+", "-", "="];

/** The keys a contributed tool may never take: the view's and every tool's of the map. */
export const RESERVED_KEYS: ReadonlySet<string> = new Set([...VIEW_KEYS, ...Object.keys(TOOL_KEYS), ...Object.keys(OBJECT_TOOL_KEYS)]);

/** A contributed tool as the rail shows it. */
export interface ContributedToolEntry {
  /** The tool's name in the view, `ext:<key>`. */
  readonly name: ContributedTool;
  /** The contribution's key. */
  readonly key: string;
  /** The contributing module's name. */
  readonly module: string;
  /** The tool's name, translated. */
  readonly title: string;
  /** Its icon. */
  readonly icon: MapIconName;
  /** The key that chooses it, upper case, or `null` when it has none. */
  readonly letter: string | null;
  /** Whether it failed and was switched off for the session. */
  readonly failed: boolean;
}

/** The contributed tools of a view. */
export interface ContributedTools {
  /** The tools shown, in the slot's order. */
  readonly list: readonly ContributedToolEntry[];
  /**
   * Returns the tool a key chooses.
   *
   * @param key - the key, lower case
   * @returns the tool's name, or `undefined`
   */
  readonly toolOfKey: (key: string) => ContributedTool | undefined;
}

/** What {@link useContributedTools} needs from the view. */
export interface ToolHostOptions {
  /** The object session the tools join. */
  readonly session: ObjectSession;
  /** The stage their previews are drawn on. */
  readonly stage: MapStage;
  /** The object space, or `null` before the map shows. */
  readonly space: ObjectSpace | null;
  /** The kinds of the project. */
  readonly kinds: readonly ObjectKindInfo[];
  /** Whether the person edits here; tools are shown only then. */
  readonly enabled: boolean;
  /** The current tool. */
  readonly tool: string;
  /**
   * Chooses a tool.
   *
   * @param tool - the tool
   */
  readonly setTool: (tool: MapTool) => void;
  /** Where the last input came from. */
  readonly input: "pointer" | "keyboard";
  /**
   * Says something in the live region.
   *
   * @param text - the words
   */
  readonly announce: (text: string) => void;
  /**
   * Makes the actions a tool acts through.
   *
   * @param finish - ends the tool
   * @returns the actions
   */
  readonly actions: (finish: () => void) => MapToolActions;
}

/**
 * Wraps a painter so a tool's preview draws in object space, the space its input comes in.
 *
 * @param painter - the painter, in world pixels
 * @param toWorld - maps a point of object space to world pixels
 * @returns the painter in object space
 */
export function objectSpacePainter(painter: MapPainter, toWorld: (point: WorldPoint) => WorldPoint): MapPainter {
  const points = (list: readonly WorldPoint[]): WorldPoint[] => list.map((point) => toWorld(point));
  return {
    cell: (x: number, y: number, style: ShapeStyle) => painter.cell(x, y, style),
    rect: (rect: WorldRect, style: ShapeStyle) =>
      painter.polygon(
        points([
          { x: rect.x, y: rect.y },
          { x: rect.x + rect.width, y: rect.y },
          { x: rect.x + rect.width, y: rect.y + rect.height },
          { x: rect.x, y: rect.y + rect.height },
        ]),
        style,
      ),
    polygon: (list: readonly WorldPoint[], style: ShapeStyle) => painter.polygon(points(list), style),
    path: (list: readonly WorldPoint[], style: ShapeStyle) => painter.path(points(list), style),
    circle: (center: WorldPoint, radius: number, style: ShapeStyle) => painter.circle(toWorld(center), radius, style),
    icon: (icon: PaintIcon, at: WorldPoint, style: IconStyle) => painter.icon(icon, toWorld(at), style),
    sprite: (gid: number, at: WorldPoint, style: SpriteStyle) => painter.sprite(gid, toWorld(at), style),
    image: (source: PaintImage, frame: ImageFrame | null, at: WorldPoint, style: ImageStyle) => painter.image(source, frame, toWorld(at), style),
    tile: (x: number, y: number, gid: number, style: TileStyle) => painter.tile(x, y, gid, style),
    label: (text: string, at: WorldPoint, style?: LabelStyle) => painter.label(text, toWorld(at), style),
  };
}

/** What a runner reads from its view, the newest at every call. */
interface RunnerEnvironment {
  /** The tool's actions. */
  readonly actions: MapToolActions;
  /** The object space. */
  readonly space: ObjectSpace | null;
  /** Where the last input came from. */
  readonly input: "pointer" | "keyboard";
  /** Hears a new state. */
  readonly changed: () => void;
  /**
   * Hears a throw.
   *
   * @param error - what was thrown
   */
  readonly failed: (error: unknown) => void;
}

/**
 * Runs one contributed tool in the object session: turns the session's input into the tool's events and keeps its
 * state.
 */
export class ToolRunner implements ObjectToolBehavior {
  /** The tool's code, once loaded and started. */
  implementation: MapToolImplementation<unknown> | null = null;
  /** The tool's state. */
  state: unknown = undefined;
  /** Whether the pointer is pressed in a gesture of this tool. */
  private pressed = false;
  /** Reads the view. */
  private readonly environment: () => RunnerEnvironment;

  /**
   * Makes a runner.
   *
   * @param environment - reads the view
   */
  constructor(environment: () => RunnerEnvironment) {
    this.environment = environment;
  }

  /**
   * Starts the tool afresh with its code.
   *
   * @param implementation - the code
   */
  start(implementation: MapToolImplementation<unknown>): void {
    this.implementation = implementation;
    this.pressed = false;
    try {
      this.state = implementation.init();
    } catch (error) {
      this.implementation = null;
      this.environment().failed(error);
      return;
    }
    this.environment().changed();
  }

  /**
   * Hands one event to the tool.
   *
   * @param kind - what happened
   * @param input - where, or `null`
   * @param moved - whether the pointer moved since the press
   * @returns whether the state changed
   */
  private dispatch(kind: MapInputKind, input: ObjectInput | null, moved = false): boolean {
    const implementation = this.implementation;
    if (implementation === null) {
      return false;
    }
    const environment = this.environment();
    const space = environment.space;
    const cell = input === null || space === null ? null : space.geometry.cellAt(space.toWorld(input.point));
    const event: MapInputEvent = Object.freeze({
      kind,
      point: input === null ? null : Object.freeze({ x: input.point.x, y: input.point.y }),
      raw: input === null ? null : Object.freeze({ x: input.raw.x, y: input.raw.y }),
      cell: cell === null ? null : Object.freeze({ x: cell.x, y: cell.y }),
      moved,
      source: environment.input,
      modifiers: Object.freeze({ shift: input?.modifiers.shift ?? false, ctrl: input?.modifiers.ctrl ?? false, alt: input?.modifiers.alt ?? false }),
    });
    const before = this.state;
    try {
      this.state = implementation.onInput(event, before, environment.actions);
    } catch (error) {
      this.implementation = null;
      environment.failed(error);
      return false;
    }
    if (!Object.is(before, this.state)) {
      environment.changed();
      return true;
    }
    return false;
  }

  /**
   * A press of the pointer.
   *
   * @param input - the input
   */
  press(input: ObjectInput): void {
    this.pressed = true;
    this.dispatch("press", input);
  }

  /**
   * A move of the pressed pointer.
   *
   * @param input - the input
   */
  drag(input: ObjectInput): void {
    this.dispatch("drag", input);
  }

  /**
   * The release of the pointer.
   *
   * @param input - the input
   * @param moved - whether it moved since the press
   */
  release(input: ObjectInput, moved: boolean): void {
    this.pressed = false;
    this.dispatch("release", input, moved);
  }

  /**
   * A move without a press, or the pointer leaving the map.
   *
   * @param input - the input, or `null` when it left
   */
  hover(input: ObjectInput | null): void {
    this.dispatch(input === null ? "leave" : "hover", input);
  }

  /**
   * Enter at the keyboard cursor.
   *
   * @param input - the input
   */
  apply(input: ObjectInput): void {
    this.dispatch("apply", input);
  }

  /**
   * Enter or a double click that ends a gesture.
   *
   * @returns whether the tool's state changed
   */
  finish(): boolean {
    return this.dispatch("finish", null);
  }

  /**
   * Escape, or another tool chosen.
   *
   * @returns whether the tool's state changed
   */
  cancel(): boolean {
    this.pressed = false;
    return this.dispatch("cancel", null);
  }

  /**
   * Tells whether a gesture of the tool is under way.
   *
   * @returns `true` while the pointer is pressed
   */
  get busy(): boolean {
    return this.pressed;
  }
}

/**
 * Hosts the contributed tools of a view: lists them for the rail, assigns their keys, loads a tool when it is chosen,
 * runs it in the object session and draws its preview.
 *
 * @param options - the view's session, stage, kinds and tool state
 * @returns the tools for the rail and their keys
 */
export function useContributedTools(options: ToolHostOptions): ContributedTools {
  const { session, stage, space, kinds, enabled, tool, setTool, input, announce, actions } = options;
  const t = messages.useT();
  const contributorT = useContributionT();
  const reportFailure = useReportContributionFailure();
  const contributions = useSlot("core.map/tools@1");
  const [failed, setFailed] = useState<ReadonlySet<string>>(new Set());
  const runners = useRef(new Map<string, ToolRunner>());
  const previous = useRef<MapTool>("inspect");
  const spoken = useRef<string | null>(null);

  const known = useMemo(() => new Set(kinds.map((kind) => kind.id)), [kinds]);
  const shown = useMemo(
    () => (enabled ? contributions.filter((contribution) => (contribution.value.kinds ?? []).every((kind) => known.has(kind))) : []),
    [enabled, contributions, known],
  );

  const latest = useRef({ space, input, announce, actions, setTool, contributorT, reportFailure, tool, stage, t });
  useEffect(() => {
    latest.current = { space, input, announce, actions, setTool, contributorT, reportFailure, tool, stage, t };
  });

  /** Ends a tool: back to the tool chosen before it. */
  const back = useCallback(() => {
    if (latest.current.tool.startsWith("ext:")) {
      latest.current.setTool(previous.current);
    }
  }, []);

  const fail = useCallback(
    (contribution: ResolvedContribution<MapToolContribution>, error: unknown) => {
      const now = latest.current;
      setFailed((current) => (current.has(contribution.key) ? current : new Set([...current, contribution.key])));
      now.reportFailure(contribution, error);
      now.announce(now.t("extend.tools.failed", { tool: now.contributorT(contribution, contribution.value.title) }));
      if (now.tool === `ext:${contribution.key}`) {
        back();
      }
    },
    [back],
  );

  // Every shown tool has a runner in the session, made once per key; a tool no longer shown (its module switched off)
  // leaves the session.
  useEffect(() => {
    const names = new Set(shown.map((contribution) => `ext:${contribution.key}`));
    for (const name of [...runners.current.keys()]) {
      if (!names.has(name)) {
        session.unregister(name);
        runners.current.delete(name);
      }
    }
    for (const contribution of shown) {
      const name = `ext:${contribution.key}`;
      if (runners.current.has(name)) {
        continue;
      }
      const runner: ToolRunner = new ToolRunner(() => ({
        actions: latest.current.actions(back),
        space: latest.current.space,
        input: latest.current.input,
        changed: () => {
          latest.current.stage.request();
          const describe = runner.implementation?.describe;
          if (describe === undefined) {
            return;
          }
          let text: string | null;
          try {
            text = describe.call(runner.implementation, runner.state);
          } catch (error) {
            runner.implementation = null;
            fail(contribution, error);
            return;
          }
          if (typeof text === "string" && text.trim() !== "" && text !== spoken.current) {
            spoken.current = text;
            latest.current.announce(text);
          }
        },
        failed: (error) => fail(contribution, error),
      }));
      runners.current.set(name, runner);
      session.register(name, runner);
    }
  }, [shown, session, fail, back]);

  // The tool chosen before a contributed one is where `finish` goes back to.
  useEffect(() => {
    if (!tool.startsWith("ext:")) {
      previous.current = tool as MapTool;
    }
  }, [tool]);

  // A contributed tool loads when chosen and starts afresh each time it is chosen.
  useEffect(() => {
    if (!tool.startsWith("ext:")) {
      return undefined;
    }
    const contribution = shown.find((each) => `ext:${each.key}` === tool);
    const runner = runners.current.get(tool);
    if (contribution === undefined || runner === undefined || failed.has(contribution.key)) {
      if (contribution === undefined || failed.has(contribution?.key ?? "")) {
        back();
      }
      return undefined;
    }
    let live = true;
    spoken.current = null;
    const title = contributorT(contribution, contribution.value.title);
    void loadOnce(contribution.value, contribution.value.load).then(
      (implementation) => {
        if (!live) {
          return;
        }
        if (typeof implementation !== "object" || implementation === null || typeof implementation.onInput !== "function" || typeof implementation.init !== "function") {
          fail(contribution, new Error(`The tool ${contribution.key} loaded no implementation with init and onInput`));
          return;
        }
        runner.start(implementation);
      },
      (error: unknown) => {
        if (live) {
          fail(contribution, error);
        }
      },
    );
    announce(t("extend.tools.loading", { tool: title }));
    const remove = stage.setOverlay({
      id: "ext-tool-preview",
      drawLive: (painter) => {
        const implementation = runner.implementation;
        if (implementation?.drawPreview === undefined) {
          return;
        }
        // The map's geometry may change while the tool is chosen; the preview draws in the space input uses now.
        const space = latest.current.space;
        const toWorld = space === null ? (point: WorldPoint) => point : (point: WorldPoint) => space.toWorld(point);
        implementation.drawPreview(objectSpacePainter(painter, toWorld), runner.state);
      },
      onError: (error) => {
        runner.implementation = null;
        fail(contribution, error);
      },
    });
    return () => {
      live = false;
      remove();
      runner.implementation = null;
    };
    // Chosen anew only when the tool or its contribution changes, not on every render of the view.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tool, shown, failed, stage]);

  const list = useMemo<ContributedToolEntry[]>(() => {
    const taken = new Set<string>();
    return shown.map((contribution) => {
      const suggested = typeof contribution.value.key === "string" ? contribution.value.key.toLowerCase() : "";
      const free = /^[a-z0-9]$/.test(suggested) && !RESERVED_KEYS.has(suggested) && !taken.has(suggested);
      if (free) {
        taken.add(suggested);
      }
      return {
        name: `ext:${contribution.key}` as ContributedTool,
        key: contribution.key,
        module: contribution.module.displayName,
        title: contributorT(contribution, contribution.value.title),
        icon: contribution.value.icon,
        letter: free ? suggested.toUpperCase() : null,
        failed: failed.has(contribution.key),
      };
    });
  }, [shown, contributorT, failed]);

  const toolOfKey = useCallback(
    (key: string): ContributedTool | undefined => list.find((entry) => !entry.failed && entry.letter !== null && entry.letter.toLowerCase() === key)?.name,
    [list],
  );

  return { list, toolOfKey };
}
