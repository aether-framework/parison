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
 * The extension API of the Map module in the browser: the types of the slots other modules fill in the map view, of
 * the components the map provides for other modules' views, and of the service other modules read maps through,
 * published as the types-only package `@parison-api/core.map`.
 *
 * @remarks
 * A module builds on the map in four ways, and never by touching a map document itself:
 *
 * - it **draws** over the map through a painter (`core.map/overlays@1`), in the map view and in embedded stages;
 * - it **acts** on the map through the host's actions, from a tool in the rail (`core.map/tools@1`), a section of the
 *   inspector (`core.map/inspectors@1`) or a command in the map's menu (`core.map/commands@1`); every action is
 *   checked against the object kind's schema, becomes one labeled step the person can undo, and is refused with
 *   words when it cannot be done;
 * - it **adds** small things to the view: switches beside the view's own (`core.map/view-settings@1`) and short facts
 *   in the status bar (`core.map/status@1`);
 * - it **shows and edits its own data of tiles** in the tileset editor (`core.map/tileset-panels@1`), such as a
 *   collision mask kept as the module's payload on each tile;
 * - it **embeds** the map in its own views: a read-only stage (`core.map/stage@1`) and a field that picks a location
 *   (`core.map/location-field@1`), both rendered with `ProvidedOutlet`.
 *
 * Words a contribution names for the map's own chrome (a title, a choice) are keys of the contributor's messages,
 * which the map translates in the interface language. Object kinds are named by their id, `<module id>:<name>`, as
 * the contributor's Java side declares them on the extension point `core.map/object-kinds@1`.
 *
 * Every contribution runs contained: one that throws is switched off with a note where it was shown, the failure is
 * reported against its module, and the map goes on.
 *
 * ```ts
 * import { contribute, defineModule } from "@parison/module-sdk";
 * import type { MapOverlayContribution, MapToolContribution } from "@parison-api/core.map";
 *
 * const SPOTS: MapOverlayContribution = {
 *   title: "overlay.spots",
 *   group: "gameplay",
 *   load: async () => (await import("./map/spotsOverlay.ts")).spotsOverlay,
 * };
 * const PLACE_SPOT: MapToolContribution = {
 *   title: "tool.placeSpot",
 *   icon: "user-round",
 *   key: "n",
 *   kinds: ["acme.npc:spot"],
 *   load: async () => (await import("./map/placeSpot.ts")).placeSpot,
 * };
 *
 * export default defineModule({
 *   id: "acme.npc",
 *   views: [],
 *   contributions: [contribute("core.map/overlays@1", "spots", SPOTS), contribute("core.map/tools@1", "place-spot", PLACE_SPOT)],
 * });
 * ```
 *
 * The file holds types only; the build refuses anything that would put code into the package.
 *
 * @packageDocumentation
 */

import type { ChangeOutcome, ProvidedComponent, SlotComponent } from "@parison/module-sdk";
import type { ComponentType } from "react";

import type { ChunkRect, MapPainter, WorldPoint, WorldRect } from "./render/paintTypes.ts";
import type { CellPoint, LocationRef, MapSettingValue, Maps, MapSummary } from "./service/mapsTypes.ts";
import type { MapStageCameraProps } from "./stage-api/camera.ts";
import type { MapStageFigureProps } from "./stage-api/figures.ts";
import type { MapStageMarkProps } from "./stage-api/marks.ts";
import type { ObjectRef, ObjectView } from "./stage-api/objects.ts";
import type { MapStageStateProps, StageMoment } from "./stage-api/state.ts";

export type {
  ChunkRect,
  Described,
  IconStyle,
  ImageFrame,
  ImageStyle,
  LabelStyle,
  MapPainter,
  PaintColor,
  PaintIcon,
  PaintImage,
  SemanticColor,
  ShapeStyle,
  SpriteStyle,
  TileStyle,
  WorldPoint,
  WorldRect,
} from "./render/paintTypes.ts";
export type {
  CellPoint,
  CellRect,
  LocationRef,
  MapCells,
  MapFileRef,
  MapLayerKind,
  MapLayerSummary,
  MapObject,
  MapObjectShape,
  MapOrientation,
  MapProperty,
  MapRegion,
  MapSettingValue,
  Maps,
  MapSummary,
  MapText,
  PlacedObject,
} from "./service/mapsTypes.ts";
export type { CellBox, CommentRegion, MarkKind, RegionMark, RegionPoint, RegionView } from "./comments/regionTypes.ts";
export type { MapStageCamera, MapStageCameraProps, MapStageHandle, StageCameraState, StageFrame, StageShot } from "./stage-api/camera.ts";
export type { StageFigure } from "./render/figures/figure.ts";
export type { MapStageFigureProps, StageDepth, StageDepthFound } from "./stage-api/figures.ts";
export type { MapStageMarkProps, StageMark, StageMarkEvent, StagePick, StageTarget } from "./stage-api/marks.ts";
export type { ObjectRef, ObjectView } from "./stage-api/objects.ts";
export type { MapStageStateProps, StageMoment, StageState } from "./stage-api/state.ts";

