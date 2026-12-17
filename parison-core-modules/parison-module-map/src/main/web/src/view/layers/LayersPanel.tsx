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
 * The layers panel: the map's layer tree, the topmost first as Tiled shows it, with visibility, solo, folded groups,
 * the active layer and its opacity, the legend of data layers, and, for people who may edit the map, the layers
 * themselves managed as in Tiled.
 *
 * @remarks
 * The tree is one tab stop: the arrow keys walk the rows, Space shows or hides a layer, Enter makes it the active one,
 * S shows only that layer (and again shows them all), Left and Right fold and unfold groups. The eye of each row is a
 * pointer shortcut for the same toggle; Alt and a click on it shows only that layer. Above the tree, one switch hides
 * the layers of markers that show (object layers seen to hold markers only, never those whose tile objects draw the
 * map, such as trees, nor those not seen yet) and again shows exactly those, and another shows every layer the person
 * hid; neither shows a layer the map itself hides.
 *
 * Showing, hiding and dimming a layer here changes the person's own view, not the map; the panel says so and offers
 * the way back to the map's settings. The map remembers the person's view of it, so it opens again as they left it.
 * A layer bound to a variant names the variant it shows in, and is dimmed while another one is chosen. In the slim
 * face, for people who look rather than build, layers of objects and data fold away behind "More layers".
 *
 * Managing the layers follows Tiled: a bar of actions over the tree (a new tile, object, image or group layer above
 * the active one, duplicate, raise, lower, delete, properties), the same actions in each row's context menu, a double
 * click or F2 to rename in place (Enter keeps the name, Escape the old one), Delete to delete without asking (undo is
 * the safety, offered at once; a layer with objects that documents use as places stays, and a dialog names them), Ctrl+Shift+Up and Down to raise and lower, and a drag that shows a line where the
 * layer lands and frames the group that takes it in. Each action is one step of the person's undo, written into the
 * map for everyone.
 *
 * @packageDocumentation
 */

import { Button, Checkbox, ContextMenu, cn, Dialog, DropdownMenu, IconButton } from "@parison/ui";
import {
  ArrowDown,
  ArrowUp,
  Binary,
  Bot,
  ChevronDown,
  ChevronRight,
  Copy,
  Eye,
  EyeOff,
  FileText,
  Folder,
  FolderInput,
  FolderOutput,
  History,
  Image,
  LayoutGrid,
  Lock,
  LockOpen,
  MapPinned,
  Pencil,
  PencilOff,
  Plus,
  Shapes,
  SlidersHorizontal,
  Trash2,
} from "lucide-react";
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, PointerEvent as ReactPointerEvent, ReactElement, ReactNode } from "react";

import { openDocument, useDraft, useHostClock, useLayerUses, usePermissions, useViewState } from "@parison/module-sdk";
import type { ReferenceUser } from "@parison/module-sdk";

import type { NewLayerKind } from "../../edit/layerOps.ts";
import type { LayerJson, LayerKind } from "../../model/head.ts";
import { walkLayers } from "../../model/head.ts";
import { cssColor } from "../../model/objects.ts";
import { layerOpacity, layerVisible } from "../../model/scene.ts";
import type { LayerSettings } from "../../model/scene.ts";
import { LockConflicts } from "../inspector/lockConflicts.tsx";
import { LatePaintingList } from "./latePainting.tsx";
import { useKeepDraft } from "../inspector/keptDrafts.tsx";
import { LayerHoldList } from "./layerHolds.tsx";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { layerName } from "../inspector/describe.ts";
import { hiddenSettings, NO_LAYER_KINDS } from "./layerKinds.ts";
import type { LayerKinds } from "./layerKinds.ts";
import { dropPlace, soloSettings, technicalLayer, treeRows } from "./layerTree.ts";
import type { DropZone } from "./layerTree.ts";

/** How long the words on what this person may not change stay, in milliseconds. */
const STRUCTURE_SHOWS = 8000;

/** How long a deletion waits for the documents that use the layer, in milliseconds. */
const USES_WAIT = 4000;

/** How far a row is dragged before it moves, in CSS pixels. */
const DRAG_START = 6;

/** The icon of each kind of layer. */
const KIND_ICONS: Readonly<Record<LayerKind, ReactNode>> = {
  tiles: <LayoutGrid aria-hidden className="size-3.5" />,
  objects: <Shapes aria-hidden className="size-3.5" />,
  image: <Image aria-hidden className="size-3.5" />,
  group: <Folder aria-hidden className="size-3.5" />,
  data: <Binary aria-hidden className="size-3.5" />,
};

/** The kinds a person adds, in Tiled's order, with their icons. */
const NEW_KINDS: readonly { readonly kind: NewLayerKind; readonly icon: ReactNode }[] = [
  { kind: "TILES", icon: <LayoutGrid aria-hidden /> },
  { kind: "OBJECTS", icon: <Shapes aria-hidden /> },
  { kind: "IMAGE", icon: <Image aria-hidden /> },
  { kind: "GROUP", icon: <Folder aria-hidden /> },
];

/** The look of a small text button of the panel. */
const SMALL_BUTTON =
  "inline-flex h-7 items-center gap-1.5 rounded-[7px] px-1.5 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60 disabled:hover:bg-transparent disabled:hover:text-text-secondary [&_svg]:size-3.5";

/** No layer waits for the answer about its uses. */
const NOTHING_CHECKED: ReadonlySet<string> = new Set();

/** A layer that is not deleted because documents use places on it. */
interface LayerInUse {
  /** The layer. */
  readonly layer: LayerJson;
  /** The documents. */
  readonly documents: readonly ReferenceUser[];
}

/** A drag of a row in progress. */
interface Drag {
  /** The dragged layer. */
  readonly layerId: string;
  /** Where the press started. */
  readonly y: number;
  /** The pointer. */
  readonly pointerId: number;
  /** Whether it moved far enough to be a drag. */
  readonly moving: boolean;
  /** Where it would land now, or `null`. */
  readonly target: { readonly layerId: string; readonly zone: DropZone } | null;
}

