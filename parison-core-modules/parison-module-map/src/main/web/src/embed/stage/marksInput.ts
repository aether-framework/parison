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
 * How a person moves the marks of an embedded stage: by mouse, pen and finger, by the arrow keys, and how the view
 * follows.
 *
 * @remarks
 * Only the main button and a finger take a mark; every other button goes on to the stage, which pans with it. A drag
 * listens on the window, so it goes on outside the stage and knows Escape wherever the focus is.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, useState } from "react";
import type { FocusEvent as ReactFocusEvent, KeyboardEvent as ReactKeyboardEvent, MouseEvent as ReactMouseEvent, PointerEvent as ReactPointerEvent, RefObject } from "react";

import { messages } from "../../messages.ts";
import type { WorldPoint } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { StageMark, StageMarkEvent } from "../../stage-api/marks.ts";
import { keepInView, panBy } from "../../view/canvas/camera.ts";
import { capturePointer, pointIn } from "../../view/canvas/pointer.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import type { CameraLead } from "./cameraLead.ts";
import { MarkHold } from "./marksHold.ts";
import { edgeSpeed, markUnder, stopAfter, stopUnder } from "./marksSnap.ts";
import type { MarkPlace, MarkStop } from "./marksSnap.ts";

/** How far a mouse or pen moves before a press is a drag, in CSS pixels. */
const SLOP = 3;

/** How far a finger moves before a press is a drag. */
const TOUCH_SLOP = 8;

/** The longest time one frame moves the view for at the edge, in seconds, so that a slow frame is no leap. */
const MOST_FRAME = 0.05;

/** The steps of the arrow keys. */
const ARROWS: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };

/** What the input of the marks works on. */
export interface MarksInputOptions {
  /** The stage. */
  readonly stage: MapStage;
  /** Who leads the stage's camera, which the person takes when the view follows a mark. */
  readonly lead: CameraLead;
  /** The stage's box. */
  readonly boxRef: RefObject<HTMLElement | null>;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The marks, each movable only when it may really be moved. */
  readonly marks: readonly StageMark[];
  /** The buttons of the marks by id. */
  readonly buttons: RefObject<ReadonlyMap<string, HTMLElement>>;
  /**
   * Returns the places marks settle on.
   *
   * @returns the places around the view
   */
  readonly placesNow: () => readonly MarkPlace[];
  /** Hears what the person did, if anybody does. */
  readonly onMark: ((event: StageMarkEvent) => void) | undefined;
}

/** The input of the marks. */
export interface MarksInput {
  /** The hand that moves them. */
  readonly hold: MarkHold;
  /** What was done last, for a screen reader. */
  readonly said: string;
  /**
   * Names where a mark goes, for people.
   *
   * @param stop - where it goes
   * @param mark - the mark
   * @returns the place's name, the cell or the pixels
   */
  readonly whereOf: (stop: MarkStop, mark: StageMark) => string;
  /**
   * Takes a mark by something else than its button, such as the picture of the figure it belongs to. From then on it is
   * the same drag.
   *
   * @param event - the press, of the main button or a finger
   * @param id - the mark's id
   * @param foot - where the figure stands in the map's pixels, from where the drag measures; the mark's point when omitted
   */
  readonly take: (event: ReactPointerEvent<HTMLElement>, id: string, foot?: WorldPoint) => void;
  /**
   * Returns the handlers of a mark's button.
   *
   * @param mark - the mark
   * @returns the handlers
   */
  readonly handlersOf: (mark: StageMark) => {
    /**
     * Takes the mark, or the one meant where several overlap.
     *
     * @param event - the press
     */
    readonly onPointerDown: (event: ReactPointerEvent<HTMLElement>) => void;
    /**
     * Keeps the browser from focusing another mark than the one taken.
     *
     * @param event - the press
     */
    readonly onMouseDown: (event: ReactMouseEvent<HTMLElement>) => void;
    /**
     * Selects the mark or sets it down when a key or assistive technology clicks it; a pointer's click is done already.
     *
     * @param event - the click
     */
    readonly onClick: (event: ReactMouseEvent<HTMLElement>) => void;
    /**
     * Moves the mark, sets it down or takes the move back.
     *
     * @param event - the key
     */
    readonly onKeyDown: (event: ReactKeyboardEvent<HTMLElement>) => void;
    /** Brings a mark out of view into view when the keyboard reaches it. */
    readonly onFocus: () => void;
    /**
     * Sets a mark down that the keys moved.
     *
     * @param event - the focus leaving
     */
    readonly onBlur: (event: ReactFocusEvent<HTMLElement>) => void;
  };
}

