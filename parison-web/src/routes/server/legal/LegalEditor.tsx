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
 * The editor of one legal document: its settings, its draft per language with a preview, publishing, its versions
 * and who agreed.
 *
 * @packageDocumentation
 */

import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate, useParams } from "react-router";
import { ArrowLeft, Check, CircleDashed, Download, Scale } from "lucide-react";
import { Button, cn, ConfirmDialog, ErrorMessage, Input, Loading, Select, type ConfirmDialogRequest } from "@parison/ui";

import {
  changeLegalDocument,
  createDraft,
  deleteLegalDocument,
  getAdminDocuments,
  getDocumentAgreements,
  getDocumentAgreementsCsv,
  getTemplates,
  legalKeys,
  makeVersionCurrent,
  type AdminDocument,
  type AdminVersion,
} from "@/api/legal";
import { invalidate, useResource } from "@/data/resource";
import { legalDate } from "@/legal/parts";
import { Field, TickRow } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";
import { DraftEditor } from "@/routes/server/legal/DraftEditor";
import { forgetEditing, isStale, keptLabels } from "@/routes/server/legal/draftStore";
import { isLabel, LeftTexts } from "@/routes/server/legal/LeftText";
import { documentTitle } from "@/routes/server/legal/LegalAdmin";
import { UnsavedChanges, useReleaseUnsaved } from "@/routes/server/signIn/unsaved";

/** The link style of the administration. */
const LINK = "rounded-[3px] text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";

/**
 * The editor of one legal document. Leaving it with unsaved texts asks first, and a failed load keeps it on screen.
 *
 * @returns the page
 */
export function LegalDocumentEditor(): ReactElement {
  const slug = useParams().slug ?? "";
  return <UnsavedChanges key={slug}><LoadedDocument slug={slug} /></UnsavedChanges>;
}

/**
 * The document once it is loaded.
 *
 * @param props - the document's slug
 * @returns the page
 */
function LoadedDocument({ slug }: { slug: string }): ReactElement {
  const { t, i18n } = useTranslation();
  // Counts the changes to the texts left over from drafts that are gone, which live outside the page's state.
  const [moved, setMoved] = useState(0);
  const documents = useResource(legalKeys.adminDocuments, getAdminDocuments);
  if (documents.status === "loading") return <Loading pane />;
  const failed = documents.status === "error" ? <ErrorMessage error={documents.error} onRetry={() => invalidate(legalKeys.adminDocuments)} /> : null;
  if (documents.data === undefined) return <div className="p-5">{failed}</div>;
  const document = documents.data.find((one) => one.slug === slug);
  if (document === undefined) {
    return (
      <PlacePage icon={Scale} title={t("legal.editor.missing")} purpose={t("legal.editor.missingHint")}>
        <Link to="/server/legal" className={cn(LINK, "w-fit")}>{t("legal.editor.backToList")}</Link>
        {failed}
        <LeftTexts slug={slug} onChange={() => setMoved(moved + 1)} />
      </PlacePage>
    );
  }
  return <DocumentEditor document={document} title={documentTitle(document, i18n.language, t)} failed={failed} moved={moved} onMoved={() => setMoved(moved + 1)} />;
}

/**
 * The editor of a loaded document.
 *
 * @param props - the document and its title, the failure of the last load (`null` for none), and how often a text left
 *   over from another draft was moved, with what to do after one was
 * @returns the page
 */
