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
 * The open-source software Parison ships: every component grouped by its license and searchable, and each license
 * text and notice file as a page of its own.
 *
 * @packageDocumentation
 */

import { useDeferredValue, useId, useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";
import { Link, useParams } from "react-router";
import { Search } from "lucide-react";
import { ErrorMessage, Input, Loading } from "@parison/ui";

import { getLicenseText, getNotices, getNoticeText, legalKeys, type ComponentText, type NoticeComponent } from "@/api/legal";
import { useResource } from "@/data/resource";
import { safeHref } from "@/legal/markdown";
import { LEGAL_LINK, LegalPage } from "@/legal/reader/LegalHome";
import { PlainList, Section } from "@/routes/project/places/parts";

/**
 * The license a component is listed under: the one Parison chose, else its own, else what it declares.
 *
 * @param component - the component
 * @returns the license's name, or `null` when the component names none
 */
export function licenseOf(component: NoticeComponent): string | null {
  if (component.elected) return component.elected;
  if (component.licenses.length > 0) return component.licenses.join(" OR ");
  return component.declaredLicense ?? null;
}

/** One license with the components under it. */
export interface LicenseGroup {
  /** The license's name, or `null` for components that name none. */
  license: string | null;
  /** Its components, by name. */
  components: NoticeComponent[];
}

/**
 * Groups components by license and keeps those a search finds. The search matches the name, the group, the version
 * and the license, ignoring case; an empty search keeps all.
 *
 * @param components - every component
 * @param query - the search
 * @param language - the reader's language, for comparing and sorting
 * @returns the groups, the largest first
 */
export function groupComponents(components: readonly NoticeComponent[], query: string, language: string): LicenseGroup[] {
  const terms = query.trim().toLocaleLowerCase(language).split(/\s+/).filter((term) => term !== "");
  const groups = new Map<string | null, NoticeComponent[]>();
  for (const component of components) {
    const license = licenseOf(component);
    const haystack = [component.displayName, component.name, component.group ?? "", component.version, license ?? "", component.ecosystem]
      .join(" ")
      .toLocaleLowerCase(language);
    if (!terms.every((term) => haystack.includes(term))) continue;
    const group = groups.get(license);
    if (group === undefined) groups.set(license, [component]);
    else group.push(component);
  }
  const collator = new Intl.Collator(language, { sensitivity: "base", numeric: true });
  return [...groups.entries()]
    .map(([license, list]) => ({ license, components: list.sort((a, b) => collator.compare(a.displayName, b.displayName)) }))
    .sort((a, b) => b.components.length - a.components.length || collator.compare(a.license ?? "~", b.license ?? "~"));
}

/**
 * Every open-source component Parison ships, grouped by license, with a search.
 *
 * @returns the page
 */
export function OpenSourcePage(): ReactElement {
  const { t, i18n } = useTranslation();
  const notices = useResource(legalKeys.notices, getNotices);
  const [query, setQuery] = useState("");
  const deferred = useDeferredValue(query);
  const searchId = useId();
  const groups = useMemo(
    () => (notices.status === "ready" ? groupComponents(notices.data.components, deferred, i18n.language) : []),
    [notices, deferred, i18n.language],
  );
  const found = groups.reduce((sum, group) => sum + group.components.length, 0);
  return (
    <LegalPage title={t("legal.openSource.pageTitle")} purpose={t("legal.openSource.pagePurpose")}>
      {notices.status === "loading" ? <Loading /> : notices.status === "error" ? <ErrorMessage error={notices.error} /> : (
        <>
          <div className="flex flex-col gap-2">
            <p className="max-w-[65ch] text-reading text-pretty">
              {t("legal.openSource.counts", { maven: notices.data.counts.maven, npm: notices.data.counts.npm, assets: notices.data.counts.assets })}
            </p>
            {notices.data.partial ? <p className="max-w-[65ch] text-ui text-pretty text-text-secondary">{t("legal.openSource.partial")}</p> : null}
          </div>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={searchId} className="text-ui font-medium">{t("legal.openSource.search")}</label>
            <div className="relative max-w-[28rem]">
              <Search aria-hidden className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
              <Input id={searchId} type="search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder={t("legal.openSource.searchHint")} className="pl-8" />
            </div>
            <p role="status" className="text-caption text-text-secondary">
              {query.trim() === "" ? t("legal.openSource.total", { count: found }) : t("legal.openSource.found", { count: found })}
            </p>
          </div>
          {groups.map((group) => (
            <Section key={group.license ?? ""} title={group.license ?? t("legal.openSource.noLicense")} count={group.components.length}>
              <PlainList>
                {group.components.map((component) => <ComponentRow key={component.id} component={component} />)}
              </PlainList>
            </Section>
          ))}
        </>
      )}
    </LegalPage>
  );
}

/**
 * The name of a link to one license text of a component. A text the component ships is named by its file; the
 * canonical text shown for a component that ships none has no file and is named as the standard text of its license.
 *
 * @param t - the translation
 * @param component - the component
 * @param text - the license text
 * @returns the link's name
 */
function textLabel(t: TFunction, component: NoticeComponent, text: ComponentText): string {
  if (text.file === null || text.source === "canonical") {
    const license = component.elected ?? (component.licenses.length === 1 ? component.licenses[0] : null);
    return license ? t("legal.openSource.canonicalTextOf", { license }) : t("legal.openSource.canonicalText");
  }
  return t(text.bundled ? "legal.openSource.bundledText" : "legal.openSource.licenseText", { file: text.file });
}

/**
 * One component: its name, version and kind, its copyright and links to its license texts and notices.
 *
 * @param props - the component
 * @returns the row
 */
function ComponentRow({ component }: { component: NoticeComponent }): ReactElement {
  const { t } = useTranslation();
  const home = safeHref(component.url);
  return (
    <li className="flex flex-col gap-1 py-2.5">
      <div className="flex flex-wrap items-baseline gap-x-2">
        <span className="text-ui font-medium break-all">{component.displayName}</span>
        <span className="figures font-mono text-caption text-text-secondary">{component.version}</span>
        <span className="text-caption text-text-secondary">{t(`legal.ecosystem.${component.ecosystem === "maven" || component.ecosystem === "npm" ? component.ecosystem : "asset"}`)}</span>
      </div>
      {component.copyright.length > 0 ? <p className="text-ui text-pretty text-text-secondary">{component.copyright.join(" · ")}</p> : null}
      {component.electionReason ? <p className="text-ui text-pretty text-text-secondary">{component.electionReason}</p> : null}
      <div className="flex flex-wrap gap-x-4 gap-y-1">
        {component.licenseTexts.map((text) => (
          <Link key={text.key + text.file} to={`/legal/licenses/${encodeURIComponent(text.key)}`} className={LEGAL_LINK}>
            {textLabel(t, component, text)}
          </Link>
        ))}
        {component.notices.map((notice) => (
          <Link key={notice.key + notice.file} to={`/legal/notices/${encodeURIComponent(notice.key)}`} className={LEGAL_LINK}>
            {t("legal.openSource.noticeText", { file: notice.file })}
          </Link>
        ))}
        {home === null ? null : (
          <a href={home} target="_blank" rel="noopener noreferrer" className={LEGAL_LINK}>
            {t("legal.openSource.home")}
          </a>
        )}
      </div>
    </li>
  );
}

/**
 * The page of one license text.
 *
 * @returns the page
 */
export function LicensePage(): ReactElement {
  const { t } = useTranslation();
  const key = useParams().key ?? "";
  const license = useResource(legalKeys.license(key), () => getLicenseText(key));
  const title = license.status === "ready" && license.data.ids.length > 0 ? license.data.ids.join(" OR ") : t("legal.licensePage.title");
  return (
    <LegalPage title={title} purpose={license.status === "ready" ? t(license.data.source === "canonical" ? "legal.licensePage.canonical" : "legal.licensePage.shipped", { count: license.data.components.length }) : undefined}>
      {license.status === "loading" ? <Loading /> : license.status === "error" ? <ErrorMessage error={license.error} /> : (
        <LongText text={license.data.text} />
      )}
    </LegalPage>
  );
}

/**
 * The page of one notice file.
 *
 * @returns the page
 */
export function NoticePage(): ReactElement {
  const { t } = useTranslation();
  const key = useParams().key ?? "";
  const notice = useResource(legalKeys.notice(key), () => getNoticeText(key));
  return (
    <LegalPage title={t("legal.noticePage.title")} purpose={notice.status === "ready" ? t("legal.noticePage.purpose", { components: notice.data.components.join(", ") }) : undefined}>
      {notice.status === "loading" ? <Loading /> : notice.status === "error" ? <ErrorMessage error={notice.error} /> : <LongText text={notice.data.text} />}
    </LegalPage>
  );
}

/**
 * A license or notice text, kept as its authors laid it out.
 *
 * @param props - the text
 * @returns the text
 */
export function LongText({ text }: { text: string }): ReactElement {
  return <pre lang="en" className="max-w-[80ch] font-mono text-ui leading-relaxed break-words whitespace-pre-wrap">{text}</pre>;
}
