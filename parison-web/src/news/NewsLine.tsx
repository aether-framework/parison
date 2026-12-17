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
 * The quiet line on a project's start page that says what changed since the person's last visit.
 *
 * @packageDocumentation
 */

import { useMemo, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getModules, keys } from "@/api/parison";
import { getNews } from "@/api/releases";
import type { News, Project } from "@/api/types";
import { useResource } from "@/data/resource";
import { newsKey } from "@/news/gate";
import { changelogPath } from "@/news/news";
import { ownerLooks } from "@/news/parts";

/**
 * Says quietly what changed for the person since their last visit, and leads to the changelog.
 *
 * @remarks
 * The line stands for news the page of what's new did not show: changes without a highlight, a page the person
 * turned off, or an entry on a document rather than the start. It names each owner, Parison and modules alike, with
 * its mark and how many of its changes concern the person ("Translation: 7 changes"), and goes once the news was heard
 * on the changelog or the page. News of one owner leads to that owner's changelog. It stays words in the secondary
 * ink: no badge, no color of its own, and the start page shows it in one place, under the project's name, whatever the
 * person's role.
 *
 * @param props - the project
 * @returns the line, or nothing while there is no news or it cannot be read
 */
export function NewsLine({ project }: { readonly project: Project }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const news = useResource(newsKey(project.id), () => getNews(project.id));
  const modules = useResource(keys.modules, getModules);
  const looks = useMemo(() => ownerLooks(modules.data, i18n.language), [modules.data, i18n.language]);
  const data = news.data;
  if (data === undefined || data.owners.length === 0 || data.highlights.length + data.entries.length === 0) {
    return null;
  }
  const counts = changeCounts(data);
  return (
    <div className="flex max-w-prose flex-wrap items-center gap-x-3 gap-y-1.5 text-ui text-pretty text-text-secondary">
      <span>{t("news.lineLead")}</span>
      <ul className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        {data.owners.map((owner) => {
          const look = looks(owner.owner, owner.name);
          const count = counts.get(owner.owner) ?? 0;
          return (
            <li key={owner.owner} className="inline-flex min-w-0 items-center gap-1.5">
              {look.mark}
              <span>
                <span lang={look.lang} className="text-foreground">
                  {look.name}
                </span>
                {count === 0 ? null : <span className="tabular-nums">{t("news.lineCount", { count })}</span>}
              </span>
            </li>
          );
        })}
      </ul>
      <Link
        // News of one owner opens that owner's changelog, where it is, rather than the whole list headed by Parison.
        to={changelogPath(project.id, data.owners.length === 1 ? data.owners[0]?.owner : undefined)}
        className="rounded-[3px] font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
      >
        {t("news.lineAction")}
      </Link>
    </div>
  );
}

/**
 * Counts the changes of each owner that concern the person, highlights and entries together.
 *
 * @param news - the person's news in the project
 * @returns the count of each owner that has any
 */
function changeCounts(news: Pick<News, "highlights" | "entries">): ReadonlyMap<string, number> {
  const counts = new Map<string, number>();
  for (const item of [...news.highlights, ...news.entries]) {
    counts.set(item.owner, (counts.get(item.owner) ?? 0) + 1);
  }
  return counts;
}
