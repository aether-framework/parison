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
 * The changelog: every release of Parison and its modules, one version after the other, in one design for every
 * owner.
 *
 * @packageDocumentation
 */

import { buttonVariants, cn, ErrorMessage, Loading } from "@parison/ui";
import { ArrowLeft, Newspaper } from "lucide-react";
import { useEffect, useMemo, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, useLocation, useParams, useSearchParams } from "react-router";

import { getModules, getProject, keys } from "@/api/parison";
import { getChangelog, getNews } from "@/api/releases";
import { hasRole, type Release, type ReleaseEntry, type ReleaseOwner } from "@/api/types";
import { useDemoResolver, type DemoResolver } from "@/components/demo/DemoPicture";
import { MotionProvider } from "@/components/illustration/motion";
import { invalidate, useResource } from "@/data/resource";
import { markNewsSeen, newsKey } from "@/news/gate";
import {
  changelogPath,
  KIND_ORDER,
  newSinceVisit,
  releasedVersion,
  sentenceGap,
  shownText,
  storyOf,
  versionsWithNothingForYou,
  type ChangelogReader,
  type KindGroup,
} from "@/news/news";
import { DocumentationLinks, FoldSummary, KindLabel, ownerLooks, type OwnerLook } from "@/news/parts";
import { StoryGrid, StoryList, StoryPlayback, StorySection } from "@/news/story";
import { Empty, PlacePage } from "@/routes/project/places/parts";
import { useUser } from "@/session/session";

/**
 * The cache key of the changelog, read for a project or for none.
 *
 * @param projectId - the project, or `null`
 * @returns the key
 */
function changelogKey(projectId: string | null): string {
  return projectId === null ? "/api/v1/releases" : `/api/v1/releases?project=${projectId}`;
}

/**
 * Formats a release's day.
 *
 * @param day - the day as `yyyy-mm-dd`
 * @param language - the interface language
 * @returns the day in words, or the text as it came when it is no day
 */
export function releaseDay(day: string, language: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day);
  if (match === null) {
    return day;
  }
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  return new Intl.DateTimeFormat(language, { dateStyle: "long", timeZone: "UTC" }).format(date);
}

/**
 * The changelog at `/whats-new` and `/whats-new/:owner`, with `?project=` for the project whose work marks what
 * concerns the reader.
 *
 * @remarks
 * Parison comes first, then the modules; a filter above narrows the page to one owner, which is also its address.
 * Each version lists its changes grouped by kind, what someone must act on and what keeps the server safe first. In a
 * project, what does not concern the reader's work waits under "Also in this version", folded but never hidden.
 * Reached for a project, the page records the news it holds as heard, as the page of news does; without one it
 * records nothing, since no project says what concerns the reader.
 *
 * @returns the page
 */
export function ChangelogScreen(): ReactElement {
  return (
    <MotionProvider>
      <StoryPlayback>
        <Changelog />
      </StoryPlayback>
    </MotionProvider>
  );
}

/**
 * The changelog itself, inside the page's playback of moving pictures.
 *
 * @returns the page
 */
