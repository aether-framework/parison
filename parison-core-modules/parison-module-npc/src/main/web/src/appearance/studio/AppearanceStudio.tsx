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
 * The appearance studio: how a character looks, usually and under conditions, built from a rig's parts or drawn as one
 * sheet, with a preview of every direction and frame.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, actionRef, openDocument, stableId, useAction, useAssetActions, useDraft, useDraftPlaces, useKeptItems, useLeftDraft } from "@parison/module-sdk";
import { Button, Input, KeptEntryItem, Label, Tabs } from "@parison/ui";
import { Plus } from "lucide-react";
import { useCallback, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode } from "react";

import type { AssetRefJson } from "../compose/compose.ts";

import { useRigs } from "./data.ts";
import type { StudioRigs } from "./data.ts";
import { LookEditor, VARIANT_FIELDS, VARIANT_PLACE } from "./LookEditor.tsx";
import { studioMessages } from "./messages.ts";
import { ALWAYS, applyStudio, draftVariant, lookOf, rigIdOf, startAppearance, studioState } from "./model/appearance.ts";
import type { AppearanceJson, LookTarget, StudioAction, StudioEnv, StudioState } from "./model/appearance.ts";
import { Portraits } from "./Portraits.tsx";
import { Preview } from "./Preview.tsx";

/** The properties of {@link AppearanceStudio}. */
export interface AppearanceStudioProps {
  /** The stored appearance, or `undefined` while the character has none. */
  readonly value: AppearanceJson | undefined;
  /**
   * Called with the whole new appearance after every change the person makes. It may answer whether the change was
   * stored, at once or as a promise, such as when the person is asked first: on `false` the studio forgets the change
   * and what it kept for it, so the next change starts from the stored appearance and never carries the declined one.
   *
   * @param value - the new appearance
   * @returns anything; `false`, at once or as a promise, says the change was not stored
   */
  readonly onChange: (value: AppearanceJson) => unknown;
  /** The character's name, for the questions the studio asks. */
  readonly characterName: string;
  /**
   * The stored portrait per expression id; the portraits section is left out when it is `undefined`.
   *
   * @defaultValue no portraits section
   */
  readonly portraits?: Readonly<Record<string, AssetRefJson>>;
  /**
   * Called after the person chooses or removes one portrait. It names only that one, so the owner changes it in the
   * portraits as they are by then: choosing a picture takes a while, and someone else may have chosen another.
   *
   * @param expression - the expression's id
   * @param portrait - the chosen picture, or `null` when the portrait goes
   * @defaultValue portraits cannot be changed
   */
  readonly onPortraitsChange?: (expression: string, portrait: AssetRefJson | null) => void;
  /**
   * Whether the portraits only show, apart from the look; a character may inherit one and own the other.
   *
   * @defaultValue the value of `readOnly`
   */
  readonly portraitsReadOnly?: boolean;
  /**
   * Shown above the portraits, such as where they come from.
   *
   * @defaultValue nothing
   */
  readonly portraitsNote?: ReactNode;
  /**
   * Whether the studio only shows the look.
   *
   * @defaultValue false
   */
  readonly readOnly?: boolean;
  /** The character's aspects by payload type, handed to other modules' preview layers; absent without a character. */
  readonly aspects?: Readonly<Record<string, unknown>>;
}

/** What the studio keeps while it is open and never stores: the looks it remembers and the locks. */
interface Session {
  /** The looks put aside by a switch of kind or rig. */
  readonly memory: StudioState["memory"];
  /** The locks of "Try another look". */
  readonly locks: StudioState["locks"];
}

/** A variant the person is making: its name and when it applies; nothing of it is stored before they add it. */
interface HalfMade {
  /** The name as typed. */
  readonly name: string;
  /** The condition, `undefined` while none is chosen. */
  readonly when?: unknown;
}

/** A variant nothing was filled in for yet. */
const BLANK: HalfMade = { name: "" };

/** The place of the half-made variant: it waits there while the studio is gone. */
const NEW_VARIANT = "lookNewVariant";

/** The place of the variants someone else deleted while the person typed in them. */
const KEPT_VARIANTS = "lookKeptVariants";

/** The tab value of the new variant's form. */
const DRAFT_TAB = "\u0000draft";

/** The tab value of the usual look. */
const USUAL_TAB = "\u0000usual";

/**
 * Shows and edits how a character looks.
 *
 * @remarks
 * Controlled: it stores nothing itself but calls `onChange` with the whole appearance. Locks and the looks put aside by
 * a switch between parts and a sheet or between rigs live only while the studio is open. A variant someone else deletes
 * while the person types in it stays, with the question whether to keep it.
 *
 * @example
 * ```tsx
 * <AppearanceStudio
 *   value={values.appearance}
 *   onChange={(appearance) => change({ appearance })}
 *   portraits={values.portraits ?? {}}
 *   onPortraitsChange={(expression, portrait) => changePortrait(expression, portrait)}
 *   characterName={name}
 * />
 * ```
 *
 * @param props - the studio's properties
 * @returns the studio
 */
