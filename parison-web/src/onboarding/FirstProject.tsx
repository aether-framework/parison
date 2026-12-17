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
 * Creating a project the guided way: its name, the folders it starts with, what the game holds, which turns the
 * fitting modules on, and the languages it ships in; then the project's own onboarding asks what the person does in
 * it.
 *
 * @packageDocumentation
 */

import { Button, Combobox, cn, Input, Label, languageName, Select, type ComboboxOption } from "@parison/ui";
import { FileUp, FolderInput, RefreshCw, Upload, X } from "lucide-react";
import { useId, useMemo, useRef, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router";

import { applyTemplate, checkTemplate, getOfferedTemplates, templateKeys, type FolderTemplate, type TemplateProblem } from "@/api/folderTemplates";
import { ApiError, NOT_PARISON_ARCHIVE } from "@/api/client";
import { getOrganizations, organizationKeys } from "@/api/organizations";
import { createProject, enableModule, getModules, importProject, keys } from "@/api/parison";
import { getLanguages, markWelcomed, setLanguages } from "@/api/profile";
import { pickLocalized, type ImportResult, type ModuleInfo, type Project } from "@/api/types";
import { findIllustration } from "@/api/illustrations";
import { Illustration } from "@/components/illustration/Illustration";
import { MotionProvider, useMotion } from "@/components/illustration/motion";
import { ImportNotes } from "@/components/pathProblems";
import { invalidate, useResource } from "@/data/resource";
import { languageNames } from "@/lib/languageNames";
import { moduleLooks, withoutDependents, withRequired } from "@/lib/modules";
import { IMPORT_FILES_PATH, type ImportFilesState } from "@/onboarding/ImportFiles";
import { cardToPlay } from "@/onboarding/playback";
import { onboardingPath } from "@/onboarding/ProjectOnboarding";
import { ChoiceCard, ChoiceGroup, useGrownFrom, WelcomeFrame } from "@/components/welcome";
import { COMMON_LANGUAGES } from "@/routes/project/places/Languages";
import { movableTargets } from "@/routes/project/places/Ownership";
import { moduleName } from "@/routes/project/places/parts";
import { TemplateProblems, TemplateTree, useTemplateFile, type ReadFile, type TemplateFile } from "@/components/templates";

/** The owner select's value for a personal project. */
const PERSONAL = "-";

/** The steps of creating a project. */
type CreateStep = "name" | "folders" | "modules" | "languages";

/** The folder choice of a project that starts empty. */
const EMPTY = "";

/** The folder choice of a project that starts from the person's own template file. */
const OWN = ":own";

/**
 * The person's own template file, as last read.
 */
interface OwnTemplate {
  /** The file's text. */
  readonly source: string;
  /** The template, or `null` while it has problems. */
  readonly template: FolderTemplate | null;
  /** Its problems. */
  readonly problems: readonly TemplateProblem[];
}

/**
 * What a page that leads here may hand on in the router's state.
 */
export interface FirstProjectState {
  /** Whether this is the first thing the server's first administrator sees, which offers "Not now" instead of a way back. */
  readonly first?: boolean;
}

/**
 * The guided way to create a project, at `/new-project`.
 *
 * @remarks
 * It is the first screen of the server's first administrator after setup, and what "Create project" opens for
 * everyone. "Just create it" makes the project from its name alone; otherwise the person says what the game holds,
 * which turns those modules on, and, when one of them works in languages, which languages the game ships in. The
 * project's onboarding follows, with every activity of the chosen modules chosen, since whoever creates a project
 * usually does all of it at first.
 *
 * @returns the page
 */
export function FirstProjectScreen(): ReactElement {
  return (
    <MotionProvider>
      <FirstProject />
    </MotionProvider>
  );
}

/**
 * The steps of the guided project creation.
 *
 * @returns the current step
 */
function FirstProject(): ReactElement {
  const { t, i18n } = useTranslation();
  const ui = i18n.language;
  const navigate = useNavigate();
  const location = useLocation();
  const first = (location.state as FirstProjectState | null)?.first === true;
  const installed = useResource(keys.modules, getModules);
  const organizations = useResource(organizationKeys.all, getOrganizations);
  const targets = movableTargets(organizations.data ?? []);
  const nameId = useId();
  const ownerId = useId();
  const fileInput = useRef<HTMLInputElement>(null);
  const created = useRef<Project | null>(null);
  const foldered = useRef(false);
  const offered = useResource(templateKeys.offered, getOfferedTemplates);
  const templateFile = useTemplateFile();

  const [step, setStep] = useState<CreateStep>("name");
  const [name, setName] = useState("");
  const [nameProblem, setNameProblem] = useState(false);
  const [owner, setOwner] = useState(PERSONAL);
  const [chosen, setChosen] = useState<readonly string[]>([]);
  const [source, setSource] = useState<string>(() => (COMMON_LANGUAGES as readonly string[]).find((tag) => tag === ui.split("-")[0]) ?? "en");
  const [others, setOthers] = useState<readonly string[]>([]);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  /** A project an archive import created with notes on what it changed, shown before the project opens. */
  const [imported, setImported] = useState<ImportResult | null>(null);
  const [folders, setFolders] = useState<string>(EMPTY);
  const [own, setOwn] = useState<OwnTemplate | null>(null);
  const [ownWanted, setOwnWanted] = useState(false);
  const [ownMissing, setOwnMissing] = useState(false);
  const templates = offered.data ?? [];

  const available = useMemo(() => (installed.data ?? []).filter((module) => module.id !== null && module.state === "ACTIVE"), [installed.data]);
  const picked = available.filter((module) => chosen.includes(module.id ?? ""));
  const languaged = picked.some((module) => (module.activities ?? []).some((activity) => activity.perLanguage || activity.inSourceLanguage === true));
  const steps: readonly CreateStep[] = [
    "name",
    ...(templates.length > 0 || ownWanted ? (["folders"] as const) : []),
    ...(available.length > 0 ? (["modules"] as const) : []),
    ...(languaged ? (["languages"] as const) : []),
  ];
  const position = Math.max(0, steps.indexOf(step));
  // The project's own onboarding follows with at least what the person does and the preview; before anything is
  // chosen, the count assumes it will.
  const asks = (picked.length === 0 ? available : picked).some((module) => (module.activities?.length ?? 0) > 0);
  const count = steps.length + (asks ? 2 : 0);
  const shownCount = Math.max(count, steps.length);
  const grownFrom = useGrownFrom(shownCount);

  const leave = (): void => {
    if (first) {
      void markWelcomed()
        .catch(() => undefined)
        .finally(() => void navigate("/welcome", { replace: true }));
    } else if (window.history.length > 1) {
      void navigate(-1);
    } else {
      void navigate("/");
    }
  };

  const named = (): boolean => {
    if (name.trim() === "") {
      setNameProblem(true);
      return false;
    }
    return true;
  };

  const create = (withModules: boolean): void => {
    if (!named()) {
      setStep("name");
      return;
    }
    setBusy(true);
    setFailure(null);
    const modules = withModules ? picked : [];
    void (async () => {
      // After a failure part way, trying again goes on with the project already created instead of making a second.
      const project = created.current ?? (await createProject(name.trim(), owner === PERSONAL ? undefined : owner));
      created.current = project;
      if (withModules && folders !== EMPTY && !foldered.current) {
        const from = folders === OWN ? { source: own?.source ?? "" } : { template: folders };
        const applied = await applyTemplate(project.id, from, ui);
        if (applied.problems.length > 0) {
          setOwn({ source: own?.source ?? "", template: null, problems: applied.problems });
          setStep("folders");
          setBusy(false);
          return;
        }
        foldered.current = true;
      }
      // A module that needs another goes on after it; the server refuses it before.
      for (const id of withRequired(modules.map((module) => module.id ?? ""), available)) {
        await enableModule(project.id, id);
      }
      const shipped = withModules && languaged ? [source, ...others.filter((tag) => tag !== source)] : [];
      if (shipped.length > 0) {
        const current = await getLanguages(project.id);
        await setLanguages(project.id, source, shipped, current.languages.version);
      }
      invalidate(keys.projects);
      invalidate(keys.project(project.id));
      if (!modules.some((module) => (module.activities ?? []).length > 0)) {
        void markWelcomed().catch(() => undefined);
        void navigate(`/projects/${project.id}`, { replace: true });
        return;
      }
      // The onboarding preselects every activity of the project's modules, which are the ones just turned on; the
      // address carries it, so a reload keeps it.
      void navigate(onboardingPath(project.id, { stepsBefore: steps.length }), { replace: true });
    })().catch((reason: unknown) => {
      setFailure(reason);
      setBusy(false);
    });
  };

  const forward = (): void => {
    if (step === "name" && !named()) {
      return;
    }
    if (step === "folders" && folders === OWN && (own?.template ?? null) === null) {
      setOwnMissing(true);
      return;
    }
    const next = steps[position + 1];
    if (next === undefined) {
      create(true);
    } else {
      setStep(next);
    }
  };

  const frame = {
    context: t("firstProject.context"),
    step: { index: position + 1, count: shownCount, grownFrom },
    stepKey: step,
    failure,
    onBack: position > 0 ? () => setStep(steps[position - 1] ?? "name") : undefined,
  };
  const last = position + 1 >= steps.length;
  const primary = { label: last ? t("firstProject.create") : t("welcome.continue"), busy };

  if (imported !== null) {
    // What the archive import changed is said once, before the project opens; the project already exists.
    return (
      <WelcomeFrame
        context={t("firstProject.context")}
        stepKey="imported"
        title={t("importFiles.doneTitle", { project: imported.name })}
        intro={t("importFiles.doneIntro")}
        primary={{ label: t("importFiles.openProject") }}
        onSubmit={() => void navigate(`/projects/${imported.id}`, { replace: true })}
      >
        <ImportNotes notes={imported.notes} />
      </WelcomeFrame>
    );
  }

  if (step === "name") {
    return (
      <WelcomeFrame
        {...frame}
        wide
        title={first ? t("firstProject.firstTitle") : t("firstProject.title")}
        intro={first ? t("firstProject.firstIntro") : t("firstProject.intro")}
        primary={primary}
        onSubmit={forward}
        onLater={leave}
        laterLabel={first ? t("firstProject.notNow") : t("firstProject.cancel")}
      >
        <div className="flex flex-col gap-5">
          <div className="flex flex-col gap-2">
            <Label htmlFor={nameId} className="text-[0.8125rem] text-foreground">
              {t("firstProject.name")}
            </Label>
            <Input
              id={nameId}
              autoComplete="off"
              maxLength={100}
              value={name}
              aria-invalid={nameProblem ? true : undefined}
              aria-describedby={nameProblem ? `${nameId}-problem` : undefined}
              className="h-11 rounded-[12px] bg-background/45 px-3.5"
              onChange={(event) => {
                setName(event.target.value);
                setNameProblem(false);
              }}
            />
            {nameProblem ? (
              <p id={`${nameId}-problem`} className="text-[0.8125rem] leading-5 text-state-problem-text">
                {t("firstProject.nameMissing")}
              </p>
            ) : null}
          </div>
          {targets.length === 0 ? null : (
            <div className="flex flex-col gap-2">
              <Label htmlFor={ownerId} className="text-[0.8125rem] text-foreground">
                {t("ownership.belongsTo")}
              </Label>
              <Select
                id={ownerId}
                className="h-11"
                value={owner}
                onValueChange={setOwner}
                options={[{ value: PERSONAL, label: t("ownership.you") }, ...targets.map((organization) => ({ value: organization.slug, label: organization.name }))]}
              />
            </div>
          )}
          <div className="flex flex-wrap items-center gap-x-2 gap-y-2 text-[0.8125rem] text-muted-foreground">
            <Button type="button" variant="secondary" size="sm" disabled={busy} onClick={() => create(false)}>
              {t("firstProject.justName")}
            </Button>
            <Button type="button" variant="tertiary" size="sm" disabled={busy} onClick={() => fileInput.current?.click()}>
              <Upload aria-hidden />
              {t("firstProject.import")}
            </Button>
            {templates.length > 0 || ownWanted ? null : (
              <Button
                type="button"
                variant="tertiary"
                size="sm"
                disabled={busy}
                onClick={() => {
                  if (!named()) {
                    return;
                  }
                  setOwnWanted(true);
                  setFolders(OWN);
                  setStep("folders");
                }}
              >
                <FileUp aria-hidden />
                {t("templates.step.fromFile")}
              </Button>
            )}
            <Button type="button" variant="tertiary" size="sm" disabled={busy} onClick={() => void navigate(IMPORT_FILES_PATH)}>
              <FolderInput aria-hidden />
              {t("importFiles.entry")}
            </Button>
            <input
              ref={fileInput}
              type="file"
              accept=".zip,application/zip"
              className="hidden"
              tabIndex={-1}
              aria-hidden
              onChange={(event) => {
                const file = event.target.files?.[0];
                event.target.value = "";
                if (file !== undefined) {
                  setBusy(true);
                  setFailure(null);
                  importProject(file)
                    .then((result) => {
                      invalidate(keys.projects);
                      void markWelcomed().catch(() => undefined);
                      if (result.notes.length === 0) {
                        void navigate(`/projects/${result.id}`, { replace: true });
                      } else {
                        setImported(result);
                        setBusy(false);
                      }
                    })
                    .catch((reason: unknown) => {
                      // A ZIP without Parison's project.json holds files from elsewhere; bringing them in is the way on.
                      if (reason instanceof ApiError && reason.type === NOT_PARISON_ARCHIVE) {
                        const state: ImportFilesState = { file };
                        void navigate(IMPORT_FILES_PATH, { state });
                        return;
                      }
                      setFailure(reason);
                      setBusy(false);
                    });
                }
              }}
            />
          </div>
        </div>
      </WelcomeFrame>
    );
  }

  if (step === "folders") {
    const choose = (id: string, read?: FolderTemplate): void => {
      setFolders(id);
      setOwnMissing(false);
      // A template that names modules for its folders chooses the installed ones; the next step shows them chosen.
      const template = id === OWN ? (read ?? own?.template) : templates.find((candidate) => candidate.id === id);
      const suggested = (template?.suggestedModules ?? []).filter((module) => available.some((candidate) => candidate.id === module));
      if (suggested.length > 0) {
        setChosen((current) => [...current, ...suggested.filter((module) => !current.includes(module))]);
      }
    };
    return (
      <WelcomeFrame
        {...frame}
        wide
        title={t("templates.step.title", { project: name.trim() })}
        intro={t("templates.step.intro")}
        primary={primary}
        onSubmit={forward}
      >
        <FolderChoice
          templates={templates}
          chosen={folders}
          onChoose={choose}
          own={own}
          file={templateFile}
          ownMissing={ownMissing}
          onRead={(source) => {
            void checkTemplate(source).then(
              (check) => {
                setOwn({ source, template: check.template, problems: check.problems });
                setOwnMissing(false);
                if (check.template !== null) {
                  choose(OWN, check.template);
                }
              },
              (reason: unknown) => setFailure(reason),
            );
          }}
        />
      </WelcomeFrame>
    );
  }

  if (step === "modules") {
    return (
      <WelcomeFrame
        {...frame}
        wide
        title={t("firstProject.modulesTitle", { project: name.trim() })}
        intro={t("firstProject.modulesIntro")}
        primary={primary}
        onSubmit={forward}
      >
        <ModuleCards modules={available} installed={installed.data ?? []} chosen={chosen} onChange={setChosen} />
        {chosen.length === 0 ? <p className="mt-4 text-sm leading-6 text-pretty text-muted-foreground">{t("firstProject.createEmpty")}</p> : null}
      </WelcomeFrame>
    );
  }

  return (
    <WelcomeFrame {...frame} wide title={t("firstProject.languagesTitle", { project: name.trim() })} intro={t("firstProject.languagesIntro")} primary={primary} onSubmit={forward}>
      <LanguageFields source={source} onSource={setSource} others={others} onOthers={setOthers} ui={ui} />
    </WelcomeFrame>
  );
}

/**
 * The cards of the installed modules, each with its cover picture, its name and what it holds.
 *
 * @param props - the modules offered, every installed module for their looks, the choice and its change
 * @returns the cards
 */
export function ModuleCards({
  modules,
  installed,
  chosen,
  onChange,
}: {
  readonly modules: readonly ModuleInfo[];
  readonly installed: readonly ModuleInfo[];
  readonly chosen: readonly string[];
  readonly onChange: (chosen: readonly string[]) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const ui = i18n.language;
  const look = moduleLooks(installed, ui);
  const offeredIds = modules.map((module) => module.id ?? "");
  const { paused, reducedMotion } = useMotion();
  const [focused, setFocused] = useState<string | null>(null);
  const [hovered, setHovered] = useState<string | null>(null);
  const withScene = modules.filter((module) => findIllustration(module, module.coverIllustration)?.scene === true).map((module) => module.id ?? "");
  const playing = cardToPlay({ hovered, focused, chosen, withScene, paused, reducedMotion });
  return (
    <ChoiceGroup>
      {modules.map((module) => {
        const id = module.id ?? "";
        const cover = findIllustration(module, module.coverIllustration);
        return (
          <ChoiceCard
            key={id}
            multiple
            checked={chosen.includes(id)}
            // Choosing a module chooses what it needs; leaving one out leaves out what needs it, so a project is never
            // refused for a module that came without the one it builds on.
            onChange={(on) => onChange(on ? withRequired([...chosen.filter((other) => other !== id), id], modules) : withoutDependents(chosen, id, modules))}
            label={moduleName(module, ui)}
            description={module.description === undefined ? undefined : pickLocalized(module.description, ui)}
            aside={needsNote(module, modules, offeredIds, ui, t)}
            picture={cover === null || module.coverIllustration === undefined ? null : <Illustration module={module} name={module.coverIllustration} color={look(id).color} playing={playing === id} />}
            onFocus={() => setFocused(id)}
            onBlur={() => setFocused((current) => (current === id ? null : current))}
            onHover={(over) => setHovered((current) => (over ? id : current === id ? null : current))}
          />
        );
      })}
    </ChoiceGroup>
  );
}

/**
 * Says which offered modules a module needs, so a person sees why choosing it chooses them too.
 *
 * @param module - the module
 * @param modules - the modules offered
 * @param offeredIds - their ids
 * @param ui - the interface language
 * @param t - the translation function
 * @returns the note, or `undefined` when the module needs none of them
 */
function needsNote(module: ModuleInfo, modules: readonly ModuleInfo[], offeredIds: readonly string[], ui: string, t: TFunction): ReactElement | undefined {
  const needed = (module.requires ?? []).filter((id) => offeredIds.includes(id));
  if (needed.length === 0) {
    return undefined;
  }
  const names = needed.flatMap((id) => modules.filter((candidate) => candidate.id === id).map((candidate) => moduleName(candidate, ui)));
  return <span className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("firstProject.needs", { names: new Intl.ListFormat(ui, { type: "conjunction" }).format(names) })}</span>;
}

/**
 * The game's languages: the one it is written in, and the ones it ships in besides, in their own names.
 *
 * @param props - the source and its change, the other languages and their change, and the interface language
 * @returns the fields
 */
function LanguageFields({
  source,
  onSource,
  others,
  onOthers,
  ui,
}: {
  readonly source: string;
  readonly onSource: (tag: string) => void;
  readonly others: readonly string[];
  readonly onOthers: (tags: readonly string[]) => void;
  readonly ui: string;
}): ReactElement {
  const { t } = useTranslation();
  const sourceId = useId();
  const addId = useId();
  const option = (tag: string, disabled: boolean): ComboboxOption => {
    // Named as everywhere a language is picked: its own name, the interface's under it.
    const names = languageNames(tag, ui);
    return {
      value: tag,
      label: names.own,
      description: names.local,
      keywords: [tag, languageName(tag, "en"), ...(names.local === undefined ? [] : [names.local])],
      disabled,
    };
  };
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-2">
        <Label htmlFor={sourceId} className="text-[0.8125rem] text-foreground">
          {t("firstProject.source")}
        </Label>
        <Combobox
          id={sourceId}
          value={source}
          onValueChange={(tag) => {
            onSource(tag);
            onOthers(others.filter((other) => other !== tag));
          }}
          options={COMMON_LANGUAGES.map((tag) => option(tag, false))}
        />
      </div>
      <div className="flex flex-col gap-2">
        <Label htmlFor={addId} className="text-[0.8125rem] text-foreground">
          {t("firstProject.others")}
        </Label>
        {others.length === 0 ? null : (
          <ul className="flex flex-wrap gap-2" aria-label={t("firstProject.othersChosen")}>
            {others.map((tag) => (
              <li key={tag} className="flex h-8 items-center gap-1 rounded-full border border-foreground/15 bg-background/40 ps-3 pe-1 text-[0.8125rem]">
                <span lang={tag}>{languageName(tag, tag)}</span>
                <button
                  type="button"
                  aria-label={t("firstProject.removeLanguage", { language: languageName(tag, ui) })}
                  onClick={() => onOthers(others.filter((other) => other !== tag))}
                  className={cn("inline-flex size-6 items-center justify-center rounded-full text-muted-foreground outline-none", "hover:bg-foreground/10 hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring")}
                >
                  <X aria-hidden className="size-3.5" />
                </button>
              </li>
            ))}
          </ul>
        )}
        <Combobox
          id={addId}
          value={null}
          placeholder={t("firstProject.addLanguage")}
          onValueChange={(tag) => {
            if (tag !== source && !others.includes(tag)) {
              onOthers([...others, tag]);
            }
          }}
          options={COMMON_LANGUAGES.map((tag) => option(tag, tag === source || others.includes(tag)))}
        />
        <p className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("firstProject.languagesHint")}</p>
      </div>
    </div>
  );
}