function Changelog(): ReactElement {
  const { t, i18n } = useTranslation();
  const demos = useDemoResolver();
  const { owner } = useParams();
  const [search] = useSearchParams();
  const projectId = search.get("project");
  const changelog = useResource(changelogKey(projectId), () => getChangelog(projectId ?? undefined));
  const modules = useResource(keys.modules, getModules);
  const project = useResource(projectId === null ? null : keys.project(projectId), () => getProject(projectId ?? ""));
  const news = useResource(projectId === null ? null : newsKey(projectId), () => getNews(projectId ?? ""));
  const looks = useMemo(() => ownerLooks(modules.data, i18n.language), [modules.data, i18n.language]);
  const user = useUser();
  const role = project.data?.role;
  const reader: ChangelogReader = useMemo(
    () => ({ administrator: user.administrator, manages: role !== undefined && hasRole(role, "ADMIN") }),
    [user.administrator, role],
  );

  // What the person had heard of each owner when the page opened: recording the news as heard empties the server's
  // answer, and the versions newer than it keep their mark for as long as the page stays open.
  const [heard, setHeard] = useState<{ readonly projectId: string; readonly versions: ReadonlyMap<string, string> } | null>(null);
  if (projectId !== null && news.data !== undefined && heard?.projectId !== projectId) {
    setHeard({ projectId, versions: new Map(news.data.owners.map((candidate) => [candidate.owner, candidate.seen])) });
  }
  const heardOf = projectId !== null && heard?.projectId === projectId ? heard.versions : null;

  const marked = useRef(false);
  useEffect(() => {
    if (projectId === null || news.data === undefined || changelog.data === undefined || marked.current) {
      return;
    }
    marked.current = true;
    const owners = news.data.owners.filter((candidate) => owner === undefined || candidate.owner === owner);
    void markNewsSeen(projectId, { owners }, "changelog");
  }, [projectId, news.data, changelog.data, owner]);

  // A link from the page of news names a section: open the release folded around it and bring it into view, once.
  const { hash } = useLocation();
  const reached = useRef<string | null>(null);
  useEffect(() => {
    if (hash.length < 2 || changelog.data === undefined || reached.current === hash) {
      return;
    }
    const target = document.getElementById(decodeURIComponent(hash.slice(1)));
    if (target === null) {
      return;
    }
    reached.current = hash;
    for (let fold = target.closest("details"); fold !== null; fold = fold.parentElement?.closest("details") ?? null) {
      fold.open = true;
    }
    target.scrollIntoView?.({ block: "start" });
  }, [hash, changelog.data]);

  const owners = changelog.data ?? [];
  const shown = owner === undefined ? owners : owners.filter((candidate) => candidate.owner === owner);
  const purpose = project.data === undefined ? t("news.changelogPurpose") : t("news.changelogPurposeIn", { project: project.data.name });
  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-auto">
      <PlacePage
        icon={Newspaper}
        title={t("news.changelogTitle")}
        purpose={purpose}
        wide
        action={
          project.data === undefined ? undefined : (
            <Link to={`/projects/${encodeURIComponent(project.data.id)}`} className={buttonVariants({ variant: "secondary" })}>
              <ArrowLeft aria-hidden className="size-4" />
              {t("news.backTo", { project: project.data.name })}
            </Link>
          )
        }
      >
        {changelog.status === "error" && changelog.data === undefined ? (
          <ErrorMessage error={changelog.error} onRetry={() => invalidate(changelogKey(projectId))} />
        ) : changelog.data === undefined ? (
          <Loading />
        ) : (
          <>
            {owners.length > 1 ? <OwnerFilter owners={owners} current={owner} projectId={projectId} looks={looks} /> : null}
            {shown.length === 0 ? (
              <Empty title={t("news.noOwner")} hint={t("news.noOwnerHint")} />
            ) : (
              <div className="flex gap-10">
                <Contents owners={shown.filter((entry) => entry.releases.length > 0)} looks={looks} inProject={projectId !== null} reader={reader} />
                <div className="flex min-w-0 max-w-[60rem] flex-1 flex-col gap-16">
                  {/* One owner is shown whole; among all, those without notes are named once at the end instead. */}
                  {shown
                    .filter((entry) => owner !== undefined || entry.releases.length > 0)
                    .map((entry) => (
                      <OwnerChangelog
                        key={entry.owner}
                        owner={entry}
                        look={looks(entry.owner, entry.name)}
                        inProject={projectId !== null}
                        reader={reader}
                        heard={heardOf === null ? undefined : heardOf.get(entry.owner)}
                        demos={demos}
                      />
                    ))}
                </div>
              </div>
            )}
            {owner !== undefined || shown.every((entry) => entry.releases.length > 0) ? null : (
              <p className="text-ui text-pretty text-text-secondary">
                {t("news.withoutNotes", {
                  owners: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(
                    shown.filter((entry) => entry.releases.length === 0).map((entry) => looks(entry.owner, entry.name).name),
                  ),
                })}
              </p>
            )}
          </>
        )}
      </PlacePage>
    </div>
  );
}

/**
 * The filter by owner: everything, or one owner, each its own address.
 *
 * @param props - the owners, the one shown, the project and how owners look
 * @returns the filter
 */