// ----- shared views -----

/**
 * The icons the map draws for tools, commands and object kinds, by their Lucide name.
 *
 * @remarks
 * The map draws icons on the canvas as well as in its chrome, so it carries this set itself. An object kind whose
 * Java declaration names another Lucide icon is shown with `map-pin`.
 */
export type MapIconName =
  | "map-pin"
  | "user"
  | "user-round"
  | "users"
  | "door-open"
  | "house"
  | "store"
  | "flag"
  | "star"
  | "tree-pine"
  | "trees"
  | "sprout"
  | "apple"
  | "fish"
  | "anchor"
  | "ship"
  | "tent"
  | "castle"
  | "swords"
  | "shield"
  | "skull"
  | "gem"
  | "key-round"
  | "lock"
  | "lamp"
  | "lightbulb"
  | "flame"
  | "sparkles"
  | "package"
  | "coins"
  | "scroll"
  | "book-open"
  | "message-circle"
  | "footprints"
  | "signpost"
  | "route"
  | "milestone"
  | "camera"
  | "clapperboard"
  | "bell"
  | "eye"
  | "circle-dot"
  | "crosshair"
  | "target"
  | "box"
  | "zap"
  | "droplets"
  | "mountain";

/**
 * The map a contribution works on, as far as it needs to know it.
 *
 * @remarks
 * Deliberately small: the map's head, chunks and objects stay the map's. A contribution that needs cells or objects
 * reads them through the service `core.map/maps@1`.
 */
export interface MapInfo extends MapSummary {
  /** Whether the person may change the map here: an editor, with the simple face off. */
  readonly canEdit: boolean;
  /**
   * The values of the contributor's own view settings (`core.map/view-settings@1`), by the id the contributor gave
   * each in `contribute`; the settings of other modules are not passed.
   */
  readonly settings: Readonly<Record<string, MapSettingValue>>;
  /**
   * The variant values the view shows, by the id of each of the map's variant dimensions, such as `{ season: "winter" }`:
   * the value the person chose, or the dimension's base where none was chosen. Empty for a map without variants.
   *
   * @remarks
   * The person switches variants in the view bar; a new value comes as a new `MapInfo`, so data gathered from it
   * follows, such as walkability on a frozen lake in winter. An embedded stage shows the values its embedder asks for
   * with `state`, and the base of every other dimension.
   *
   * @example
   * ```ts
   * const winter = map.variant["season"] === "winter";
   * ```
   */
  readonly variant: Readonly<Record<string, string>>;
  /**
   * The moment in the game the view shows, where it is not the project's: an embedded stage that plays a scene at
   * night has one; the map view has none.
   *
   * @remarks
   * An overlay whose data follows the project's clock reads this first and takes only what it leaves out from the
   * clock, or it shows the wrong hour inside a scene. It comes as a new `MapInfo` whenever it changes.
   *
   * @example
   * ```ts
   * const minute = map.moment?.minute ?? clock.time.minute;
   * ```
   */
  readonly moment?: StageMoment;
}

/** The value of a property an action sets: text, a number or a truth value, checked against the kind's schema. */
export type FieldInput = string | number | boolean;

/**
 * What an action answers: done, with its value, or refused, with the sentence that says why in the interface
 * language. The map also shows a refusal in its status bar, so a contribution may leave it at that.
 *
 * @typeParam T - the value of a done action
 */
export type MapActionResult<T> =
  | {
      /** Done. */
      readonly ok: true;
      /** What the action made or changed. */
      readonly value: T;
    }
  | {
      /** Refused. */
      readonly ok: false;
      /** Why, in the interface language, such as "Choose an object layer first." */
      readonly refusal: string;
    };

/**
 * The shape and place of an object to create, in the map's object space.
 *
 * @remarks
 * The kind's declaration lists the shapes it allows; another shape is refused.
 */
export type NewObjectShape =
  | {
      /** A point. */
      readonly shape: "point";
      /** Where. */
      readonly at: WorldPoint;
    }
  | {
      /** A rectangle or an ellipse. */
      readonly shape: "rectangle" | "ellipse";
      /** Its bounds; width and height above 0. */
      readonly rect: WorldRect;
    }
  | {
      /** A polygon (three points or more) or a polyline (two or more). */
      readonly shape: "polygon" | "polyline";
      /** Its points. */
      readonly points: readonly WorldPoint[];
    };