/**
 * Tells whether a key event is Tiled's shortcut with Ctrl (or ⌘) and Shift and a key.
 *
 * @param event - the key
 * @param key - the key, lower case
 * @returns `true` for Ctrl+Shift and the key
 */
export function ctrlShift(event: { readonly ctrlKey: boolean; readonly metaKey: boolean; readonly shiftKey: boolean; readonly altKey: boolean; readonly key: string }, key: string): boolean {
  return (event.ctrlKey || event.metaKey) && event.shiftKey && !event.altKey && event.key.toLowerCase() === key.toLowerCase();
}

/**
 * The menu items of a layer's actions, for its context menu.
 *
 * @param props - the texts, the layer and what each item does
 * @returns the items
 */
function LayerMenuItems(props: {
  readonly t: MapT;
  readonly layer: LayerJson;
  readonly onNew: (kind: NewLayerKind) => void;
  readonly onRename: () => void;
  readonly onDuplicate: () => void;
  readonly onRemove: () => void;
  readonly onRaise: () => void;
  readonly onLower: () => void;
  readonly onGroup: () => void;
  readonly onUngroup: () => void;
  readonly onLock: () => void;
  readonly onProperties: () => void;
}): ReactElement {
  const { t, layer } = props;
  return (
    <>
      <ContextMenu.Sub>
        <ContextMenu.SubTrigger>
          <Plus aria-hidden className="size-4" />
          {t("layerEdit.newLayer")}
        </ContextMenu.SubTrigger>
        <ContextMenu.SubContent>
          {NEW_KINDS.map((entry) => (
            <ContextMenu.Item key={entry.kind} onSelect={() => props.onNew(entry.kind)} className="[&_svg]:size-4">
              {entry.icon}
              {t(`layerEdit.new.${entry.kind}`)}
            </ContextMenu.Item>
          ))}
        </ContextMenu.SubContent>
      </ContextMenu.Sub>
      <ContextMenu.Separator />
      <ContextMenu.Item onSelect={props.onRename}>
        <Pencil aria-hidden className="size-4" />
        {t("layerEdit.rename")}
        <span className="ms-auto ps-4 text-caption text-text-secondary">F2</span>
      </ContextMenu.Item>
      <ContextMenu.Item onSelect={props.onDuplicate}>
        <Copy aria-hidden className="size-4" />
        {t("layerEdit.duplicate")}
        <span className="ms-auto ps-4 text-caption text-text-secondary">{t("keys.names.ctrl")}+{t("keys.names.shift")}+D</span>
      </ContextMenu.Item>
      <ContextMenu.Item onSelect={props.onRaise}>
        <ArrowUp aria-hidden className="size-4" />
        {t("layerEdit.raise")}
        <span className="ms-auto ps-4 text-caption text-text-secondary">{t("keys.names.ctrl")}+{t("keys.names.shift")}+↑</span>
      </ContextMenu.Item>
      <ContextMenu.Item onSelect={props.onLower}>
        <ArrowDown aria-hidden className="size-4" />
        {t("layerEdit.lower")}
        <span className="ms-auto ps-4 text-caption text-text-secondary">{t("keys.names.ctrl")}+{t("keys.names.shift")}+↓</span>
      </ContextMenu.Item>
      <ContextMenu.Item onSelect={props.onGroup}>
        <FolderInput aria-hidden className="size-4" />
        {t("layerEdit.group")}
      </ContextMenu.Item>
      {layer.kind === "group" ? (
        <ContextMenu.Item onSelect={props.onUngroup}>
          <FolderOutput aria-hidden className="size-4" />
          {t("layerEdit.ungroup")}
        </ContextMenu.Item>
      ) : null}
      <ContextMenu.Item onSelect={props.onLock}>
        {layer.locked ? <LockOpen aria-hidden className="size-4" /> : <Lock aria-hidden className="size-4" />}
        {layer.locked ? t("edit.lock.unlock", { layer: layerName(t, layer) }) : t("edit.lock.lock", { layer: layerName(t, layer) })}
      </ContextMenu.Item>
      <ContextMenu.Separator />
      <ContextMenu.Item onSelect={props.onRemove}>
        <Trash2 aria-hidden className="size-4" />
        {t("layerEdit.remove")}
        <span className="ms-auto ps-4 text-caption text-text-secondary">{t("keys.names.delete")}</span>
      </ContextMenu.Item>
      <ContextMenu.Item onSelect={props.onProperties}>
        <SlidersHorizontal aria-hidden className="size-4" />
        {t("layerEdit.properties")}
      </ContextMenu.Item>
    </>
  );
}

/**
 * The field that renames a layer in its row: Enter or leaving it keeps the name, Escape the old one.
 *
 * @param props - the layer's name, and what keeping and cancelling do
 * @returns the field
 */
function RenameField(props: { readonly t: MapT; readonly name: string; readonly onDone: (name: string | null) => void }): ReactElement {
  const [value, setValue] = useState(props.name);
  const draftId = useId();
  const done = useRef(false);
  const finish = (name: string | null): void => {
    if (!done.current) {
      done.current = true;
      props.onDone(name);
    }
  };
  // A name being typed is the person's until it is kept: never shown as saved, kept when the page goes away or the
  // panel closes. An emptied name is no name and keeps nothing, as leaving the field does.
  useDraft(`layerRename:${draftId}`, value.trim() === "" || value === props.name ? null : { flush: () => finish(value) });
  return (
    <input
      // The field takes the focus as it opens, as Tiled's does.
      autoFocus
      aria-label={props.t("layerEdit.renameField", { layer: props.name })}
      title={props.t("layerEdit.renameHint")}
      value={value}
      onFocus={(event) => event.currentTarget.select()}
      onChange={(event) => setValue(event.target.value)}
      onClick={(event) => event.stopPropagation()}
      onPointerDown={(event) => event.stopPropagation()}
      onDoubleClick={(event) => event.stopPropagation()}
      onKeyDown={(event) => {
        event.stopPropagation();
        if (event.key === "Enter") {
          event.preventDefault();
          finish(value.trim() === "" ? null : value);
        } else if (event.key === "Escape") {
          // The rename answers Escape itself: the old name stays, and the map's Escape does nothing else.
          event.preventDefault();
          event.nativeEvent.preventDefault();
          finish(null);
        }
      }}
      onBlur={() => finish(value.trim() === "" ? null : value)}
      className="h-6 min-w-0 flex-1 rounded-[6px] border border-ring bg-background px-1.5 text-ui text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
    />
  );
}

