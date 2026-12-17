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
 * The administration of the server's legal documents: the documents with how many people agreed, a way to add one,
 * and the settings of the legal area.
 *
 * @packageDocumentation
 */

import { useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";
import { ChevronRight, Plus, Scale } from "lucide-react";
import { Button, Dialog, ErrorMessage, Input, Loading, Select } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";

import {
  changeLegalSettings,
  createDraft,
  createLegalDocument,
  getAdminDocuments,
  getDocumentAgreements,
  getLegalSettings,
  getTemplates,
  LEGAL_DOCUMENT_KINDS,
  legalKeys,
  type AdminDocument,
  type LegalDocumentKind,
  type LegalSettings,
  type LegalSettingsChange,
} from "@/api/legal";
import { invalidate, setResource, useResource } from "@/data/resource";
import { LANGUAGES } from "@/i18n/i18n";
import { kindKey } from "@/legal/parts";
import { Field, TickRow } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";
import { useKeptForm } from "@/routes/server/signIn/keptForm";
import { SaveRow, UnsavedChanges, useUnsaved } from "@/routes/server/signIn/unsaved";

/**
 * The title of a document for the administrator: its current version's, else its newest version's, in the interface
 * language where there is one; the words for its kind while it has no text.
 *
 * @param document - the document
 * @param language - the interface language
 * @param t - the translation function
 * @returns the title
 */
export function documentTitle(document: AdminDocument, language: string, t: (key: string) => string): string {
  const version = document.versions.find((one) => one.current) ?? document.versions[0];
  const texts = version?.texts ?? [];
  const text = texts.find((one) => one.language === language) ?? texts.find((one) => one.language === "en") ?? texts[0];
  return text?.title || t(kindKey(document.kind));
}

/**
 * A slug for a new document of a kind that no document uses yet: the kind's name, numbered when taken.
 *
 * @param kind - the kind
 * @param taken - the slugs in use
 * @returns the slug
 */
export function slugFor(kind: LegalDocumentKind, taken: readonly string[]): string {
  const base = kind === "PRIVACY" ? "privacy" : kind === "TERMS" ? "terms" : kind === "IMPRINT" ? "imprint" : kind === "AGENTS" ? "agents" : "document";
  if (!taken.includes(base)) return base;
  let number = 2;
  while (taken.includes(`${base}-${number}`)) number++;
  return `${base}-${number}`;
}

/**
 * A label for a first version: the year and month, such as `2026-12`.
 *
 * @param now - the moment
 * @returns the label
 */
export function monthLabel(now: Date): string {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

/**
 * The legal documents of the server, for its administrators. Leaving it with unsaved settings asks first.
 *
 * @returns the page
 */
export function LegalAdminScreen(): ReactElement {
  return <UnsavedChanges><LegalAdminPage /></UnsavedChanges>;
}

/**
 * The content of the page.
 *
 * @returns the page
 */
function LegalAdminPage(): ReactElement {
  const { t, i18n } = useTranslation();
  const documents = useResource(legalKeys.adminDocuments, getAdminDocuments);
  const settings = useResource(legalKeys.settings, getLegalSettings);
  const [adding, setAdding] = useState(false);
  return (
    <PlacePage
      icon={Scale}
      title={t("legal.admin.title")}
      purpose={t("legal.admin.purpose")}
      action={documents.data !== undefined ? (
        <Button variant="secondary" onClick={() => setAdding(true)}>
          <Plus aria-hidden className="size-4" />
          {t("legal.admin.add")}
        </Button>
      ) : undefined}
    >
      <Section title={t("legal.admin.documents")}>
        {documents.status === "loading" ? <Loading /> : null}
        {documents.status === "error" ? <ErrorMessage error={documents.error} onRetry={() => invalidate(legalKeys.adminDocuments)} /> : null}
        {documents.data === undefined ? null : documents.data.length === 0 ? (
          <Empty title={t("legal.admin.none")} hint={t("legal.admin.noneHint")} />
        ) : (
          <PlainList>
            {documents.data.map((document) => <DocumentRow key={document.slug} document={document} title={documentTitle(document, i18n.language, t)} />)}
          </PlainList>
        )}
      </Section>
      <Section title={t("legal.admin.settings.title")}>
        {settings.status === "loading" ? <Loading /> : null}
        {settings.status === "error" ? <ErrorMessage error={settings.error} onRetry={() => invalidate(legalKeys.settings)} /> : null}
        {settings.data === undefined ? null : <SettingsForm settings={settings.data} />}
      </Section>
      {adding && documents.data !== undefined ? <AddDocumentDialog taken={documents.data.map((document) => document.slug)} onClose={() => setAdding(false)} /> : null}
    </PlacePage>
  );
}

/**
 * One document: where it stands, as a sentence, and the way to its editor.
 *
 * @param props - the document and its title
 * @returns the row
 */
function DocumentRow({ document, title }: { document: AdminDocument; title: string }): ReactElement {
  const { t } = useTranslation();
  const label = document.currentLabel ?? null;
  const counted = document.needsAgreement && label !== null;
  const agreements = useResource(counted ? legalKeys.documentAgreements(document.slug, label) : null, () => getDocumentAgreements(document.slug, label ?? ""));
  const draft = document.versions.some((version) => version.state === "DRAFT");
  let detail: string;
  if (label === null) {
    detail = t("legal.admin.row.draftOnly");
  } else if (!document.needsAgreement) {
    detail = t("legal.admin.row.published", { label });
  } else if (agreements.status === "ready") {
    const agreed = agreements.data.agreed.length;
    const total = agreed + agreements.data.pending.length;
    detail = agreements.data.pending.length === 0
      ? t("legal.admin.row.allAgreed", { label, count: total })
      : t("legal.admin.row.agreed", { label, agreed, total, open: agreements.data.pending.length });
  } else {
    detail = t("legal.admin.row.published", { label });
  }
  return (
    <li>
      <Link to={`/server/legal/${encodeURIComponent(document.slug)}`} className="group flex items-center gap-3 rounded-[6px] px-1 py-2.5 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring">
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className="text-ui font-medium text-pretty">{title}</span>
          <span className="text-ui text-pretty text-text-secondary">
            {detail}
            {label !== null && draft ? ` · ${t("legal.admin.row.draftToo")}` : ""}
          </span>
        </span>
        <ChevronRight aria-hidden className="size-4 shrink-0 text-muted-foreground group-hover:text-foreground" />
      </Link>
    </li>
  );
}

/**
 * The dialog that adds a document: its kind, whether people agree to it, and what its first draft starts from.
 *
 * @param props - the slugs in use and how to close
 * @returns the dialog
 */
function AddDocumentDialog({ taken, onClose }: { taken: readonly string[]; onClose: () => void }): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const id = useId();
  const templates = useResource(legalKeys.templates, getTemplates);
  const [kind, setKind] = useState<LegalDocumentKind>("PRIVACY");
  const [needsAgreement, setNeedsAgreement] = useState(false);
  const [publicReading, setPublicReading] = useState(true);
  const [start, setStart] = useState("blank");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const fitting = templates.status === "ready" ? templates.data.filter((template) => template.kind === kind) : [];
  const startOptions = [
    { value: "blank", label: t("legal.admin.addDialog.blank") },
    ...fitting.map((template) => ({ value: template.id, label: t("legal.admin.addDialog.template", { title: template.title }) })),
  ];
  const chosen = startOptions.some((option) => option.value === start) ? start : "blank";
  const submit = (): void => {
    if (running) return;
    setRunning(true);
    setFailure(null);
    const slug = slugFor(kind, taken);
    void (async () => {
      try {
        await createLegalDocument({ slug, kind, needsAgreement, publicReading });
        await createDraft(slug, chosen === "blank" ? { label: monthLabel(new Date()) } : { label: monthLabel(new Date()), template: chosen });
        invalidate(legalKeys.admin);
        onClose();
        void navigate(`/server/legal/${encodeURIComponent(slug)}`);
      } catch (error) {
        setFailure(error);
        invalidate(legalKeys.adminDocuments);
      } finally {
        setRunning(false);
      }
    })();
  };
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? undefined : onClose())}
      title={t("legal.admin.addDialog.title")}
      description={t("legal.admin.addDialog.description")}
      onSubmit={submit}
      footer={(
        <>
          <Button type="button" variant="ghost" onClick={onClose}>{t("common.cancel")}</Button>
          <Button type="submit" variant="primary" disabled={running}>{t("legal.admin.addDialog.create")}</Button>
        </>
      )}
    >
      <div className="flex flex-col gap-5">
        <Field id={`${id}-kind`} label={t("legal.admin.addDialog.kind")}>
          <Select id={`${id}-kind`} value={kind} onValueChange={(value) => setKind(value as LegalDocumentKind)}
            options={LEGAL_DOCUMENT_KINDS.map((one) => ({ value: one, label: t(kindKey(one)) }))} />
        </Field>
        <Field id={`${id}-start`} label={t("legal.admin.addDialog.start")} hint={fitting.length > 0 ? t("legal.admin.addDialog.templateHint") : undefined}>
          <Select id={`${id}-start`} value={chosen} onValueChange={setStart} options={startOptions} />
        </Field>
        <TickRow id={`${id}-agree`} label={t("legal.admin.needsAgreement")} hint={t("legal.admin.needsAgreementHint")} checked={needsAgreement} onChange={setNeedsAgreement} />
        <TickRow id={`${id}-public`} label={t("legal.admin.publicReading")} hint={t("legal.admin.publicReadingHint")} checked={publicReading} onChange={setPublicReading} />
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}

