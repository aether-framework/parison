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
 * The steps of the project onboarding, each one screen: what the person does, their language, one module's questions,
 * one module's page, and the preview of how the project is set up for them.
 *
 * @packageDocumentation
 */

import {
  ContributionOutlet,
  useProjectWork,
  usePreference,
  useSlot,
  type ModuleUiDefinition,
  type OnboardingKnown,
  type OnboardingOption,
  type OnboardingPage,
  type OnboardingPageProps,
  type OnboardingQuestion,
  type PreferenceRef,
} from "@parison/module-sdk";
import { type OnboardingActivityStep, type OnboardingLanguageDecision, type OnboardingStepKind, type PlannedModuleStep, type Setup } from "@parison/module-sdk/host";
import { Button, Loading, StateIcon } from "@parison/ui";
import { FolderOpen } from "lucide-react";
import { useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { getDocuments, keys } from "@/api/parison";
import type { SuggestionView } from "@/api/profile";
import { findIllustration } from "@/api/illustrations";
import { pickLocalized, type DocumentSummary, type ModuleInfo, type Project } from "@/api/types";
import { DemoPicture, useDemoResolver } from "@/components/demo/DemoPicture";
import { Illustration } from "@/components/illustration/Illustration";
import { useMotion } from "@/components/illustration/motion";
import { useResource } from "@/data/resource";
import { DocumentName, documentLabel, useDocumentTitles, useRepeatedNames } from "@/editor/explorer/DocumentName";
import { workPlaces } from "@/editor/explorer/folderTree";
import { startWork } from "@/editor/start/work";
import { languageNames } from "@/lib/languageNames";
import { moduleLooks } from "@/lib/modules";
import type { FinishAnswer } from "@/onboarding/finish";
import { ONBOARDING_SLOT } from "@/onboarding/plan";
import { cardToPlay } from "@/onboarding/playback";
import { ChoiceCard, ChoiceGroup, WelcomeFrame, type WelcomeFrameProps } from "@/components/welcome";
import { catalogText } from "@/routes/project/places/HowIWork";
import { moduleText } from "@/routes/project/places/ModulePlace";
import { moduleName, ModuleTile, typeName } from "@/routes/project/places/parts";

/** How long a question's options may take to load, as every contribution's data provider. */
const OPTIONS_TIMEOUT_MS = 5000;

/** How many folders of the person's work the preview names before it counts the rest. */
const PLACES_SHOWN = 4;

/**
 * The answers given so far, by question key.
 */
export type Answers = ReadonlyMap<string, FinishAnswer>;

/**
 * What every step passes on to its page: the project, the step count, the way back and the last failure.
 */
export type StepFrame = Pick<WelcomeFrameProps, "context" | "step" | "stepKey" | "onBack" | "failure" | "notice">;

/**
 * The filled action of a step.
 */
export interface StepPrimary {
  /** Its words. */
  readonly label: string;
  /** Whether the flow is storing the answers. */
  readonly busy: boolean;
}

/**
 * Reads a module's text: from its catalogs, then from its registered strings, then the key itself.
 *
 * @param module - the module id
 * @param definition - the module's browser definition, or `null`
 * @param key - the key
 * @param language - the interface language
 * @returns the text
 */
function textOf(module: string, definition: ModuleUiDefinition | null, key: string | undefined, language: string): string {
  if (key === undefined) {
    return "";
  }
  return (definition === null ? null : catalogText(definition, key, language)) ?? moduleText(module, key, language) ?? key;
}

/**
 * Tells whether an illustration of a module is a scene.
 *
 * @param info - the module
 * @param name - the illustration's name
 * @returns whether it has steps to play
 */
function isScene(info: ModuleInfo | undefined, name: string | undefined): boolean {
  return findIllustration(info, name)?.scene === true;
}

/**
 * Keeps track of which card has the focus and in which order cards were chosen, and decides which one scene plays.
 *
 * @param withScene - the keys of the cards that have a scene
 * @param chosen - the chosen keys, in the order they were chosen
 * @returns the playing card's key, and the handlers for the cards
 */
function useScenePlayback(withScene: readonly string[], chosen: readonly string[]): {
  readonly playing: string | null;
  readonly focus: (key: string) => void;
  readonly blur: (key: string) => void;
  readonly hover: (key: string, over: boolean) => void;
} {
  const { paused, reducedMotion } = useMotion();
  const [focused, setFocused] = useState<string | null>(null);
  const [hovered, setHovered] = useState<string | null>(null);
  const playing = cardToPlay({ hovered, focused, chosen, withScene, paused, reducedMotion });
  return {
    // Choices are appended as they are made, so the list is already in the order they were chosen.
    playing,
    focus: setFocused,
    blur: (key) => setFocused((current) => (current === key ? null : current)),
    hover: (key, over) => setHovered((current) => (over ? key : current === key ? null : current)),
  };
}

/**
 * The first step: what the person does in the project, the activities of every module as cards.
 *
 * @param props - the frame, the project, the modules, the composed step, the choice and the actions
 * @returns the step
 */
export function ActivitiesStep({
  frame,
  project,
  installed,
  modules,
  step,
  onlyNew,
  chosen,
  onChange,
  suggestion,
  prefillFrom,
  created,
  primary,
  onSubmit,
  onLater,
}: {
  readonly frame: StepFrame;
  readonly project: Project;
  readonly installed: readonly ModuleInfo[];
  readonly modules: readonly ModuleInfo[];
  readonly step: OnboardingActivityStep;
  readonly onlyNew: boolean;
  readonly chosen: readonly string[];
  readonly onChange: (chosen: readonly string[]) => void;
  readonly suggestion: SuggestionView | null;
  readonly prefillFrom: string | null;
  readonly created: boolean;
  readonly primary: StepPrimary;
  readonly onSubmit: () => void;
  readonly onLater: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const look = moduleLooks(installed, language);
  const all = step.modules.flatMap((group) => group.activities.map((activity) => `${group.module}:${activity.id}`));
  const demos = useDemoResolver();
  const demoOf = (module: string, id: string): string | undefined =>
    modules.find((candidate) => candidate.id === module)?.activities?.find((candidate) => candidate.id === id)?.demo;
  const withScene = step.modules.flatMap((group) =>
    group.activities
      .filter((activity) => demos(group.module, demoOf(group.module, activity.id)) !== null || isScene(modules.find((module) => module.id === group.module), activity.illustration))
      .map((activity) => `${group.module}:${activity.id}`),
  );
  const playback = useScenePlayback(withScene, chosen);
  const toggle = (key: string, on: boolean): void => onChange(on ? [...chosen.filter((other) => other !== key), key] : chosen.filter((other) => other !== key));
  const several = step.modules.length > 1;
  const newNames = new Intl.ListFormat(language, { type: "conjunction" }).format(
    step.modules.map((group) => {
      const info = modules.find((module) => module.id === group.module);
      return info === undefined ? group.module : moduleName(info, language);
    }),
  );

  let note: string | null = null;
  if (created) {
    note = t("onboarding.prefillCreated");
  } else if (step.preselectedFrom === "suggestion") {
    note = suggestion?.team === undefined ? t("onboarding.prefillSuggestion") : t("onboarding.prefillTeam", { team: suggestion.team });
  } else if (step.preselectedFrom === "previous" && prefillFrom !== null) {
    note = t("onboarding.prefillPrevious", { project: prefillFrom });
  }

  return (
    <WelcomeFrame
      {...frame}
      wide
      title={onlyNew ? t("onboarding.newTitle", { modules: newNames }) : t("onboarding.activitiesTitle", { project: project.name })}
      intro={onlyNew ? t("onboarding.newIntro", { project: project.name }) : t("onboarding.activitiesIntro")}
      primary={primary}
      onSubmit={onSubmit}
      onLater={onLater}
    >
      <div className="flex flex-col gap-7">
        {note === null ? null : <p className="-mt-2 text-sm leading-6 text-pretty text-foreground">{note}</p>}
        {step.modules.map((group) => {
          const info = modules.find((module) => module.id === group.module);
          const groupLook = look(group.module);
          return (
            <ChoiceGroup
              key={group.module}
              heading={several && info !== undefined ? moduleName(info, language) : undefined}
              mark={<ModuleTile icon={groupLook.icon} color={groupLook.color} />}
            >
              {group.activities.map((activity) => {
                const key = `${group.module}:${activity.id}`;
                const declared = info?.activities?.find((candidate) => candidate.id === activity.id);
                const illustration =
                  activity.illustration === undefined || findIllustration(info, activity.illustration) === null ? null : (
                    <Illustration module={info} name={activity.illustration} color={groupLook.color} playing={playback.playing === key} />
                  );
                const demo = demos(group.module, declared?.demo);
                const picture = demo === null ? illustration : <DemoPicture source={demo} playing={playback.playing === key} fallback={illustration} />;
                return (
                  <ChoiceCard
                    key={key}
                    multiple
                    checked={chosen.includes(key)}
                    onChange={(on) => toggle(key, on)}
                    label={declared === undefined ? activity.id : pickLocalized(declared.displayName, language)}
                    description={declared?.description === undefined ? undefined : pickLocalized(declared.description, language)}
                    picture={picture}
                    onFocus={() => playback.focus(key)}
                    onBlur={() => playback.blur(key)}
                    onHover={(over) => playback.hover(key, over)}
                  />
                );
              })}
            </ChoiceGroup>
          );
        })}
        {all.length > 2 ? (
          <div>
            <Button type="button" variant="secondary" size="sm" onClick={() => onChange(chosen.length === all.length ? [] : all)}>
              {chosen.length === all.length ? t("onboarding.chooseNone") : t("onboarding.chooseAll")}
            </Button>
          </div>
        ) : null}
      </div>
    </WelcomeFrame>
  );
}

/**
 * The language step: which language the person works or reads in, the project's languages in their own names.
 *
 * @param props - the frame, the project, the decision, the project's source language, the pick and the actions
 * @returns the step
 */
export function LanguageStep({
  frame,
  project,
  decision,
  source,
  picked,
  onPick,
  viewer,
  primary,
  onSubmit,
  onLater,
}: {
  readonly frame: StepFrame;
  readonly project: Project;
  readonly decision: OnboardingLanguageDecision;
  readonly source: string | null;
  readonly picked: string | null;
  readonly onPick: (language: string) => void;
  readonly viewer: boolean;
  readonly primary: StepPrimary;
  readonly onSubmit: () => void;
  readonly onLater: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const options = decision.kind === "ask" ? decision.options : [];
  const value = picked ?? (decision.kind === "ask" ? decision.proposed : null);
  return (
    <WelcomeFrame
      {...frame}
      wide
      title={viewer ? t("onboarding.readTitle", { project: project.name }) : t("onboarding.languageTitle")}
      intro={viewer ? t("onboarding.readIntro") : t("onboarding.languageIntro")}
      primary={{ ...primary, disabled: value === null }}
      onSubmit={onSubmit}
      onLater={onLater}
    >
      <ChoiceGroup columns={options.length > 3}>
        {options.map((tag) => {
          const { own, local } = languageNames(tag, i18n.language);
          return (
            <ChoiceCard
              key={tag}
              multiple={false}
              name="welcome-language"
              checked={value === tag}
              onChange={(on) => {
                if (on) {
                  onPick(tag);
                }
              }}
              label={own}
              lang={tag}
              description={[local ?? null, tag === source ? t("onboarding.sourceLanguage") : null].filter((part) => part !== null).join(" · ") || undefined}
            />
          );
        })}
      </ChoiceGroup>
      {value === null ? <p className="mt-4 text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("onboarding.languageNeeded")}</p> : null}
    </WelcomeFrame>
  );
}

/**
 * A module's step: its questions on one screen, under its name.
 *
 * @param props - the frame, the project, the module, its step, what is known, the answers and the actions
 * @returns the step
 */
export function ModuleQuestionsStep({
  frame,
  project,
  installed,
  info,
  definition,
  step,
  known,
  answers,
  onAnswer,
  primary,
  onSubmit,
  onLater,
}: {
  readonly frame: StepFrame;
  readonly project: Project;
  readonly installed: readonly ModuleInfo[];
  readonly info: ModuleInfo;
  readonly definition: ModuleUiDefinition | null;
  readonly step: PlannedModuleStep;
  readonly known: OnboardingKnown;
  readonly answers: Answers;
  readonly onAnswer: (key: string, answer: FinishAnswer) => void;
  readonly primary: StepPrimary;
  readonly onSubmit: () => void;
  readonly onLater: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const module = info.id ?? "";
  const name = moduleName(info, language);
  const only = step.questions.length === 1 ? step.questions[0] : undefined;
  const look = moduleLooks(installed, language)(module);
  return (
    <WelcomeFrame
      {...frame}
      wide
      title={only === undefined ? t("onboarding.moduleTitle", { module: name }) : textOf(module, definition, only.question.title, language)}
      intro={only === undefined ? t("onboarding.moduleIntro") : only.question.description === undefined ? undefined : textOf(module, definition, only.question.description, language)}
      primary={primary}
      onSubmit={onSubmit}
      onLater={onLater}
    >
      <div className="flex flex-col gap-8">
        <p className="-mt-2 flex items-center gap-2 text-ui font-medium text-text-secondary">
          <ModuleTile icon={look.icon} color={look.color} />
          {name}
        </p>
        {step.questions.map(({ key, question }) => (
          <QuestionField
            key={key}
            questionKey={key}
            question={question}
            info={info}
            definition={definition}
            projectId={project.id}
            known={known}
            answer={answers.get(key)}
            onAnswer={(answer) => onAnswer(key, answer)}
            titled={only === undefined}
            color={look.color}
          />
        ))}
      </div>
    </WelcomeFrame>
  );
}

/**
 * One question of a module, with the input it declares.
 *
 * @param props - the question, its module, the project, what is known, the answer and its change
 * @returns the question, or nothing when its options could not be loaded
 */
function QuestionField({
  questionKey,
  question,
  info,
  definition,
  projectId,
  known,
  answer,
  onAnswer,
  titled,
  color,
}: {
  readonly questionKey: string;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  readonly question: OnboardingQuestion<any>;
  readonly info: ModuleInfo;
  readonly definition: ModuleUiDefinition | null;
  readonly projectId: string;
  readonly known: OnboardingKnown;
  readonly answer: FinishAnswer | undefined;
  readonly onAnswer: (answer: FinishAnswer) => void;
  readonly titled: boolean;
  readonly color: string;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const titleOf = useDocumentTitles();
  const repeated = useRepeatedNames(projectId);
  const language = i18n.language;
  const module = info.id ?? "";
  const ref = question.preference as PreferenceRef<unknown>;
  const [stored] = usePreference(ref, ref.definition.scope === "person" ? undefined : projectId);
  const proposed = useMemo(() => {
    try {
      return question.propose?.(known);
    } catch {
      return undefined;
    }
    // A proposal runs once, when the question is shown.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [question]);
  useEffect(() => {
    if (answer === undefined && proposed !== undefined) {
      onAnswer({ ref, value: proposed });
    }
    // Only when the question is shown.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [proposed]);
  const value = answer !== undefined ? answer.value : proposed !== undefined ? proposed : stored;
  const set = (next: unknown): void => onAnswer({ ref, value: next });
  const options = useOptions(question);
  const documents = useResource<DocumentSummary[]>(question.input.type === "documents" ? keys.documents(projectId) : null, () => getDocuments(projectId));
  const demos = useDemoResolver();
  const withScene = (options ?? [])
    .filter((option) => demos(module, option.demo) !== null || isScene(info, option.illustration))
    .map((option) => JSON.stringify(option.value));
  const chosenKeys = Array.isArray(value) ? value.map((item) => JSON.stringify(item)) : value === undefined || value === null ? [] : [JSON.stringify(value)];
  const playback = useScenePlayback(withScene, chosenKeys);

  const heading = titled ? textOf(module, definition, question.title, language) : undefined;
  const hint = titled && question.description !== undefined ? textOf(module, definition, question.description, language) : undefined;
  const wrap = (children: ReactNode, columns: boolean): ReactElement => (
    <ChoiceGroup heading={heading} hint={hint} columns={columns}>
      {children}
    </ChoiceGroup>
  );

  switch (question.input.type) {
    case "choice": {
      if (options === null) {
        return null;
      }
      if (options === undefined) {
        return <Loading />;
      }
      const multiple = question.input.multiple === true;
      const list = Array.isArray(value) ? (value as unknown[]) : [];
      const pictured = options.some((option) => option.illustration !== undefined || option.demo !== undefined);
      return wrap(
        options.map((option) => {
          const optionKey = JSON.stringify(option.value);
          const checked = multiple ? list.some((item) => JSON.stringify(item) === optionKey) : JSON.stringify(value) === optionKey;
          return (
            <ChoiceCard
              key={optionKey}
              multiple={multiple}
              name={questionKey}
              checked={checked}
              onChange={(on) => {
                if (multiple) {
                  set(on ? [...list.filter((item) => JSON.stringify(item) !== optionKey), option.value] : list.filter((item) => JSON.stringify(item) !== optionKey));
                } else if (on) {
                  set(option.value);
                }
              }}
              label={textOf(module, definition, option.label, language)}
              description={option.description === undefined ? undefined : textOf(module, definition, option.description, language)}
              picture={(() => {
                const illustration =
                  option.illustration === undefined || findIllustration(info, option.illustration) === null ? null : (
                    <Illustration module={info} name={option.illustration} color={color} playing={playback.playing === optionKey} />
                  );
                const demo = demos(module, option.demo);
                return demo === null ? illustration : <DemoPicture source={demo} playing={playback.playing === optionKey} fallback={illustration} />;
              })()}
              onFocus={() => playback.focus(optionKey)}
              onBlur={() => playback.blur(optionKey)}
              onHover={(over) => playback.hover(optionKey, over)}
            />
          );
        }),
        pictured || options.length > 3,
      );
    }
    case "documents": {
      const types = question.input.documentTypes;
      if (documents.status === "loading") {
        return <Loading />;
      }
      const own = (documents.data ?? [])
        .filter((document) => document.module === module && types.includes(document.type))
        .sort((left, right) => left.name.localeCompare(right.name, language));
      const list = Array.isArray(value) ? (value as string[]) : [];
      if (own.length === 0) {
        return wrap(<p className="text-sm text-muted-foreground">{t("onboarding.noDocuments")}</p>, false);
      }
      return wrap(
        own.map((document) => (
          <ChoiceCard
            key={document.id}
            multiple
            checked={list.includes(document.id)}
            onChange={(on) => set(on ? [...list.filter((id) => id !== document.id), document.id] : list.filter((id) => id !== document.id))}
            label={documentLabel(document, repeated, titleOf, t)}
            description={question.input.type === "documents" && question.input.pin === true && list.includes(document.id) ? t("onboarding.pinned") : undefined}
          />
        )),
        own.length > 3,
      );
    }
    case "boolean":
      return wrap(
        [true, false].map((option) => (
          <ChoiceCard
            key={String(option)}
            multiple={false}
            name={questionKey}
            checked={value === option}
            onChange={(on) => {
              if (on) {
                set(option);
              }
            }}
            label={option ? t("onboarding.yes") : t("onboarding.no")}
          />
        )),
        true,
      );
    default:
      return null;
  }
}

/**
 * Loads a choice's options once, with the shell's timeout.
 *
 * @param question - the question
 * @returns the options, `undefined` while they load, or `null` when they could not be loaded and the question is left
 *   out
 */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
function useOptions(question: OnboardingQuestion<any>): readonly OnboardingOption<unknown>[] | null | undefined {
  const source = question.input.type === "choice" ? (question.input.options as readonly OnboardingOption<unknown>[] | (() => Promise<readonly OnboardingOption<unknown>[]>)) : null;
  const [loaded, setLoaded] = useState<readonly OnboardingOption<unknown>[] | null | undefined>(() => (source === null ? null : typeof source === "function" ? undefined : source));
  useEffect(() => {
    if (typeof source !== "function") {
      return undefined;
    }
    let live = true;
    const timer = setTimeout(() => {
      if (live) {
        setLoaded((current) => (current === undefined ? null : current));
      }
    }, OPTIONS_TIMEOUT_MS);
    Promise.resolve()
      .then(() => source())
      .then(
        (options) => {
          if (live) {
            setLoaded((current) => (current === undefined ? options : current));
          }
        },
        () => {
          if (live) {
            setLoaded(null);
          }
        },
      );
    return () => {
      live = false;
      clearTimeout(timer);
    };
    // Loaded once per question.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [question]);
  return loaded;
}

/**
 * A module's own page, contained like a view: it renders in its own boundary, and when it fails, the person goes on.
 *
 * @param props - the frame, the project, the module, the page, the module's chosen activities and the actions
 * @returns the step
 */
export function ModulePageStep({
  frame,
  project,
  info,
  definition,
  page,
  activities,
  onDone,
  onLater,
}: {
  readonly frame: StepFrame;
  readonly project: Project;
  readonly info: ModuleInfo;
  readonly definition: ModuleUiDefinition | null;
  readonly page: { readonly key: string; readonly page: OnboardingPage };
  readonly activities: readonly string[];
  readonly onDone: () => void;
  readonly onLater: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const { reducedMotion } = useMotion();
  const contributions = useSlot(ONBOARDING_SLOT);
  const contribution = contributions.find((candidate) => candidate.key === page.key);
  const props: OnboardingPageProps = useMemo(
    () => ({ projectId: project.id, activities, reducedMotion, done: onDone }),
    [project.id, activities, reducedMotion, onDone],
  );
  const failed = (
    <div className="flex flex-col items-start gap-3">
      <p className="text-sm text-pretty text-muted-foreground">{t("onboarding.pageFailed", { module: moduleName(info, i18n.language) })}</p>
      <Button type="button" variant="secondary" onClick={onDone}>
        {t("welcome.continue")}
      </Button>
    </div>
  );
  return (
    <WelcomeFrame {...frame} wide title={textOf(info.id ?? "", definition, page.page.title, i18n.language)} primary={null} onLater={onLater}>
      {contribution === undefined ? failed : <ContributionOutlet contribution={contribution} load={page.page.load} props={props} fallback={failed} loading={<Loading />} />}
    </WelcomeFrame>
  );
}

/**
 * The last step: how the project is set up for the person, from the same rules the frame uses, with a way back to
 * each part.
 *
 * @param props - the frame, the project, the setup, the language, what was left, the steps and the actions
 * @returns the step
 */
export function PreviewStep({
  frame,
  project,
  installed,
  setup,
  language,
  later,
  steps,
  onChange,
  onChangeLanguage,
  primary,
  onSubmit,
  pins,
}: {
  readonly frame: StepFrame;
  readonly project: Project;
  readonly installed: readonly ModuleInfo[];
  readonly setup: Setup;
  readonly language: string | null;
  readonly later: readonly string[];
  readonly steps: readonly { readonly kind: OnboardingStepKind; readonly module: string | null }[];
  readonly onChange: (kind: OnboardingStepKind, module: string | null) => void;
  /** Opens a language step that was answered without asking, such as by a suggestion; `undefined` when none can. */
  readonly onChangeLanguage?: (() => void) | undefined;
  readonly primary: StepPrimary;
  readonly onSubmit: () => void;
  /** The documents the explorer lists above its tree once the flow is done: those pinned before, then the answers'. */
  readonly pins: readonly string[];
}): ReactElement {
  const { t, i18n } = useTranslation();
  const ui = i18n.language;
  const work = useProjectWork(project.id);
  const documents = useResource<DocumentSummary[]>(keys.documents(project.id), () => getDocuments(project.id));
  const look = moduleLooks(installed, ui);
  const computed = useMemo(() => startWork(work.documents, [...installed], project.modules, setup, language, ui), [work.documents, installed, project.modules, setup, language, ui]);
  const first = computed.mine.flatMap((entry) => entry.totals.slice(0, 2).map((total) => ({ module: entry.module, total }))).slice(0, 3);
  const has = (kind: OnboardingStepKind): boolean => steps.some((step) => step.kind === kind);
  const pinned = pins.map((id) => documents.data?.find((document) => document.id === id)).filter((document): document is DocumentSummary => document !== undefined);
  // The folders that hold the person's documents are the ones the explorer opens for them first.
  const places = useMemo(() => workPlaces(documents.data ?? [], setup, ui), [documents.data, setup, ui]);
  const placeNames = [
    ...places.places.slice(0, PLACES_SHOWN),
    ...(places.places.length > PLACES_SHOWN ? [t("onboarding.previewPlacesMore", { count: places.places.length - PLACES_SHOWN })] : []),
    ...(places.top && places.places.length > 0 ? [t("onboarding.previewTop")] : []),
  ];
  const repeated = useRepeatedNames(project.id);
  const laterNames = later.map((entry) => {
    if (entry === "language") {
      return t("onboarding.laterLanguage");
    }
    const info = installed.find((module) => module.id === entry);
    return info === undefined ? entry : moduleName(info, ui);
  });
  const numbers = new Intl.NumberFormat(ui);

  return (
    <WelcomeFrame
      {...frame}
      wide
      title={t("onboarding.previewTitle", { project: project.name })}
      intro={t("onboarding.previewIntro")}
      primary={primary}
      onSubmit={onSubmit}
    >
      <dl className="flex flex-col divide-y divide-foreground/10 rounded-[14px] border border-foreground/12 bg-background/35">
        <PreviewRow label={t("onboarding.previewWork")} onChange={has("activities") ? () => onChange("activities", null) : undefined}>
          {work.status === "loading" ? (
            <Loading />
          ) : work.documents.length === 0 ? (
            // A project that holds nothing yet has nothing done either: no check, only what comes next.
            <span className="text-sm text-pretty text-muted-foreground">{t("onboarding.previewNothingYet")}</span>
          ) : first.length === 0 ? (
            <span className="flex items-center gap-2 text-sm text-muted-foreground">
              <StateIcon state="DONE" />
              {t("onboarding.previewNothingOpen")}
            </span>
          ) : (
            <ul className="flex flex-col gap-2">
              {first.map(({ module, total }) => (
                <li key={`${module}:${total.key}`} className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-sm">
                  <ModuleTile icon={look(module).icon} color={look(module).color} />
                  <StateIcon state={total.state} />
                  <span className="figures font-semibold tabular-nums">{numbers.format(total.count)}</span>
                  <span className="min-w-0 text-pretty">{total.name ?? total.state}</span>
                </li>
              ))}
            </ul>
          )}
        </PreviewRow>
        <PreviewRow label={t("onboarding.previewAreas")} onChange={has("activities") ? () => onChange("activities", null) : undefined}>
          {setup.openAreas === null ? (
            <span className="text-sm text-muted-foreground">{t("onboarding.previewAllAreas")}</span>
          ) : setup.openAreas.length === 0 ? (
            <span className="text-sm text-muted-foreground">{t("onboarding.previewNoAreas")}</span>
          ) : (
            <ul className="flex flex-wrap gap-x-4 gap-y-2">
              {setup.openAreas.map((area) => {
                const info = installed.find((module) => module.id === area.module);
                const type = info?.documents.find((candidate) => candidate.name === area.type);
                return (
                  <li key={`${area.module}:${area.type}`} className="flex items-center gap-2 text-sm">
                    <ModuleTile icon={look(area.module).icon} color={look(area.module).color} />
                    {type === undefined ? area.type : typeName(type, ui)}
                  </li>
                );
              })}
            </ul>
          )}
          {setup.openAreas === null || setup.openAreas.length === 0 || places.places.length === 0 ? null : (
            <p className="mt-2.5 flex items-start gap-2 text-sm text-pretty text-text-secondary">
              <FolderOpen aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
              <span>{t("onboarding.previewPlaces", { places: new Intl.ListFormat(ui, { type: "conjunction" }).format(placeNames) })}</span>
            </p>
          )}
        </PreviewRow>
        {language === null ? null : (
          <PreviewRow label={t("onboarding.previewLanguage")} onChange={has("language") ? () => onChange("language", null) : onChangeLanguage}>
            <span lang={language} className="text-sm font-medium">
              {languageNames(language, ui).own}
            </span>
            {languageNames(language, ui).local === undefined ? null : <span className="ms-2 text-sm text-muted-foreground">{languageNames(language, ui).local}</span>}
          </PreviewRow>
        )}
        {pinned.length === 0 ? null : (
          <PreviewRow
            label={t("onboarding.previewPinned")}
            onChange={(() => {
              const step = steps.find((candidate) => candidate.kind === "module" && pinned.some((document) => document.module === candidate.module));
              return step === undefined ? undefined : () => onChange("module", step.module);
            })()}
          >
            <ul className="flex flex-wrap gap-x-4 gap-y-2 text-sm">
              {pinned.map((document) => (
                <li key={document.id} className="flex items-center gap-2">
                  <ModuleTile icon={look(document.module).icon} color={look(document.module).color} />
                  <DocumentName document={document} repeated={repeated} />
                </li>
              ))}
            </ul>
          </PreviewRow>
        )}
      </dl>
      {laterNames.length === 0 ? null : (
        <p className="mt-4 text-sm leading-6 text-pretty text-muted-foreground">
          {t("onboarding.previewLater", { items: new Intl.ListFormat(ui, { type: "conjunction" }).format(laterNames) })}
        </p>
      )}
    </WelcomeFrame>
  );
}

/**
 * One row of the preview: what it is about, what it shows, and a way back to change it.
 *
 * @param props - the label, the change, and the content
 * @returns the row
 */
function PreviewRow({ label, onChange, children }: { readonly label: string; readonly onChange: (() => void) | undefined; readonly children?: ReactNode }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-wrap items-start gap-x-6 gap-y-2 px-4 py-3.5 sm:flex-nowrap">
      <dt className="w-full shrink-0 pt-0.5 text-[0.8125rem] font-medium text-text-secondary sm:w-40">{label}</dt>
      <dd className="min-w-0 flex-1">{children}</dd>
      {onChange === undefined ? null : (
        <Button type="button" variant="tertiary" size="sm" className="-my-1 shrink-0" onClick={onChange} aria-label={t("onboarding.changeLabel", { part: label })}>
          {t("onboarding.change")}
        </Button>
      )}
    </div>
  );
}
