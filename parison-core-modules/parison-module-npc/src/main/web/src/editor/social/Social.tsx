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
 * The social section: the birthday, whether the player can court the character, and how it reacts to gifts. Social
 * values are one value inherited whole: a character built on an archetype shows the archetype's until "Customize",
 * and a character with nothing inherited starts its own with the first edit.
 *
 * @packageDocumentation
 */

import { stableId, useDraft, useLeftDraft, useLeftPlaces } from "@parison/module-sdk";
import { Button, Checkbox, IconButton, Input, Label, Select } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { useFocusLater } from "../../service/focus.ts";
import { customize, reset, resolve } from "../inherit/model/inheritance.ts";
import type { CharacterJson, JsonValue } from "../inherit/model/inheritance.ts";
import { CommitInput, LeftTyping, Refusal } from "../inherit/ui/CommitInput.tsx";
import { changeNow, useGuardedChange } from "../inherit/ui/guarded.ts";
import { SlotLine } from "../inherit/ui/Inherited.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";
import { slotState, startSlot } from "../inherit/ui/model/slots.ts";
import { archetypeName } from "../inherit/ui/section.ts";
import type { SectionProps } from "../inherit/ui/section.ts";

import { Birthday } from "./Birthday.tsx";
import { useWorldCalendar } from "./calendar.ts";
import { addGift, changeGift, EMPTY_SOCIAL, readSocial, REACTIONS, removeGift, setBirthday, setRomanceable } from "./model/social.ts";
import type { GiftJson, Reaction } from "./model/social.ts";

/** What the places of the gifts' fields start with. */
const GIFT = "gift:";

/** What the place of a gift's item ends with, after the gift's id. */
const ITEM = ":item";

/** The place of the gift being added among the document's drafts. */
const NEW_GIFT = "newGift";

/**
 * Shows and edits the social values of a character or archetype.
 *
 * @param props - the section's document, archetypes, cast and access
 * @returns the section
 */
