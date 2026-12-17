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
 * What other modules add to a map view, put together: overlays, tools, inspector sections, actions, view settings and
 * status items, with the map as each module sees it and the actions they act through.
 *
 * @remarks
 * The map view makes this state once and shares it through {@link MapExtensionsContext}; the view bar, the rail, the
 * inspector and the status bar read what they show from it. Every contribution is contained: what throws is switched
 * off where it was shown, with a note, and reported against its module.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, useContributionT, useLanguage, useReportContributionFailure, useSlot, useViewState } from "@parison/module-sdk";
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { CellPoint, MapIconName, MapInfo, MapSettingValue, MapToolActions, ObjectView, WorldPoint } from "../api.ts";
import type { EditingState } from "../edit/useEditing.ts";
import { messages } from "../messages.ts";
import { summaryOf } from "../service/answers.ts";
import type { MapViewState } from "../view/context.ts";
import { makeMapActions, objectViewOf } from "./actions.ts";
import { Failed, loadOnce } from "./loaded.tsx";
import { useContributedOverlays } from "./overlays.tsx";
import type { ContributedOverlay } from "./overlays.tsx";
import { useContributedTools } from "./tools.tsx";
import type { ContributedToolEntry } from "./tools.tsx";

/** A contributed view setting as the view bar shows it. */
export interface ContributedSetting {
  /** The contribution's key. */
  readonly key: string;
  /** The contributing module's name. */
  readonly module: string;
  /** Whether it is a switch or a choice. */
  readonly kind: "switch" | "choice";
  /** Its name, translated. */
  readonly title: string;
  /** Its value now. */
  readonly value: MapSettingValue;
  /** The choices of a choice, translated; none for a switch. */
  readonly choices: readonly { readonly value: string; readonly title: string }[];
  /**
   * Changes the value.
   *
   * @param value - the new value
   */
  readonly set: (value: MapSettingValue) => void;
}

/** A contributed action as the actions menu lists it. */
export interface ContributedCommand {
  /** The contribution's key. */
  readonly key: string;
  /** The contributing module's name. */
  readonly module: string;
  /** Its name, translated. */
  readonly title: string;
  /** Its icon, or `null`. */
  readonly icon: MapIconName | null;
  /** Why it cannot run now, or `null` when it can. */
  readonly unavailable: string | null;
  /** Runs it. */
  readonly run: () => void;
}

/** What other modules add to a map view. */
export interface MapExtensions {
  /** The contributed overlays, for the overlay menu. */
  readonly overlays: readonly ContributedOverlay[];
  /**
   * Switches an overlay on or off for the person.
   *
   * @param key - the overlay
   * @param on - whether it is on
   */
  readonly setOverlay: (key: string, on: boolean) => void;
  /** The contributed view settings. */
  readonly settings: readonly ContributedSetting[];
  /** The contributed tools, for the rail. */
  readonly tools: readonly ContributedToolEntry[];
  /**
   * Returns the contributed tool a key chooses.
   *
   * @param key - the key, lower case
   * @returns the tool's name, or `undefined`
   */
  readonly toolOfKey: (key: string) => `ext:${string}` | undefined;
  /** The contributed actions, for the actions menu; none for those who only look. */
  readonly commands: readonly ContributedCommand[];
  /** The hint a contributed tool or action shows in the status bar, or `null`. */
  readonly hint: string | null;
  /**
   * Returns the words of what overlays show at a point.
   *
   * @param world - the point in world pixels
   * @returns the words, the topmost overlay first
   */
  readonly wordsAt: (world: WorldPoint) => readonly string[];
  /**
   * Returns the map as a module sees it.
   *
   * @param moduleId - the module
   * @returns the map, with that module's settings
   */
  readonly infoOf: (moduleId: string) => MapInfo;
  /** The actions inspector sections act through. */
  readonly actions: MapToolActions;
  /** The hidden components that gather the overlays' data; render once inside the view. */
  readonly sources: ReactElement;
}

/** What other modules add to the surrounding map view, or `null` outside one. */
export const MapExtensionsContext = createContext<MapExtensions | null>(null);

/**
 * Returns what other modules add to the surrounding map view.
 *
 * @returns the extensions, or `null` outside a map view
 */
export function useMapExtensions(): MapExtensions | null {
  return useContext(MapExtensionsContext);
}

/**
 * Puts together what other modules add to a map view.
 *
 * @param view - the view's state
 * @param editing - the editing state
 * @returns the extensions
 */
