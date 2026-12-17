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
 * The dialog that sets, moves or removes the last day of a project membership, used by the members place and by the
 * frame's notice that a membership ends soon.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage, Input, Label } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { adminKeys, setAccessUntil } from "@/api/admin";
import { keys } from "@/api/parison";
import { invalidate } from "@/data/resource";
import { dayName } from "@/routes/server/People";

/**
 * Today in UTC, `YYYY-MM-DD`, the earliest last day a membership can get.
 *
 * @returns the day
 */
function todayUtc(): string {
  return new Date().toISOString().slice(0, 10);
}

/**
 * Adds days to a calendar day.
 *
 * @param day - the day, `YYYY-MM-DD`
 * @param days - how many days to add
 * @returns the later day, `YYYY-MM-DD`
 */
export function laterDay(day: string, days: number): string {
  const date = new Date(`${day}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + days);
  return date.toISOString().slice(0, 10);
}

/**
 * The day the dialog's field starts on.
 *
 * @param until - the current last day, or `null` without an end
 * @param extend - whether the membership is extended
 * @param today - today, `YYYY-MM-DD`
 * @returns a month from today without an end, a month after the current day when extending, else the current day
 */
export function startDay(until: string | null, extend: boolean, today: string): string {
  if (until === null) {
    return laterDay(today, 30);
  }
  return extend ? laterDay(until < today ? today : until, 30) : until;
}

/**
 * The membership whose last day changes.
 */
export interface AccessEndTarget {
  /** The project id. */
  readonly projectId: string;
  /** The project's name. */
  readonly projectName: string;
  /** The member's login name. */
  readonly username: string;
  /** The member's name. */
  readonly displayName: string;
  /** The current last day, `YYYY-MM-DD`, or `null` without an end. */
  readonly until: string | null;
}

/**
 * The properties of {@link AccessEndDialog}.
 */
export interface AccessEndDialogProps {
  /** The membership, or `null` while the dialog is closed. */
  readonly target: AccessEndTarget | null;
  /**
   * Whether the dialog extends an ending membership, so the field starts a month after the current last day.
   *
   * @defaultValue `false`: the field starts on the current last day
   */
  readonly extend?: boolean;
  /** Closes the dialog. */
  readonly onClose: () => void;
}

/**
 * Asks for the last day of a membership: "until when does this person work on the project?".
 *
 * @remarks
 * The person keeps access until the chosen day is over (UTC). A membership with an end can lose it with a quiet
 * action beside the current day, so the footer keeps only the action the person came for and its way out. Saving refreshes the project's members, the
 * server's people and the frame's notices.
 *
 * @param props - the membership, whether it is extended, and what closing does
 * @returns the dialog, or nothing while closed
 */
export function AccessEndDialog({ target, extend = false, onClose }: AccessEndDialogProps): ReactElement | null {
  if (target === null) {
    return null;
  }
  return <AccessEndForm key={`${target.projectId}:${target.username}`} target={target} extend={extend} onClose={onClose} />;
}

/**
 * The open dialog of {@link AccessEndDialog}, mounted once per membership so its field starts from that membership.
 *
 * @param props - the membership, whether it is extended, and what closing does
 * @returns the dialog
 */
function AccessEndForm({ target, extend, onClose }: { target: AccessEndTarget; extend: boolean; onClose: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const today = todayUtc();
  const [day, setDay] = useState(() => startDay(target.until, extend, today));
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const save = (until: string | null): void => {
    setFailure(null);
    setRunning(true);
    setAccessUntil(target.projectId, target.username, until).then(() => {
      invalidate(keys.members(target.projectId));
      invalidate(adminKeys.people);
      invalidate(adminKeys.accessEnding);
      toastStore.show({
        kind: "success",
        message: until === null
          ? t("accessEnd.removedToast", { name: target.displayName, project: target.projectName })
          : t("accessEnd.savedToast", { name: target.displayName, project: target.projectName, day: dayName(until, i18n.language) }),
      });
      onClose();
    }, setFailure).finally(() => setRunning(false));
  };
  return (
    <Dialog
      open
      size="sm"
      onOpenChange={(next) => !next && onClose()}
      title={t(target.until === null ? "accessEnd.setTitle" : "accessEnd.changeTitle", { name: target.displayName, project: target.projectName })}
      description={t("accessEnd.text", { name: target.displayName })}
      onSubmit={() => save(day)}
      footer={(
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>{t("common.cancel")}</Button>
          <Button type="submit" aria-busy={running} disabled={running}>{t("accessEnd.save")}</Button>
        </>
      )}
    >
      <div className="flex flex-col gap-3">
        {target.until === null ? null : (
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <p className="text-ui text-pretty">{t("accessEnd.current", { day: dayName(target.until, i18n.language) })}</p>
            <Button type="button" variant="tertiary" size="sm" disabled={running} onClick={() => save(null)}>
              {t("accessEnd.noEnd")}
            </Button>
          </div>
        )}
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-day`} className="text-ui font-medium">{t("accessEnd.day")}</Label>
          <Input id={`${id}-day`} type="date" required className="h-9 w-48 text-ui" min={today} value={day}
            aria-describedby={`${id}-hint`} onChange={(event) => setDay(event.target.value)} />
          <p id={`${id}-hint`} className="text-caption text-pretty text-muted-foreground">{t("accessEnd.hint")}</p>
        </div>
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}