export function Social(props: SectionProps): ReactElement {
  const { id, name, handle, resolution, archetypes, cast } = props;
  const t = sectionMessages.useT();
  const guarded = useGuardedChange();
  const baseId = useId();
  const focusLater = useFocusLater();
  const off = cast.social === false;
  const content = handle.content;
  const state = slotState(id, content, resolution, archetypes.lookup, "social");
  const inherited = state.kind === "inherited";
  const readOnly = props.readOnly || off || inherited;
  const social = readSocial(resolution.values.social);
  const describe = (place: string): string => {
    const parts = place.split("/");
    if (parts[2] === "gifts" && parts[3] !== undefined) {
      const gift = social.gifts.find((entry) => entry.id === parts[3]);
      return t("social.whatGift", { item: gift?.item ?? "" });
    }
    if (parts[2] === "birthday") return t("social.whatBirthday");
    return t("social.what");
  };
  const edit = (update: (current: CharacterJson) => CharacterJson, label: string): Promise<boolean> =>
    guarded(handle, (current) => update(startSlot(id, current, archetypes.lookup, "social", EMPTY_SOCIAL as unknown as JsonValue)), { label, describe });
  // Stores a typed value at once and says whether it was taken. A social value that came to be inherited meanwhile
  // takes none, so the typed text stays instead of vanishing or cutting the character off from its archetype; an
  // update says the same of a place that is gone by answering `null`.
  const store = (update: (current: CharacterJson) => CharacterJson | null, label: string): boolean =>
    changeNow(
      handle,
      (current) => {
        const started = startSlot(id, current, archetypes.lookup, "social", EMPTY_SOCIAL as unknown as JsonValue);
        return started.values?.social === undefined ? null : update(started);
      },
      label,
    );
  const birthday = social.birthday;
  // How often the person took the archetype's values here themselves: only then what they typed goes unasked.
  const [resets, setResets] = useState(0);
  const calendar = useWorldCalendar();
  const left = useLeftDraft(NEW_GIFT);
  const [typedGift, setTypedGift] = useState(left ?? "");
  // A gift being typed is added by its button alone: until then it waits with the document, counted as unsaved.
  useDraft(NEW_GIFT, typedGift.trim() === "" ? null : { flush: () => false, text: typedGift });
  // What was typed into a gift that someone else removed, or gave up for the archetype's, is asked about; what was
  // typed into one the person took away here goes with it.
  const own = inherited ? [] : social.gifts;
  const orphans = useLeftPlaces(GIFT)
    .map((place) => place.slice(0, -ITEM.length))
    .filter((gift) => own.every((each) => each.id !== gift));
  const [removedHere, setRemovedHere] = useState<readonly string[]>([]);
  if (removedHere.some((gift) => own.some((each) => each.id === gift))) setRemovedHere(removedHere.filter((gift) => own.every((each) => each.id !== gift)));
  const taken = (item: string, gift?: string): string | null =>
    social.gifts.some((other) => other.id !== gift && other.item === item) ? t("social.giftTaken", { item }) : null;
  const newGiftTaken = taken(typedGift.trim());
  const addTyped = (): void => {
    const item = typedGift.trim();
    if (item === "" || newGiftTaken !== null) return;
    let met = false;
    const added = store((current) => {
      const next = addGift(current, { id: stableId(), item, reaction: "LIKE" });
      met = readSocial(next.values?.social).gifts.length === readSocial(current.values?.social).gifts.length;
      return next;
    }, t("social.addGift"));
    if (added && !met) setTypedGift("");
  };
  const reactionOptions = REACTIONS.map((reaction) => ({ value: reaction, label: t(`social.reactions.${reaction}`) }));
  const textClass = inherited ? "text-text-secondary" : "text-foreground";
  return (
    <section aria-labelledby="social-title" className="flex max-w-2xl flex-col gap-6">
      <header className="flex flex-col gap-1">
        <h2 id="social-title" tabIndex={-1} className="outline-none text-heading text-foreground">
          {t("social.title")}
        </h2>
        {off ? <p className="text-ui text-text-secondary">{t("social.off")}</p> : null}
      </header>
      <SlotLine
        state={state}
        nameOf={(archetype) => archetypeName(archetypes, archetype, t("inherit.archetype"))}
        readOnly={props.readOnly || off}
        onCustomize={() => void guarded(handle, (current) => customize(current, resolve(id, current, archetypes.lookup), "social"), { label: t("inherit.customize"), describe })}
        onReset={() =>
          void guarded(handle, (current) => reset(current, "social"), { label: t("social.title"), describe }).then((done) => {
            if (!done) return;
            setResets((count) => count + 1);
            setRemovedHere(own.map((gift) => gift.id));
          })
        }
      />
      <Birthday
        birthday={birthday}
        calendar={calendar}
        readOnly={readOnly}
        inherited={inherited}
        resets={resets}
        textClass={textClass}
        onChange={(update, label) =>
          store((current) => {
            const next = update(readSocial(current.values?.social).birthday);
            return next === undefined ? current : setBirthday(current, next);
          }, label)
        }
      />
      <div className="flex items-center gap-2">
        <Checkbox
          id={`${baseId}-romance`}
          checked={social.romanceable}
          disabled={readOnly}
          onCheckedChange={(checked) => void edit((current) => setRomanceable(current, checked), t("social.romance", { name }))}
        />
        <Label htmlFor={`${baseId}-romance`} className={textClass}>
          {t("social.romance", { name })}
        </Label>
      </div>
      <fieldset className="flex flex-col gap-3">
        <legend className={`text-ui mb-1 font-semibold ${textClass}`}>{t("social.gifts")}</legend>
        <p className="text-caption text-text-secondary">{t("social.giftsIntro", { name })}</p>
        {social.gifts.length === 0 ? <p className="text-ui text-text-secondary">{t("social.giftsEmpty")}</p> : null}
        <ul className="flex flex-col gap-2">
          {social.gifts.map((gift) => (
            <GiftRow
              key={gift.id}
              gift={gift}
              readOnly={readOnly}
              textClass={textClass}
              reactionOptions={reactionOptions}
              check={(text) => (text.trim() === "" ? t("social.itemMissing") : taken(text.trim(), gift.id))}
              onItem={(item) =>
                store((current) => (readSocial(current.values?.social).gifts.some((each) => each.id === gift.id) ? changeGift(current, gift.id, { item }) : null), t("social.gifts"))
              }
              onReaction={(reaction) => void edit((current) => changeGift(current, gift.id, { reaction }), t("social.gifts"))}
              onRemove={() =>
                void edit((current) => removeGift(current, gift.id), t("social.removeGift", { item: gift.item })).then((done) => {
                  if (done) setRemovedHere((now) => [...now, gift.id]);
                })
              }
            />
          ))}
        </ul>
        {orphans.map((gift) => (
          <LeftTyping
            key={gift}
            place={`${GIFT}${gift}${ITEM}`}
            settled={(item) => removedHere.includes(gift) || social.gifts.some((each) => each.item === item)}
            onStore={readOnly ? null : (item) => store((current) => addGift(current, { id: stableId(), item, reaction: "LIKE" }), t("social.addGift"))}
            onAnswered={() => focusLater("social-title")}
          >
            {(typed) => t("social.giftRemoved", { item: typed.base, mine: typed.text.trim() })}
          </LeftTyping>
        ))}
        {readOnly && typedGift.trim() === "" ? null : (
          <form
            className="flex flex-col gap-1"
            onSubmit={(event) => {
              event.preventDefault();
              addTyped();
            }}
          >
            <div className="flex flex-wrap items-center gap-3">
              <Input
                className="w-56"
                value={typedGift}
                readOnly={readOnly}
                aria-label={t("social.item")}
                aria-invalid={newGiftTaken !== null ? true : undefined}
                aria-describedby={newGiftTaken !== null ? `${baseId}-taken` : undefined}
                placeholder={t("social.itemPlaceholder")}
                onChange={(event) => setTypedGift(event.target.value)}
              />
              <Button type="submit" variant="secondary" disabled={readOnly || typedGift.trim() === "" || newGiftTaken !== null}>
                {t("social.addGift")}
              </Button>
              {readOnly ? (
                <Button
                  variant="tertiary"
                  onClick={() => {
                    setTypedGift("");
                    focusLater("social-title");
                  }}
                >
                  {t("inherit.discardMine")}
                </Button>
              ) : null}
            </div>
            {inherited && !props.readOnly && !off ? <p className="text-caption text-text-secondary">{t("social.giftNotAdded")}</p> : null}
            {newGiftTaken === null ? null : <Refusal id={`${baseId}-taken`}>{newGiftTaken}</Refusal>}
          </form>
        )}
      </fieldset>
    </section>
  );
}