/** A press of the pointer on a mark. */
interface Press {
  /** The pointer. */
  readonly pointerId: number;
  /** The mark. */
  readonly id: string;
  /** Where the pointer was pressed, in CSS pixels from the stage's top left. */
  readonly from: WorldPoint;
  /** From the pointer to the mark's point, or to the figure's foot when taken by its picture, in CSS pixels, so that a mark taken at its rim does not jump. */
  readonly grab: WorldPoint;
  /** Where the pointer is, in CSS pixels from the stage's top left. */
  at: WorldPoint;
  /** Whether it moved far enough to be a drag. */
  moved: boolean;
  /** Whether the person holds the key that moves freely. */
  free: boolean;
  /** Stops listening to the window and the view. */
  readonly stop: () => void;
}

/**
 * Handles the input of a stage's marks.
 *
 * @param options - what it works on
 * @returns the input
 */
export function useMarksInput(options: MarksInputOptions): MarksInput {
  const t = messages.useT();
  const latest = useRef(options);
  const [hold] = useState(() => new MarkHold(() => undefined));
  const press = useRef<Press | null>(null);
  const [said, setSaid] = useState("");
  const { marks, stage, lead, boxRef } = options;

  const find = (id: string): StageMark | undefined => latest.current.marks.find((mark) => mark.id === id);
  const whereOf = (stop: MarkStop, mark: StageMark): string => {
    if (stop.place !== null) {
      return stop.place.name === "" ? t("extend.location.unnamed") : stop.place.name;
    }
    return mark.snap === "none" || stop.to.cell === null ? t("extend.stage.markPixel", { x: stop.to.at.x, y: stop.to.at.y }) : t("extend.stage.picked", { x: stop.to.cell.x, y: stop.to.cell.y });
  };

  /** Forgets the press and stops listening. */
  const letGo = (): void => {
    press.current?.stop();
    press.current = null;
  };
  /** Sets the mark down and says so. */
  const drop = (): void => {
    const held = hold.held();
    const mark = held === null ? undefined : find(held.id);
    if (hold.drop() && mark !== undefined && held?.stop != null) {
      setSaid(t("extend.stage.markDropped", { label: mark.label, where: whereOf(held.stop, mark) }));
    }
  };
  /** Takes the move back and says so. */
  const cancel = (): void => {
    const mark = find(hold.held()?.id ?? "");
    letGo();
    if (hold.cancel() && mark !== undefined) {
      setSaid(t("extend.stage.markBack", { label: mark.label }));
    }
  };
  /**
   * Selects a mark, or sets it down when the keys moved it.
   *
   * @param mark - the mark
   */
  const activate = (mark: StageMark): void => {
    const held = hold.held();
    if (held?.by === "keys" && held.id === mark.id) {
      drop();
    } else if (hold.press(mark.id)) {
      hold.release(true);
    }
  };
  /**
   * Moves the view as little as needed to show a point.
   *
   * @param at - the point in world pixels
   */
  const reveal = (at: WorldPoint): void => {
    const before = stage.camera;
    if (before !== null) {
      stage.setCamera(keepInView(before, { x: at.x, y: at.y, width: 0, height: 0 }, stage.viewSize));
      if (stage.camera !== before) {
        lead.moved();
      }
    }
  };

  /**
   * Puts the dragged mark where the pointer is over the map, also when the map moved under a still pointer. Outside the
   * stage it stays at the edge, so that nobody sets a mark down where they don't see it.
   */
  const follow = (): void => {
    const held = press.current;
    const mark = held === null ? undefined : find(held.id);
    const { camera, viewSize } = stage;
    if (held === null || !held.moved || mark === undefined || camera === null) {
      return;
    }
    const seen = { x: Math.min(viewSize.width, Math.max(0, held.at.x + held.grab.x)), y: Math.min(viewSize.height, Math.max(0, held.at.y + held.grab.y)) };
    const hand = { x: camera.x + seen.x / camera.zoom, y: camera.y + seen.y / camera.zoom };
    hold.drag(mark, stopUnder(latest.current.geometry, hand, { snap: mark.snap, free: held.free, places: mark.snap === "place" ? latest.current.placesNow() : [], zoom: camera.zoom }));
  };

  /**
   * Starts a press and listens for everything that can happen to it.
   *
   * @param event - the press
   * @param mark - the mark taken
   * @param foot - where the drag measures from, in the map's pixels; the mark's point when omitted
   */
  const start = (event: ReactPointerEvent<HTMLElement>, mark: StageMark, foot: WorldPoint = mark.at): void => {
    const box = boxRef.current;
    const { camera } = stage;
    if (hold.held()?.by === "keys") {
      drop();
    }
    if (box === null || camera === null || !hold.press(mark.id)) {
      return;
    }
    letGo();
    const { pointerId, pointerType } = event;
    const from = pointIn(box, event.clientX, event.clientY);
    let frame = 0;
    let last = 0;
    const edge = (now: number): void => {
      frame = 0;
      const held = press.current;
      const before = stage.camera;
      if (held === null || !held.moved || before === null || find(held.id)?.movable !== true) {
        return;
      }
      const speed = edgeSpeed(held.at, held.from, stage.viewSize);
      if (speed.x === 0 && speed.y === 0) {
        last = 0;
        return;
      }
      if (last > 0) {
        const time = Math.min(MOST_FRAME, (now - last) / 1000);
        stage.setCamera(panBy(before, -speed.x * time, -speed.y * time));
        if (stage.camera !== before) {
          lead.moved();
        }
      }
      last = now;
      frame = requestAnimationFrame(edge);
    };
    const onMove = (move: PointerEvent): void => {
      const held = press.current;
      if (held === null || move.pointerId !== pointerId) {
        return;
      }
      if (pointerType === "mouse" && (move.buttons & 1) === 0) {
        // The button came up where no release was heard, or while another one is still down.
        finish();
        return;
      }
      held.at = pointIn(box, move.clientX, move.clientY);
      held.free = move.ctrlKey || move.metaKey;
      held.moved ||= Math.hypot(held.at.x - from.x, held.at.y - from.y) >= (pointerType === "touch" ? TOUCH_SLOP : SLOP);
      follow();
      if (held.moved && frame === 0) {
        frame = requestAnimationFrame(edge);
      }
    };
    const finish = (): void => {
      const moved = press.current?.moved === true;
      letGo();
      if (hold.held()?.stop != null) {
        drop();
      } else {
        hold.release(!moved);
      }
    };
    const onUp = (up: PointerEvent): void => {
      if (up.pointerId === pointerId) {
        finish();
      }
    };
    const onCancel = (lost: PointerEvent): void => {
      if (lost.pointerId === pointerId) {
        cancel();
      }
    };
    const onKey = (key: KeyboardEvent): void => {
      const held = press.current;
      if (key.type === "keydown" && key.key === "Escape") {
        key.preventDefault();
        key.stopPropagation();
        cancel();
      } else if (held !== null && (key.key === "Control" || key.key === "Meta")) {
        held.free = key.ctrlKey || key.metaKey;
        follow();
      }
    };
    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("pointercancel", onCancel);
    window.addEventListener("keydown", onKey, true);
    window.addEventListener("keyup", onKey, true);
    const still = stage.subscribeCamera(follow);
    press.current = {
      pointerId,
      id: mark.id,
      from,
      grab: { x: (foot.x - camera.x) * camera.zoom - from.x, y: (foot.y - camera.y) * camera.zoom - from.y },
      at: from,
      moved: false,
      free: event.ctrlKey || event.metaKey,
      stop: () => {
        cancelAnimationFrame(frame);
        window.removeEventListener("pointermove", onMove);
        window.removeEventListener("pointerup", onUp);
        window.removeEventListener("pointercancel", onCancel);
        window.removeEventListener("keydown", onKey, true);
        window.removeEventListener("keyup", onKey, true);
        still();
      },
    };
    const button = options.buttons.current.get(mark.id);
    if (button !== undefined) {
      capturePointer(button, pointerId);
      const quiet: FocusOptions & { readonly focusVisible: boolean } = { preventScroll: true, focusVisible: false };
      button.focus(quiet);
    }
  };

  useEffect(() => {
    latest.current = options;
    hold.answerTo((event) => options.onMark?.(event));
  });
  useEffect(() => {
    hold.keep((id) => marks.find((mark) => mark.id === id));
    if (hold.held() === null) {
      press.current?.stop();
      press.current = null;
    }
  }, [hold, marks]);
  useEffect(
    () => () => {
      press.current?.stop();
      press.current = null;
      hold.cancel();
    },
    [hold],
  );

  return {
    hold,
    said,
    whereOf,
    take: (event, id, foot) => {
      const mark = find(id);
      if (mark !== undefined) {
        start(event, mark, foot);
      }
    },
    handlersOf: (mark) => ({
      onPointerDown: (event) => {
        if (event.button !== 0) {
          return;
        }
        event.stopPropagation();
        if (event.pointerType === "mouse" || event.isPrimary) {
          start(event, find(underPointer(options, event) ?? mark.id) ?? mark);
        }
      },
      onMouseDown: (event) => {
        if (event.button === 0) {
          event.preventDefault();
        }
      },
      onClick: (event) => {
        event.stopPropagation();
        if (event.detail === 0) {
          activate(mark);
        }
      },
      onKeyDown: (event) => {
        const arrow = ARROWS[event.key];
        if (event.key === "Enter") {
          event.preventDefault();
          event.stopPropagation();
          if (!event.repeat) {
            activate(mark);
          }
        } else if (event.key === " ") {
          // The button clicks on its own; the view around may play and stop with the same key.
          event.stopPropagation();
        } else if (event.key === "Escape" && hold.held()?.by === "keys") {
          event.preventDefault();
          event.stopPropagation();
          cancel();
        } else if (event.key === "Escape" && boxRef.current !== null && boxRef.current.tabIndex >= 0) {
          event.preventDefault();
          event.stopPropagation();
          boxRef.current.focus({ preventScroll: true });
        } else if (arrow !== undefined && mark.movable === true && !event.ctrlKey && !event.metaKey) {
          event.preventDefault();
          event.stopPropagation();
          const held = hold.held();
          const from = held?.id === mark.id && held.stop !== null ? held.stop.to.at : mark.at;
          const stop = stopAfter(options.geometry, from, { dx: arrow[0], dy: arrow[1], far: event.shiftKey, fine: event.altKey }, mark.snap, mark.snap === "place" ? options.placesNow() : []);
          if (hold.step(mark, stop)) {
            reveal(stop.to.at);
            setSaid(t("extend.stage.markMoved", { label: mark.label, where: whereOf(stop, mark) }));
          }
        }
      },
      onFocus: () => {
        if (press.current === null) {
          reveal(mark.at);
        }
      },
      onBlur: () => {
        const held = hold.held();
        if (held?.by === "keys" && held.id === mark.id) {
          drop();
        }
      },
    }),
  };
}

/**
 * Finds the mark a press means among those that lie under the pointer.
 *
 * @param options - the marks and their buttons
 * @param event - the press
 * @returns the mark's id, or `null` when none of them can be measured
 */
function underPointer(options: MarksInputOptions, event: ReactPointerEvent): string | null {
  const under = options.marks.flatMap((mark) => {
    const rect = options.buttons.current.get(mark.id)?.getBoundingClientRect();
    if (rect === undefined || event.clientX < rect.left || event.clientX >= rect.right || event.clientY < rect.top || event.clientY >= rect.bottom) {
      return [];
    }
    return [{ id: mark.id, selected: mark.selected === true, distance: Math.hypot(event.clientX - (rect.left + rect.right) / 2, event.clientY - (rect.top + rect.bottom) / 2) }];
  });
  return markUnder(under)?.id ?? null;
}