export function useMapExtensionsHost(view: MapViewState, editing: EditingState): MapExtensions {
  const t = messages.useT();
  const language = useLanguage();
  const contributorT = useContributionT();
  const reportFailure = useReportContributionFailure();
  const { documentId, name, head, content, stage, kinds, variants } = view;
  const objects = editing.objects;
  const { announce, enabled, setTool, tool, input } = editing;
  // A hint belongs to the tool that showed it, so choosing another tool takes it away.
  const [shownHint, setShownHint] = useState<{ readonly tool: string; readonly text: string | null } | null>(null);
  const toolNow = useRef(tool);
  useEffect(() => {
    toolNow.current = tool;
  }, [tool]);
  const setHint = useCallback((text: string | null) => setShownHint({ tool: toolNow.current, text }), []);
  const hint = shownHint !== null && shownHint.tool === tool ? shownHint.text : null;

  // ----- view settings -----
  const settingContributions = useSlot("core.map/view-settings@1");
  const [chosen, setChosen] = useViewState<Readonly<Record<string, MapSettingValue>>>("extensionSettings", {});
  const values = useMemo(() => {
    const out = new Map<string, MapSettingValue>();
    for (const contribution of settingContributions) {
      const setting = contribution.value;
      const value = chosen[contribution.key];
      const fits =
        setting.kind === "switch"
          ? typeof value === "boolean"
          : typeof value === "string" && setting.choices.some((choice) => choice.value === value);
      out.set(contribution.key, fits && value !== undefined ? value : setting.initial);
    }
    return out;
  }, [settingContributions, chosen]);
  const settings = useMemo<ContributedSetting[]>(
    () =>
      settingContributions.flatMap((contribution): ContributedSetting[] => {
        const setting = contribution.value;
        if (setting.kind !== "switch" && setting.kind !== "choice") {
          return [];
        }
        return [
          {
            key: contribution.key,
            module: contribution.module.displayName,
            kind: setting.kind,
            title: contributorT(contribution, setting.title),
            value: values.get(contribution.key) ?? setting.initial,
            choices: setting.kind === "choice" ? setting.choices.map((choice) => ({ value: choice.value, title: contributorT(contribution, choice.title) })) : [],
            set: (value) => setChosen((current) => ({ ...current, [contribution.key]: value })),
          },
        ];
      }),
    [settingContributions, values, contributorT, setChosen],
  );

  // ----- the map as modules see it -----
  const summary = useMemo(() => summaryOf(documentId, name, head), [documentId, name, head]);
  // The variant values the view shows, one frozen record shared by every contributor's map.
  const variant = useMemo(() => Object.freeze(Object.fromEntries(variants)), [variants]);
  const infos = useRef(new Map<string, MapInfo>());
  const infoOf = useCallback(
    (moduleId: string): MapInfo => {
      const own: Record<string, MapSettingValue> = {};
      for (const contribution of settingContributions) {
        if (contribution.module.id === moduleId) {
          own[contribution.id] = values.get(contribution.key) ?? contribution.value.initial;
        }
      }
      const before = infos.current.get(moduleId);
      if (
        before !== undefined &&
        before.id === summary.id &&
        before.name === summary.name &&
        before.layers === summary.layers &&
        before.width === summary.width &&
        before.height === summary.height &&
        before.canEdit === enabled &&
        before.variant === variant &&
        JSON.stringify(before.settings) === JSON.stringify(own)
      ) {
        return before;
      }
      const made: MapInfo = Object.freeze({ ...summary, canEdit: enabled, settings: Object.freeze(own), variant });
      infos.current.set(moduleId, made);
      return made;
    },
    [summary, enabled, settingContributions, values, variant],
  );

  // ----- actions -----
  const latest = useRef({ session: objects.session, content, kinds, t, language, canEdit: enabled });
  useEffect(() => {
    latest.current = { session: objects.session, content, kinds, t, language, canEdit: enabled };
  });
  const actionsWith = useCallback((finish: () => void) => makeMapActions(() => latest.current, { setStatus: setHint, finish }), [setHint]);
  // The actions read the newest state when they are called, never while rendering.
  // eslint-disable-next-line react-hooks/refs
  const [actions] = useState(() => makeMapActions(() => latest.current, { setStatus: setHint, finish: () => undefined }));

  // ----- overlays and tools -----
  const overlays = useContributedOverlays({
    stage,
    infoOf,
    onFailed: (title) => announce(t("extend.overlays.failedSay", { overlay: title })),
  });
  const tools = useContributedTools({
    session: objects.session,
    stage,
    space: objects.space,
    kinds,
    enabled,
    tool,
    setTool,
    input,
    announce,
    actions: actionsWith,
  });

  // ----- actions from modules -----
  const commandContributions = useSlot("core.map/commands@1");
  const selection = objects.selection;
  const version = content.version();
  const selected = useMemo<ObjectView[]>(() => {
    void version;
    return selection.refs().flatMap((ref) => {
      const object = content.objects(ref.layerId).get(ref.id);
      return object === undefined ? [] : [objectViewOf(ref.layerId, object, kinds)];
    });
  }, [selection, content, kinds, version]);
  const commands = useMemo<ContributedCommand[]>(() => {
    if (!enabled) {
      return [];
    }
    return commandContributions.map((contribution) => {
      const command = contribution.value;
      const needsSelection = command.needs === "selection" || (command.kinds !== undefined && command.kinds.length > 0);
      const unavailable =
        needsSelection && selected.length === 0
          ? t("extend.commands.needsSelection")
          : command.kinds !== undefined && command.kinds.length > 0 && !selected.every((object) => object.kind !== null && command.kinds?.includes(object.kind) === true)
            ? t("extend.commands.needsKinds")
            : null;
      const title = contributorT(contribution, command.title);
      return {
        key: contribution.key,
        module: contribution.module.displayName,
        title,
        icon: command.icon ?? null,
        unavailable,
        run: () => {
          const status = stage.status();
          const cell: CellPoint | null = status.cursor ?? status.hover;
          const context = Object.freeze({ map: infoOf(contribution.module.id), selection: Object.freeze([...selected]), cell: cell === null ? null : Object.freeze({ x: cell.x, y: cell.y }) });
          const failed = (error: unknown): void => {
            reportFailure(contribution, error);
            announce(t("extend.commands.failed", { command: title }));
          };
          void loadOnce(command, command.load).then((implementation) => {
            try {
              if (typeof implementation?.run !== "function") {
                throw new Error(`The action ${contribution.key} loaded no implementation with run`);
              }
              // `run` is typed to return nothing, yet an `async run` fits that type: its failure comes later.
              const result: unknown = implementation.run(context, actionsWith(() => undefined));
              if (typeof result === "object" && result !== null && typeof (result as { then?: unknown }).then === "function") {
                (result as PromiseLike<unknown>).then(undefined, failed);
              }
            } catch (error) {
              failed(error);
            }
          }, failed);
        },
      };
    });
  }, [enabled, commandContributions, selected, t, contributorT, stage, infoOf, reportFailure, announce, actionsWith]);

  return useMemo<MapExtensions>(
    () => ({
      overlays: overlays.list,
      setOverlay: overlays.setOn,
      settings,
      tools: tools.list,
      toolOfKey: tools.toolOfKey,
      commands,
      hint,
      wordsAt: overlays.wordsAt,
      infoOf,
      actions,
      sources: overlays.sources,
    }),
    [overlays.list, overlays.setOn, settings, tools.list, tools.toolOfKey, commands, hint, overlays.wordsAt, infoOf, actions, overlays.sources],
  );
}