function DocumentEditor({ document, title, failed, moved, onMoved }: {
  document: AdminDocument;
  title: string;
  failed: ReactElement | null;
  moved: number;
  onMoved: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const draft = document.versions.find((version) => version.state === "DRAFT");
  const published = document.versions.filter((version) => version.state === "PUBLISHED");
  const current = published.find((version) => version.current);
  return (
    <PlacePage icon={Scale} title={title} purpose={t("legal.editor.purpose")} wide>
      <Link to="/server/legal" className={cn(LINK, "inline-flex w-fit items-center gap-1 text-caption")}>
        <ArrowLeft aria-hidden className="size-3" />
        {t("legal.editor.backToList")}
      </Link>
      {failed}
      <LeftTexts slug={document.slug} document={document} onChange={onMoved} />
      <DocumentSettings document={document} />
      {draft === undefined ? (
        <NewDraft document={document} />
      ) : (
        <DraftEditor key={`${moved}/${draft.label}`} document={document} draft={draft} firstVersion={published.length === 0} />
      )}
      {published.length > 0 ? <Versions document={document} versions={published} /> : null}
      {document.needsAgreement && current !== undefined ? <WhoAgreed document={document} version={current} /> : null}
    </PlacePage>
  );
}

/**
 * Whether people agree to the document and whether it is readable without signing in; and deleting a document that
 * was never published.
 *
 * @param props - the document
 * @returns the section
 */
function DocumentSettings({ document }: { document: AdminDocument }): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const id = useId();
  const [failure, setFailure] = useState<unknown>(null);
  // The drafts the person was asked about deleting with the document.
  const [deleting, setDeleting] = useState<{ revisions: string[]; request: ConfirmDialogRequest } | null>(null);
  const [changed, setChanged] = useState(false);
  const { guard, dialog } = useConfirmIdentity();
  const release = useReleaseUnsaved();
  const apply = (change: { needsAgreement?: boolean; publicReading?: boolean }): void => {
    setFailure(null);
    guard(() => changeLegalDocument(document.slug, change)).then(() => {
      invalidate(legalKeys.admin);
      invalidate(legalKeys.root);
    }, (error: unknown) => setFailure(shownFailure(error)));
  };
  const neverPublished = document.versions.every((version) => version.state === "DRAFT");
  return (
    <Section title={t("legal.editor.settings")}>
      <div className="flex flex-col gap-4">
        <TickRow id={`${id}-agree`} label={t("legal.admin.needsAgreement")} hint={t("legal.admin.needsAgreementHint")} checked={document.needsAgreement}
          onChange={(value) => apply({ needsAgreement: value })} />
        <TickRow id={`${id}-public`} label={t("legal.admin.publicReading")} hint={t("legal.admin.publicReadingHint")} checked={document.publicReading}
          onChange={(value) => apply({ publicReading: value })} />
        {neverPublished ? (
          <Button variant="ghost" className="w-fit" onClick={() => {
            setChanged(false);
            setFailure(null);
            const labels = document.versions.map((version) => version.label);
            setDeleting({
              revisions: document.versions.map((version) => version.revision ?? ""),
              request: {
                title: t("legal.editor.deleteDocument"),
                description: [t("legal.editor.deleteDocumentHint"), ...(labels.length === 0 ? [] : [t("legal.editor.deleteDocumentDrafts", {
                  count: labels.length, labels: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(labels),
                })])].join(" "),
                confirmLabel: t("legal.editor.deleteDocument"),
                destructive: true,
              },
            });
          }}>
            {t("legal.editor.deleteDocument")}
          </Button>
        ) : null}
        {changed ? <p role="status" className="text-ui text-pretty">{t("legal.editor.documentChanged")}</p> : null}
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
      <ConfirmDialog request={deleting?.request ?? null} onResolve={(confirmed) => {
        setDeleting(null);
        if (!confirmed || deleting === null) return;
        guard(() => deleteLegalDocument(document.slug, deleting.revisions)).then(() => {
          // What was typed into its draft went with it, as the question said.
          release();
          for (const label of keptLabels(document.slug)) forgetEditing(document.slug, label);
          void navigate("/server/legal");
          invalidate(legalKeys.admin);
        }, (error: unknown) => {
          if (!isStale(error)) {
            setFailure(shownFailure(error));
            return;
          }
          setChanged(true);
          invalidate(legalKeys.admin);
        });
      }} />
      {dialog}
    </Section>
  );
}

/**
 * The way to a new draft when the document has none: a label, and what it starts from.
 *
 * @param props - the document
 * @returns the section
 */
