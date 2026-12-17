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
 * The page of what's new: once after an update, on the welcome glass before a project's frame, the highlights that
 * concern the person's work.
 *
 * @packageDocumentation
 */

import type { PlaceContribution } from "@parison/module-sdk";
import { playingScene } from "@parison/module-sdk/host";
import { buttonVariants, Loading } from "@parison/ui";
import { ArrowRight } from "lucide-react";
import { useEffect, useMemo, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useNavigate, useParams } from "react-router";

import { getDocuments, getModules, getProject, keys } from "@/api/parison";
import { getNews } from "@/api/releases";
import type { ModuleInfo, News, NewsEntry, Project } from "@/api/types";
import { useDemoResolver } from "@/components/demo/DemoPicture";
import { MotionProvider, useMotion } from "@/components/illustration/motion";
import { DisplayCard, WelcomeFrame } from "@/components/welcome";
import { useResource } from "@/data/resource";
import { useModuleDefinitions } from "@/modules/runtime/definitions";
import { markNewsSeen, newsKey } from "@/news/gate";
import { changelogPath, showMePath, shownText, type TargetContext } from "@/news/news";
import { DocumentationLinks, HighlightPicture, KindLabel, ownerLooks } from "@/news/parts";
import { useSavesData } from "@/news/story";
import { PLACES_SLOT, seesPlace } from "@/routes/project/places/ModulePlace";
import { useUser } from "@/session/session";

/**
 * The page of what's new at `/projects/:projectId/whats-new`, shown instead of the project's frame.
 *
 * @remarks
 * The gate in front of the frame sends a person here once after an update, when they land on the project's start
 * with nothing open and a highlight concerns them. The page records the news as heard as soon as it is shown, on
 * every device, so it never opens twice; "Continue", "Show me" and "Show all changes" only lead on. A person with
 * nothing to show, or whose news cannot be read, is sent on to the project.
 *
 * @returns the page
 */
export function WhatsNewScreen(): ReactElement {
  const { projectId = "" } = useParams();
  return (
    <MotionProvider>
      <NewsOf key={projectId} projectId={projectId} />
    </MotionProvider>
  );
}

/**
 * Loads the news of one project, keeps the first answer for the page's life, and shows it.
 *
 * @param props - the project
 * @returns the page, a wait, or a redirect into the project
 */
function NewsOf({ projectId }: { readonly projectId: string }): ReactElement {
  const project = useResource(keys.project(projectId), () => getProject(projectId));
  const installed = useResource(keys.modules, getModules);
  const news = useResource(newsKey(projectId), () => getNews(projectId));
  // The page records the news as heard, which empties it on the server; it keeps showing what it first read.
  const [shown, setShown] = useState<News | null>(null);
  if (shown === null && news.data !== undefined) {
    setShown(news.data);
  }
  const marked = useRef(false);
  useEffect(() => {
    if (shown !== null && shown.highlights.length > 0 && !marked.current) {
      marked.current = true;
      void markNewsSeen(projectId, shown, "page");
    }
  }, [shown, projectId]);

  if ((news.status === "error" && shown === null) || project.status === "error") {
    return <Navigate to={`/projects/${projectId}`} replace />;
  }
  if (shown === null || project.data === undefined || installed.status === "loading") {
    return (
      <div className="flex min-h-svh">
        <Loading pane />
      </div>
    );
  }
  if (shown.highlights.length === 0) {
    return <Navigate to={`/projects/${projectId}`} replace />;
  }
  return <NewsPage project={project.data} modules={installed.data} news={shown} />;
}

/**
 * The page itself: the highlights as cards, one scene playing at a time, and the way on.
 *
 * @param props - the project, the installed modules and the news
 * @returns the page
 */
