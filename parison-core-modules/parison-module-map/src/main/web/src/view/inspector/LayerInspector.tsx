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
 * A layer's properties in the inspector, as Tiled's Properties view shows them for the current layer: its name,
 * class, whether the map shows it, its lock, opacity, offset, parallax and tint, written into the map for everyone.
 *
 * @remarks
 * Each change is one step of the person's undo. A field being typed in keeps its draft; a value someone else saved
 * meanwhile is said under the field, and the person's value is stored only once they confirm it again after the note
 * has been on screen for a moment, so nobody's value is replaced by a key pressed a moment after the note appeared.
 * The slider and the number fields store when the person lets go or leaves them, not with every step. Typing and a
 * slider or color not let go yet are stored too when the page goes away, before a save and when the form closes; a
 * value someone else saved meanwhile, or text that is no number, then stays in its field instead, counted as unsaved.
 * People who may not edit the map read the same values.
 *
 * @packageDocumentation
 */

import { useDraft, useHostClock, useLeftDraft } from "@parison/module-sdk";
import { Checkbox, IconButton } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useLayoutEffect, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { LayerFields } from "../../edit/layers.ts";
import { walkLayers } from "../../model/head.ts";
import type { LayerJson } from "../../model/head.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { layerName } from "./describe.ts";
import { NOTE_READ_MS } from "./fieldConflicts.ts";
import { KeptDraftList, useKeepDraft } from "./keptDrafts.tsx";

/** The look of a field of the form. */
const FIELD = "h-7 min-w-0 rounded-[7px] border border-border bg-background px-2 text-ui text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-70";

/**
 * A text or number field that stores on Enter or when it is left, keeps its draft while the person types, and says
 * when someone else saved the value meanwhile.
 *
 * @param props - the label, the stored value, whether it is a number, whether it may be changed and what storing does
 * @returns the field
 */
function DraftField(props: {
  readonly t: MapT;
  readonly label: string;
  readonly stored: string;
  readonly number?: boolean;
  readonly disabled: boolean;
  /** The place the field edits, unique within the map, such as `layer:<id>:name`. */
  readonly draftKey: string;
  /** Stores a value; `false` refuses it (text that is no number), anything else stored it. */
  readonly onStore: (value: string) => unknown;
}): ReactElement {
  const id = useId();
  const noteId = useId();
  const clock = useHostClock();
  const left = useLeftDraft(props.draftKey);
  // The draft and the stored value when the person started typing; a different one meanwhile is someone else's.
  const [draft, setDraft] = useState<{ readonly text: string; readonly startedOn: string } | null>(left === undefined ? null : { text: left, startedOn: props.stored });
  const [noteAt, setNoteAt] = useState<number | null>(null);
  const changedMeanwhile = draft !== null && draft.startedOn !== props.stored;
  if (changedMeanwhile && noteAt === null) {
    setNoteAt(clock.now());
  }
  const reset = (): void => {
    setDraft(null);
    setNoteAt(null);
  };
  const store = (fromKey: boolean): void => {
    if (draft === null) {
      return;
    }
    if (draft.text === props.stored) {
      reset();
      return;
    }
    if (changedMeanwhile) {
      // Someone else's value came in: only a confirmation after the note was seen stores this one over it.
      if (!fromKey || noteAt === null || clock.now() - noteAt < NOTE_READ_MS) {
        return;
      }
    }
    props.onStore(draft.text);
    reset();
  };
  // Typing is the person's until it is stored: never shown as saved, stored when the page goes away or the form
  // closes. Without the person's word a value someone else saved meanwhile is never replaced, and text that is no
  // number is never stored: both stay in the field, counted as unsaved.
  useDraft(
    props.draftKey,
    draft === null || draft.text === props.stored
      ? null
      : {
          flush: () => {
            if (changedMeanwhile || props.onStore(draft.text) === false) return false;
            reset();
            return true;
          },
          text: draft.text,
        },
  );
  return (
    <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] items-start gap-2">
      <label htmlFor={id} className="pt-1 text-ui text-text-secondary">
        {props.label}
      </label>
      <div className="flex min-w-0 flex-col gap-1">
        <input
          id={id}
          type={props.number === true ? "number" : "text"}
          inputMode={props.number === true ? "decimal" : undefined}
          step={props.number === true ? "any" : undefined}
          value={draft?.text ?? props.stored}
          disabled={props.disabled}
          aria-describedby={changedMeanwhile ? noteId : undefined}
          onChange={(event) => setDraft({ text: event.target.value, startedOn: draft?.startedOn ?? props.stored })}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              event.preventDefault();
              store(true);
            } else if (event.key === "Escape" && draft !== null) {
              // The draft goes and the stored value stays; the map's Escape does nothing else with this press.
              event.preventDefault();
              reset();
            }
          }}
          onBlur={() => store(false)}
          className={FIELD}
        />
        {changedMeanwhile ? (
          <p id={noteId} role="status" className="text-caption text-state-outdated-text">
            {props.t("layerEdit.inspector.meanwhile", { value: props.stored })}
          </p>
        ) : null}
      </div>
    </div>
  );
}