/** What {@link MapToolActions.updateObject} changes; what is left out stays. */
export interface ObjectUpdate {
  /** The new name. */
  readonly name?: string;
  /** The new position across. */
  readonly x?: number;
  /** The new position down. */
  readonly y?: number;
  /** The new width, above 0; not for points. */
  readonly width?: number;
  /** The new height, above 0; not for points. */
  readonly height?: number;
  /** The new rotation in degrees. */
  readonly rotation?: number;
  /** Properties to set, by name, checked against the kind's schema. */
  readonly fields?: Readonly<Record<string, FieldInput>>;
}

/**
 * What a contribution may do to the map: only through the host, which checks, records undo and shares the change with
 * everyone on the map.
 *
 * @remarks
 * Each change is one live step with a label in the interface language ("Placed NPC spot"), which the person's undo
 * takes back with its words. Values are checked against the schema of the object's kind as the inspector checks
 * them; a value that does not fit refuses the whole action and changes nothing. Changes are refused for those who may
 * only look, on a locked or hidden layer, and without an object layer chosen to put new objects in.
 *
 * @example
 * ```ts
 * const placed = actions.createObject("acme.npc:spot", { shape: "point", at: event.point }, { name: "Baker", fields: { facing: "down" } });
 * if (placed.ok) {
 *   actions.select([placed.value]);
 *   actions.finish();
 * }
 * ```
 */
export interface MapToolActions {
  /**
   * Creates an object of a kind in the object layer the person works in, and selects it.
   *
   * @param kind - the kind's id, `<module id>:<name>`
   * @param shape - its shape and place
   * @param options - its name, and property values; the kind's defaults fill the rest
   * @returns the new object, or why it was refused
   */
  createObject(
    kind: string,
    shape: NewObjectShape,
    options?: { readonly name?: string; readonly fields?: Readonly<Record<string, FieldInput>> },
  ): MapActionResult<ObjectRef>;
  /**
   * Sets one property of an object.
   *
   * @param ref - the object
   * @param name - the property's name
   * @param value - its value
   * @returns the object, or why it was refused
   */
  setProperty(ref: ObjectRef, name: string, value: FieldInput): MapActionResult<ObjectRef>;
  /**
   * Changes an object's name, place, size, rotation or properties as one step.
   *
   * @param ref - the object
   * @param update - what to change
   * @returns the object, or why it was refused
   */
  updateObject(ref: ObjectRef, update: ObjectUpdate): MapActionResult<ObjectRef>;
  /**
   * Selects objects; the inspector follows a single one.
   *
   * @param refs - the objects; empty selects nothing
   */
  select(refs: readonly ObjectRef[]): void;
  /**
   * Shows a short hint in the status bar, such as "Click where the spot goes"; `null` takes it away.
   *
   * @param text - the words in the interface language, or `null`
   */
  setStatus(text: string | null): void;
  /** Ends the tool and goes back to the one chosen before it; does nothing outside a tool. */
  finish(): void;
  /**
   * Returns the objects under a point on the shown object layers that may be changed, the topmost first.
   *
   * @param point - the point in object space
   * @returns the objects
   */
  objectsAt(point: WorldPoint): readonly ObjectView[];
  /**
   * Returns an object the view has loaded.
   *
   * @param ref - the object
   * @returns the object, or `null` when it is gone or not loaded
   */
  object(ref: ObjectRef): ObjectView | null;
}

// ----- core.map/overlays@1 -----

/** Where an overlay is listed in the view's overlay menu. */
export type MapOverlayGroup = "gameplay" | "view" | "checks";

/**
 * Something under a point of an overlay, in words: what the keyboard cursor reads out and the hover card shows.
 */
export interface OverlayItem {
  /** A short name, such as "Forage area: apples". */
  readonly label: string;
  /** More, such as "Ripe from day 3 to day 9", or nothing. */
  readonly description?: string;
}

/**
 * What a module draws over the map.
 *
 * @remarks
 * The map lists the overlay in its overlay menu under its group; each person switches it on and off for themselves,
 * and the choice is kept. Its code loads when it is first switched on.
 */
export interface MapOverlayContribution {
  /** The overlay's name in the menu, a key of the contributor's messages. */
  readonly title: string;
  /**
   * Where it is listed.
   *
   * @defaultValue `"gameplay"`
   */
  readonly group?: MapOverlayGroup;
  /**
   * Whether it is on before the person chose.
   *
   * @defaultValue false
   */
  readonly initiallyOn?: boolean;
  /**
   * Loads the overlay's code; called once, the result is kept.
   *
   * @returns the implementation
   */
  readonly load: () => Promise<MapOverlayImplementation<unknown>>;
}