function OwnerFilter({
  owners,
  current,
  projectId,
  looks,
}: {
  readonly owners: readonly ReleaseOwner[];
  readonly current: string | undefined;
  readonly projectId: string | null;
  readonly looks: (owner: string, name: ReleaseOwner["name"]) => OwnerLook;
}): ReactElement {
  const { t } = useTranslation();
  const project = projectId ?? undefined;
  const chip = (active: boolean): string =>
    cn(
      "inline-flex h-8 items-center gap-2 rounded-[8px] border px-2.5 text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring",
      active ? "border-primary bg-primary/[0.07] font-medium text-foreground" : "border-border/70 text-text-secondary hover:bg-glass-hover hover:text-foreground",
    );
  return (
    <nav aria-label={t("news.filter")}>
      <ul className="flex flex-wrap gap-1.5">
        <li>
          <Link to={changelogPath(project)} aria-current={current === undefined ? "page" : undefined} className={chip(current === undefined)}>
            {t("news.everything")}
          </Link>
        </li>
        {owners.map((owner) => {
          const look = looks(owner.owner, owner.name);
          return (
            <li key={owner.owner}>
              <Link to={changelogPath(project, owner.owner)} aria-current={current === owner.owner ? "page" : undefined} className={chip(current === owner.owner)}>
                {look.mark}
                <span lang={look.lang}>{look.name}</span>
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}

/**
 * The table of contents beside the story on wide screens: each owner, and the sections of its newest release, with
 * the part in view marked.
 *
 * @param props - the owners with releases, how owners look, whether the changelog was read for a project, and who
 *   reads it
 * @returns the navigation, shown on wide screens only
 */
function Contents({
  owners,
  looks,
  inProject,
  reader,
}: {
  readonly owners: readonly ReleaseOwner[];
  readonly looks: (owner: string, name: ReleaseOwner["name"]) => OwnerLook;
  readonly inProject: boolean;
  readonly reader: ChangelogReader;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const rows = useMemo(() => owners.flatMap((owner) => {
    const newest = owner.releases[0];
    const items: { readonly id: string; readonly label: ReactNode; readonly depth: 0 | 1; readonly lang?: string | undefined }[] = [];
    const look = looks(owner.owner, owner.name);
    items.push({ id: `changelog-${owner.owner}`, label: <>{look.mark}<span lang={look.lang} className="min-w-0 truncate font-medium text-foreground">{look.name}</span></>, depth: 0 });
    if (newest === undefined) {
      return items;
    }
    const anchor = releaseAnchor(owner.owner, newest.version);
    const story = storyOf(newest, owner.areas, inProject, reader);
    for (const entry of story.sections) {
      const title = shownText(entry.title ?? entry.text, i18n.language);
      items.push({ id: `story-${owner.owner}-${entry.id}`, label: title.text, lang: title.lang, depth: 1 });
    }
    if (story.grid.length > 0) {
      items.push({ id: `${anchor}-more`, label: t("news.story.more"), depth: 1 });
    }
    if (story.lists.length > 0) {
      items.push({ id: `${anchor}-lists`, label: story.lists.map((group) => `${t(`news.kinds.${group.kind}`)} · ${group.entries.length}`).join(", "), depth: 1 });
    }
    return items;
  }), [owners, looks, inProject, reader, i18n.language, t]);
  const current = useCurrentSection(rows.map((row) => row.id));
  if (rows.length < 3) {
    return null;
  }
  return (
    <nav aria-label={t("news.story.contents")} className="sticky top-6 hidden max-h-[calc(100svh-8rem)] w-56 shrink-0 self-start overflow-y-auto xl:block">
      <p className="px-2 pb-2 text-caption font-medium text-text-secondary">{t("news.story.contents")}</p>
      <ul className="flex flex-col gap-0.5">
        {rows.map((row) => (
          <li key={row.id} className={cn(row.depth === 0 && "mt-2 first:mt-0")}>
            <a
              href={`#${row.id}`}
              aria-current={current === row.id ? "location" : undefined}
              onClick={(event) => {
                event.preventDefault();
                const target = document.getElementById(row.id);
                if (target === null) {
                  return;
                }
                // Move the keyboard along with the view, and keep the address of the part for a reload or a link.
                target.scrollIntoView({ block: "start" });
                if (!target.hasAttribute("tabindex")) {
                  target.setAttribute("tabindex", "-1");
                }
                target.focus({ preventScroll: true });
                history.replaceState(history.state, "", `#${row.id}`);
              }}
              className={cn(
                "flex min-h-7 items-center gap-2 rounded-[7px] px-2 py-1 text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring",
                row.depth === 1 && "ps-7",
                current === row.id ? "bg-primary/[0.07] font-medium text-foreground" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
              )}
            >
              <span lang={row.lang} className="flex min-w-0 items-center gap-2 text-pretty">{row.label}</span>
            </a>
          </li>
        ))}
      </ul>
    </nav>
  );
}

/**
 * Follows which of the page's parts is at the top of the reader's view.
 *
 * @param ids - the ids of the parts, in the order of the page
 * @returns the id of the last part whose top passed the upper third of the view, or the first
 */
function useCurrentSection(ids: readonly string[]): string | undefined {
  const [current, setCurrent] = useState<string | undefined>(undefined);
  const key = ids.join(" ");
  useEffect(() => {
    const all = key.split(" ");
    let frame = 0;
    const measure = (): void => {
      frame = 0;
      const line = window.innerHeight / 3;
      let found = all[0];
      for (const id of all) {
        const element = document.getElementById(id);
        if (element !== null && element.getBoundingClientRect().top <= line) {
          found = id;
        }
      }
      setCurrent(found);
    };
    const schedule = (): void => {
      if (frame === 0) {
        frame = requestAnimationFrame(measure);
      }
    };
    measure();
    // The page scrolls inside its pane, whose scroll events do not bubble; listening while they are captured hears them.
    document.addEventListener("scroll", schedule, { capture: true, passive: true });
    window.addEventListener("resize", schedule);
    return () => {
      document.removeEventListener("scroll", schedule, { capture: true });
      window.removeEventListener("resize", schedule);
      if (frame !== 0) {
        cancelAnimationFrame(frame);
      }
    };
  }, [key]);
  return current;
}

/**
 * One owner's changelog: its name and version, then its releases, the newest told as a whole story and the older ones
 * by their headline, a press away from the rest.
 *
 * @remarks
 * Read for a project, the versions in which nothing concerns the reader are named once under the owner, not under each
 * version: a viewer, whom most entries do not concern, would otherwise read the same line after every heading.
 *
 * @param props - the owner, its look, whether the changelog was read for a project, who reads it, the version the
 *   reader had heard of it up to (`undefined` when they had heard all of it), and how demos are found
 * @returns the section
 */
function OwnerChangelog({
  owner,
  look,
  inProject,
  reader,
  heard,
  demos,
}: {
  readonly owner: ReleaseOwner;
  readonly look: OwnerLook;
  readonly inProject: boolean;
  readonly reader: ChangelogReader;
  readonly heard: string | undefined;
  readonly demos: DemoResolver;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const headingId = `changelog-${owner.owner}`;
  const nothing = inProject ? versionsWithNothingForYou(owner.releases, reader) : [];
  const versions = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(nothing.map(releasedVersion));
  return (
    <section aria-labelledby={`${headingId}-name`} id={headingId} className="flex scroll-mt-6 flex-col gap-8">
      <header className="flex flex-col gap-1 border-b border-border/70 pb-3">
        <h2 id={`${headingId}-name`} className="flex items-center gap-2 text-title">
          {look.mark}
          <span lang={look.lang}>{look.name}</span>
        </h2>
        <p className="text-ui text-text-secondary">
          {owner.since === null
            ? t("news.running", { version: releasedVersion(owner.version) })
            : t("news.runningSince", { version: releasedVersion(owner.version), date: new Intl.DateTimeFormat(i18n.language, { dateStyle: "long" }).format(new Date(owner.since)) })}
          {owner.previous === null ? null : <>{sentenceGap(i18n.language)}{t("news.before", { version: releasedVersion(owner.previous) })}</>}
        </p>
        {nothing.length === 0 ? null : (
          <p className="text-ui text-pretty text-text-secondary">
            {nothing.length === owner.releases.length
              ? t("news.noneForYouAll", { count: nothing.length })
              : t("news.noneForYouIn", { count: nothing.length, versions })}
          </p>
        )}
      </header>
      {owner.releases.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("news.noReleases")}</p>
      ) : (
        owner.releases.map((release, index) => (
          <ReleaseNotes
            key={release.version}
            owner={owner}
            look={look}
            release={release}
            inProject={inProject}
            reader={reader}
            fresh={newSinceVisit(release.version, heard)}
            folded={index > 0}
            demos={demos}
          />
        ))
      )}
    </section>
  );
}

/**
 * One release, told as a story: its version, day and headline, its lead, what someone must act on, its highlights and
 * features with their pictures, the grid of its smaller changes, its fixes, and in a project what concerns others.
 *
 * @remarks
 * A version that came after what the reader had heard of its owner is marked new since their visit, beside its day,
 * with a mark and words, so the reader finds where their news begins. An older release shows its heading and lead and
 * keeps the rest folded, so the page never grows into a wall; what needs action stays unfolded in it.
 *
 * @param props - the owner, its look, the release, whether the changelog was read for a project, who reads it, whether
 *   the release is new since the reader's visit, whether it is folded, and how demos are found
 * @returns the release
 */
function ReleaseNotes({
  owner,
  look,
  release,
  inProject,
  reader,
  fresh,
  folded,
  demos,
}: {
  readonly owner: ReleaseOwner;
  readonly look: OwnerLook;
  readonly release: Release;
  readonly inProject: boolean;
  readonly reader: ChangelogReader;
  readonly fresh: boolean;
  readonly folded: boolean;
  readonly demos: DemoResolver;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const story = storyOf(release, owner.areas, inProject, reader);
  const id = releaseAnchor(owner.owner, release.version);
  const count = story.also.reduce((sum, group) => sum + group.entries.length, 0);
  const headline = release.headline === undefined ? null : shownText(release.headline, i18n.language);
  const lead = release.lead === undefined ? null : shownText(release.lead, i18n.language);
  const day = release.date === null ? null : <span className="text-caption font-medium text-muted-foreground">{releaseDay(release.date, i18n.language)}</span>;
  const mark = fresh ? (
    <span className="inline-flex items-center gap-1.5 self-center text-caption font-medium text-foreground">
      <span aria-hidden className="size-1.5 shrink-0 rounded-full bg-text-secondary" />
      {t("news.sinceVisit")}
    </span>
  ) : null;
  const urgent = KIND_ORDER.filter((kind) => kind === "ACTION_NEEDED" || kind === "SECURITY")
    .map((kind) => ({ kind, entries: story.urgent.filter((entry) => entry.kind === kind) }))
    .filter((group) => group.entries.length > 0);
  const body = (
    <>
      {story.sections.length === 0 ? null : (
        <div className="@container flex flex-col gap-12">
          {story.sections.map((entry, index) => (
            <StorySection
              key={entry.id}
              owner={owner.owner}
              entry={entry}
              layout={index === 0 || entry.wide ? "wide" : layoutOf(story.sections, index)}
              color={look.color}
              mediaKey={`${owner.owner}/${release.version}/${entry.id}`}
              demos={demos}
              titleId={`${id}-${entry.id}`}
            />
          ))}
        </div>
      )}
      {story.grid.length === 0 ? null : <StoryGrid groups={story.grid} headingId={`${id}-more`} />}
      {story.lists.length === 0 ? null : (
        <div className="flex flex-col gap-6 border-t border-border/70 pt-8" id={`${id}-lists`}>
          {story.lists.map((group) => <StoryList key={group.kind} group={group} areas={owner.areas} level={story.grid.length === 0 ? 4 : 5} />)}
        </div>
      )}
      {count === 0 ? null : (
        <details className="group/fold flex flex-col gap-3">
          <FoldSummary>{t("news.also", { count })}</FoldSummary>
          <div className="mt-3 flex flex-col gap-3">
            {story.also.map((group) => <KindBlock key={group.kind} group={group} quiet />)}
          </div>
        </details>
      )}
    </>
  );
  return (
    <article aria-labelledby={id} className="flex flex-col gap-8">
      <header className="flex max-w-[44rem] flex-col gap-3">
        {headline === null ? (
          <h3 id={id} className={cn("flex flex-wrap items-baseline gap-x-2", folded ? "text-heading" : "text-feature")}>
            <span>{t("news.version", { version: release.version })}</span>
            {day}
            {mark}
          </h3>
        ) : (
          <>
            <p className="flex flex-wrap items-baseline gap-x-2 text-ui text-text-secondary">
              <span className="font-medium text-foreground">{t("news.version", { version: release.version })}</span>
              {day}
              {mark}
            </p>
            <h3 id={id} lang={headline.lang} className={cn("text-balance", folded ? "text-feature" : "text-display")}>
              {headline.text}
            </h3>
          </>
        )}
        {lead === null ? null : (
          <p lang={lead.lang} className="max-w-[65ch] text-reading text-pretty text-text-secondary">{lead.text}</p>
        )}
      </header>
      {urgent.length === 0 ? null : (
        <div className="flex max-w-[44rem] flex-col gap-3">
          {urgent.map((group) => <KindBlock key={group.kind} group={group} />)}
        </div>
      )}
      {folded ? (
        <details className="group/fold flex flex-col gap-8">
          <FoldSummary>{t("news.story.readRelease", { version: release.version })}</FoldSummary>
          <div className="mt-8 flex flex-col gap-12">{body}</div>
        </details>
      ) : (
        <div className="flex flex-col gap-12">{body}</div>
      )}
    </article>
  );
}

/**
 * Tells on which side a section's picture stands: after the first section, which spans the page, the sections that
 * stand beside their picture alternate, a wide one in between starting over.
 *
 * @param sections - the release's sections
 * @param index - the section's place among them, above zero
 * @returns `start` for the picture first, `end` for the picture last
 */
export function layoutOf(sections: readonly ReleaseEntry[], index: number): "start" | "end" {
  let side = 0;
  for (let at = 1; at <= index; at++) {
    side = sections[at]?.wide === true ? 0 : side + 1;
  }
  return side % 2 === 1 ? "start" : "end";
}

/**
 * The address of a release on the changelog, and the id of its heading.
 *
 * @param owner - `shell` or the module id
 * @param version - the release's version
 * @returns for example `release-acme.tilemap-0.3.0`
 */
export function releaseAnchor(owner: string, version: string): string {
  return `release-${owner}-${version}`;
}

/**
 * The changes of one kind: the kind's icon and word, then each change as a row; quiet among what concerns others,
 * where nothing is the reader's to act on.
 *
 * @param props - the group, and whether it is quiet
 * @returns the block
 */
function KindBlock({ group, quiet = false }: { readonly group: KindGroup; readonly quiet?: boolean }): ReactElement {
  return (
    <div className={cn("flex max-w-[44rem] flex-col gap-1.5", group.kind === "ACTION_NEEDED" && !quiet && "rounded-[10px] border border-state-outdated/45 bg-state-outdated-wash px-3 py-2.5")}>
      <KindLabel kind={group.kind} group quiet={quiet} />
      <ul className="flex flex-col gap-2">
        {group.entries.map((entry) => <EntryRow key={entry.id} entry={entry} />)}
      </ul>
    </div>
  );
}

/**
 * One change: a highlight's title over its sentence, or the sentence alone, and its documentation links.
 *
 * @param props - the change
 * @returns the row
 */
export function EntryRow({ entry }: { readonly entry: ReleaseEntry }): ReactElement {
  const { i18n } = useTranslation();
  const text = shownText(entry.text, i18n.language);
  const title = entry.title === undefined ? null : shownText(entry.title, i18n.language);
  return (
    <li className="flex max-w-prose flex-col gap-0.5 text-ui">
      {title === null ? null : (
        <span lang={title.lang} className="font-medium text-foreground">
          {title.text}
        </span>
      )}
      <span lang={text.lang} className={cn("text-pretty", title === null ? "text-foreground" : "text-text-secondary")}>
        {text.text}
      </span>
      {entry.documentation.length === 0 ? null : (
        <span className="-ms-3 flex flex-wrap gap-1">
          <DocumentationLinks links={entry.documentation} about={(title ?? text).text} />
        </span>
      )}
    </li>
  );
}