/**
 * The settings of the legal area. A field nobody touched follows the stored value; what is typed stays until it is
 * saved or given up, also over a failed load and an expired session.
 *
 * @param props - the settings as stored
 * @returns the form
 */
function SettingsForm({ settings }: { settings: LegalSettings }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const { values, dirty, set, settle, discard } = useKeptForm("legal-settings", formOf(settings));
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const { guard, dialog } = useConfirmIdentity();
  const change: LegalSettingsChange = {};
  if (values.gateTokens !== settings.gateTokens) change.gateTokens = values.gateTokens;
  if (values.contact.trim() !== (settings.securityContact ?? "")) change.securityContact = values.contact.trim();
  if (values.fallback !== settings.fallbackLanguage) change.fallbackLanguage = values.fallback;
  useUnsaved(t("legal.admin.settings.title"), dirty, discard);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    setRunning(true);
    setFailure(null);
    guard(() => changeLegalSettings(change)).then((stored) => {
      setResource(legalKeys.settings, stored);
      settle(values);
      invalidate(legalKeys.settings);
      invalidate(legalKeys.root);
      toastStore.show({ kind: "success", message: t("legal.admin.settings.saved") });
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  const languages = LANGUAGES.some((language) => language.code === values.fallback)
    ? LANGUAGES
    : [...LANGUAGES, { code: values.fallback, name: values.fallback, reviewed: true }];
  return (
    <>
      <form className="flex flex-col gap-6" onSubmit={save} noValidate>
        <Field id={`${id}-contact`} label={t("legal.admin.settings.contact")} hint={t("legal.admin.settings.contactHint")}>
          <Input id={`${id}-contact`} className="h-9 max-w-[28rem] text-ui" value={values.contact} placeholder="security@studio.example"
            aria-describedby={`${id}-contact-hint`} onChange={(event) => set({ contact: event.target.value })} />
        </Field>
        <Field id={`${id}-fallback`} label={t("legal.admin.settings.fallback")} hint={t("legal.admin.settings.fallbackHint")}>
          <Select id={`${id}-fallback`} className="max-w-[28rem]" aria-describedby={`${id}-fallback-hint`} value={values.fallback} onValueChange={(fallback) => set({ fallback })}
            options={languages.map((language) => ({ value: language.code, label: language.name }))} />
        </Field>
        <TickRow id={`${id}-tokens`} label={t("legal.admin.settings.tokens")} hint={t("legal.admin.settings.tokensHint")} checked={values.gateTokens}
          onChange={(gateTokens) => set({ gateTokens })} />
        <SaveRow label={t("legal.admin.settings.save")} running={running} busy={running} dirty={dirty}
          failure={failure === null ? null : <ErrorMessage error={failure} />} />
      </form>
      {dialog}
    </>
  );
}

/**
 * The stored settings as the fields of the form hold them.
 *
 * @param settings - the settings
 * @returns the fields
 */
function formOf(settings: LegalSettings): { contact: string; fallback: string; gateTokens: boolean } {
  return { contact: settings.securityContact ?? "", fallback: settings.fallbackLanguage, gateTokens: settings.gateTokens };
}