function NewDraft({ document }: { document: AdminDocument }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const templates = useResource(legalKeys.templates, getTemplates);
  const previous = document.currentLabel ?? document.versions[0]?.label ?? null;
  const [label, setLabel] = useState("");
  const [start, setStart] = useState(document.currentLabel ? "current" : "blank");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const options = [
    ...(document.currentLabel ? [{ value: "current", label: t("legal.editor.copyCurrent", { label: document.currentLabel }) }] : []),
    { value: "blank", label: t("legal.admin.addDialog.blank") },
    ...(templates.status === "ready" ? templates.data.filter((template) => template.kind === document.kind) : [])
      .map((template) => ({ value: `template:${template.id}`, label: t("legal.admin.addDialog.template", { title: template.title }) })),
  ];
  const trimmed = label.trim();
  const create = (): void => {
    setRunning(true);
    setFailure(null);
    createDraft(document.slug, {
      label: trimmed,
      ...(start === "current" ? { copyFrom: "current" } : start.startsWith("template:") ? { template: start.slice("template:".length) } : {}),
    }).then(() => invalidate(legalKeys.admin), setFailure).finally(() => setRunning(false));
  };
  return (
    <Section title={t("legal.editor.newDraft")} hint={t("legal.editor.newDraftHint")}>
      <form className="flex flex-wrap items-end gap-3" onSubmit={(event) => { event.preventDefault(); if (isLabel(trimmed)) create(); }}>
        <div className="w-64">
          <Field id={`${id}-label`} label={t("legal.editor.label")} {...(trimmed === "" || isLabel(trimmed) ? {} : { hint: t("legal.editor.labelRule") })}>
            <Input id={`${id}-label`} className="h-9 font-mono text-ui" maxLength={64} aria-invalid={trimmed !== "" && !isLabel(trimmed)} value={label} onChange={(event) => setLabel(event.target.value)}
              placeholder={previous ? t("legal.editor.labelExample", { label: previous }) : "2026-12"} />
          </Field>
        </div>
        <div className="min-w-0 flex-1 basis-64">
          <Field id={`${id}-start`} label={t("legal.admin.addDialog.start")}>
            <Select id={`${id}-start`} value={start} onValueChange={setStart} options={options} />
          </Field>
        </div>
        <Button type="submit" variant="secondary" disabled={running || !isLabel(trimmed)}>{t("legal.editor.createDraft")}</Button>
      </form>
      {failure === null ? null : <ErrorMessage error={failure} />}
    </Section>
  );
}

/**
 * The published versions, newest first, with the way to make an earlier one current again.
 *
 * @param props - the document and its published versions
 * @returns the section
 */
function Versions({ document, versions }: { document: AdminDocument; versions: readonly AdminVersion[] }): ReactElement {
  const { t, i18n } = useTranslation();
  const [failure, setFailure] = useState<unknown>(null);
  const { guard, dialog } = useConfirmIdentity();
  // Nobody was asked before the first version, so "asked again" would be wrong there.
  const first = versions.reduce((oldest, version) => ((version.publishedAt ?? "") < (oldest.publishedAt ?? "") ? version : oldest));
  return (
    <Section title={t("legal.editor.versions")} count={versions.length}>
      <PlainList>
        {versions.map((version) => (
          <li key={version.label} className="flex flex-wrap items-center gap-3 py-2.5">
            <span className="flex min-w-0 flex-1 flex-col gap-0.5">
              <span className="flex items-center gap-2 text-ui font-medium">
                <span className="font-mono">{version.label}</span>
                {version.current ? <span className="text-caption font-medium text-accent-text">{t("legal.editor.current")}</span> : null}
              </span>
              <span className="text-ui text-text-secondary">
                {t("legal.editor.publishedOn", { date: version.publishedAt ? legalDate(version.publishedAt, i18n.language) : "" })}
                {version.effectiveAt ? ` · ${t("legal.editor.effectiveOn", { date: legalDate(version.effectiveAt, i18n.language) })}` : ""}
                {document.needsAgreement && version !== first ? ` · ${version.reagree ? t("legal.editor.askedAgain") : t("legal.editor.notAskedAgain")}` : ""}
              </span>
            </span>
            {version.current ? null : (
              <Button variant="ghost" size="sm" onClick={() => {
                setFailure(null);
                guard(() => makeVersionCurrent(document.slug, version.label)).then(() => {
                  invalidate(legalKeys.admin);
                  invalidate(legalKeys.root);
                }, (error: unknown) => setFailure(shownFailure(error)));
              }}>
                {t("legal.editor.makeCurrent")}
              </Button>
            )}
          </li>
        ))}
      </PlainList>
      {failure === null ? null : <ErrorMessage error={failure} />}
      {dialog}
    </Section>
  );
}

