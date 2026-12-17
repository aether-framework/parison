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
 * The legal information page: what a person may want to know about the software and the server, in the order they
 * ask for it.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useRef, type ReactElement, type ReactNode } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link, Outlet, useLocation } from "react-router";
import { ArrowLeft, Check, ChevronRight, CircleDashed, Scale } from "lucide-react";
import { cn, ErrorMessage, Loading } from "@parison/ui";

import {
  getAgentFacts,
  getLegalOverview,
  getMyAgreements,
  getParisonNotices,
  getSecurityInformation,
  legalKeys,
  type AgentFacts,
  type Agreement,
  type LegalOverview,
} from "@/api/legal";
import { useResource } from "@/data/resource";
import { useDocumentTitle } from "@/lib/title";
import { legalDate } from "@/legal/parts";
import { PlainList, Section } from "@/routes/project/places/parts";

/** The link style of the legal pages. */
export const LEGAL_LINK =
  "rounded-[3px] text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";

/**
 * The frame of every legal page: one scrolling column.
 *
 * @remarks
 * The column stays while the pages in it change, so it starts each newly opened page at its top and returns to where
 * the reader was when they go back, as a browser does for a page that scrolls as a whole.
 *
 * @returns the current legal page
 */
export function LegalArea(): ReactElement {
  const { key } = useLocation();
  const column = useRef<HTMLDivElement | null>(null);
  const positions = useRef(new Map<string, number>());
  useLayoutEffect(() => {
    if (column.current !== null) {
      column.current.scrollTop = positions.current.get(key) ?? 0;
    }
  }, [key]);
  return (
    <div
      ref={column}
      className="flex min-h-0 flex-1 flex-col overflow-auto"
      onScroll={(event) => positions.current.set(key, event.currentTarget.scrollTop)}
    >
      <Outlet />
    </div>
  );
}

/** The properties of {@link LegalPage}. */
export interface LegalPageProps {
  /** The page's title. */
  title: string;
  /** One sentence on what the page holds; in the title's language when `lang` is given. */
  purpose?: string;
  /** Facts shown under the purpose in the header, such as a document's version. */
  facts?: ReactNode;
  /** Whether the page leads back to the legal information. */
  back?: boolean;
  /** The language of the title, when it is the operator's or a component's own. */
  lang?: string;
  /** The page's content. */
  children: ReactNode;
}

/**
 * A legal page: its title, its purpose and its content at a reading measure.
 *
 * @param props - the page
 * @returns the page
 */
export function LegalPage({ title, purpose, facts, back = true, lang, children }: LegalPageProps): ReactElement {
  const { t } = useTranslation();
  useDocumentTitle(back ? [title, t("legal.title")] : [title]);
  return (
    <div className="flex flex-col">
      <header className="border-b border-border/70">
        <div className="flex w-full max-w-[55rem] items-start gap-4 px-5 py-4">
          <span aria-hidden className="inline-flex size-8 shrink-0 items-center justify-center rounded-[8px] bg-foreground/[0.07] text-text-secondary">
            <Scale className="size-4" />
          </span>
          <div className="flex min-w-0 flex-1 flex-col gap-0.5">
            {back ? (
              <Link to="/legal" className={cn(LEGAL_LINK, "mb-1 inline-flex w-fit items-center gap-1 text-caption")}>
                <ArrowLeft aria-hidden className="size-3" />
                {t("legal.back")}
              </Link>
            ) : null}
            <h1 tabIndex={-1} lang={lang} className="text-title text-balance break-words outline-none">{title}</h1>
            {purpose ? <p lang={lang} className="max-w-[65ch] text-ui text-pretty text-text-secondary">{purpose}</p> : null}
            {facts ? <div className="mt-1.5">{facts}</div> : null}
          </div>
        </div>
      </header>
      <div className="flex w-full max-w-[55rem] flex-col gap-10 px-5 py-6">{children}</div>
    </div>
  );
}

/**
 * Paragraphs from a plain text, split at its blank lines.
 *
 * @param props - the text
 * @returns the paragraphs
 */
export function Paragraphs({ text, lang }: { text: string; lang?: string }): ReactElement {
  return (
    <div lang={lang} className="flex max-w-[70ch] flex-col gap-3 text-reading text-pretty">
      {text.split(/\n\s*\n/).filter((part) => part.trim() !== "").map((part, index) => (
        <p key={index} className="whitespace-pre-line">{part.trim()}</p>
      ))}
    </div>
  );
}