/**
 * The folders a new project starts with: none, a template the server offers, or the person's own file, which is
 * checked as soon as it is read and can be read again once fixed.
 *
 * @param props - the offered templates, the choice and its change, the person's own file and how to read it
 * @returns the choice
 */
function FolderChoice({
  templates,
  chosen,
  onChoose,
  own,
  file,
  ownMissing,
  onRead,
}: {
  readonly templates: readonly FolderTemplate[];
  readonly chosen: string;
  readonly onChoose: (id: string) => void;
  readonly own: OwnTemplate | null;
  readonly file: TemplateFile;
  readonly ownMissing: boolean;
  readonly onRead: (source: string) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const ui = i18n.language;
  const group = useId();
  const read = (file: ReadFile | null): void => {
    if (file !== null) {
      onRead(file.text);
    }
  };
  return (
    <div className="flex flex-col gap-4">
      {file.input}
      <ChoiceGroup>
        <ChoiceCard multiple={false} name={group} checked={chosen === EMPTY} onChange={() => onChoose(EMPTY)} label={t("templates.step.empty")} description={t("templates.step.emptyHint")} />
        {templates.map((template) => (
          <ChoiceCard
            key={template.id}
            multiple={false}
            name={group}
            checked={chosen === template.id}
            onChange={() => onChoose(template.id)}
            label={pickLocalized(template.name, ui)}
            description={template.description === null ? undefined : pickLocalized(template.description, ui)}
            aside={
              <span className="mt-2 block">
                <TemplateTree folders={template.folders} language={ui} limit={4} />
              </span>
            }
          />
        ))}
        <ChoiceCard
          multiple={false}
          name={group}
          checked={chosen === OWN}
          onChange={() => {
            onChoose(OWN);
            if (own === null) {
              void file.choose().then(read);
            }
          }}
          label={t("templates.step.own")}
          description={file.name ?? t("templates.step.ownHint")}
          aside={
            own === null || own.template === null ? undefined : (
              <span className="mt-2 block">
                <TemplateTree folders={own.template.folders} language={ui} limit={4} />
              </span>
            )
          }
        />
      </ChoiceGroup>
      {chosen !== OWN ? null : (
        <div className="flex flex-col gap-3">
          {own !== null && own.problems.length > 0 ? <TemplateProblems problems={own.problems} file={file.name} live /> : null}
          {ownMissing && (own === null || own.problems.length === 0) ? (
            <p className="text-[0.8125rem] leading-5 text-state-problem-text">{t("templates.step.ownMissing")}</p>
          ) : null}
          <div className="flex flex-wrap items-center gap-2">
            {file.name === null ? (
              <Button type="button" variant="secondary" size="sm" onClick={() => void file.choose().then(read)}>
                <FileUp aria-hidden />
                {t("templates.step.chooseFile")}
              </Button>
            ) : (
              <>
                <Button type="button" variant="secondary" size="sm" onClick={() => void file.readAgain().then(read)}>
                  <RefreshCw aria-hidden />
                  {t("templates.readAgain")}
                </Button>
                <Button type="button" variant="tertiary" size="sm" onClick={() => void file.choose().then(read)}>
                  {t("templates.otherFile")}
                </Button>
              </>
            )}
          </div>
          <p className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("templates.step.ownAbout")}</p>
        </div>
      )}
    </div>
  );
}