/**
 * The layers panel.
 *
 * @param props - whether the active layer is highlighted, its change, and whether the slim face folds technical layers
 * @returns the panel
 */
export function LayersPanel(props: { readonly highlight: boolean; readonly onHighlight: (highlight: boolean) => void; readonly slim: boolean }): ReactElement {
  const t = messages.useT();
  const { head, settings, setSettings, shown, variants, activeLayer, setActiveLayer, lockLayer, lockPending, layerActions: actions, documentId: mapId, inspectLayer, ghosts, mayChangeLayer } = useMapView();
  const [suggestionsShown, setSuggestionsShown] = useViewState("suggestionsShown", true);
  // A layer the person's role would let them change but the project's rule keeps them from is marked read only.
  const roleEdits = usePermissions().canEdit;
  const highlightId = useId();
  const opacityId = useId();
  const keysId = useId();
  const [folded, setFolded] = useViewState<readonly string[]>("foldedGroups", []);
  const [solo, setSolo] = useViewState<{ readonly layer: string; readonly before: LayerSettings } | null>("solo", null);
  const [kinds] = useViewState<LayerKinds>("layerKinds", NO_LAYER_KINDS);
  const [hiddenMarkers, setHiddenMarkers] = useViewState<readonly string[] | null>("hiddenMarkers", null);
  const [, setDockTab] = useViewState<string | null>("dockTab", null);
  const [more, setMore] = useState(false);
  const [focusId, setFocusId] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<string | null>(null);
  const [drag, setDrag] = useState<Drag | null>(null);
  const rowRefs = useRef(new Map<string, HTMLLIElement>());
  const treeRef = useRef<HTMLUListElement | null>(null);
  const foldedSet = useMemo(() => new Set(folded), [folded]);
  const allRows = treeRows(head.layers, foldedSet);
  const technical = props.slim ? allRows.filter((row) => technicalLayer(row.layer)) : [];
  const rows = props.slim && !more ? allRows.filter((row) => !technicalLayer(row.layer)) : allRows;
  const layers = walkLayers(head.layers);
  const active = layers.find((entry) => entry.layer.id === activeLayer)?.layer ?? null;
  const changed = settings.visible.size > 0 || settings.opacity.size > 0;
  const current = rows.find((row) => row.layer.id === focusId)?.layer.id ?? rows.find((row) => row.layer.id === activeLayer)?.layer.id ?? rows[0]?.layer.id ?? null;
  // The layer the bar's actions act on: the active one, as in Tiled, else the row with the focus.
  const subject = active?.id ?? current;
  const subjectLayer = layers.find((entry) => entry.layer.id === subject)?.layer ?? null;
  const editable = actions.canEdit;

  const toggle = (layer: LayerJson): void => {
    setSolo(null);
    setSettings((now) => {
      const visible = new Map(now.visible);
      const next = !layerVisible(layer, now);
      if (next === layer.visible) {
        visible.delete(layer.id);
      } else {
        visible.set(layer.id, next);
      }
      return { ...now, visible };
    });
  };
  // The layers of markers that show: object layers seen to hold markers only, never one that draws the map with tile
  // objects such as trees and houses, nor one not seen yet.
  const markersShown = kinds.markers.filter((id) => shown.has(id));
  const hiddenByPerson = [...settings.visible.values()].includes(false);
  // Hides the markers that show and remembers which; showing them again brings back exactly those.
  const toggleMarkers = (): void => {
    setSolo(null);
    if (hiddenMarkers !== null) {
      const back = hiddenMarkers;
      setSettings((now) => ({ ...now, visible: new Map([...now.visible].filter(([id, show]) => show || !back.includes(id))) }));
      setHiddenMarkers(null);
      return;
    }
    setSettings((now) => hiddenSettings(now, walkLayers(head.layers).map((entry) => entry.layer), markersShown));
    setHiddenMarkers(markersShown);
  };
  // Shows every layer the person hid; a layer the map itself hides, such as another season's, stays hidden.
  const showHidden = (): void => {
    setSolo(null);
    setHiddenMarkers(null);
    setSettings((now) => ({ ...now, visible: new Map([...now.visible].filter(([, show]) => show)) }));
  };
  const toggleSolo = (layer: LayerJson): void => {
    if (solo !== null && solo.layer === layer.id) {
      setSettings(() => solo.before);
      setSolo(null);
      return;
    }
    const before = solo?.before ?? settings;
    setSolo({ layer: layer.id, before });
    setSettings((now) => soloSettings(head.layers, layer.id, now));
  };
  const setOpacity = (layer: LayerJson, value: number): void => {
    setSettings((now) => {
      const opacity = new Map(now.opacity);
      if (Math.abs(value - layer.opacity) < 0.005) {
        opacity.delete(layer.id);
      } else {
        opacity.set(layer.id, value);
      }
      return { ...now, opacity };
    });
  };
  const fold = (layer: LayerJson, close: boolean): void => {
    if (layer.kind !== "group") {
      return;
    }
    setFolded((now) => (close ? [...new Set([...now, layer.id])] : now.filter((id) => id !== layer.id)));
  };
  const focusRow = (id: string): void => {
    setFocusId(id);
    rowRefs.current.get(id)?.focus();
  };

  // What a person who may not change the map tries that would change its layers says why nothing happens.
  const [structureTold, setStructureTold] = useState(false);
  const clock = useHostClock();
  const cancelTold = useRef<(() => void) | null>(null);
  const tellStructure = (): void => {
    setStructureTold(true);
    cancelTold.current?.();
    cancelTold.current = clock.schedule(() => setStructureTold(false), STRUCTURE_SHOWS);
  };

  // A layer that comes into the tree after an action of this panel takes the focus there, so the keys go on with it.
  const wantFocus = useRef<string | null>(null);
  // Before an object layer goes, the documents that use its places are asked for; while some do, they are named.
  const layerUses = useLayerUses();
  // Several layers can wait for their answer at once, and each one that stays is told, one after the other.
  const asking = useRef(new Set<string>());
  const [checking, setChecking] = useState<ReadonlySet<string>>(NOTHING_CHECKED);
  const [inUse, setInUse] = useState<readonly LayerInUse[]>([]);
  useEffect(() => {
    const id = wantFocus.current;
    if (id !== null && rowRefs.current.has(id) && renaming === null) {
      wantFocus.current = null;
      focusRow(id);
    }
  });

  const addLayer = (kind: NewLayerKind): void => {
    if (!editable) {
      tellStructure();
      return;
    }
    const id = actions.add(kind, subject);
    if (id !== null) {
      wantFocus.current = id;
    }
  };
  const duplicateLayer = (layerId: string | null): void => {
    if (layerId === null) {
      return;
    }
    if (!editable) {
      tellStructure();
      return;
    }
    void actions.duplicate(layerId).then((id) => {
      if (id !== null) {
        wantFocus.current = id;
      }
    });
  };
  const removeLayer = (layerId: string | null): void => {
    if (layerId === null) {
      return;
    }
    if (!editable) {
      tellStructure();
      return;
    }
    const entry = layers.find((each) => each.layer.id === layerId)?.layer;
    const objects = entry === undefined ? [] : walkLayers([entry]).filter((each) => each.layer.kind === "objects").map((each) => each.layer.id);
    if (entry === undefined || objects.length === 0) {
      removeNow(layerId);
      return;
    }
    if (asking.current.has(layerId)) {
      return;
    }
    asking.current.add(layerId);
    setChecking(new Set(asking.current));
    // Without an answer in time the deletion goes ahead: the server refuses to drop a layer in use all the same.
    let cancel = (): void => undefined;
    const late = new Promise<null>((resolve) => {
      cancel = clock.schedule(() => resolve(null), USES_WAIT);
    });
    void Promise.race([layerUses(mapId, "objects", objects), late]).then((uses) => {
      cancel();
      asking.current.delete(layerId);
      setChecking(new Set(asking.current));
      if (uses !== null && uses.inUse) {
        setInUse((now) => [...now, { layer: entry, documents: uses.documents }]);
      } else {
        latestRemove.current(layerId);
      }
    });
  };
  const removeNow = (layerId: string): void => {
    // The focus goes to the row that takes the deleted one's place, as the active layer does.
    const index = rows.findIndex((row) => row.layer.id === layerId);
    const after = rows.slice(index + 1).find((row) => row.parent === rows[index]?.parent) ?? rows[index - 1];
    if (actions.remove(layerId) && after !== undefined) {
      wantFocus.current = after.layer.id;
    }
  };
  // The answer about the uses arrives after other renders: it deletes from the layers as they are then.
  const latestRemove = useRef(removeNow);
  useEffect(() => {
    latestRemove.current = removeNow;
  });
  const raiseLayer = (layerId: string | null, up: boolean): void => {
    if (layerId === null) {
      return;
    }
    if (!editable) {
      tellStructure();
      return;
    }
    if (up ? actions.raise(layerId) : actions.lower(layerId)) {
      wantFocus.current = layerId;
    }
  };
  const groupLayer = (layerId: string): void => {
    if (!editable) {
      tellStructure();
      return;
    }
    const id = actions.group(layerId);
    if (id !== null) {
      wantFocus.current = layerId;
    }
  };
  const ungroupLayer = (layerId: string): void => {
    if (!editable) {
      tellStructure();
      return;
    }
    actions.ungroup(layerId);
  };
  const startRename = (layerId: string | null): void => {
    if (layerId === null) {
      return;
    }
    if (!editable) {
      tellStructure();
      return;
    }
    setRenaming(layerId);
  };
  const keepDraft = useKeepDraft();
  const headNow = useRef(head);
  useLayoutEffect(() => {
    headNow.current = head;
  });
  const finishRename = (layerId: string, name: string | null): void => {
    setRenaming(null);
    if (name !== null && !actions.set(layerId, { name })) {
      // Someone else deleted the layer: the name is said. The field goes before this panel knows that.
      queueMicrotask(() => {
        if (!walkLayers(headNow.current.layers).some((entry) => entry.layer.id === layerId)) {
          keepDraft({ message: t("objectInspector.draftGone", { text: name, field: t("layerEdit.inspector.name") }), text: name }, "info");
        }
      });
    }
    wantFocus.current = layerId;
  };
  const showProperties = (layerId: string | null): void => {
    if (layerId === null) {
      return;
    }
    inspectLayer(layerId);
    setDockTab("inspector");
  };

  const onKeyDown = (event: ReactKeyboardEvent<HTMLUListElement>): void => {
    if (renaming !== null) {
      return;
    }
    // The row that has the focus answers, whatever the state saw last.
    const target = event.target instanceof HTMLElement ? event.target.closest("[data-layer]")?.getAttribute("data-layer") : null;
    const index = rows.findIndex((row) => row.layer.id === (target ?? current));
    const row = rows[index];
    if (row === undefined) {
      return;
    }
    if (ctrlShift(event, "ArrowUp") || ctrlShift(event, "ArrowDown")) {
      event.preventDefault();
      raiseLayer(row.layer.id, event.key === "ArrowUp");
      return;
    }
    if (ctrlShift(event, "d")) {
      event.preventDefault();
      duplicateLayer(row.layer.id);
      return;
    }
    if (event.key === "F2") {
      event.preventDefault();
      startRename(row.layer.id);
      return;
    }
    if (event.key === "ContextMenu" || (event.key === "F10" && event.shiftKey)) {
      // The context menu key and Shift+F10 open the row's menu at the row, where the browser does not by itself.
      event.preventDefault();
      const element = rowRefs.current.get(row.layer.id);
      const box = element?.getBoundingClientRect();
      element?.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true, clientX: (box?.left ?? 0) + 24, clientY: box?.bottom ?? 0 }));
      return;
    }
    if (event.key === "Delete" && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault();
      removeLayer(row.layer.id);
      return;
    }
    const go = (next: number): void => {
      const target = rows[Math.max(0, Math.min(rows.length - 1, next))];
      if (target !== undefined) {
        event.preventDefault();
        focusRow(target.layer.id);
      }
    };
    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }
    switch (event.key) {
      case "ArrowDown":
        go(index + 1);
        return;
      case "ArrowUp":
        go(index - 1);
        return;
      case "Home":
        go(0);
        return;
      case "End":
        go(rows.length - 1);
        return;
      case "ArrowRight":
        if (row.layer.kind === "group" && foldedSet.has(row.layer.id)) {
          event.preventDefault();
          fold(row.layer, false);
        } else if (row.layer.kind === "group") {
          go(index + 1);
        }
        return;
      case "ArrowLeft":
        if (row.layer.kind === "group" && !foldedSet.has(row.layer.id)) {
          event.preventDefault();
          fold(row.layer, true);
        } else if (row.parent !== null) {
          event.preventDefault();
          focusRow(row.parent);
        }
        return;
      case " ":
        event.preventDefault();
        toggle(row.layer);
        return;
      case "Enter":
        event.preventDefault();
        setActiveLayer(row.layer.id === activeLayer ? null : row.layer.id);
        return;
      case "s":
      case "S":
        event.preventDefault();
        toggleSolo(row.layer);
        return;
      default:
    }
  };

  // Dragging a row: a line shows where the layer lands, a framed group takes it in; Escape lets go of it.
  const zoneAt = (clientY: number): { readonly layerId: string; readonly zone: DropZone } | null => {
    for (const row of rows) {
      const element = rowRefs.current.get(row.layer.id);
      if (element === undefined) {
        continue;
      }
      const box = element.getBoundingClientRect();
      if (clientY < box.top || clientY >= box.bottom || box.height <= 0) {
        continue;
      }
      const at = (clientY - box.top) / box.height;
      if (row.layer.kind === "group") {
        return { layerId: row.layer.id, zone: at < 0.25 ? "above" : at > 0.75 ? "below" : "into" };
      }
      return { layerId: row.layer.id, zone: at < 0.5 ? "above" : "below" };
    }
    return null;
  };
  const dropOf = (dragged: Drag | null): { readonly parent: string | null; readonly index: number } | null =>
    dragged === null || dragged.target === null ? null : dropPlace(head.layers, dragged.layerId, dragged.target.layerId, dragged.target.zone, foldedSet);
  const onRowPointerDown = (event: ReactPointerEvent<HTMLLIElement>, layerId: string): void => {
    if (event.button !== 0 || !editable || renaming !== null) {
      return;
    }
    setDrag({ layerId, y: event.clientY, pointerId: event.pointerId, moving: false, target: null });
  };
  const onTreePointerMove = (event: ReactPointerEvent<HTMLUListElement>): void => {
    if (drag === null || drag.pointerId !== event.pointerId) {
      return;
    }
    if ((event.buttons & 1) === 0) {
      setDrag(null);
      return;
    }
    if (!drag.moving && Math.abs(event.clientY - drag.y) < DRAG_START) {
      return;
    }
    if (!drag.moving) {
      treeRef.current?.setPointerCapture?.(event.pointerId);
    }
    setDrag({ ...drag, moving: true, target: zoneAt(event.clientY) });
  };
  const onTreePointerUp = (event: ReactPointerEvent<HTMLUListElement>): void => {
    if (drag === null || drag.pointerId !== event.pointerId) {
      return;
    }
    const place = drag.moving ? dropOf(drag) : null;
    setDrag(null);
    if (place !== null) {
      if (actions.move(drag.layerId, place)) {
        wantFocus.current = drag.layerId;
      }
    }
  };
  useEffect(() => {
    if (drag === null || !drag.moving) {
      return undefined;
    }
    const onKey = (event: KeyboardEvent): void => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        setDrag(null);
      }
    };
    globalThis.addEventListener("keydown", onKey, true);
    return () => globalThis.removeEventListener("keydown", onKey, true);
  }, [drag]);
  const dropping = drag !== null && drag.moving ? drag.target : null;
  const droppable = dropOf(drag) !== null;

  const menuFor = (layer: LayerJson): ReactElement => (
    <LayerMenuItems
      t={t}
      layer={layer}
      onNew={(kind) => {
        if (!editable) {
          tellStructure();
          return;
        }
        const id = actions.add(kind, layer.id);
        if (id !== null) {
          wantFocus.current = id;
        }
      }}
      onRename={() => startRename(layer.id)}
      onDuplicate={() => duplicateLayer(layer.id)}
      onRemove={() => removeLayer(layer.id)}
      onRaise={() => raiseLayer(layer.id, true)}
      onLower={() => raiseLayer(layer.id, false)}
      onGroup={() => groupLayer(layer.id)}
      onUngroup={() => ungroupLayer(layer.id)}
      onLock={() => (lockLayer === null ? tellStructure() : lockLayer(layer.id, !layer.locked))}
      onProperties={() => showProperties(layer.id)}
    />
  );

  const newMenu = (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <IconButton label={t("layerEdit.newLayer")} icon={<Plus />} tooltip tooltipContent={<span>{t("layerEdit.newLayer")} · {t("layerEdit.newLayerHint")}</span>} disabled={!editable} />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content align="start" className="min-w-56">
        {NEW_KINDS.map((entry) => (
          <DropdownMenu.Item key={entry.kind} onSelect={() => addLayer(entry.kind)} className="[&_svg]:size-4">
            {entry.icon}
            {t(`layerEdit.new.${entry.kind}`)}
            {entry.kind === "TILES" ? <span className="ms-auto ps-4 text-caption text-text-secondary">{t("keys.names.ctrl")}+{t("keys.names.shift")}+N</span> : null}
          </DropdownMenu.Item>
        ))}
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );

  const bar = editable ? (
    <div role="toolbar" aria-label={t("layerEdit.actions")} className="flex items-center gap-0.5 border-b border-border/70 px-1.5 py-1">
      {newMenu}
      <IconButton
        label={t("layerEdit.duplicate")}
        icon={<Copy />}
        tooltip
        tooltipContent={`${t("layerEdit.duplicate")} · ${t("keys.names.ctrl")}+${t("keys.names.shift")}+D`}
        disabled={subject === null}
        onClick={() => duplicateLayer(subject)}
      />
      <IconButton
        label={t("layerEdit.raise")}
        icon={<ArrowUp />}
        tooltip
        tooltipContent={`${t("layerEdit.raise")} · ${t("keys.names.ctrl")}+${t("keys.names.shift")}+↑`}
        disabled={subject === null}
        onClick={() => raiseLayer(subject, true)}
      />
      <IconButton
        label={t("layerEdit.lower")}
        icon={<ArrowDown />}
        tooltip
        tooltipContent={`${t("layerEdit.lower")} · ${t("keys.names.ctrl")}+${t("keys.names.shift")}+↓`}
        disabled={subject === null}
        onClick={() => raiseLayer(subject, false)}
      />
      <IconButton
        label={t("layerEdit.remove")}
        icon={<Trash2 />}
        tooltip
        tooltipContent={`${t("layerEdit.remove")} · ${t("keys.names.delete")}`}
        disabled={subject === null}
        onClick={() => removeLayer(subject)}
      />
      <span className="mx-1 h-4 w-px bg-border" aria-hidden />
      <IconButton label={t("layerEdit.properties")} icon={<SlidersHorizontal />} tooltip disabled={subject === null} onClick={() => showProperties(subject)} />
      <span className="min-w-0 flex-1 truncate ps-1 text-caption text-text-secondary">{subjectLayer === null ? null : layerName(t, subjectLayer)}</span>
    </div>
  ) : null;

  if (allRows.length === 0) {
    return (
      <div className="flex flex-col gap-2 px-3 py-4">
        <p className="text-ui text-text-secondary">{editable ? t("layerEdit.noLayers") : t("layers.none")}</p>
        {editable ? (
          <div className="flex flex-wrap gap-1">
            {NEW_KINDS.map((entry) => (
              <button key={entry.kind} type="button" onClick={() => addLayer(entry.kind)} className={SMALL_BUTTON}>
                {entry.icon}
                {t(`layerEdit.new.${entry.kind}`)}
              </button>
            ))}
          </div>
        ) : null}
      </div>
    );
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex items-center gap-2 border-b border-border/70 px-3 py-2">
        <Checkbox id={highlightId} checked={props.highlight} onCheckedChange={(checked) => props.onHighlight(checked === true)} />
        <label htmlFor={highlightId} className="text-ui text-foreground">
          {t("layers.highlight")}
        </label>
      </div>
      {bar}
      <div className="flex flex-wrap items-center gap-1 border-b border-border/70 px-2 py-1">
        {walkLayers(head.layers).some((entry) => entry.layer.kind === "objects") ? (
          <button
            type="button"
            aria-pressed={hiddenMarkers !== null}
            disabled={hiddenMarkers === null && markersShown.length === 0}
            title={t("layers.markersHint")}
            onClick={toggleMarkers}
            className={cn(SMALL_BUTTON, "aria-pressed:bg-glass-selected aria-pressed:text-foreground")}
          >
            <MapPinned aria-hidden />
            {hiddenMarkers === null ? t("layers.hideMarkers") : t("layers.showMarkers")}
          </button>
        ) : null}
        <button type="button" disabled={!hiddenByPerson} title={t("layers.showAllHint")} onClick={showHidden} className={SMALL_BUTTON}>
          <Eye aria-hidden />
          {t("layers.showAll")}
        </button>
        {ghosts.count > 0 ? (
          <button
            type="button"
            aria-pressed={suggestionsShown}
            data-suggestions-toggle=""
            title={t("suggestions.toggleHint")}
            onClick={() => setSuggestionsShown(!suggestionsShown)}
            className={cn(SMALL_BUTTON, "aria-pressed:bg-glass-selected aria-pressed:text-foreground")}
          >
            <Bot aria-hidden />
            {suggestionsShown ? t("suggestions.hide") : t("suggestions.show")}
            <span className="sr-only">{t("suggestions.count", { count: ghosts.count })}</span>
            <span aria-hidden className="figures text-state-progress-text">
              {ghosts.count}
            </span>
            {ghosts.outdated > 0 ? (
              <span className="inline-flex items-center gap-0.5 text-state-outdated-text">
                <History aria-hidden />
                {t("suggestions.outdated", { count: ghosts.outdated })}
              </span>
            ) : null}
          </button>
        ) : null}
      </div>
      <p id={keysId} className="sr-only">
        {t("layers.keys")}
        {editable ? ` ${t("layerEdit.keys")}` : null}
      </p>
      {/* The list scrolls by itself and keeps about three rows in sight in a short window, where the side panel
          scrolls the rest; positioned, so the hidden words of its rows stay inside it. */}
      <ul
        ref={treeRef}
        role="tree"
        aria-label={t("layers.tree")}
        aria-describedby={keysId}
        onKeyDown={onKeyDown}
        onPointerMove={onTreePointerMove}
        onPointerUp={onTreePointerUp}
        onPointerCancel={() => setDrag(null)}
        className={cn("relative min-h-24 flex-1 overflow-y-auto py-1", drag?.moving === true && "cursor-grabbing select-none")}
      >
        {rows.map(({ layer, depth }) => {
          const name = layerName(t, layer);
          const visible = layerVisible(layer, settings);
          const showing = shown.has(layer.id);
          const isActive = layer.id === activeLayer;
          const variantOff = layer.variant !== null && variants.get(layer.variant.dimension) !== layer.variant.value;
          const isGroup = layer.kind === "group";
          const isFolded = foldedSet.has(layer.id);
          const suggested = ghosts.layers.get(layer.id)?.count ?? 0;
          const readOnly = roleEdits && !isGroup && layer.kind !== "image" && !mayChangeLayer(layer.id);
          const target = dropping !== null && droppable && dropping.layerId === layer.id ? dropping.zone : null;
          const dragged = drag?.moving === true && drag.layerId === layer.id;
          const row = (
            <li
              key={layer.id}
              ref={(element) => {
                if (element === null) {
                  rowRefs.current.delete(layer.id);
                } else {
                  rowRefs.current.set(layer.id, element);
                }
              }}
              role="treeitem"
              data-layer={layer.id}
              data-drop={target ?? undefined}
              aria-level={depth + 1}
              aria-selected={isActive}
              aria-busy={checking.has(layer.id) || undefined}
              aria-expanded={isGroup ? !isFolded : undefined}
              tabIndex={layer.id === current ? 0 : -1}
              onFocus={() => setFocusId(layer.id)}
              onClick={() => {
                if (renaming === null) {
                  setActiveLayer(isActive ? null : layer.id);
                }
              }}
              onDoubleClick={() => startRename(layer.id)}
              onPointerDown={(event) => onRowPointerDown(event, layer.id)}
              className={cn(
                "group relative flex h-7 cursor-default items-center gap-1 pe-2 outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset hover:bg-glass-hover",
                isActive && "bg-glass-selected",
                dragged && "opacity-50",
                target === "into" && "ring-2 ring-primary ring-inset",
              )}
              style={{ paddingInlineStart: 4 + depth * 14 }}
            >
              {target === "above" || target === "below" ? (
                <span
                  aria-hidden
                  data-drop-line=""
                  className={cn("pointer-events-none absolute end-1 h-0.5 rounded-full bg-primary", target === "above" ? "-top-px" : "-bottom-px")}
                  style={{ insetInlineStart: 4 + (target === "below" && isGroup && !isFolded && layer.layers.length > 0 ? depth + 1 : depth) * 14 }}
                />
              ) : null}
              <span className="flex size-4 shrink-0 items-center justify-center text-text-secondary">
                {isGroup ? (
                  <button
                    type="button"
                    tabIndex={-1}
                    aria-hidden
                    onPointerDown={(event) => event.stopPropagation()}
                    onClick={(event) => {
                      event.stopPropagation();
                      fold(layer, !isFolded);
                    }}
                    className="inline-flex size-4 items-center justify-center rounded-[4px] hover:text-foreground"
                  >
                    {isFolded ? <ChevronRight className="size-3.5" /> : <ChevronDown className="size-3.5" />}
                  </button>
                ) : null}
              </span>
              <button
                type="button"
                tabIndex={-1}
                aria-label={t("layers.visible", { name })}
                aria-pressed={visible}
                title={`${visible ? t("layers.hide", { name }) : t("layers.show", { name })} · ${t("layers.soloHint")}`}
                onPointerDown={(event) => event.stopPropagation()}
                onClick={(event) => {
                  event.stopPropagation();
                  if (event.altKey) {
                    toggleSolo(layer);
                  } else {
                    toggle(layer);
                  }
                }}
                className="inline-flex size-6 shrink-0 items-center justify-center rounded-[6px] text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground"
              >
                {visible ? <Eye aria-hidden className="size-3.5" /> : <EyeOff aria-hidden className="size-3.5" />}
              </button>
              <span aria-hidden className="shrink-0 text-text-secondary" title={t(`layers.kind.${layer.kind}`)}>
                {KIND_ICONS[layer.kind]}
              </span>
              {renaming === layer.id ? (
                <RenameField t={t} name={layer.name} onDone={(next) => finishRename(layer.id, next)} />
              ) : (
                <span className={cn("min-w-0 flex-1 truncate text-ui", showing ? "text-foreground" : "text-text-secondary", isActive && "font-medium")}>{name}</span>
              )}
              <span className="sr-only">
                {[
                  t(`layers.kind.${layer.kind}`),
                  visible ? null : t("layers.hiddenWord"),
                  layer.locked ? t("layers.locked") : null,
                  readOnly ? t("access.readOnlyWord") : null,
                  suggested > 0 ? t("suggestions.onLayer", { count: suggested }) : null,
                ]
                  .filter((part) => part !== null)
                  .join(t("layers.listSeparator"))}
              </span>
              {checking.has(layer.id) ? (
                <span className="shrink-0 truncate text-caption text-text-secondary">{t("layerEdit.checkingUses")}</span>
              ) : null}
              {suggested > 0 ? (
                <span
                  aria-hidden
                  data-layer-suggestions={suggested}
                  title={t("suggestions.onLayer", { count: suggested })}
                  className={cn("inline-flex shrink-0 items-center gap-0.5 text-caption text-state-progress-text", !suggestionsShown && "text-text-secondary")}
                >
                  <Bot className="size-3.5" />
                  <span className="figures">{suggested}</span>
                </span>
              ) : null}
              {readOnly ? (
                <span aria-hidden title={t("access.readOnlyLayer", { layer: name })} className="shrink-0 text-state-readonly-text">
                  <PencilOff className="size-3.5" />
                </span>
              ) : null}
              {layer.variant === null ? null : (
                <span className={cn("shrink-0 text-caption", variantOff ? "text-text-secondary" : "text-foreground")}>{t("layers.variant", { value: layer.variant.value })}</span>
              )}
              {layer.locked ? <Lock aria-hidden className="size-3.5 shrink-0 text-text-secondary" /> : null}
            </li>
          );
          return (
            <ContextMenu.Root key={layer.id}>
              <ContextMenu.Trigger asChild disabled={!editable || renaming !== null}>
                {row}
              </ContextMenu.Trigger>
              <ContextMenu.Content aria-label={t("layerEdit.menuFor", { layer: name })} className="min-w-60">
                {menuFor(layer)}
              </ContextMenu.Content>
            </ContextMenu.Root>
          );
        })}
      </ul>
      {props.slim && technical.length > 0 ? (
        <div className="border-t border-border/70 px-3 py-1.5">
          <button type="button" aria-expanded={more} onClick={() => setMore(!more)} className={SMALL_BUTTON}>
            {more ? <ChevronDown aria-hidden className="size-3.5" /> : <ChevronRight aria-hidden className="size-3.5" />}
            {more ? t("layers.fewer") : t("layers.more", { count: technical.length })}
          </button>
        </div>
      ) : null}
      <LatePaintingList />
      <LayerHoldList />
      <LockConflicts />
      {active === null ? null : (
        <div className="flex flex-col gap-2 border-t border-border/70 px-3 py-2.5">
          <div className="flex items-center justify-between gap-2">
            <span className="text-caption text-text-secondary">{t("layers.active")}</span>
            <span className="min-w-0 truncate text-ui font-medium text-foreground">{layerName(t, active)}</span>
          </div>
          <div className="flex items-center gap-2">
            <label htmlFor={opacityId} className="shrink-0 text-caption text-text-secondary">
              {t("layers.opacityLabel")}
            </label>
            <input
              id={opacityId}
              type="range"
              min={0}
              max={100}
              step={5}
              value={Math.round(layerOpacity(active, settings) * 100)}
              aria-label={t("layers.opacity", { name: layerName(t, active) })}
              aria-valuetext={t("layers.opacityValue", { percent: Math.round(layerOpacity(active, settings) * 100) })}
              onChange={(event) => setOpacity(active, Number(event.target.value) / 100)}
              className="min-w-0 flex-1 accent-[var(--primary)]"
            />
            <span className="figures w-10 text-end text-caption text-text-secondary">
              {t("layers.opacityValue", { percent: Math.round(layerOpacity(active, settings) * 100) })}
            </span>
          </div>
          {lockLayer === null ? null : (
            <button
              type="button"
              aria-pressed={active.locked}
              title={t("edit.lock.hint")}
              disabled={lockPending}
              onClick={() => lockLayer(active.id, !active.locked)}
              className={cn(SMALL_BUTTON, "self-start disabled:opacity-70")}
            >
              {active.locked ? <LockOpen aria-hidden /> : <Lock aria-hidden />}
              {lockPending
                ? t("edit.lock.saving")
                : active.locked
                  ? t("edit.lock.unlock", { layer: layerName(t, active) })
                  : t("edit.lock.lock", { layer: layerName(t, active) })}
            </button>
          )}
          <button
            type="button"
            onClick={() => toggleSolo(active)}
            className="self-start rounded-[6px] text-caption text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
          >
            {solo !== null && solo.layer === active.id ? t("layers.unsolo") : t("layers.solo", { name: layerName(t, active) })}
          </button>
          {active.kind === "data" && active.spec !== null && active.spec.legend.length > 0 ? (
            <ul aria-label={t("layers.legend", { name: layerName(t, active) })} className="flex flex-col gap-1">
              {active.spec.legend.map((entry) => (
                <li key={entry.value} className="flex items-center gap-2 text-caption text-foreground">
                  <span aria-hidden className="size-3 shrink-0 rounded-[3px] border border-border" style={{ background: entry.color === null ? "var(--muted)" : cssColor(entry.color) }} />
                  <span className="min-w-0 truncate">{entry.name === "" ? t("layers.dataValue", { value: entry.value }) : entry.name}</span>
                  <span className="figures ms-auto text-text-secondary">{entry.value}</span>
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      )}
      <div className="flex flex-col gap-1 border-t border-border/70 px-3 py-2">
        <p className={cn("text-caption", structureTold ? "text-foreground" : "text-text-secondary")} role="status" data-layer-structure={structureTold ? "" : undefined}>
          {structureTold ? t("layerEdit.inspector.readOnly") : t("layers.viewOnly")}
        </p>
        {editable && !structureTold ? <p className="text-caption text-text-secondary">{t("layers.viewOnlyEditor")}</p> : null}
        {changed ? (
          <button
            type="button"
            onClick={() => {
              setSolo(null);
              setSettings(() => ({ visible: new Map(), opacity: new Map() }));
            }}
            className="self-start rounded-[6px] text-caption text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
          >
            {t("layers.reset")}
          </button>
        ) : null}
      </div>
      <InUseDialog
        t={t}
        mapId={mapId}
        inUse={inUse[0] ?? null}
        onClose={() => setInUse((now) => now.slice(1))}
        onOpen={(id) => {
          setInUse([]);
          openDocument(id);
        }}
        rowOf={(layerId) => rowRefs.current.get(layerId) ?? null}
      />
    </div>
  );
}

/**
 * Says that a layer stays because documents use places on it, and names the documents so the person can open them.
 *
 * @param props - the texts, the map, the layer with its documents, or `null` while closed, what closes it, what
 *   opens a document, and the row of a layer, which takes the focus back
 * @returns the dialog
 */
function InUseDialog(props: {
  readonly t: MapT;
  readonly mapId: string;
  readonly inUse: LayerInUse | null;
  readonly onClose: () => void;
  readonly onOpen: (documentId: string) => void;
  readonly rowOf: (layerId: string) => HTMLElement | null;
}): ReactElement {
  const { t } = props;
  // The words stay while the dialog leaves.
  const [shown, setShown] = useState(props.inUse);
  if (props.inUse !== null && props.inUse !== shown) {
    setShown(props.inUse);
  }
  const documents = shown?.documents ?? [];
  return (
    <Dialog
      open={props.inUse !== null}
      onOpenChange={(open) => {
        if (!open) {
          props.onClose();
        }
      }}
      title={t("layerEdit.inUse.title", { layer: shown === null ? "" : layerName(t, shown.layer) })}
      description={t("layerEdit.inUse.explain", { count: documents.length })}
      returnFocus={() => (shown === null ? null : props.rowOf(shown.layer.id))}
      footer={
        <Button type="button" variant="secondary" onClick={props.onClose}>
          {t("layerEdit.inUse.close")}
        </Button>
      }
    >
      <ul aria-label={t("layerEdit.inUse.documents")} className="flex min-w-0 flex-col gap-0.5">
        {documents.map((document) => (
          <li key={document.id} className="min-w-0">
            <button
              type="button"
              aria-label={t("layerEdit.inUse.open", { name: document.name })}
              className="flex min-h-8 w-full min-w-0 items-center gap-2 rounded-[7px] px-2 text-left text-ui text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
              onClick={() => props.onOpen(document.id)}
            >
              <FileText aria-hidden className="size-4 shrink-0 text-text-secondary" />
              <span className="min-w-0 truncate">
                {document.id === props.mapId ? t("layerEdit.inUse.thisMap", { name: document.name }) : document.name}
              </span>
              {document.location === "" ? null : <span className="ml-auto min-w-0 truncate text-caption text-text-secondary">{document.location}</span>}
            </button>
          </li>
        ))}
      </ul>
    </Dialog>
  );
}