function NewsPage({ project, modules, news }: { readonly project: Project; readonly modules: ModuleInfo[] | undefined; readonly news: News }): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const user = useUser();
  const { paused, reducedMotion: lessMotion } = useMotion();
  // A connection that saves data plays nothing by itself, as less motion does.
  const saves = useSavesData();
  const reducedMotion = lessMotion || saves;
  const documents = useResource(keys.documents(project.id), () => getDocuments(project.id));
  const { definitions } = useModuleDefinitions(project, modules);
  const [active, setActive] = useState<string | null>(null);
  const looks = useMemo(() => ownerLooks(modules, i18n.language), [modules, i18n.language]);
  const demos = useDemoResolver();

  const context: TargetContext = useMemo(() => {
    const places = new Set<string>();
    for (const [id, definition] of definitions) {
      for (const contribution of definition?.contributions ?? []) {
        if (contribution.slot === PLACES_SLOT && seesPlace(project.role, (contribution.value as PlaceContribution).minimumRole)) {
          places.add(`${id}/${contribution.id}`);
        }
      }
    }
    return { projectId: project.id, administrator: user.administrator, modulePlaces: places, documents: documents.data };
  }, [definitions, project.id, project.role, user.administrator, documents.data]);

  const keyOf = (item: NewsEntry): string => `${item.owner}/${item.version}/${item.entry.id}`;
  const withScene = news.highlights
    .filter((item) => demos(item.owner, item.entry.demo) !== null || item.entry.clip !== undefined
      || (item.entry.screenshot === undefined && item.entry.frames === undefined && item.entry.illustration?.scene === true))
    .map(keyOf);
  // A display card is never chosen: the card under the pointer or the focus plays, else the first with a scene.
  const playing = playingScene({ focused: active, chosen: withScene.slice(0, 1), withScene, paused, reducedMotion });

  const owners = news.owners.map((owner) => looks(owner.owner, owner.name).name);
  const ownerList = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(owners);
  const more = news.more + news.entries.length;
  return (
    <WelcomeFrame
      context={project.name}
      title={t("news.pageTitle")}
      intro={
        more > 0
          ? t("news.pageIntroMore", { owners: ownerList, project: project.name, count: more })
          : t("news.pageIntro", { owners: ownerList, project: project.name })
      }
      wide={news.highlights.length > 1}
      primary={{ label: t("news.continue", { project: project.name }) }}
      onSubmit={() => void navigate(`/projects/${project.id}`)}
      laterTo={changelogPath(project.id)}
      laterLabel={t("news.showAll")}
    >
      <div className={news.highlights.length > 1 ? "grid gap-3 sm:grid-cols-2" : "grid gap-3"}>
        {news.highlights.map((item, index) => {
          const key = keyOf(item);
          const look = looks(item.owner, item.ownerName);
          const title = shownText(item.entry.title ?? item.entry.text, i18n.language);
          const text = shownText(item.entry.text, i18n.language);
          const target = showMePath(item.owner, item.entry.opens, context);
          const story = `${changelogPath(project.id, item.owner)}#story-${item.owner}-${item.entry.id}`;
          const readOn = (
            <Link
              to={story}
              aria-label={t("news.story.readStoryAbout", { title: title.text })}
              className="inline-flex min-h-8 items-center gap-1.5 rounded-[6px] text-ui text-text-secondary underline decoration-foreground/30 underline-offset-4 outline-none hover:text-foreground hover:decoration-foreground focus-visible:ring-2 focus-visible:ring-ring"
            >
              {t("news.story.readStory")}
              <ArrowRight aria-hidden className="size-3.5 rtl:-scale-x-100" />
            </Link>
          );
          const showMe = target === null ? null : (
            <Link to={target} aria-label={t("news.showMeAbout", { title: title.text })} className={buttonVariants({ variant: "secondary", size: "sm" })}>
              {t("news.showMe")}
              <ArrowRight aria-hidden className="size-3.5 rtl:-scale-x-100" />
            </Link>
          );
          const picture = <HighlightPicture entry={item.entry} color={look.color} playing={playing === key} owner={item.owner} demos={demos} />;
          if (index === 0 && news.highlights.length > 1) {
            return (
              <article
                key={key}
                aria-labelledby={`lead-${key}`}
                onPointerEnter={() => setActive(key)}
                onPointerLeave={() => setActive((current) => (current === key ? null : current))}
                onFocus={() => setActive(key)}
                onBlur={(event) => {
                  if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
                    setActive((current) => (current === key ? null : current));
                  }
                }}
                className="grid min-w-0 gap-4 rounded-[14px] border border-foreground/12 bg-background/35 p-3.5 sm:col-span-2 md:grid-cols-[minmax(0,1.5fr)_minmax(0,1fr)]"
              >
                <div className="min-w-0">{picture}</div>
                <div className="flex min-w-0 flex-col gap-1.5 py-1">
                  <p className="flex min-w-0 items-center gap-2 text-caption font-medium text-text-secondary">
                    {look.mark}
                    <span lang={look.lang} className="min-w-0 truncate">{look.name}</span>
                    <span className="ms-auto shrink-0">
                      <KindLabel kind={item.entry.kind} />
                    </span>
                  </p>
                  <h2 id={`lead-${key}`} lang={title.lang} className="text-feature text-balance">
                    {title.text}
                  </h2>
                  <p lang={text.lang} className="text-ui text-pretty text-muted-foreground">
                    {text.text}
                  </p>
                  <div className="mt-auto flex flex-wrap items-center gap-x-4 gap-y-1.5 pt-2">
                    {showMe}
                    {readOn}
                    {item.entry.documentation.length === 0 ? null : (
                      <span className="-ms-3 flex max-w-full flex-wrap gap-1">
                        <DocumentationLinks links={item.entry.documentation} about={title.text} />
                      </span>
                    )}
                  </div>
                </div>
              </article>
            );
          }
          return (
            <DisplayCard
              key={key}
              owner={
                <>
                  {look.mark}
                  <span lang={look.lang} className="min-w-0 truncate">{look.name}</span>
                  <span className="ms-auto shrink-0">
                    <KindLabel kind={item.entry.kind} />
                  </span>
                </>
              }
              title={title.text}
              titleLang={title.lang}
              text={text.text}
              textLang={text.lang}
              picture={picture}
              onActive={() => setActive(key)}
              onInactive={() => setActive((current) => (current === key ? null : current))}
              actions={
                <>
                  <span className="flex flex-wrap items-center gap-x-4 gap-y-1.5">
                    {showMe}
                    {readOn}
                  </span>
                  {item.entry.documentation.length === 0 ? null : (
                    <span className="-ms-3 flex max-w-full flex-wrap gap-1">
                      <DocumentationLinks links={item.entry.documentation} about={title.text} />
                    </span>
                  )}
                </>
              }
            />
          );
        })}
      </div>
    </WelcomeFrame>
  );
}