/**
 * The code of an overlay: the data it draws, gathered in the contributor's scope, and how to draw it.
 *
 * @remarks
 * `useData` is a hook: it runs in the contributor's scope, as the contributor, and reads the contributor's own
 * documents. The map calls the other members with what `useData` last returned. The static part (`drawChunk`) is
 * recorded once per image tile and kept until the data changes; the live part (`drawLive`) every frame while the
 * overlay is on, so it should draw few items. An overlay that throws is switched off with a note in the menu.
 *
 * Members are methods, so an overlay of any data type fits the slot without a cast.
 *
 * @example
 * ```ts
 * export const spotsOverlay: MapOverlayImplementation<readonly Spot[]> = {
 *   useData: (map) => useSpots(map.id),
 *   drawChunk(painter, chunk, spots) {
 *     for (const spot of spots) {
 *       painter.circle(spot.at, 24, { fill: "progress", opacity: 0.25, description: spot.name });
 *     }
 *   },
 *   hit(at, spots) {
 *     const spot = spots.find((each) => Math.hypot(each.at.x - at.x, each.at.y - at.y) <= 24);
 *     return spot === undefined ? null : { label: spot.name };
 *   },
 * };
 * ```
 *
 * @typeParam D - the overlay's data
 */
export interface MapOverlayImplementation<D> {
  /**
   * Gathers the overlay's data; a hook, called on every render of the map view.
   *
   * @param map - the map
   * @returns the data; a new value redraws the overlay
   */
  useData(map: MapInfo): D;
  /**
   * Draws what is static per image tile.
   *
   * @param painter - the painter
   * @param chunk - the image tile; items may reach beyond it and are clipped to it
   * @param data - the data
   */
  drawChunk?(painter: MapPainter, chunk: ChunkRect, data: D): void;
  /**
   * Draws what changes from frame to frame.
   *
   * @param painter - the painter
   * @param view - the world rectangle in view
   * @param data - the data
   * @param time - the wall time in milliseconds
   */
  drawLive?(painter: MapPainter, view: WorldRect, data: D, time: number): void;
  /**
   * Says what is under a point; without it the descriptions of the drawn items are read out.
   *
   * @param at - the point in world pixels
   * @param data - the data
   * @returns the item, or `null` for nothing
   */
  hit?(at: WorldPoint, data: D): OverlayItem | null;
  /**
   * Says which image tiles to draw again when the data changed; every one when absent.
   *
   * @param before - the data drawn last
   * @param after - the new data
   * @returns the image tiles, or `"all"`
   */
  changed?(before: D, after: D): readonly ChunkRect[] | "all";
}

// ----- core.map/tools@1 -----

/** What happened in a tool's input event. */
export type MapInputKind = "press" | "drag" | "release" | "hover" | "leave" | "apply" | "finish" | "cancel";

/**
 * One input of a tool, from the pointer or the keyboard, already in the map's object space and snapped as the person
 * set it.
 *
 * @remarks
 * `press`, `drag` and `release` are a gesture of the primary button; `hover` follows the pointer or the keyboard
 * cursor; `leave` says the pointer left the map; `apply` is Enter at the keyboard cursor, which should do what a
 * click does there; `finish` is Enter or a double click that ends a gesture of several clicks; `cancel` is Escape or
 * another tool. The right button never reaches a tool: it always moves the map.
 */
export interface MapInputEvent {
  /** What happened. */
  readonly kind: MapInputKind;
  /** The point, snapped unless Ctrl frees it; `null` for `leave`, `finish` and `cancel`. */
  readonly point: WorldPoint | null;
  /** The point as the pointer or cursor gave it; `null` like `point`. */
  readonly raw: WorldPoint | null;
  /** The cell under the point, or `null`. */
  readonly cell: CellPoint | null;
  /** Whether the pointer moved since the press; for `release`. */
  readonly moved: boolean;
  /** Where the input came from. */
  readonly source: "pointer" | "keyboard";
  /** The modifier keys held. */
  readonly modifiers: {
    /** Shift. */
    readonly shift: boolean;
    /** Ctrl, or ⌘ on a Mac; it also frees the point from snapping. */
    readonly ctrl: boolean;
    /** Alt. */
    readonly alt: boolean;
  };
}

/**
 * A tool a module adds to the map's tool rail, in a group of its own, for those who may edit.
 *
 * @remarks
 * The rail shows the tool when every kind it names is declared by a module enabled in the project; it acts only
 * through {@link MapToolActions}. A suggested key is taken when no tool of the map or of an earlier contribution has
 * it, and the shortcut sheet lists it.
 */
