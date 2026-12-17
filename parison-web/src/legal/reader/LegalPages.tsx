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
 * The pages of the operator's documents and of the installed modules' licenses.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useParams } from "react-router";
import { ErrorMessage, languageName, Loading } from "@parison/ui";

import { getLegalDocument, getModuleLegal, getModuleLegalText, legalKeys, type ModuleLegalInfo } from "@/api/legal";
import { useResource } from "@/data/resource";
import { LegalMarkdown } from "@/legal/markdown";
import { VersionFacts } from "@/legal/parts";
import { LEGAL_LINK, LegalPage, Paragraphs } from "@/legal/reader/LegalHome";
import { LongText } from "@/legal/reader/OpenSource";
import { PlainList } from "@/routes/project/places/parts";

/**
 * The page of one of the operator's documents, in the reader's language where it has one.
 *
 * @returns the page
 */
export function LegalDocumentPage(): ReactElement {
  const { t, i18n } = useTranslation();
  const slug = useParams().slug ?? "";
  const document = useResource(legalKeys.document(slug, i18n.language), () => getLegalDocument(slug, i18n.language));
  if (document.status === "loading") return <Loading pane />;
  if (document.status === "error") {
    return (
      <LegalPage title={t("legal.documentPage.missing")}>
        <ErrorMessage error={document.error} />
      </LegalPage>
    );
  }
  const text = document.data;
  const otherLanguage = !text.language.startsWith(i18n.language.split("-")[0] ?? i18n.language);
  return (
    <LegalPage
      title={text.title}
      lang={text.language}
      purpose={text.summary ?? undefined}
      facts={<VersionFacts label={text.label} effectiveAt={text.effectiveAt} publishedAt={text.publishedAt} />}
    >
      {otherLanguage ? (
        <p className="text-ui text-pretty text-text-secondary">{t("legal.documentPage.otherLanguage", { language: languageName(text.language, i18n.language) })}</p>
      ) : null}
      <LegalMarkdown source={text.body} lang={text.language} />
    </LegalPage>
  );
}

/**
 * The licenses and notices the installed modules declare, by module name.
 *
 * @returns the page
 */
export function ModulesLegalPage(): ReactElement {
  const { t, i18n } = useTranslation();
  const collator = new Intl.Collator(i18n.language, { sensitivity: "base", numeric: true });
  const modules = useResource(legalKeys.modules, getModuleLegal);
  return (
    <LegalPage title={t("legal.modules.title")} purpose={t("legal.modules.purpose")}>
      {modules.status === "loading" ? <Loading /> : modules.status === "error" ? <ErrorMessage error={modules.error} /> : modules.data.length === 0 ? (
        <p className="text-reading">{t("legal.modules.none")}</p>
      ) : (
        <PlainList>
          {[...modules.data].sort((a, b) => collator.compare(a.name, b.name)).map((module) => <ModuleRow key={module.id} module={module} />)}
        </PlainList>
      )}
    </LegalPage>
  );
}

/**
 * The page of one license text a module ships: its own or that of a library it brings along.
 *
 * @returns the page
 */
export function ModuleLicensePage(): ReactElement {
  const { t } = useTranslation();
  const { module = "", key = "" } = useParams();
  const license = useResource(legalKeys.moduleText(module, key), () => getModuleLegalText(module, key));
  if (license.status !== "ready") {
    return <LegalPage title={t("legal.licensePage.title")}>{license.status === "loading" ? <Loading /> : <ErrorMessage error={license.error} />}</LegalPage>;
  }
  const { license: name, module: shippedBy } = license.data;
  return (
    <LegalPage
      title={license.data.name}
      purpose={name ? t("legal.modules.shipped", { license: name, module: shippedBy }) : t("legal.modules.shippedUnnamed", { module: shippedBy })}
      facts={<span className="figures font-mono text-caption text-text-secondary">{license.data.version}</span>}
    >
      <LongText text={license.data.text} />
    </LegalPage>
  );
}

/**
 * A link to one license text a module ships, named after what it is the license of.
 *
 * @param props - the module's id, the text's key, and the name of the module or library
 * @returns the link, or nothing when the module ships no such text
 */
function TextLink({ module, textKey, name }: { module: string; textKey: string | null | undefined; name: string }): ReactElement | null {
  const { t } = useTranslation();
  if (!textKey) return null;
  return (
    <Link to={`/legal/modules/${encodeURIComponent(module)}/${encodeURIComponent(textKey)}`} aria-label={t("legal.modules.textOf", { name })} className={LEGAL_LINK}>
      {t("legal.modules.text")}
    </Link>
  );
}

/**
 * One module's license and notices.
 *
 * @param props - the module
 * @returns the row
 */
function ModuleRow({ module }: { module: ModuleLegalInfo }): ReactElement {
  const { t, i18n } = useTranslation();
  const base = i18n.language.split("-")[0] ?? i18n.language;
  const notice = module.noticeTranslations?.[i18n.language] ?? module.noticeTranslations?.[base] ?? module.notice ?? null;
  return (
    <li className="flex flex-col gap-1.5 py-3">
      <div className="flex flex-wrap items-baseline gap-x-2">
        <h2 className="text-heading">{module.name}</h2>
        <span className="figures font-mono text-caption text-text-secondary">{module.version}</span>
      </div>
      {!module.declared ? (
        <p className="text-ui text-pretty text-text-secondary">{t("legal.modules.notDeclared")}</p>
      ) : (
        <>
          <p className="text-ui text-pretty">
            {[module.license ? t("legal.modules.license", { license: module.license }) : null, module.copyright].filter(Boolean).join(" · ")}
          </p>
          {module.textKey ? <p><TextLink module={module.id} textKey={module.textKey} name={module.name} /></p> : null}
          {notice ? <Paragraphs text={notice} /> : null}
          {module.thirdParty.length > 0 ? (
            <div className="flex flex-col gap-1">
              <p className="text-ui font-medium">{t("legal.modules.ships")}</p>
              <ul className="flex flex-col gap-0.5 text-ui text-text-secondary">
                {module.thirdParty.map((library) => (
                  <li key={`${library.name}@${library.version ?? ""}`} className="flex flex-wrap gap-x-3">
                    <span>
                      {library.name}
                      {library.version ? <span className="font-mono"> {library.version}</span> : null}
                      {library.license ? ` · ${library.license}` : null}
                    </span>
                    <TextLink module={module.id} textKey={library.textKey} name={library.name} />
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
          {module.trademarks.map((mark) => <p key={mark} className="text-ui text-pretty text-text-secondary">{mark}</p>)}
        </>
      )}
    </li>
  );
}
