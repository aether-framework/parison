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
 * Server → Templates: the folder templates people creating a project can start from, those administrators upload
 * and those modules ship.
 *
 * @packageDocumentation
 */

import { absoluteTime, Button, ConfirmDialog, ErrorMessage, Loading, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { CircleSlash, FolderTree, RefreshCw, Upload } from "lucide-react";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import {
  deleteTemplate,
  getManagedTemplates,
  replaceTemplate,
  SCHEMA_PATH,
  setTemplateEnabled,
  templateKeys,
  uploadTemplate,
  type ManagedTemplate,
  type TemplateProblem,
  type TemplateUpload,
} from "@/api/folderTemplates";
import { pickLocalized } from "@/api/types";
import { CopyField } from "@/components/CopyField";
import { TemplateProblems, TemplateTree, useTemplateFile, type ReadFile } from "@/components/templates";
import { invalidate, useResource } from "@/data/resource";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";

/**
 * A file that was refused, kept so the administrator can fix it and read it again.
 */
interface Refusal {
  /** The file's name. */
  readonly file: string | null;
  /** Its problems. */
  readonly problems: readonly TemplateProblem[];
  /** The uploaded template it was to replace, or `null` for a new one. */
  readonly replacing: ManagedTemplate | null;
}

/**
 * The Server → Templates page at `/server/templates`, for administrators.
 *
 * @remarks
 * It answers "what can a new project start with, and is each one right?": the templates administrators uploaded,
 * then those modules ship, each with whether it is offered and, when it cannot be used, its problems with line and
 * column. Uploading reads a YAML file; a refused file stays on the page with its problems, and "Read again" reads the
 * same file once it is fixed, so the administrator never picks it out of a folder twice. The line that makes editors
 * check a template while it is written closes the page.
 *
 * @returns the page
 */
export function ServerTemplatesScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const view = useResource(templateKeys.managed, getManagedTemplates);
  const file = useTemplateFile();
  const [refusal, setRefusal] = useState<Refusal | null>(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  const send = (read: ReadFile | null, replacing: ManagedTemplate | null): void => {
    if (read === null) {
      return;
    }
    const text = read.text;
    setBusy(true);
    setFailure(null);
    const sent: Promise<TemplateUpload> = replacing === null ? uploadTemplate(text) : replaceTemplate(replacing.id, text, replacing.version ?? 0);
    sent.then(
      (answer) => {
        if (answer.template === null) {
          setRefusal({ file: read.name, problems: answer.problems, replacing });
          return;
        }
        setRefusal(null);
        file.clear();
        invalidate(templateKeys.managed);
        invalidate(templateKeys.offered);
        toastStore.show({
          kind: "success",
          message: t(replacing === null ? "templates.uploaded" : "templates.replaced", { name: templateName(answer.template, i18n.language) }),
        });
      },
      (reason: unknown) => setFailure(reason),
    ).finally(() => setBusy(false));
  };

  const upload = (replacing: ManagedTemplate | null): void => {
    void file.choose().then((read) => send(read, replacing));
  };

  return (
    <PlacePage
      icon={FolderTree}
      title={t("templates.title")}
      purpose={t("templates.purpose")}
      action={
        <Button type="button" onClick={() => upload(null)} disabled={busy} aria-busy={busy ? true : undefined}>
          <Upload aria-hidden />
          {t("templates.upload")}
        </Button>
      }
    >
      {file.input}
      {refusal === null ? null : (
        <div className="flex flex-col gap-3">
          <TemplateProblems problems={refusal.problems} file={refusal.file} live />
          <div className="flex flex-wrap items-center gap-2">
            <Button type="button" variant="secondary" size="sm" disabled={busy} aria-busy={busy ? true : undefined} onClick={() => void file.readAgain().then((read) => send(read, refusal.replacing))}>
              <RefreshCw aria-hidden />
              {t("templates.readAgain")}
            </Button>
            <Button type="button" variant="tertiary" size="sm" disabled={busy} onClick={() => upload(refusal.replacing)}>
              {t("templates.otherFile")}
            </Button>
            <Button type="button" variant="tertiary" size="sm" disabled={busy} onClick={() => { setRefusal(null); file.clear(); }}>
              {t("templates.dismiss")}
            </Button>
          </div>
        </div>
      )}
      {failure === null ? null : <ErrorMessage error={failure} />}
      {view.status === "error" && view.data === undefined ? (
        <ErrorMessage error={view.error} onRetry={() => invalidate(templateKeys.managed)} />
      ) : view.data === undefined ? (
        <Loading />
      ) : (
        <TemplatesView templates={view.data} onReplace={upload} busy={busy} />
      )}
      <Section title={t("templates.writing")} hint={t("templates.writingHint")}>
        <CopyField
          label={t("templates.schemaLine")}
          text={`# yaml-language-server: $schema=${window.location.origin}${SCHEMA_PATH}`}
          copyLabel={t("templates.copy")}
          copiedLabel={t("templates.copied")}
        />
        <p className="max-w-prose text-ui text-pretty text-text-secondary">
          {t("templates.writingMore")}{" "}
          <a href={SCHEMA_PATH} target="_blank" rel="noreferrer" className="font-medium text-foreground underline underline-offset-2 hover:text-primary">
            {t("templates.schemaLink")}
          </a>
        </p>
      </Section>
    </PlacePage>
  );
}

/**
 * Names a managed template in the reader's language.
 *
 * @param template - the template
 * @param language - the interface language
 * @returns its name, or its file name in the module when it cannot be read
 */
function templateName(template: ManagedTemplate, language: string): string {
  return template.template === null ? (template.file ?? template.id) : pickLocalized(template.template.name, language);
}

/**
 * The uploaded and the shipped templates, once read.
 *
 * @param props - the templates, how to replace an uploaded one, and whether an upload is running
 * @returns the sections
 */
function TemplatesView({
  templates,
  onReplace,
  busy,
}: {
  readonly templates: readonly ManagedTemplate[];
  readonly onReplace: (template: ManagedTemplate) => void;
  readonly busy: boolean;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const [question, setQuestion] = useState<{ request: ConfirmDialogRequest; template: ManagedTemplate } | null>(null);
  const uploaded = templates.filter((template) => template.origin === "SERVER");
  const shipped = templates.filter((template) => template.origin === "MODULE");
  return (
    <>
      <Section title={t("templates.uploadedTitle")} count={uploaded.length === 0 ? undefined : uploaded.length}>
        {uploaded.length === 0 ? (
          <Empty title={t("templates.noneUploaded")} hint={t("templates.noneUploadedHint")} />
        ) : (
          <PlainList>
            {uploaded.map((template) => (
              <TemplateRow
                key={template.id}
                template={template}
                busy={busy}
                onReplace={() => onReplace(template)}
                onDelete={() =>
                  setQuestion({
                    template,
                    request: {
                      title: t("templates.deleteTitle", { name: templateName(template, i18n.language) }),
                      consequence: t("templates.deleteText"),
                      confirmLabel: t("templates.delete"),
                      destructive: true,
                    },
                  })
                }
              />
            ))}
          </PlainList>
        )}
      </Section>
      {shipped.length === 0 ? null : (
        <Section title={t("templates.shippedTitle")} count={shipped.length} hint={t("templates.shippedHint")}>
          <PlainList>
            {shipped.map((template) => <TemplateRow key={template.id} template={template} busy={busy} />)}
          </PlainList>
        </Section>
      )}
      <ConfirmDialog
        request={question?.request ?? null}
        onResolve={(confirmed) => {
          const asked = question;
          setQuestion(null);
          if (confirmed && asked !== null) {
            deleteTemplate(asked.template.id).then(
              () => {
                invalidate(templateKeys.managed);
                invalidate(templateKeys.offered);
                toastStore.show({ kind: "info", message: t("templates.deleted", { name: templateName(asked.template, i18n.language) }) });
              },
              (reason: unknown) => toastStore.show({ kind: "error", message: reason instanceof Error ? reason.message : String(reason) }),
            );
          }
        }}
      />
    </>
  );
}

/**
 * One template: its name, what it suits and its first folders; where it comes from; whether it is offered, with the
 * switch; and its problems when it cannot be used.
 *
 * @param props - the template, whether an upload is running, and for an uploaded one how to replace and delete it
 * @returns the row
 */
function TemplateRow({
  template,
  busy,
  onReplace,
  onDelete,
}: {
  readonly template: ManagedTemplate;
  readonly busy: boolean;
  readonly onReplace?: () => void;
  readonly onDelete?: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const [switching, setSwitching] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const usable = template.template !== null;
  const name = templateName(template, language);
  const source = template.module === null ? null : pickLocalized(template.module.name, language);

  const toggle = (): void => {
    setSwitching(true);
    setFailure(null);
    setTemplateEnabled(template.id, !template.enabled, template.version).then(
      () => {
        invalidate(templateKeys.managed);
        invalidate(templateKeys.offered);
      },
      (reason: unknown) => setFailure(reason),
    ).finally(() => setSwitching(false));
  };

  return (
    <li className="flex flex-col gap-2.5 py-3 text-ui">
      <div className="flex flex-wrap items-start gap-x-4 gap-y-2">
        <div className="flex min-w-0 flex-1 basis-72 flex-col gap-1">
          <span className="font-medium text-pretty">{name}</span>
          {template.template?.description === null || template.template?.description === undefined ? null : (
            <span className="max-w-prose text-pretty text-text-secondary">{pickLocalized(template.template.description, language)}</span>
          )}
          <span className="text-caption text-muted-foreground">
            {source !== null ? t("templates.fromModule", { module: source }) : null}
            {source === null && template.updatedAt !== null
              ? template.updatedBy === null
                ? t("templates.changedAt", { time: absoluteTime(template.updatedAt, language) })
                : t("templates.changedBy", { name: template.updatedBy, time: absoluteTime(template.updatedAt, language) })
              : null}
            {usable ? <> · {t("templates.folderCount", { count: template.template?.folderCount ?? 0 })}</> : null}
          </span>
        </div>
        <div className="flex shrink-0 flex-wrap items-center gap-1.5">
          {usable ? (
            template.enabled ? (
              <span className="me-1 text-caption font-medium text-text-secondary">{t("templates.offered")}</span>
            ) : (
              <span className="me-1 inline-flex items-center gap-1.5 text-caption font-medium text-muted-foreground">
                <CircleSlash aria-hidden className="size-3.5" />
                {t("templates.notOffered")}
              </span>
            )
          ) : null}
          {usable ? (
            <Button type="button" variant="tertiary" size="sm" disabled={switching} aria-busy={switching ? true : undefined} onClick={toggle} aria-label={t(template.enabled ? "templates.turnOffNamed" : "templates.turnOnNamed", { name })}>
              {t(template.enabled ? "templates.turnOff" : "templates.turnOn")}
            </Button>
          ) : null}
          {onReplace === undefined ? null : (
            <Button type="button" variant="tertiary" size="sm" disabled={busy} onClick={onReplace} aria-label={t("templates.replaceNamed", { name })}>
              {t("templates.replace")}
            </Button>
          )}
          {onDelete === undefined ? null : (
            <Button type="button" variant="tertiary" size="sm" onClick={onDelete} aria-label={t("templates.deleteNamed", { name })}>
              {t("templates.delete")}
            </Button>
          )}
        </div>
      </div>
      {template.template === null ? null : (
        <div className="max-w-sm">
          <TemplateTree folders={template.template.folders} language={language} limit={4} />
        </div>
      )}
      {template.problems.length === 0 ? null : <TemplateProblems problems={template.problems} file={template.file === null ? null : `${template.file}.yaml`} />}
      {failure === null ? null : <ErrorMessage error={failure} />}
    </li>
  );
}