export interface MapToolContribution {
  /** The tool's name, a key of the contributor's messages. */
  readonly title: string;
  /** Its icon. */
  readonly icon: MapIconName;
  /** A suggested single key, a letter or digit; ignored when it is taken. */
  readonly key?: string;
  /** The object kinds it creates or edits, by id; the tool is shown only while every one of them is declared. */
  readonly kinds?: readonly string[];
  /**
   * Loads the tool's code when it is first chosen; called once, the result is kept.
   *
   * @returns the implementation
   */
  readonly load: () => Promise<MapToolImplementation<unknown>>;
}

/**
 * The code of a tool: its state, what it does with input, and the preview and words for its state.
 *
 * @remarks
 * The map keeps the state, one per view, so the same code serves several views at once. `onInput` returns the next
 * state; a change redraws the preview and reads out `describe`. A tool that throws is switched off with a note in
 * the rail and the person is back on the previous tool.
 *
 * @example
 * ```ts
 * export const placeSpot: MapToolImplementation<WorldPoint | null> = {
 *   init: () => null,
 *   onInput(event, hover, actions) {
 *     if ((event.kind === "release" || event.kind === "apply") && event.point !== null) {
 *       const placed = actions.createObject("acme.npc:spot", { shape: "point", at: event.point });
 *       if (placed.ok) actions.select([placed.value]);
 *       return hover;
 *     }
 *     return event.kind === "hover" ? event.point : event.kind === "leave" ? null : hover;
 *   },
 *   drawPreview(painter, hover) {
 *     if (hover !== null) painter.circle(hover, 6, { stroke: "accent", description: "New NPC spot" });
 *   },
 *   describe: (hover) => (hover === null ? null : `New NPC spot at ${hover.x}, ${hover.y}`),
 * };
 * ```
 *
 * @typeParam S - the tool's state
 */
export interface MapToolImplementation<S> {
  /**
   * Returns the state when the tool is chosen.
   *
   * @returns the state
   */
  init(): S;
  /**
   * Handles one input.
   *
   * @param event - the input
   * @param state - the current state
   * @param actions - what the tool may do
   * @returns the next state
   */
  onInput(event: MapInputEvent, state: S, actions: MapToolActions): S;
  /**
   * Draws the preview of the state, such as the ghost of a spot under the cursor; called every frame while the tool
   * is chosen.
   *
   * @param painter - the painter; it takes points of the map's object space, the space the input comes in
   * @param state - the state
   */
  drawPreview?(painter: MapPainter, state: S): void;
  /**
   * Says the state in words, for those who cannot see the preview.
   *
   * @param state - the state
   * @returns the sentence, or `null` for nothing to say
   */
  describe?(state: S): string | null;
}

// ----- core.map/inspectors@1 -----

/** The actions an inspector section may take. */
export type ObjectInspectorActions = Pick<MapToolActions, "setProperty" | "updateObject" | "select" | "object">;

/** What an inspector section receives. */
export interface ObjectInspectorProps {
  /** The selected object, of one of the section's kinds. */
  readonly object: ObjectView;
  /** The map. */
  readonly map: MapInfo;
  /** What the section may do. */
  readonly actions: ObjectInspectorActions;
}

/**
 * A section a module adds to the inspector of objects of its kinds, between the kind's properties and the others.
 *
 * @remarks
 * The inspector already shows every field of the kind's schema; a section shows what the module knows beyond them,
 * such as which NPCs use a spot and when, read from the module's own documents. It is shown for one selected object.
 */