/**
 * A row that leads to a page of its own, with an optional status line under its detail.
 *
 * @param props - the row
 * @returns the row
 */
export function LinkRow({ to, title, lang, detail, status }: { to: string; title: string; lang?: string; detail?: ReactNode; status?: ReactNode }): ReactElement {
  return (
    <li>
      <Link to={to} className="group flex items-center gap-3 rounded-[6px] px-1 py-2.5 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring">
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span lang={lang} className="text-ui font-medium text-pretty">{title}</span>
          {detail ? <span className="text-ui text-pretty text-text-secondary">{detail}</span> : null}
          {status}
        </span>
        <ChevronRight aria-hidden className="size-4 shrink-0 text-muted-foreground group-hover:text-foreground" />
      </Link>
    </li>
  );
}

/**
 * Writes an ISO-8601 duration of days, hours or minutes in words, such as "30 days".
 *
 * @param iso - the duration, such as `P30D` or `PT12H`
 * @param t - the translation function
 * @returns the words, or the duration as given when it has another form
 */
export function durationWords(iso: string, t: TFunction): string {
  const match = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/.exec(iso);
  if (match === null) return iso;
  const [days, hours, minutes] = [Number(match[1] ?? 0), Number(match[2] ?? 0), Number(match[3] ?? 0)];
  const total = days * 1440 + hours * 60 + minutes;
  if (total === 0) return iso;
  if (total % 1440 === 0) return t("legal.duration.days", { count: total / 1440 });
  if (total % 60 === 0) return t("legal.duration.hours", { count: total / 60 });
  return t("legal.duration.minutes", { count: total });
}

/**
 * The legal information: what the person agreed to, the server's documents, how agents may use the data, the
 * open-source software, the modules, security and Parison's own notices.
 *
 * @remarks
 * A server without documents of its own shows none of their sections; nothing hints at something missing, because
 * nothing is.
 *
 * @returns the page
 */
export function LegalHome(): ReactElement {
  const { t, i18n } = useTranslation();
  const overview = useResource(legalKeys.overview(i18n.language), () => getLegalOverview(i18n.language));
  if (overview.status === "loading") return <Loading pane />;
  if (overview.status === "error") {
    return (
      <div className="p-5">
        <ErrorMessage error={overview.error} />
      </div>
    );
  }
  const data = overview.data;
  return (
    <LegalPage title={t("legal.title")} purpose={t("legal.purpose")} back={false}>
      {data.documents.length > 0 ? <ServerDocuments overview={data} /> : null}
      <AgentsSection />
      <Section title={t("legal.openSource.title")}>
        <p className="max-w-[65ch] text-reading text-pretty">
          {t("legal.openSource.summary", { components: data.notices.components, licenses: data.notices.licenses })}
        </p>
        <PlainList>
          <LinkRow to="/legal/open-source" title={t("legal.openSource.all")} detail={t("legal.openSource.allDetail")} />
          <LinkRow to="/legal/modules" title={t("legal.modules.title")} detail={t("legal.modules.detail")} />
        </PlainList>
      </Section>
      <SecuritySection overview={data} />
      <ParisonSection />
    </LegalPage>
  );
}

/**
 * Finds the agreement that counts for a document: one to the current label, else an earlier one still valid.
 *
 * @param agreements - the person's agreements
 * @param slug - the document
 * @param label - its current label
 * @returns the agreement, or `undefined`
 */
function agreementFor(agreements: readonly Agreement[], slug: string, label: string): Agreement | undefined {
  const valid = agreements.filter((agreement) => agreement.slug === slug && agreement.valid);
  return valid.find((agreement) => agreement.label === label) ?? valid.sort((a, b) => b.acceptedAt.localeCompare(a.acceptedAt))[0];
}

/**
 * The server's own documents, one row each. For a signed-in person every document that asks for an agreement says
 * whether they agreed to it, so one list answers both what the server publishes and where the person stands.
 *
 * @param props - the overview
 * @returns the section
 */
