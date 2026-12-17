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
 * The frame's notice that the server requires a second factor and the time to set one up is running.
 *
 * @packageDocumentation
 */

import { absoluteTime } from "@parison/ui";
import { ShieldAlert } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router";

import { getSecurity, securityKeys } from "@/api/security";
import { useResource } from "@/data/resource";
import { NoticeStrip, StripButton } from "@/modules/bridge/parts";

/**
 * The notice that the server requires a second factor of the signed-in person, and by when it has to be set up.
 *
 * @remarks
 * It shows only while the grace period runs (the server sends a deadline) and leads to Your account, where the
 * second factor is set up. It cannot be hidden: after the deadline the next sign-in asks for the setup anyway, so
 * the notice is what lets the person choose the moment. On Your account itself the button would lead nowhere new,
 * so the sentence stands alone there.
 *
 * @returns the strip, or nothing
 */
export function SecondFactorNotice(): ReactElement | null {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const security = useResource(securityKeys.me, getSecurity);
  const data = security.data;
  if (data === undefined || !data.required || data.due === null) {
    return null;
  }
  const here = location.pathname === "/account";
  return (
    <NoticeStrip
      icon={ShieldAlert}
      tone="attention"
      {...(here ? {} : { actions: <StripButton onClick={() => void navigate("/account")}>{t("secondFactorNotice.setUp")}</StripButton> })}
    >
      {t("secondFactorNotice.text", { time: absoluteTime(data.due, i18n.language) })}
    </NoticeStrip>
  );
}