export function AppearanceStudio(props: AppearanceStudioProps): ReactElement {
  const { value, onChange, characterName, readOnly = false } = props;
  const t = studioMessages.useT();
  const rigs = useRigs();
  const [session, setSession] = useState<Session>({ memory: {}, locks: [] });
  const [target, setTarget] = useState<LookTarget>(null);
  const left = useLeftDraft(NEW_VARIANT);
  const [draft, setDraft] = useState<HalfMade | null>(() => (left === undefined ? null : (JSON.parse(left) as HalfMade)));
  // The form may be put aside for another look and keeps what was filled in; it goes only once added or canceled.
  const [making, setMaking] = useState(left !== undefined);
  const begun = draft !== null && (draft.name.trim() !== "" || draft.when !== undefined);
  useDraft(NEW_VARIANT, begun ? { flush: () => false, text: JSON.stringify(draft) } : null);
  const latest = useRef<AppearanceJson | undefined>(value);
  useLayoutEffect(() => {
    latest.current = value;
  }, [value]);
  // The look a variant is brought back into when someone else took the whole look away meanwhile.
  const [last, setLast] = useState(value);
  if (value !== undefined && value !== last) setLast(value);
  const rows = useKeptItems(value?.variants ?? [], {
    place: KEPT_VARIANTS,
    restore: (variant, at) => {
      const into = latest.current ?? (last === undefined ? undefined : { ...last, variants: [] });
      return into !== undefined && onChange({ ...into, variants: [...into.variants.slice(0, at), variant, ...into.variants.slice(at).filter((each) => each.id !== variant.id)] });
    },
  });
  const kept = rows.filter((row) => row.change !== null);
  const keptRef = useRef(kept);
  useLayoutEffect(() => {
    keptRef.current = kept;
  });
  const looks = value ?? (rows.length === 0 ? undefined : last);
  useDraftPlaces(VARIANT_PLACE, readOnly ? null : rows.flatMap((row) => VARIANT_FIELDS.map((field) => `${row.entry.id}:${field}`)));
  const heading = useRef<HTMLHeadingElement>(null);
  const headingId = useId();
  const env = useMemo<StudioEnv>(() => ({ rig: rigs.rig, random: Math.random }), [rigs]);

  const dispatch = useCallback(
    (action: StudioAction): unknown => {
      const row = keptRef.current.find((each) => each.entry.id === variantOf(action));
      // A deleted variant is changed on its own: nothing of it is stored before the person keeps it.
      const appearance = row === undefined ? latest.current : looks && { ...looks, variants: [row.entry] };
      if (appearance === undefined || readOnly) return false;
      const state: StudioState = { appearance, memory: session.memory, locks: session.locks };
      const next = applyStudio(state, action, env);
      if (next === state) return true;
      const kept: Session = { memory: next.memory, locks: next.locks };
      setSession(kept);
      if (row !== undefined) {
        const variant = next.appearance.variants[0];
        if (variant === undefined) row.removed?.letGo();
        else row.change?.(variant);
        return true;
      }
      if (next.appearance !== appearance) {
        latest.current = next.appearance;
        // A declined change is undone here as well: the appearance the next change starts from, and the looks and
        // locks this one set aside, go back to what they were unless something newer replaced them meanwhile.
        const forget = (stored: unknown): void => {
          if (stored !== false) return;
          if (latest.current === next.appearance) latest.current = appearance;
          setSession((now) => (now === kept ? session : now));
        };
        const answered = onChange(next.appearance);
        if (answered instanceof Promise) void answered.then(forget, () => forget(false));
        else forget(answered);
        return answered;
      }
      return true;
    },
    [env, looks, onChange, readOnly, session],
  );

  if (looks === undefined) {
    return <EmptyStudio name={characterName} rigs={rigs} readOnly={readOnly} onStart={(appearance) => onChange(appearance)} env={env} />;
  }

  const appearance: AppearanceJson = kept.length === 0 && rows.length === looks.variants.length ? looks : { ...looks, variants: rows.map((row) => row.entry) };
  const row = target === null ? undefined : rows.find((each) => each.entry.id === target);
  const variant = row?.entry;
  const shown: LookTarget = variant === undefined ? null : target;
  const state: StudioState = { appearance, memory: session.memory, locks: session.locks };
  const look = lookOf(appearance, shown);
  const rigId = look === undefined ? "" : rigIdOf(look);
  const rig = rigs.rig(rigId);
  const tab = making ? DRAFT_TAB : (shown ?? USUAL_TAB);

  const onKeyDown = (event: KeyboardEvent<HTMLElement>): void => {
    if (!making || event.key !== "Escape" || event.defaultPrevented) return;
    event.preventDefault();
    dropDraft();
  };

  const dropDraft = (): void => {
    setDraft(null);
    setMaking(false);
  };

  const addDraft = (): void => {
    if (draft === null || draft.name.trim() === "") return;
    const made = draftVariant(looks, stableId(), draft.name.trim());
    const answer = dispatch({ kind: "addVariant", variant: { ...made, when: (draft.when ?? ALWAYS) as typeof made.when } });
    if (answer === false) return;
    dropDraft();
    setTarget(made.id);
    if (answer instanceof Promise) void answer.then((added) => (added === false ? setDraft((now) => now ?? draft) : undefined));
  };

  const editor = <LookEditor state={state} target={shown} rigs={rigs} readOnly={readOnly} characterName={characterName} dispatch={dispatch} onRemoved={() => setTarget(null)} />;

  return (
    <section className="flex flex-col gap-4" aria-labelledby={headingId} onKeyDown={onKeyDown}>
      <h2 ref={heading} tabIndex={-1} id={headingId} className="text-title text-foreground outline-none">
        {variant === undefined ? t("question", { name: characterName }) : t("questionVariant", { name: characterName, variant: variant.name })}
      </h2>
      <Tabs.Root
        value={tab}
        onValueChange={(next) => {
          if (next === DRAFT_TAB) {
            if (!readOnly) setMaking(true);
            return;
          }
          setMaking(false);
          setTarget(next === USUAL_TAB ? null : next);
        }}
      >
        <Tabs.List aria-label={t("looks", { name: characterName })}>
          <Tabs.Trigger value={USUAL_TAB}>{t("usual")}</Tabs.Trigger>
          {appearance.variants.map((each) => (
            <Tabs.Trigger key={each.id} value={each.id}>
              {each.name}
            </Tabs.Trigger>
          ))}
          {readOnly && !making ? null : (
            <Tabs.Trigger value={DRAFT_TAB}>
              <Plus aria-hidden className="size-4" />
              {t("addVariant")}
            </Tabs.Trigger>
          )}
        </Tabs.List>
        <Tabs.Content value={tab} className="mt-4">
          {making ? (
            <DraftForm draft={draft ?? BLANK} readOnly={readOnly} takeFocus={!begun} onDraft={setDraft} onAdd={addDraft} onCancel={dropDraft} />
          ) : (
            <div className="grid gap-6 lg:grid-cols-[minmax(0,20rem)_minmax(0,44rem)]">
              <Preview appearance={appearance} target={shown} rig={rig} guide={{ rigId, rigName: rigs.list.find((each) => each.id === rigId)?.name ?? "", characterName }} aspects={props.aspects} />
              {row === undefined ? editor : (
                <KeptEntryItem
                  key={row.key}
                  as="div"
                  row={row}
                  canEdit={!readOnly}
                  onGone={() => {
                    setTarget(null);
                    heading.current?.focus();
                  }}
                >
                  {editor}
                </KeptEntryItem>
              )}
            </div>
          )}
        </Tabs.Content>
      </Tabs.Root>
      {props.portraits === undefined ? null : (
        <>
          {props.portraitsNote}
          <Portraits characterName={characterName} portraits={props.portraits} onChange={props.onPortraitsChange} readOnly={(props.portraitsReadOnly ?? readOnly) || props.onPortraitsChange === undefined} />
        </>
      )}
    </section>
  );
}

