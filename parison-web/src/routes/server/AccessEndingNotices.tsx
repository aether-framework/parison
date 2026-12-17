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

import { CalendarClock } from "lucide-react";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router";

import { adminKeys, getAccessEnding, type AccessEnding } from "@/api/admin";
import { useResource } from "@/data/resource";
import { NoticeStrip, StripButton } from "@/modules/bridge/parts";
import { AccessEndDialog, type AccessEndTarget } from "@/routes/project/places/AccessEnd";
import { dayName } from "@/routes/server/People";

/** Where the hidden notices are remembered, per browser. */
const HIDDEN_KEY = "parison.accessEnding.hidden";

/**
 * Names a notice, so hiding it holds until the day changes.
 *
 * @param notice - the notice
 * @returns its key
 */
function keyOf(notice: AccessEnding): string {
  return `${notice.projectId}:${notice.person.username}:${notice.accessUntil}`;
}

/**
 * Reads the notices this browser hid.
 *
 * @returns their keys
 */
function readHidden(): string[] {
  try {
    const stored: unknown = JSON.parse(window.localStorage.getItem(HIDDEN_KEY) ?? "[]");
    return Array.isArray(stored) ? stored.filter((value): value is string => typeof value === "string") : [];
  } catch {
    return [];
  }
}

/**
 * The frame's notices that a project membership ends within the next days: for the project's owners and admins,
 * and for the member themselves.
 *
 * @remarks
 * One strip per membership, at most three, earliest first; each says whose access ends where and when, opens the
 * project's members, and can be hidden. For someone else's membership it also extends it in a dialog, since such a
 * notice is most often answered with "they need a few more weeks". A hidden notice comes back when the last day
 * changes.
 *
 * @returns the strips, or nothing
 */
export function AccessEndingNotices(): ReactElement | null {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const notices = useResource(adminKeys.accessEnding, getAccessEnding);
  const [hidden, setHidden] = useState(readHidden);
  const [extending, setExtending] = useState<AccessEndTarget | null>(null);
  const shown = (notices.data ?? []).filter((notice) => !hidden.includes(keyOf(notice))).slice(0, 3);
  if (shown.length === 0 && extending === null) {
    return null;
  }
  const hide = (notice: AccessEnding): void => {
    const next = [...hidden, keyOf(notice)].slice(-50);
    setHidden(next);
    try {
      window.localStorage.setItem(HIDDEN_KEY, JSON.stringify(next));
    } catch {
      // Without storage the notice stays hidden until the page is loaded again.
    }
  };
  return (
    <>
      {shown.map((notice) => {
        const day = dayName(notice.accessUntil, i18n.language);
        return (
          <NoticeStrip
            key={keyOf(notice)}
            icon={CalendarClock}
            tone="attention"
            actions={(
              <>
                {notice.self ? null : (
                  <StripButton onClick={() => setExtending({
                    projectId: notice.projectId,
                    projectName: notice.projectName,
                    username: notice.person.username,
                    displayName: notice.person.displayName,
                    until: notice.accessUntil,
                  })}>
                    {t("accessEnding.extend")}
                  </StripButton>
                )}
                <StripButton onClick={() => void navigate(`/projects/${notice.projectId}/members`)}>{t("accessEnding.members")}</StripButton>
                <StripButton onClick={() => hide(notice)}>{t("accessEnding.dismiss")}</StripButton>
              </>
            )}
          >
            {notice.self
              ? t("accessEnding.self", { project: notice.projectName, day })
              : t("accessEnding.other", { name: notice.person.displayName, project: notice.projectName, day })}
          </NoticeStrip>
        );
      })}
      <AccessEndDialog target={extending} extend onClose={() => setExtending(null)} />
    </>
  );
}