export interface ObjectInspectorContribution {
  /** The kinds it is for, by id. */
  readonly kinds: readonly string[];
  /** The section's heading, a key of the contributor's messages. */
  readonly title: string;
  /**
   * Loads the section's component; called once, the component is kept.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<ObjectInspectorProps>>;
}

// ----- core.map/commands@1 -----

/** What a command runs on. */
export interface MapCommandContext {
  /** The map. */
  readonly map: MapInfo;
  /** The selected objects. */
  readonly selection: readonly ObjectView[];
  /** The keyboard cursor's cell, or the cell under the pointer, or `null`. */
  readonly cell: CellPoint | null;
}

/** The code of a command. */
export interface MapCommandImplementation {
  /**
   * Runs the command. A command that throws, or whose `run` is `async` and its promise rejects, is reported against its
   * module and the person hears that it failed; the map goes on.
   *
   * @param context - the selection and cell it runs on
   * @param actions - what it may do
   */
  run(context: MapCommandContext, actions: MapToolActions): void;
}

/**
 * A command a module adds to the map's menu, such as "Make an NPC spot here".
 *
 * @remarks
 * The menu lists commands for those who may edit, under the contributing module's name. A command that needs a
 * selection is offered only while objects are selected, and with `kinds` only while each selected object is of one
 * of them.
 */
export interface MapCommandContribution {
  /** The command's name, a key of the contributor's messages. */
  readonly title: string;
  /** Its icon. */
  readonly icon?: MapIconName;
  /**
   * What it needs to run.
   *
   * @defaultValue `"nothing"`
   */
  readonly needs?: "nothing" | "selection";
  /** The kinds the selected objects must be of, by id. */
  readonly kinds?: readonly string[];
  /**
   * Loads the command's code when it first runs; called once, the result is kept.
   *
   * @returns the implementation
   */
  readonly load: () => Promise<MapCommandImplementation>;
}

// ----- core.map/view-settings@1 -----

/**
 * A switch or a choice a module adds beside the view's own settings, such as a preview of the time of day.
 *
 * @remarks
 * The value is the person's, per map, kept while the map is open, and passed to the module's overlays, tools,
 * inspector sections, status items and commands in {@link MapInfo.settings} under the contribution's id.
 *
 * @example
 * ```ts
 * contribute("core.map/view-settings@1", "time-of-day", {
 *   kind: "choice",
 *   title: "setting.timeOfDay",
 *   choices: [{ value: "day", title: "setting.day" }, { value: "night", title: "setting.night" }],
 *   initial: "day",
 * });
 * // in the module's overlay: map.settings["time-of-day"] === "night"
 * ```
 */
export type MapViewSettingContribution =
  | {
      /** A switch, on or off. */
      readonly kind: "switch";
      /** Its name, a key of the contributor's messages. */
      readonly title: string;
      /** The value before the person chose. */
      readonly initial: boolean;
    }
  | {
      /** A choice of one value. */
      readonly kind: "choice";
      /** Its name, a key of the contributor's messages. */
      readonly title: string;
      /** The values, each with its name as a key of the contributor's messages. */
      readonly choices: readonly {
        /** The value. */
        readonly value: string;
        /** Its name, a key of the contributor's messages. */
        readonly title: string;
      }[];
      /** The value before the person chose; one of the choices. */
      readonly initial: string;
    };

// ----- core.map/status@1 -----

/** What a status item receives. */
export interface MapStatusProps {
  /** The map. */
  readonly map: MapInfo;
  /** The cell under the pointer, else the keyboard cursor's, or `null`. */
  readonly cell: CellPoint | null;
}

/**
 * A short fact about the cell under the cursor, shown in the map's status bar, such as the biome a generator gave it.
 *
 * @remarks
 * Keep it to a few words; the bar truncates. Render `null` when there is nothing to say for the cell.
 */
export interface MapStatusContribution {
  /**
   * Loads the item's component; called once, the component is kept.
   *
   * @returns the component
   */
  readonly load: () => Promise<SlotComponent<MapStatusProps>>;
}

// ----- core.map/stage@1 -----

/**
 * The properties of the map stage another module embeds, read only: a cutscene's set, an NPC's daily route.
 *
 * @remarks
 * The stage draws with the map's renderer and caches, reads only what is in view, and stops drawing while it is off
 * screen. A map saved while it is shown is read again behind the picture, which changes in one step. Without a
 * `state` every variant dimension of the map shows its base value. The embedder's `drawLive` runs every frame while the stage shows and
 * `playing` is not `false`; a throw there is reported against the embedder and switches its drawing off, the map stays.
 *
 * A playing scene leads the camera with `shot`; the person may always look around, and the stage offers the way back.
 * `onStage` hands over what places elements on the map and asks it for points.
 *
 * Several stages at once share one memory budget, so keep to about four in view.
 *
 * @example
 * ```tsx
 * <ProvidedOutlet
 *   slot="core.map/stage@1"
 *   props={{ map: scene.map, camera: { fit: scene.area }, label: t("scene.stage"), drawLive: drawActors }}
 *   absent={<p>{t("scene.needsMap")}</p>}
 * />
 * ```
 */
export interface MapStageProps extends MapStageCameraProps, MapStageStateProps, MapStageFigureProps, MapStageMarkProps {
  /** The map document's id. */
  readonly map: string;
  /** The stage's accessible name, such as "Harbor at dawn". */
  readonly label: string;
  /**
   * The stage's height in CSS pixels; it takes its container's width.
   *
   * @defaultValue 320
   */
  readonly height?: number;
}

// ----- core.map/location-field@1 -----

/**
 * The properties of the field that picks a location, for a module's own forms.
 *
 * @remarks
 * Closed, the field names the place and its map ("Bakery door · Sonnenbach") with "Show on map" and "Change". Open, it
 * is a dialog with a search list of the accepted places, typed and walked with the keyboard, beside a stage of the
 * map that shows only those places; a click there or Enter in the list chooses, Escape keeps the value.
 *
 * The list leads with places: the maps that are the inside of a building on the shown map, then the objects whose kind
 * is declared a location, whose class names a place (a house, a door, a room) or, without a
 * class, whose name does (`bld_inn`). Objects of a contributed kind that is not a location, and objects whose class or
 * name tells machinery (a zone, a collision, a light), are hidden until the person includes them. A contributed kind
 * meant to be picked as a place therefore declares itself a location.
 *
 * @example
 * ```tsx
 * <ProvidedOutlet
 *   slot="core.map/location-field@1"
 *   props={{ value: npc.home, onChange: (home) => change({ ...npc, home }), accepts: ["acme.npc:spot"], label: t("npc.home") }}
 *   absent={<p>{t("npc.needsMap")}</p>}
 * />
 * ```
 */
export interface LocationFieldProps {
  /** The location, or `null` for none. */
  readonly value: LocationRef | null;
  /**
   * Hears a new location, or `null` when the person cleared it.
   *
   * @param value - the location
   */
  readonly onChange: (value: LocationRef | null) => void;
  /** The field's label, already translated. */
  readonly label: string;
  /**
   * The object kinds offered, by id.
   *
   * @defaultValue every named object
   */
  readonly accepts?: readonly string[];
  /**
   * The maps offered, by document id.
   *
   * @defaultValue every map of the project
   */
  readonly maps?: readonly string[];
  /**
   * The maps near the field's subject, most relevant first, such as the map of a character's home and then the map of
   * the stop before; the picker opens on the first of them the project has while the field holds no place.
   *
   * @remarks
   * Without a near map the picker opens on the map a place was last picked on, else on the first map.
   *
   * @defaultValue none
   */
  readonly nearMaps?: readonly string[];
  /**
   * Whether the field can be changed.
   *
   * @defaultValue false
   */
  readonly disabled?: boolean;
}

// ----- core.map/tileset-panels@1 -----

/** The tileset a panel is shown for. */
export interface TilesetPanelTileset {
  /** The tileset document's id. */
  readonly documentId: string;
  /** The tileset's name. */
  readonly name: string;
  /** The width of its tiles, in pixels. */
  readonly tileWidth: number;
  /** The height of its tiles, in pixels. */
  readonly tileHeight: number;
}

/** The tile a panel is shown for. */
export interface TilesetPanelTile {
  /** The tile's local id. */
  readonly id: number;
  /** The tile's class; empty for none. */
  readonly className: string;
  /** Its custom properties by name, as Tiled's text; class and list values are left out. */
  readonly properties: Readonly<Record<string, string>>;
  /** The width of the tile in pixels: its own image's in a collection, else the tileset's tile width. */
  readonly width: number;
  /** The height of the tile in pixels: its own image's in a collection, else the tileset's tile height. */
  readonly height: number;
}

/** What a tileset panel receives. */
export interface TilesetPanelProps {
  /** The tileset. */
  readonly tileset: TilesetPanelTileset;
  /** The chosen tile. */
  readonly tile: TilesetPanelTile;
  /**
   * The tile's payload of the type the contribution names, or `null` when the tile carries none or the contribution
   * names no type. `version` is the payload's data version, which the server migrated to the contributor's current
   * one before the view read it.
   */
  readonly payload: { readonly version: number; readonly data: unknown } | null;
  /** Whether the person may change the tileset now; `false` for viewers and while the document is read only. */
  readonly canEdit: boolean;
  /**
   * The color the person sees collision in, as `#rrggbb`: their own choice, made beside the tile's collision shapes
   * and kept for them alone, never in the tileset. A panel that draws collision (a mask, solid pixels, a hit box)
   * draws it in this color, so the person sees all of a tile's collision alike.
   *
   * ```ts
   * // Solid pixels as a translucent wash of the person's color.
   * context.fillStyle = `${props.collisionColor}80`;
   * context.fillRect(x, y, 1, 1);
   * ```
   */
  readonly collisionColor: string;
  /**
   * Draws the tile's pixels.
   *
   * @param context - where to draw
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width to draw at
   * @param height - the height to draw at
   * @returns `false` while the image is not loaded yet; the panel is rendered again once it is
   */
  readonly drawTile: (context: CanvasRenderingContext2D, x: number, y: number, width: number, height: number) => boolean;
  /**
   * Sets or removes the tile's payload of the contribution's type, as one labeled step the person can undo.
   *
   * @remarks
   * The data is stored in the contribution's `version` and must be what the contributor's Java codec of the payload
   * type reads: the server checks it when the tileset is saved, and a save it refuses is held for review in the
   * header. Does nothing while `canEdit` is `false` or when the contribution names no payload type.
   *
   * Prefer {@link TilesetPanelProps.changePayload} for anything computed from the payload: `setPayload` stores the
   * data whole, so data built from the payload a render showed writes over what another person saved since.
   *
   * @param data - the payload's data, or `null` to remove the payload
   * @param label - the words of the step, already translated, such as "Changed the collision mask of tile 5"
   * @returns what became of the change: `applied`, `unchanged`, `locked` while an open conflict covers the payload, or
   *   `readOnly`; after the last two nothing changed, and a panel keeps what the person typed
   */
  readonly setPayload: (data: unknown, label: string) => ChangeOutcome;
  /**
   * Changes the tile's payload of the contribution's type from what is stored at that moment, as one labeled step the
   * person can undo.
   *
   * @remarks
   * The update is given the payload as the document holds it when the change is made, which may be newer than the
   * `payload` the panel was last rendered with: another person's save may have arrived in between, or removed the
   * payload. Compute the new data from that argument and touch only what the person changed, so the rest of the
   * other person's save stays.
   *
   * ```ts
   * // Sets the kind and keeps the pixels as they are stored now; does nothing when the mask is gone.
   * const outcome = props.changePayload((current) => (current === null ? undefined : { ...(current.data as Mask), kind }), label);
   * ```
   *
   * @param update - computes the next data from the stored payload (`null` when the tile carries none): the data to
   *   store, `null` to remove the payload, or `undefined` to leave everything as it is
   * @param label - the words of the step, already translated
   * @returns what became of the change, as for `setPayload`; `unchanged` when the update left everything as it is
   */
  readonly changePayload: (update: (current: { readonly version: number; readonly data: unknown } | null) => unknown, label: string) => ChangeOutcome;
  /**
   * Keeps a text the person typed in the panel and that could not be stored, in the editor's list of such texts,
   * where it stays with a way to copy it until the person dismisses it. For a field that goes away with typed text
   * (another tile chosen, the payload removed by another person): never drop the text without a word.
   *
   * @param draft - the sentence that says what happened, quoting the text, already translated; and the text itself
   */
  readonly keepDraft: (draft: { readonly message: string; readonly text: string }) => void;
}

/**
 * A panel a module adds to the tileset editor, shown for the chosen tile below the tile's class and properties.
 *
 * @remarks
 * The panel shows and edits what the module keeps on tiles: its payload type, declared on the extension point
 * `core.map/tile-data@1` as a tile data kind of form PAYLOAD, or anything it reads from the tile's class and
 * properties. It is shown to everyone who opens the tileset, viewers included; `canEdit` says whether it may change
 * anything. Every change goes through `setPayload`, so it is one step of the person's undo and reaches the others who
 * have the tileset open as soon as it is saved. A panel that throws is replaced by a note and reported against its
 * module; the editor goes on.
 *
 * ```ts
 * contribute("core.map/tileset-panels@1", "mask", {
 *   title: "mask.title",
 *   payload: "acme.engine:mask",
 *   version: 1,
 *   load: async () => (await import("./MaskPanel.tsx")).MaskPanel,
 * });
 * ```
 */
export interface TilesetPanelContribution {
  /** The panel's heading, a key of the contributor's messages. */
  readonly title: string;
  /** The payload type the panel edits, `<module id>:<name>`, declared by the contributor; omitted for none. */
  readonly payload?: string;
  /**
   * The data version `setPayload` stores the payload in: the contributor's current data version of the type.
   *
   * @defaultValue 1
   */
  readonly version?: number;
  /**
   * Loads the panel's component; called once, the component is kept.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<TilesetPanelProps>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** What modules draw over the map. */
    "core.map/overlays@1": MapOverlayContribution;
    /** Tools modules add to the map's rail. */
    "core.map/tools@1": MapToolContribution;
    /** Sections modules add to the inspector of their object kinds. */
    "core.map/inspectors@1": ObjectInspectorContribution;
    /** Commands modules add to the map's menu. */
    "core.map/commands@1": MapCommandContribution;
    /** Switches and choices modules add beside the view's settings. */
    "core.map/view-settings@1": MapViewSettingContribution;
    /** Short facts modules add to the status bar. */
    "core.map/status@1": MapStatusContribution;
    /** Panels modules add to the tileset editor for the chosen tile. */
    "core.map/tileset-panels@1": TilesetPanelContribution;
    /** The read-only map stage other modules embed. */
    "core.map/stage@1": ProvidedComponent<MapStageProps>;
    /** The field that picks a location. */
    "core.map/location-field@1": ProvidedComponent<LocationFieldProps>;
  }

  interface ServiceTypes {
    /** The maps of the project, version 1.1. */
    "core.map/maps@1": Maps;
  }
}
