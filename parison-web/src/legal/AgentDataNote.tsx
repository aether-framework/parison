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
 * The note on what happens to the data an agent reads, for the places where a person connects one.
 *
 * @packageDocumentation
 */

import { Info } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getLegalOverview, legalKeys } from "@/api/legal";
import { useResource } from "@/data/resource";

/** The style of a link in the note. */
const LINK = "rounded-[3px] font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";

/**
 * Says that what an agent reads goes to the AI service behind it, and leads to what this server says about agents:
 * Parison's own facts and every document of the operator on agents.
 *
 * @remarks
 * The links open in a tab of their own, so the person keeps the sign-in they are answering. Without documents of the
 * operator, or while they cannot be loaded, only Parison's own facts are linked.
 *
 * @returns the note
 */
export function AgentDataNote(): ReactElement {
  const { t, i18n } = useTranslation();
  const overview = useResource(legalKeys.overview(i18n.language), () => getLegalOverview(i18n.language));
  const documents = (overview.data?.documents ?? []).filter((document) => document.kind === "AGENTS");
  return (
    <div className="flex max-w-[65ch] items-start gap-2 text-ui text-text-secondary">
      <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
      <div className="flex min-w-0 flex-col gap-1.5">
        <p className="text-pretty">{t("legal.agents.connecting")}</p>
        <ul className="flex flex-wrap gap-x-4 gap-y-1">
          <li><Link to="/legal#agents" target="_blank" className={LINK}>{t("legal.agents.more")}</Link></li>
          {documents.map((document) => (
            <li key={document.slug}>
              <Link to={`/legal/d/${encodeURIComponent(document.slug)}`} target="_blank" lang={document.language} className={LINK}>{document.title}</Link>
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