function ServerDocuments({ overview }: { overview: LegalOverview }): ReactElement {
  const { t, i18n } = useTranslation();
  const asks = overview.signedIn && overview.documents.some((document) => document.needsAgreement);
  return (
    <Section title={t("legal.server.title")} hint={t("legal.server.hint")}>
      {asks ? <AgreementsList overview={overview} /> : (
        <PlainList>
          {overview.documents.map((document) => (
            <LinkRow key={document.slug} to={`/legal/d/${encodeURIComponent(document.slug)}`} title={document.title} lang={document.language} detail={versionLine(document, t, i18n.language)} />
          ))}
        </PlainList>
      )}
    </Section>
  );
}

/**
 * The line that names a document's current version and since when it applies.
 *
 * @param document - the document
 * @param t - the translation
 * @param language - the reader's language, for the date
 * @returns the line
 */
function versionLine(document: LegalOverview["documents"][number], t: TFunction, language: string): string {
  return t(document.effectiveAt ? "legal.versionEffective" : "legal.versionPublished", {
    label: document.currentLabel,
    date: legalDate(document.effectiveAt ?? document.publishedAt, language),
  });
}

/**
 * The server's documents for a signed-in person, each that asks for an agreement with whether they gave it: a check
 * and the version and day they agreed, or an open circle and "not agreed yet".
 *
 * @param props - the overview
 * @returns the list
 */
function AgreementsList({ overview }: { overview: LegalOverview }): ReactElement {
  const { t, i18n } = useTranslation();
  const agreements = useResource(legalKeys.agreements, getMyAgreements);
  if (agreements.status === "loading") return <Loading />;
  if (agreements.status === "error") return <ErrorMessage error={agreements.error} />;
  return (
    <PlainList>
      {overview.documents.map((document) => {
        const agreement = document.needsAgreement ? agreementFor(agreements.data, document.slug, document.currentLabel) : undefined;
        const status = !document.needsAgreement ? undefined : agreement ? (
          <span className="flex items-start gap-1.5 text-ui text-pretty text-text-secondary">
            <Check aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-done" />
            {t("legal.mine.agreed", { label: agreement.label, date: legalDate(agreement.acceptedAt, i18n.language) })}
          </span>
        ) : (
          <span className="flex items-start gap-1.5 text-ui text-pretty text-state-missing-text">
            <CircleDashed aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-missing" />
            {t("legal.mine.notYet")}
          </span>
        );
        return (
          <LinkRow
            key={document.slug}
            to={`/legal/d/${encodeURIComponent(document.slug)}`}
            title={document.title}
            lang={document.language}
            detail={versionLine(document, t, i18n.language)}
            status={status}
          />
        );
      })}
    </PlainList>
  );
}

/**
 * How agents may work with the person's data on this server.
 *
 * @returns the section
 */
function AgentsSection(): ReactElement {
  const { t } = useTranslation();
  const facts = useResource(legalKeys.agents, getAgentFacts);
  const { hash } = useLocation();
  const place = useRef<HTMLDivElement | null>(null);
  // The note shown when connecting an agent leads here; the column scrolls on its own, so the browser does not.
  useEffect(() => {
    if (hash === "#agents") place.current?.scrollIntoView({ block: "start" });
  }, [hash, facts.status]);
  return (
    <div ref={place} id="agents" className="scroll-mt-6">
      <Section title={t("legal.agents.title")}>
        {facts.status === "loading" ? <Loading /> : facts.status === "error" ? <ErrorMessage error={facts.error} /> : <AgentFactsText facts={facts.data} />}
      </Section>
    </div>
  );
}

/**
 * The agent facts as sentences.
 *
 * @param props - the facts
 * @returns the sentences
 */
function AgentFactsText({ facts }: { facts: AgentFacts }): ReactElement {
  const { t } = useTranslation();
  if (!facts.agentsEnabled) {
    return <p className="max-w-[65ch] text-reading text-pretty">{t("legal.agents.off")}</p>;
  }
  const lines = [
    t("legal.agents.yours"),
    facts.connectionKeysAllowed ? t("legal.agents.keys", { lifetime: durationWords(facts.keyLifetime, t), unused: durationWords(facts.unusedExpiry, t) }) : t("legal.agents.noKeys"),
    t("legal.agents.limits", { calls: facts.callsPerMinute, writes: facts.writesPerHour }),
    t("legal.agents.answers", { count: facts.resultCharacters }),
    facts.callLog ? t("legal.agents.log") : t("legal.agents.noLog"),
  ];
  return (
    <ul className="flex max-w-[65ch] list-disc flex-col gap-1.5 pl-5 text-reading text-pretty">
      {lines.map((line) => <li key={line}>{line}</li>)}
    </ul>
  );
}