/**
 * Names the variant a change is about.
 *
 * @param action - the change
 * @returns the variant's id, or `null` for a change of the usual look or of the look as a whole
 */
function variantOf(action: StudioAction): LookTarget {
  if ("target" in action) return action.target;
  return "id" in action ? action.id : null;
}

/** The properties of {@link EmptyStudio}. */
interface EmptyStudioProps {
  /** The character's name. */
  readonly name: string;
  /** The project's rigs. */
  readonly rigs: StudioRigs;
  /** Whether nothing can be started. */
  readonly readOnly: boolean;
  /** What the studio reads rigs with. */
  readonly env: StudioEnv;
  /**
   * Called with the first look.
   *
   * @param appearance - the new appearance
   */
  readonly onStart: (appearance: AppearanceJson) => void;
}

/**
 * Makes an empty rig under a name and says its id, `core.npc.rig_create`.
 */
export const RIG_CREATE = actionRef<{ readonly name: string }, { readonly id: string }>("core.npc.rig_create", 1);

/**
 * Offers the first look: from the parts of the first rig, or one drawn sheet over it; without a rig, offers to make one
 * and opens it in the rig editor.
 *
 * @param props - the properties
 * @returns the empty studio
 */
function EmptyStudio({ name, rigs, readOnly, env, onStart }: EmptyStudioProps): ReactElement {
  const t = studioMessages.useT();
  const { pickAsset } = useAssetActions();
  const first = rigs.list[0];
  const noRig = first === undefined && !rigs.loading;
  const blocked = readOnly || first === undefined;
  const makeRig = useAction(RIG_CREATE);
  const [making, setMaking] = useState(false);
  const [rigProblem, setRigProblem] = useState<string | null>(null);
  const make = async (): Promise<void> => {
    if (making) return;
    setMaking(true);
    setRigProblem(null);
    try {
      const created = await makeRig.run({ name: t("start.rigName") });
      openDocument(created.id);
    } catch (error: unknown) {
      setRigProblem(t("start.rigFailed", { reason: error instanceof Error ? error.message : String(error) }));
    } finally {
      setMaking(false);
    }
  };
  const start = async (sheet: boolean): Promise<void> => {
    if (first === undefined) return;
    const layered = startAppearance(first.id, first.content);
    if (!sheet) {
      onStart(layered);
      return;
    }
    const picked = await pickAsset({ kind: "image", title: t("sheet.pickTitle", { name }) });
    if (picked === null) return;
    onStart(applyStudio(studioState(layered), { kind: "toSheet", target: null, sheet: picked }, env).appearance);
  };
  return (
    <section className="flex max-w-prose flex-col gap-3 rounded-xl border border-border p-6">
      <h2 className="text-heading text-foreground">{t("start.title", { name })}</h2>
      <p className="text-ui text-text-secondary">{noRig ? t("start.noRig") : t("start.body")}</p>
      <div className="flex flex-wrap gap-2">
        {noRig && !readOnly ? (
          <Button variant="primary" aria-busy={making || undefined} disabled={making} onClick={() => void make()}>
            {t("start.makeRig")}
          </Button>
        ) : null}
        <Button variant={noRig && !readOnly ? "secondary" : "primary"} disabled={blocked} onClick={() => void start(false)}>
          {t("start.layered")}
        </Button>
        <Button variant="secondary" disabled={blocked} onClick={() => void start(true)}>
          {t("start.sheet")}
        </Button>
      </div>
      {rigProblem === null ? null : (
        <p role="alert" className="text-ui text-destructive">
          {rigProblem}
        </p>
      )}
    </section>
  );
}

