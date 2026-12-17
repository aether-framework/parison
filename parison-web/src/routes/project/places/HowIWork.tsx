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
 * "How I work here": where a person says what they do in a project, which language they work in, and how they like
 * the modules of the project to behave for them.
 *
 * @packageDocumentation
 */

import {
  useProjectLanguages,
  usePreference,
  useWorkingLanguage,
  type ModuleUiDefinition,
  type PreferenceRef,
} from "@parison/module-sdk";
import { Button, buttonVariants, Checkbox, ErrorMessage, languageName, Loading, Select, type SelectOption } from "@parison/ui";
import { UserRound } from "lucide-react";
import { Component, useId, useMemo, useState, type ErrorInfo, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getDocuments, getModules, keys } from "@/api/parison";
import { getProfile, profileKeys, updateProfile, type ProjectProfile } from "@/api/profile";
import { pickLocalized, readsOnly, type ActivityInfo, type DocumentSummary, type ModuleInfo, type Project } from "@/api/types";
import { setResource, useResource } from "@/data/resource";
import { documentLabel, useDocumentTitles, useRepeatedNames } from "@/editor/explorer/DocumentName";
import { moduleLooks } from "@/lib/modules";
import { LiveText } from "@/modules/bridge/parts";
import { useModuleDefinitions } from "@/modules/runtime/definitions";
import { onboardingPath } from "@/onboarding/ProjectOnboarding";
import { moduleText } from "@/routes/project/places/ModulePlace";
import { Empty, ModuleTile, moduleName, PlacePage, PlainList, Section, useProject } from "@/routes/project/places/parts";

/** The value of the language select that stands for no language. */
const NO_LANGUAGE = "-";

/**
 * Returns the cache key of the person's profile in a project.
 *
 * @param projectId - the project
 * @returns the key
 */
export function profileKey(projectId: string): string {
  return profileKeys.profile(projectId);
}

/**
 * One labeled preference of a module, as the page shows it.
 */
export interface ShownPreference {
  /** The module, which is the preference's namespace. */
  readonly module: string;
  /** The declared preference. */
  readonly ref: PreferenceRef<unknown>;
  /** The module's UI definition, whose strings name the preference. */
  readonly definition: ModuleUiDefinition;
}

/**
 * Reads a key from a module's own catalogs: the interface language, then its base language, then English.
 *
 * @remarks
 * The catalogs are data in the module's definition, so the page shows a module's words in the same render as its
 * declarations, without waiting for the host to register them.
 *
 * @param definition - the module's UI definition
 * @param key - the key, levels joined with dots, or `undefined`
 * @param language - the interface language
 * @returns the text, or `null` when no catalog has it
 */
export function catalogText(definition: ModuleUiDefinition, key: string | undefined, language: string): string | null {
  const catalogs = definition.messages?.catalogs as Readonly<Record<string, unknown>> | undefined;
  if (catalogs === undefined || typeof key !== "string" || key.length === 0) {
    return null;
  }
  for (const tag of [language, language.split("-")[0] ?? language, "en"]) {
    let node: unknown = catalogs[tag];
    for (const part of key.split(".")) {
      node = typeof node === "object" && node !== null ? (node as Readonly<Record<string, unknown>>)[part] : undefined;
    }
    if (typeof node === "string") {
      return node;
    }
  }
  return null;
}

/**
 * Lists the preferences a module's UI declares that the page shows: those with a label and a control other than
 * `none`, in declaration order.
 *
 * @param module - the module id
 * @param definition - the module's UI definition
 * @returns the preferences to show
 */
export function shownPreferences(module: string, definition: ModuleUiDefinition | null | undefined): readonly ShownPreference[] {
  if (definition === undefined || definition === null) {
    return [];
  }
  const declared = definition.preferences;
  if (declared === undefined || declared === null) {
    return [];
  }
  return Object.values(declared)
    .filter((ref) => ref.namespace === module && typeof ref.definition.label === "string" && ref.definition.label.length > 0)
    .filter((ref) => ref.definition.control !== undefined && ref.definition.control !== "none")
    .map((ref) => ({ module, ref, definition }));
}