/** The properties of {@link GiftRow}. */
interface GiftRowProps {
  /** The gift reaction. */
  readonly gift: GiftJson;
  /** Whether it may only be looked at. */
  readonly readOnly: boolean;
  /** The text color class: muted for an inherited value. */
  readonly textClass: string;
  /** The reactions to choose from. */
  readonly reactionOptions: readonly { readonly value: string; readonly label: string }[];
  /**
   * Says why an item cannot be stored.
   *
   * @param text - the typed text
   * @returns the reason, or `null`
   */
  readonly check: (text: string) => string | null;
  /**
   * Changes the item.
   *
   * @param item - the item key
   * @returns whether it was taken
   */
  readonly onItem: (item: string) => boolean;
  /**
   * Changes the reaction.
   *
   * @param reaction - the reaction
   */
  readonly onReaction: (reaction: Reaction) => void;
  /** Removes the gift reaction. */
  readonly onRemove: () => void;
}

/**
 * One gift reaction: the item and how the character reacts.
 *
 * @param props - the gift and its steps
 * @returns the row
 */
function GiftRow({ gift, readOnly, textClass, reactionOptions, check, onItem, onReaction, onRemove }: GiftRowProps): ReactElement {
  const t = sectionMessages.useT();
  const label = reactionOptions.find((option) => option.value === gift.reaction)?.label ?? gift.reaction;
  if (readOnly) {
    return (
      <li className={`text-ui flex gap-3 ${textClass}`}>
        <span className="min-w-40">{gift.item}</span>
        <span>{label}</span>
      </li>
    );
  }
  return (
    <li className="flex flex-wrap items-start gap-3">
      <CommitInput value={gift.item} label={t("social.item")} className="w-56" check={check} onCommit={(item) => onItem(item.trim())} draftKey={`${GIFT}${gift.id}${ITEM}`} />
      <Select className="w-44" value={gift.reaction} options={reactionOptions} aria-label={t("social.reaction")} onValueChange={(value) => onReaction(value as Reaction)} />
      <IconButton label={t("social.removeGift", { item: gift.item })} icon={<X aria-hidden className="size-4" />} variant="ghost" size="compact" onClick={onRemove} />
    </li>
  );
}