/** The properties of {@link DraftForm}. */
interface DraftFormProps {
  /** The half-made variant. */
  readonly draft: HalfMade;
  /** Whether nothing can be added now. */
  readonly readOnly: boolean;
  /** Whether the name takes the focus when the form opens. */
  readonly takeFocus: boolean;
  /**
   * Called with the changed half-made variant.
   *
   * @param draft - the changed variant
   */
  readonly onDraft: (draft: HalfMade) => void;
  /** Called when the person adds the variant. */
  readonly onAdd: () => void;
  /** Called when the person drops it. */
  readonly onCancel: () => void;
}

/**
 * The form of a new variant: nothing is stored until the person adds it; the studio drops it on Esc.
 *
 * @param props - the properties
 * @returns the form
 */
function DraftForm({ draft, readOnly, takeFocus, onDraft, onAdd, onCancel }: DraftFormProps): ReactElement {
  const t = studioMessages.useT();
  const nameId = useId();
  const hintId = useId();
  const empty = draft.name.trim() === "";
  return (
    <form
      className="flex max-w-prose flex-col gap-4"
      aria-labelledby={`${nameId}-title`}
      aria-describedby={hintId}
      onSubmit={(event) => {
        event.preventDefault();
        onAdd();
      }}
    >
      <h3 id={`${nameId}-title`} className="text-heading text-foreground">
        {t("draft.title")}
      </h3>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={nameId}>{t("variant.name")}</Label>
        <Input
          id={nameId}
          autoFocus={takeFocus}
          value={draft.name}
          readOnly={readOnly}
          placeholder={t("draft.namePlaceholder")}
          onChange={(event) => onDraft({ ...draft, name: event.target.value })}
        />
      </div>
      <ProvidedOutlet
        slot="core.world/condition-field@1"
        props={{ value: draft.when, onChange: (when: unknown) => onDraft({ ...draft, when }), question: t("variant.when"), readOnly }}
      />
      <p id={hintId} className="text-caption text-text-secondary">
        {t("draft.hint")}
      </p>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" disabled={empty || readOnly} disabledReason={empty ? t("variant.nameMissing") : undefined}>
          {t("draft.add")}
        </Button>
        <Button type="button" variant="secondary" onClick={onCancel}>
          {t("draft.cancel")}
        </Button>
      </div>
    </form>
  );
}