/**
 * Who agreed to the current version and who not yet, with a CSV file for the operator's records.
 *
 * @param props - the document and its current version
 * @returns the section
 */
function WhoAgreed({ document, version }: { document: AdminDocument; version: AdminVersion }): ReactElement {
  const { t, i18n } = useTranslation();
  const agreements = useResource(legalKeys.documentAgreements(document.slug, version.label), () => getDocumentAgreements(document.slug, version.label));
  const [onlyOpen, setOnlyOpen] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const id = useId();
  const exportCsv = (): void => {
    setFailure(null);
    getDocumentAgreementsCsv(document.slug, version.label).then((csv) => {
      const url = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
      const anchor = globalThis.document.createElement("a");
      anchor.href = url;
      anchor.download = `agreements-${document.slug}-${version.label}.csv`;
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 0);
    }, setFailure);
  };
  return (
    <Section title={t("legal.agreements.title", { label: version.label })}>
      {agreements.status === "loading" ? <Loading /> : agreements.status === "error" ? <ErrorMessage error={agreements.error} /> : (
        <div className="flex flex-col gap-3">
          <p className="text-reading text-pretty">
            {t("legal.agreements.summary", { agreed: agreements.data.agreed.length, total: agreements.data.agreed.length + agreements.data.pending.length })}
          </p>
          <div className="flex flex-wrap items-center gap-4">
            <TickRow id={`${id}-open`} label={t("legal.agreements.onlyOpen")} checked={onlyOpen} onChange={setOnlyOpen} />
            <span className="flex-1" />
            <Button variant="secondary" size="sm" onClick={exportCsv}>
              <Download aria-hidden className="size-4" />
              {t("legal.agreements.csv")}
            </Button>
          </div>
          {agreements.data.agreed.length + agreements.data.pending.length === 0 ? <Empty title={t("legal.agreements.nobody")} /> : (
            <PlainList>
              {agreements.data.pending.map((person) => (
                <li key={person.username} className="flex items-center gap-3 py-2">
                  <CircleDashed aria-hidden className="size-4 shrink-0 text-state-missing" />
                  <span className="min-w-0 flex-1 truncate text-ui">{person.displayName} <span className="text-text-secondary">{person.username}</span></span>
                  <span className="text-ui text-state-missing-text">{t("legal.agreements.notYet")}</span>
                </li>
              ))}
              {onlyOpen ? null : agreements.data.agreed.map((person) => (
                <li key={person.username} className="flex items-center gap-3 py-2">
                  <Check aria-hidden className="size-4 shrink-0 text-state-done" />
                  <span className="min-w-0 flex-1 truncate text-ui">{person.displayName} <span className="text-text-secondary">{person.username}</span></span>
                  <span className="text-ui text-text-secondary">
                    {t("legal.agreements.agreedOn", { label: person.label, date: legalDate(person.acceptedAt, i18n.language) })}
                  </span>
                </li>
              ))}
            </PlainList>
          )}
          {failure === null ? null : <ErrorMessage error={failure} />}
        </div>
      )}
    </Section>
  );
}