/**
 * Formats a number as the form shows it.
 *
 * @param value - the number
 * @returns the text, at most three decimals
 */
function figure(value: number): string {
  return String(Math.round(value * 1000) / 1000);
}

/**
 * Returns a tint as the color field takes it.
 *
 * @param tint - the stored tint, `#RRGGBB` or `#AARRGGBB`
 * @returns `#rrggbb`
 */
function colorOf(tint: string): string {
  const hex = tint.replace(/^#/u, "");
  return `#${(hex.length === 8 ? hex.slice(2) : hex).toLowerCase()}`;
}

/**
 * A layer's properties.
 *
 * @param props - the layer
 * @returns the form
 */
export function LayerInspector(props: { readonly layerId: string }): ReactElement {
  const t = messages.useT();
  const { head, layerActions: actions, inspectLayer, lockLayer } = useMapView();
  const layer: LayerJson | undefined = walkLayers(head.layers).find((entry) => entry.layer.id === props.layerId)?.layer;
  const visibleId = useId();
  const lockedId = useId();
  const opacityId = useId();
  const tintId = useId();
  const [opacity, setOpacity] = useState<number | null>(null);
  const [tint, setTint] = useState<string | null>(null);
  const disabled = !actions.canEdit;
  const keepDraft = useKeepDraft();
  const isThere = useRef(layer !== undefined);
  useLayoutEffect(() => {
    isThere.current = layer !== undefined;
  });
  const set = (fields: LayerFields, typed?: { readonly text: string; readonly field: string }): void => {
    if (actions.set(props.layerId, fields) || typed === undefined) {
      return;
    }
    // Someone else deleted the layer: what was typed is kept in sight. The fields go before this form knows that.
    queueMicrotask(() => {
      if (!isThere.current) {
        keepDraft({ message: t("objectInspector.draftGone", typed), text: typed.text }, "info");
      }
    });
  };
  const number = (text: string, field: "offsetX" | "offsetY" | "parallaxX" | "parallaxY"): boolean => {
    const value = Number(text);
    if (text.trim() !== "" && Number.isFinite(value)) {
      set({ [field]: value }, { text, field: t(`layerEdit.inspector.${field}`) });
      return true;
    }
    return false;
  };
  const storeTint = (): void => {
    if (tint !== null) {
      set({ tintColor: tint });
      setTint(null);
    }
  };
  const storeOpacity = (): void => {
    if (opacity !== null) {
      set({ opacity: opacity / 100 });
      setOpacity(null);
    }
  };
  // A slider or a color not let go yet is the person's value: stored when the page goes away or the form closes.
  useDraft(`layer:${props.layerId}:opacity`, opacity === null || layer === undefined ? null : { flush: storeOpacity });
  useDraft(`layer:${props.layerId}:tint`, tint === null || layer === undefined ? null : { flush: storeTint });
  const header = (
    <div className="flex min-h-10 items-center gap-2 border-b border-border/70 ps-3 pe-1">
      <h2 className="min-w-0 flex-1 truncate text-ui font-medium text-foreground">
        {layer === undefined ? t("layerEdit.inspector.title") : `${t("layerEdit.inspector.title")}: ${layerName(t, layer)}`}
      </h2>
      <IconButton label={t("layerEdit.inspector.close")} icon={<X />} tooltip onClick={() => inspectLayer(null)} />
    </div>
  );
  if (layer === undefined) {
    return (
      <div className="flex min-h-0 flex-1 flex-col">
        {header}
        <div className="flex flex-col gap-3 px-3 py-3">
          <p className="text-ui text-text-secondary">{t("layerEdit.inspector.gone")}</p>
          <KeptDraftList />
        </div>
      </div>
    );
  }
  const shownOpacity = opacity ?? Math.round(layer.opacity * 100);
  return (
    <div className="flex min-h-0 flex-1 flex-col" data-layer-inspector={layer.id}>
      {header}
      <div className="flex min-h-0 flex-1 flex-col gap-2.5 overflow-y-auto px-3 py-3">
        <p className="text-caption text-text-secondary">{disabled ? t("layerEdit.inspector.readOnly") : t("layerEdit.inspector.shared")}</p>
        <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] gap-2 text-ui">
          <span className="text-text-secondary">{t("layerEdit.inspector.kind")}</span>
          <span className="text-foreground">{t(`layers.kind.${layer.kind}`)}</span>
        </div>
        <DraftField key={`name-${layer.id}`} draftKey={`layer:${layer.id}:name`} t={t} label={t("layerEdit.inspector.name")} stored={layer.name} disabled={disabled} onStore={(value) => set({ name: value }, { text: value, field: t("layerEdit.inspector.name") })} />
        <DraftField key={`class-${layer.id}`} draftKey={`layer:${layer.id}:className`} t={t} label={t("layerEdit.inspector.className")} stored={layer.className} disabled={disabled} onStore={(value) => set({ className: value }, { text: value, field: t("layerEdit.inspector.className") })} />
        <div className="flex items-center gap-2">
          <Checkbox id={visibleId} checked={layer.visible} disabled={disabled} onCheckedChange={(checked) => set({ visible: checked === true })} />
          <label htmlFor={visibleId} className="text-ui text-foreground">
            {t("layerEdit.inspector.visible")}
          </label>
        </div>
        <div className="flex items-center gap-2">
          <Checkbox id={lockedId} checked={layer.locked} disabled={disabled || lockLayer === null} onCheckedChange={(checked) => lockLayer?.(layer.id, checked === true)} />
          <label htmlFor={lockedId} className="text-ui text-foreground">
            {t("layerEdit.inspector.locked")}
          </label>
        </div>
        <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] items-center gap-2">
          <label htmlFor={opacityId} className="text-ui text-text-secondary">
            {t("layerEdit.inspector.opacity")}
          </label>
          <div className="flex min-w-0 items-center gap-2">
            <input
              id={opacityId}
              type="range"
              min={0}
              max={100}
              step={1}
              value={shownOpacity}
              disabled={disabled}
              aria-valuetext={t("layers.opacityValue", { percent: shownOpacity })}
              onChange={(event) => setOpacity(Number(event.target.value))}
              onPointerUp={storeOpacity}
              onKeyUp={storeOpacity}
              onBlur={storeOpacity}
              className="min-w-0 flex-1 accent-[var(--primary)]"
            />
            <span className="figures w-10 text-end text-caption text-text-secondary">{t("layers.opacityValue", { percent: shownOpacity })}</span>
          </div>
        </div>
        <DraftField key={`ox-${layer.id}`} draftKey={`layer:${layer.id}:offsetX`} t={t} label={t("layerEdit.inspector.offsetX")} stored={figure(layer.offsetX)} number disabled={disabled} onStore={(value) => number(value, "offsetX")} />
        <DraftField key={`oy-${layer.id}`} draftKey={`layer:${layer.id}:offsetY`} t={t} label={t("layerEdit.inspector.offsetY")} stored={figure(layer.offsetY)} number disabled={disabled} onStore={(value) => number(value, "offsetY")} />
        <DraftField key={`px-${layer.id}`} draftKey={`layer:${layer.id}:parallaxX`} t={t} label={t("layerEdit.inspector.parallaxX")} stored={figure(layer.parallaxX)} number disabled={disabled} onStore={(value) => number(value, "parallaxX")} />
        <DraftField key={`py-${layer.id}`} draftKey={`layer:${layer.id}:parallaxY`} t={t} label={t("layerEdit.inspector.parallaxY")} stored={figure(layer.parallaxY)} number disabled={disabled} onStore={(value) => number(value, "parallaxY")} />
        <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] items-center gap-2">
          <label htmlFor={tintId} className="text-ui text-text-secondary">
            {t("layerEdit.inspector.tint")}
          </label>
          <div className="flex min-w-0 items-center gap-2">
            <input
              id={tintId}
              type="color"
              value={tint ?? (layer.tintColor === null ? "#ffffff" : colorOf(layer.tintColor))}
              disabled={disabled}
              // The picker reports every color it passes; the tint is stored once the person leaves it.
              onChange={(event) => setTint(event.target.value)}
              onBlur={storeTint}
              className="h-7 w-10 shrink-0 cursor-pointer rounded-[6px] border border-border bg-background p-0.5 disabled:cursor-default"
            />
            {layer.tintColor === null ? (
              <span className="text-caption text-text-secondary">{t("layerEdit.inspector.noTint")}</span>
            ) : (
              <button
                type="button"
                disabled={disabled}
                onClick={() => set({ tintColor: null })}
                className="rounded-[6px] text-caption text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
              >
                {t("layerEdit.inspector.clearTint")}
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