/**
 * "How I work here": the person's activities, their language and every labeled preference of the project's modules.
 *
 * @remarks
 * The page is drawn from what modules declare, without module code: their activities from the module list, their
 * preferences from their UI definitions, with the controls the declarations name. Each change takes effect at once:
 * activities are saved to the person's profile, the language and preferences through the bridge, which writes them
 * shortly after. A suggestion from whoever added the person is offered, never applied by itself. Each module's
 * preferences render in their own boundary, so one module's broken declaration leaves the rest of the page working.
 * The page has no filled action: nothing waits to be submitted.
 *
 * @returns the place
 */
export function HowIWorkScreen(): ReactElement {
  const { t } = useTranslation();
  const project = useProject();
  const installed = useResource(keys.modules, getModules);
  const profile = useResource(profileKey(project.id), () => getProfile(project.id));
  const { definitions, settled } = useModuleDefinitions(project, installed.data);
  const languages = useProjectLanguages(project.id);
  const [saved, setSaved] = useState<string | null>(null);

  const enabled = useMemo(
    () => (installed.data ?? []).filter((module) => module.id !== null && module.state === "ACTIVE" && project.modules.includes(module.id)),
    [installed.data, project.modules],
  );
  const withActivities = enabled.filter((module) => (module.activities?.length ?? 0) > 0);
  const withPreferences = enabled.filter((module) => shownPreferences(module.id ?? "", definitions.get(module.id ?? "")).length > 0);
  const hasLanguages = languages.languages.languages.length > 0;
  const announce = (): void => setSaved((previous) => (previous === t("howIWork.saved") ? `${t("howIWork.saved")}\u00a0` : t("howIWork.saved")));

  const loading = installed.status === "loading" || profile.status === "loading";
  const nothing = !loading && settled && withActivities.length === 0 && withPreferences.length === 0 && !hasLanguages;

  return (
    <PlacePage
      icon={UserRound}
      title={t("howIWork.title")}
      purpose={t("howIWork.purpose", { project: project.name })}
      action={
        withActivities.length > 0 || (readsOnly(project.role) && languages.languages.languages.length > 1) ? (
          <Link to={`${onboardingPath(project.id)}?again`} className={buttonVariants({ variant: "secondary", size: "sm" })}>
            {t("howIWork.again")}
          </Link>
        ) : undefined
      }
    >
      <LiveText text={saved} />
      {installed.status === "error" ? <ErrorMessage error={installed.error} /> : null}
      {profile.status === "error" ? <ErrorMessage error={profile.error} /> : null}
      {loading ? <Loading /> : null}
      {nothing ? <Empty title={t("howIWork.nothing")} hint={t("howIWork.nothingHint")} /> : null}
      {profile.data !== undefined && withActivities.length > 0 ? (
        <Activities project={project} profile={profile.data} modules={withActivities} onSaved={announce} />
      ) : null}
      {hasLanguages && profile.data !== undefined ? (
        <LanguageFocus projectId={project.id} languages={languages.languages.languages} suggested={profile.data.suggestion?.language ?? null} onSaved={announce} />
      ) : null}
      {withPreferences.map((module) => (
        <PreferenceBoundary key={module.id} module={module}>
          <ModulePreferences
            project={project}
            module={module}
            modules={installed.data ?? []}
            preferences={shownPreferences(module.id ?? "", definitions.get(module.id ?? ""))}
            languages={languages.languages.languages}
            onSaved={announce}
          />
        </PreferenceBoundary>
      ))}
      {!settled && !loading ? <Loading /> : null}
    </PlacePage>
  );
}

/**
 * Lists a set of names in words, in the interface language's way.
 *
 * @param names - the names
 * @param language - the interface language
 * @returns the names joined as a list
 */
function listOf(names: readonly string[], language: string): string {
  return new Intl.ListFormat(language, { type: "conjunction" }).format(names);
}