/**
 * The sections other modules add to the inspector of one object, for the kinds they name, each contained.
 *
 * @param props - the object
 * @returns the sections, or nothing
 */
export function ContributedSections(props: { readonly object: ObjectView }): ReactElement | null {
  const t = messages.useT();
  const contributorT = useContributionT();
  const extensions = useMapExtensions();
  const contributions = useSlot("core.map/inspectors@1");
  const { object } = props;
  const kind = object.kind;
  const mine = kind === null ? [] : contributions.filter((contribution) => contribution.value.kinds.includes(kind));
  if (extensions === null || mine.length === 0) {
    return null;
  }
  return (
    <>
      {mine.map((contribution) => {
        const headingId = `section-${contribution.key.replace(/[^a-zA-Z0-9-]/g, "-")}`;
        return (
          <section key={contribution.key} className="flex flex-col gap-1.5" aria-labelledby={headingId} data-contributed-section={contribution.key}>
            <h3 id={headingId} className="text-caption font-medium text-text-secondary">
              {contributorT(contribution, contribution.value.title)}
            </h3>
            <ContributionOutlet
              contribution={contribution}
              load={contribution.value.load}
              props={{ object, map: extensions.infoOf(contribution.module.id), actions: extensions.actions }}
              fallback={<p className="text-caption text-text-secondary">{t("extend.inspector.failed")}</p>}
            />
          </section>
        );
      })}
    </>
  );
}

/**
 * The status bar's items from other modules, for the cell under the cursor, each contained.
 *
 * @param props - the cell
 * @returns the items, or nothing
 */
export function ContributedStatus(props: { readonly cell: CellPoint | null }): ReactElement | null {
  const extensions = useMapExtensions();
  const contributions = useSlot("core.map/status@1");
  const [failed, setFailed] = useState<ReadonlySet<string>>(new Set());
  const cell = props.cell;
  const stable = useMemo(() => (cell === null ? null : { x: cell.x, y: cell.y }), [cell?.x, cell?.y]); // eslint-disable-line react-hooks/exhaustive-deps
  if (extensions === null || contributions.length === 0) {
    return null;
  }
  return (
    <>
      {contributions
        .filter((contribution) => !failed.has(contribution.key))
        .map((contribution) => (
          <span key={contribution.key} className="hidden min-w-0 shrink truncate md:inline" data-contributed-status={contribution.key}>
            <ContributionOutlet
              contribution={contribution}
              load={contribution.value.load}
              props={{ map: extensions.infoOf(contribution.module.id), cell: stable }}
              fallback={<Failed onFail={() => setFailed((current) => new Set([...current, contribution.key]))} />}
            />
          </span>
        ))}
    </>
  );
}
