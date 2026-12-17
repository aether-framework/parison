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
 * A plan set or a plan on the page, which stays when someone else deletes it while the person types in it.
 *
 * @packageDocumentation
 */

import type { KeptItem } from "@parison/module-sdk";
import { KeptEntryItem } from "@parison/ui";
import { useLayoutEffect, useRef } from "react";
import type { ReactElement, ReactNode } from "react";

import { ScheduleEditorContext, unchanged, useSchedule } from "./context.ts";
import type { ScheduleContext } from "./context.ts";
import { applySchedule } from "./model/schedule.ts";
import type { PlanJson, PlanSetJson, ScheduleAction, ScheduleJson } from "./model/schedule.ts";

/** What the places of the plan sets, plans and stops that wait for an answer start with. */
export const KEPT_PLACE = "scheduleKept:";

/** Wraps fields, so that typing in them keeps the plan set and plan they are in. */
export type TypingScope = (fields: ReactNode) => ReactElement;

/** The properties of {@link KeptPart}. */
interface KeptPartProps<E extends PlanSetJson | PlanJson> {
  /** The plan set's or plan's row. */
  readonly row: KeptItem<E>;
  /** Puts the plan set or plan at the end of the schedule, or over the one the schedule has. */
  readonly put: ScheduleAction;
  /** Finds the plan set or plan in a schedule. */
  readonly find: (schedule: ScheduleJson) => E | undefined;
  /** Gives the keyboard a place once the person left it deleted. */
  readonly onGone: () => void;
  /** The element around it. */
  readonly as: "li" | "div";
  /** Classes of the element. */
  readonly className?: string;
  /** Classes of the element around the fields. */
  readonly fieldsClassName?: string;
  /** The fields. */
  readonly children: ReactNode;
}

/**
 * Shows a plan set or a plan. While its question is open, a change inside it goes into what is kept, and the schedule
 * is changed only once the person keeps it.
 *
 * @remarks
 * What is typed counts only where the fields are in the row's scope: a name is left out, since the editor asks about a
 * name on its own.
 *
 * @param props - the row and its fields
 * @returns the plan set or plan
 */
export function KeptPart<E extends PlanSetJson | PlanJson>(props: KeptPartProps<E>): ReactElement {
  const { row, put, find } = props;
  const context = useSchedule();
  const value = row.change === null ? context.value : applySchedule(context.value, put, context.env);
  const latest = useRef(value);
  useLayoutEffect(() => {
    latest.current = value;
  });
  const dispatch = (action: ScheduleAction): unknown => {
    const next = applySchedule(latest.current, action, context.env);
    if (next === latest.current) return unchanged(next, action);
    latest.current = next;
    const left = find(next);
    if (left === undefined) row.removed?.letGo();
    else row.change?.(left);
    return true;
  };
  const inside: ScheduleContext = row.change === null ? context : { ...context, value, dispatch };
  return (
    <ScheduleEditorContext.Provider value={inside}>
      <KeptEntryItem
        as={props.as}
        row={{ removed: row.removed, ref: () => undefined, scope: (fields) => <>{fields}</> }}
        canEdit={!context.readOnly}
        onGone={props.onGone}
        className={props.className}
        fieldsClassName={props.fieldsClassName}
      >
        {props.children}
      </KeptEntryItem>
    </ScheduleEditorContext.Provider>
  );
}