/**
 * The person's activities: every activity of the project's modules as a box to tick, grouped by module when there are
 * several, and the inviter's suggestion while the person has not chosen.
 *
 * @param props - the project, the profile, the modules that declare activities, and what to do after a save
 * @returns the section
 */
function Activities({
  project,
  profile,
  modules,
  onSaved,
}: {
  project: Project;
  profile: ProjectProfile;
  modules: readonly ModuleInfo[];
  onSaved: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const [failure, setFailure] = useState<unknown>(null);
  // The choice being saved, shown at once; `undefined` while the profile's own choice stands.
  const [pending, setPending] = useState<readonly string[] | undefined>(undefined);
  const chosen = pending === undefined ? profile.activities : pending;
  const known = new Map<string, { readonly module: ModuleInfo; readonly activity: ActivityInfo }>();
  for (const module of modules) {
    for (const activity of module.activities ?? []) {
      known.set(`${module.id ?? ""}:${activity.id}`, { module, activity });
    }
  }
  const suggested = (profile.suggestion?.activities ?? []).filter((id) => known.has(id));
  // Offered only while the person has not chosen: once they have, their choice stands.
  const offer = chosen === null && suggested.length > 0;

  const save = (next: readonly string[]): void => {
    setPending(next);
    setFailure(null);
    updateProfile(project.id, { activities: next })
      .then((updated) => {
        setResource(profileKey(project.id), updated);
        onSaved();
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setPending(undefined));
  };
  const toggle = (id: string, on: boolean): void => {
    const current = chosen ?? [];
    save(on ? [...current.filter((other) => other !== id), id] : current.filter((other) => other !== id));
  };
  const nameOf = (id: string): string => {
    const entry = known.get(id);
    return entry === undefined ? id : pickLocalized(entry.activity.displayName, language);
  };

  return (
    <Section title={t("howIWork.activities")} hint={chosen === null ? t("howIWork.activitiesOpen") : undefined}>
      {failure === null ? null : <ErrorMessage error={failure} onRetry={() => setFailure(null)} />}
      {offer ? (
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5 text-ui">
          <p className="min-w-0 flex-1 basis-64 text-pretty text-text-secondary">
            {t("howIWork.suggested", { activities: listOf(suggested.map(nameOf), language) })}
          </p>
          <Button variant="tertiary" size="sm" onClick={() => save(suggested)}>
            {t("howIWork.takeSuggestion")}
          </Button>
        </div>
      ) : null}
      {modules.map((module) => (
        <div key={module.id} className="flex flex-col gap-1.5">
          {modules.length > 1 ? <ModuleHeading module={module} modules={modules} /> : null}
          <PlainList>
            {(module.activities ?? []).map((activity) => {
              const id = `${module.id ?? ""}:${activity.id}`;
              return (
                <CheckRow
                  key={id}
                  checked={chosen?.includes(id) ?? false}
                  onChange={(on) => toggle(id, on)}
                  label={pickLocalized(activity.displayName, language)}
                  description={activity.description === undefined ? undefined : pickLocalized(activity.description, language)}
                />
              );
            })}
          </PlainList>
        </div>
      ))}
    </Section>
  );
}

/**
 * A module's name with its tile, above its group of activities.
 *
 * @param props - the module and the installed modules, for its look
 * @returns the heading
 */
function ModuleHeading({ module, modules }: { module: ModuleInfo; modules: readonly ModuleInfo[] }): ReactElement {
  const { i18n } = useTranslation();
  const look = moduleLooks(modules, i18n.language)(module.id ?? "");
  return (
    <h3 className="flex items-center gap-2 pt-1 text-ui font-medium text-text-secondary">
      <ModuleTile icon={look.icon} color={look.color} />
      {moduleName(module, i18n.language)}
    </h3>
  );
}

/**
 * One row with a box to tick, its label and an optional line under it.
 *
 * @param props - the state, the change, the words, an optional note after the label, and whether the row is one
 *   value of a group, drawn tighter and lighter
 * @returns the row
 */
function CheckRow({
  checked,
  onChange,
  label,
  description,
  note,
  compact = false,
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: string;
  description?: string | undefined;
  note?: string | undefined;
  compact?: boolean;
}): ReactElement {
  const id = useId();
  const hint = useId();
  return (
    <li className={compact ? "flex min-w-0 items-start gap-3 py-1.5" : "flex items-start gap-3 py-2.5"}>
      <span className="flex h-5 items-center">
        <Checkbox id={id} checked={checked} onCheckedChange={onChange} {...(description === undefined ? {} : { "aria-describedby": hint })} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <label htmlFor={id} className={`flex flex-wrap items-baseline gap-x-2 text-ui ${compact ? "" : "font-medium"}`}>
          {label}
          {note === undefined ? null : <span className="text-caption font-normal text-text-secondary">{note}</span>}
        </label>
        {description === undefined ? null : (
          <p id={hint} className="text-ui text-pretty text-text-secondary">
            {description}
          </p>
        )}
      </div>
    </li>
  );
}

/**
 * One row with a label on the start side and a select on the end side.
 *
 * @param props - the words, the options, the value and its change
 * @returns the row
 */
function SelectRow({
  label,
  description,
  note,
  value,
  options,
  onChange,
}: {
  label: string;
  description?: string | undefined;
  note?: string | undefined;
  value: string;
  options: readonly SelectOption[];
  onChange: (value: string) => void;
}): ReactElement {
  const id = useId();
  const hint = useId();
  return (
    <li className="flex flex-wrap items-center gap-x-4 gap-y-2 py-2.5">
      <div className="flex min-w-0 flex-1 basis-56 flex-col gap-0.5">
        <label htmlFor={id} className="flex flex-wrap items-baseline gap-x-2 text-ui font-medium">
          {label}
          {note === undefined ? null : <span className="text-caption font-normal text-text-secondary">{note}</span>}
        </label>
        {description === undefined ? null : (
          <p id={hint} className="text-ui text-pretty text-text-secondary">
            {description}
          </p>
        )}
      </div>
      <div className="w-60 max-w-full shrink-0">
        <Select id={id} className="w-full" value={value} options={options} onValueChange={onChange} {...(description === undefined ? {} : { "aria-describedby": hint })} />
      </div>
    </li>
  );
}

/**
 * The options of a language select: no language first, then the project's languages by name.
 *
 * @param languages - the project's languages
 * @param language - the interface language
 * @param none - the words for no language
 * @returns the options
 */
function languageOptions(languages: readonly string[], language: string, none: string): SelectOption[] {
  return [
    { value: NO_LANGUAGE, label: none },
    ...languages.map((tag) => ({ value: tag, label: languageName(tag, language) })),
  ];
}

/**
 * The person's language in the project, one of the project's languages, with the inviter's suggestion while none is
 * chosen.
 *
 * @param props - the project, its languages, the suggested language and what to do after a change
 * @returns the section
 */
function LanguageFocus({
  projectId,
  languages,
  suggested,
  onSaved,
}: {
  projectId: string;
  languages: readonly string[];
  suggested: string | null;
  onSaved: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const [focus, setFocus] = useWorkingLanguage(projectId);
  const change = (value: string): void => {
    setFocus(value === NO_LANGUAGE ? null : value);
    onSaved();
  };
  const offer = suggested !== null && focus === null && languages.includes(suggested);
  return (
    <Section title={t("howIWork.language")}>
      {offer ? (
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5 text-ui">
          <p className="min-w-0 flex-1 basis-64 text-pretty text-text-secondary">
            {t("howIWork.suggestedLanguage", { language: languageName(suggested, i18n.language) })}
          </p>
          <Button variant="tertiary" size="sm" onClick={() => change(suggested)}>
            {t("howIWork.takeSuggestion")}
          </Button>
        </div>
      ) : null}
      <PlainList>
        <SelectRow
          label={t("howIWork.languageField")}
          value={focus !== null && languages.includes(focus) ? focus : NO_LANGUAGE}
          options={languageOptions(languages, i18n.language, t("howIWork.noLanguage"))}
          onChange={change}
        />
      </PlainList>
    </Section>
  );
}

/**
 * The labeled preferences of one module, under the module's name.
 *
 * @param props - the project, the module, the installed modules, its preferences, the project's languages and what
 *   to do after a change
 * @returns the section
 */
function ModulePreferences({
  project,
  module,
  modules,
  preferences,
  languages,
  onSaved,
}: {
  project: Project;
  module: ModuleInfo;
  modules: readonly ModuleInfo[];
  preferences: readonly ShownPreference[];
  languages: readonly string[];
  onSaved: () => void;
}): ReactElement {
  const { i18n } = useTranslation();
  const look = moduleLooks(modules, i18n.language)(module.id ?? "");
  return (
    <Section title={moduleName(module, i18n.language)} mark={<ModuleTile icon={look.icon} color={look.color} />}>
      <PlainList>
        {preferences.map((shown) => (
          <PreferenceRow key={shown.ref.key} project={project} shown={shown} languages={languages} onSaved={onSaved} />
        ))}
      </PlainList>
    </Section>
  );
}

/**
 * One preference, with the control its declaration names, reading and writing the person's stored value.
 *
 * @param props - the project, the preference, the project's languages and what to do after a change
 * @returns the row or rows
 */
function PreferenceRow({
  project,
  shown,
  languages,
  onSaved,
}: {
  project: Project;
  shown: ShownPreference;
  languages: readonly string[];
  onSaved: () => void;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const { module, ref } = shown;
  const [value, setValue] = usePreference(ref, project.id);
  const definition = ref.definition;
  const text = (key: string | undefined): string | undefined =>
    catalogText(shown.definition, key, language) ?? moduleText(module, key, language) ?? undefined;
  const label = text(definition.label) ?? ref.key;
  const description = text(definition.description);
  const note = definition.scope === "person" ? t("howIWork.everyProject") : undefined;
  const set = (next: unknown): void => {
    setValue(next);
    onSaved();
  };

  switch (definition.control) {
    case "boolean":
      return <CheckRow checked={value === true} onChange={set} label={label} description={description} note={note} />;
    case "choice": {
      const options = definition.options ?? [];
      if (Array.isArray(definition.default)) {
        const chosen = Array.isArray(value) ? (value as unknown[]) : [];
        return (
          <li className="flex flex-col gap-1 py-2.5">
            <ChoiceGroup label={label} description={description} note={note}>
              {options.map((option) => (
                <CheckRow
                  key={option.value}
                  checked={chosen.includes(option.value)}
                  onChange={(on) => set(on ? [...chosen.filter((other) => other !== option.value), option.value] : chosen.filter((other) => other !== option.value))}
                  label={text(option.label) ?? option.value}
                  compact
                />
              ))}
            </ChoiceGroup>
          </li>
        );
      }
      return (
        <SelectRow
          label={label}
          description={description}
          note={note}
          value={typeof value === "string" ? value : NO_LANGUAGE}
          options={[
            ...(definition.default === null ? [{ value: NO_LANGUAGE, label: t("howIWork.noChoice") }] : []),
            ...options.map((option) => ({ value: option.value, label: text(option.label) ?? option.value })),
          ]}
          onChange={(next) => set(next === NO_LANGUAGE ? null : next)}
        />
      );
    }
    case "language":
      return (
        <SelectRow
          label={label}
          description={description}
          note={note}
          value={typeof value === "string" && languages.includes(value) ? value : NO_LANGUAGE}
          options={languageOptions(languages, language, t("howIWork.noLanguage"))}
          onChange={(next) => set(next === NO_LANGUAGE ? null : next)}
        />
      );
    case "documents":
      return (
        <li className="flex flex-col gap-1 py-2.5">
          <ChoiceGroup label={label} description={description} note={note}>
            <DocumentChoices projectId={project.id} module={module} chosen={Array.isArray(value) ? (value as string[]) : []} onChange={set} />
          </ChoiceGroup>
        </li>
      );
    default:
      return null;
  }
}

/**
 * A preference that takes several values: its label and line, then one box per value.
 *
 * @param props - the words and the boxes
 * @returns the group
 */
function ChoiceGroup({
  label,
  description,
  note,
  children,
}: {
  label: string;
  description?: string | undefined;
  note?: string | undefined;
  children: ReactNode;
}): ReactElement {
  const id = useId();
  const hint = useId();
  return (
    <div role="group" aria-labelledby={id} {...(description === undefined ? {} : { "aria-describedby": hint })} className="flex flex-col gap-0.5">
      <span id={id} className="flex flex-wrap items-baseline gap-x-2 text-ui font-medium">
        {label}
        {note === undefined ? null : <span className="text-caption font-normal text-text-secondary">{note}</span>}
      </span>
      {description === undefined ? null : (
        <p id={hint} className="text-ui text-pretty text-text-secondary">
          {description}
        </p>
      )}
      <ul className="grid grid-cols-1 gap-x-6 pt-1 sm:grid-cols-2">{children}</ul>
    </div>
  );
}

/**
 * The module's documents in the project, one box each, for a `documents` preference.
 *
 * @param props - the project, the module, the chosen ids and the change
 * @returns the boxes
 */
function DocumentChoices({
  projectId,
  module,
  chosen,
  onChange,
}: {
  projectId: string;
  module: string;
  chosen: readonly string[];
  onChange: (next: readonly string[]) => void;
}): ReactElement {
  const { t } = useTranslation();
  const titleOf = useDocumentTitles();
  const documents = useResource<DocumentSummary[]>(keys.documents(projectId), () => getDocuments(projectId));
  const repeated = useRepeatedNames(projectId);
  if (documents.status === "loading") {
    return <Loading />;
  }
  if (documents.status === "error") {
    return <ErrorMessage error={documents.error} />;
  }
  const own = (documents.data ?? []).filter((document) => document.module === module).sort((left, right) => left.name.localeCompare(right.name));
  if (own.length === 0) {
    return <p className="py-1 text-ui text-text-secondary">{t("howIWork.noDocuments")}</p>;
  }
  return (
    <>
      {own.map((document) => (
        <CheckRow
          key={document.id}
          checked={chosen.includes(document.id)}
          onChange={(on) => onChange(on ? [...chosen.filter((id) => id !== document.id), document.id] : chosen.filter((id) => id !== document.id))}
          label={documentLabel(document, repeated, titleOf, t)}
          compact
        />
      ))}
    </>
  );
}

/**
 * The properties of {@link PreferenceBoundary}.
 */
interface PreferenceBoundaryProps {
  /** The module whose preferences render inside. */
  readonly module: ModuleInfo;
  /** The module's preferences. */
  readonly children?: ReactNode;
}

/**
 * Contains what one module's preferences throw, so the rest of the page keeps working.
 */
class PreferenceBoundary extends Component<PreferenceBoundaryProps, { failed: boolean }> {
  /** Nothing caught yet. */
  override state: { failed: boolean } = { failed: false };

  /**
   * Switches to the message.
   *
   * @returns the next state
   */
  static getDerivedStateFromError(): { failed: boolean } {
    return { failed: true };
  }

  /**
   * Logs the error with the module's id, so it can be told apart from the shell's own.
   *
   * @param error - what was thrown
   * @param info - where in the tree
   */
  override componentDidCatch(error: unknown, info: ErrorInfo): void {
    console.error(`[module ${this.props.module.id ?? this.props.module.file}] Its preferences could not be shown.`, error, info.componentStack);
  }

  /**
   * Renders the preferences, or the message once something was caught.
   *
   * @returns the content
   */
  override render(): ReactNode {
    return this.state.failed ? <PreferencesFailed module={this.props.module} /> : this.props.children;
  }
}

/**
 * Says that a module's preferences could not be shown.
 *
 * @param props - the module
 * @returns the message
 */
function PreferencesFailed({ module }: { module: ModuleInfo }): ReactElement {
  const { t, i18n } = useTranslation();
  const name = moduleName(module, i18n.language);
  return (
    <Section title={name}>
      <Empty title={t("howIWork.moduleFailed", { name })} />
    </Section>
  );
}