/**
 * Where to report a vulnerability, and whom to ask about this server.
 *
 * @param props - the overview
 * @returns the section
 */
function SecuritySection({ overview }: { overview: LegalOverview }): ReactElement {
  const { t, i18n } = useTranslation();
  const security = useResource(legalKeys.security(i18n.language), () => getSecurityInformation(i18n.language));
  return (
    <Section title={t("legal.security.title")}>
      {security.status === "loading" ? <Loading /> : security.status === "error" ? <ErrorMessage error={security.error} /> : (
        <div className="flex flex-col gap-4">
          <Paragraphs text={security.data.text} lang={security.data.language} />
          <dl className="grid max-w-[65ch] grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-ui">
            {overview.securityContact ? (
              <>
                <dt className="text-text-secondary">{t("legal.security.server")}</dt>
                <dd><Contact value={overview.securityContact} /></dd>
              </>
            ) : null}
            <dt className="text-text-secondary">{t("legal.security.software")}</dt>
            <dd><Contact value={security.data.contact} /></dd>
            <dt className="text-text-secondary">{t("legal.security.version")}</dt>
            <dd className="font-mono">{security.data.version}</dd>
          </dl>
        </div>
      )}
    </Section>
  );
}

/**
 * A contact: a mail link for an address, a web link for an `https` address, the words otherwise.
 *
 * @param props - the contact
 * @returns the contact
 */
export function Contact({ value }: { value: string }): ReactElement {
  const trimmed = value.trim();
  if (/^[^\s@]+@[^\s@]+$/.test(trimmed)) {
    return <a href={`mailto:${trimmed}`} className={LEGAL_LINK}>{trimmed}</a>;
  }
  if (/^https:\/\/\S+$/.test(trimmed)) {
    return <a href={trimmed} target="_blank" rel="noopener noreferrer" className={LEGAL_LINK}>{trimmed}</a>;
  }
  return <span>{trimmed}</span>;
}

/**
 * Parison itself: who publishes it, its license, what a modified version must do, the artwork and the trademarks.
 *
 * @returns the section
 */
function ParisonSection(): ReactElement {
  const { t, i18n } = useTranslation();
  const notices = useResource(legalKeys.parison(i18n.language), () => getParisonNotices(i18n.language));
  return (
    <Section title={t("legal.parison.title")}>
      {notices.status === "loading" ? <Loading /> : notices.status === "error" ? <ErrorMessage error={notices.error} /> : (
        <div className="flex flex-col gap-4">
          <Paragraphs text={notices.data.about} lang={notices.data.language} />
          <p className="text-ui text-text-secondary">
            {notices.data.copyright} · <Link to={`/legal/licenses/${encodeURIComponent(notices.data.licenseKey)}`} className={LEGAL_LINK}>{t("legal.parison.license", { license: notices.data.license })}</Link>
          </p>
          <Paragraphs text={notices.data.scope} lang={notices.data.language} />
          <Paragraphs text={notices.data.thirdParty} lang={notices.data.language} />
          <Paragraphs text={notices.data.artwork} lang={notices.data.language} />
          {notices.data.trademarks.length > 0 ? (
            <div className="flex flex-col gap-2">
              <h3 className="text-heading">{t("legal.parison.trademarks")}</h3>
              {notices.data.trademarks.map((mark) => <Paragraphs key={mark} text={mark} lang={notices.data.language} />)}
            </div>
          ) : null}
          {notices.data.notice.trim() !== "" ? (
            <details className="max-w-[70ch]">
              <summary className="w-fit cursor-pointer rounded-[3px] text-ui font-medium outline-none focus-visible:ring-2 focus-visible:ring-ring">{t("legal.parison.notice")}</summary>
              <pre className="mt-2 overflow-x-auto font-mono text-ui whitespace-pre-wrap text-text-secondary">{notices.data.notice}</pre>
            </details>
          ) : null}
        </div>
      )}
    </Section>
  );
}
