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
 * The part of the settings panel that holds for every scene of the project: who stands in for the player and how
 * much the game shows.
 *
 * @packageDocumentation
 */

import { conflictsAt, useModuleDocument } from "@parison/module-sdk";
import type { DocumentConflict } from "@parison/module-sdk";
import { Button, Combobox, IconButton, Input, Label } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { Hint } from "../details/editors/Hint.tsx";
import { messages } from "../messages.ts";
import { useCharacter, useCharacters } from "../start/useWho.ts";
import { LARGEST_SIDE, pictureFor, playerIn, PROJECT_SETTINGS, sizeFrom, withPicture, withPlayer } from "./project.ts";
import type { EngineOffer, PictureSize, ProjectSettingsJson } from "./project.ts";
import { useProjectSettings } from "./useProjectSettings.ts";

/** What the fields work on. */
interface FieldsProps {
  /** The settings as they are now. */
  readonly settings: ProjectSettingsJson;
  /** The engines add-ons export to. */
  readonly offers: readonly EngineOffer[];
  /** Whether the person may change them now. */
  readonly canEdit: boolean;
  /** Changes the settings, with the label of the change. */
  readonly change: (update: (settings: ProjectSettingsJson) => ProjectSettingsJson, label: string) => void;
  /** Where the person's change and someone else's met. */
  readonly conflicts: readonly DocumentConflict[];
}

/**
 * Shows and changes what every scene of the project shares; while the settings cannot be had, it says so, and
 * scenes go on with 16:9 and a gray figure.
 *
 * @returns the section
 */
export function ProjectSettingsSection(): ReactElement {
  const t = messages.useT();
  const id = useId();
  const { read, offers } = useProjectSettings();
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3 border-t border-border pt-4">
      <h3 id={id} className="text-ui font-semibold text-foreground">
        {t("settings.project.heading")}
      </h3>
      {read.status === "ready" ? (
        <Opened key={read.id} id={read.id} listed={read.settings} offers={offers} />
      ) : read.status === "failed" ? (
        <Failed retry={read.retry} />
      ) : (
        <Hint>{t(read.status === "loading" ? "settings.project.reading" : "settings.project.none")}</Hint>
      )}
    </section>
  );
}

/**
 * Says that the settings could not be read, with a way to try again.
 *
 * @param props - how to try again
 * @returns the note
 */
function Failed({ retry }: { readonly retry: () => void }): ReactElement {
  const t = messages.useT();
  return (
    <div className="flex flex-wrap items-center gap-2">
      <Hint problem>{t("settings.project.failed")}</Hint>
      <Button type="button" variant="secondary" size="sm" onClick={retry}>
        {t("settings.project.retry")}
      </Button>
    </div>
  );
}

/**
 * Opens the settings document, so that changes merge with other people's; until it is open, shows what was listed.
 *
 * @param props - the document and what was listed of it
 * @returns the fields
 */
function Opened({ id, listed, offers }: { readonly id: string; readonly listed: ProjectSettingsJson; readonly offers: readonly EngineOffer[] }): ReactElement {
  const opened = useModuleDocument(PROJECT_SETTINGS, id);
  if (opened.status === "failed") return <Failed retry={opened.retry} />;
  if (opened.status !== "ready") return <Fields settings={listed} offers={offers} canEdit={false} change={() => undefined} conflicts={[]} />;
  const { document } = opened;
  return (
    <Fields
      settings={document.content}
      offers={offers}
      canEdit={document.canEdit}
      change={(update, label) => void document.change(update, { label })}
      conflicts={document.conflicts}
    />
  );
}

/**
 * The two settings.
 *
 * @param props - the settings and how to change them
 * @returns the fields
 */
function Fields(props: FieldsProps): ReactElement {
  return (
    <div className="flex flex-col gap-4">
      <PlayerField {...props} />
      <PictureField {...props} />
    </div>
  );
}

/**
 * Who stands in for the player.
 *
 * @param props - the settings and how to change them
 * @returns the field
 */
function PlayerField({ settings, canEdit, change, conflicts }: FieldsProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const { found } = useCharacters();
  const player = playerIn(settings);
  const chosen = useCharacter(player ?? null);
  const options = found.state === "ready" ? found.value.map((each) => ({ value: each.id, label: each.name === "" ? t("speaker.unnamed") : each.name })) : [];
  const nameOf = (value: unknown): string => {
    const document = playerIn({ player: value });
    return document === undefined ? t("settings.project.nobody") : (options.find((option) => option.value === document)?.label ?? t("settings.project.someone"));
  };
  const pick = (document: string | undefined): void => change((now) => withPlayer(now, document), t("settings.project.changePlayer"));
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id}>{t("settings.project.player")}</Label>
      <div className="flex items-center gap-1">
        <Combobox id={id} value={player ?? null} options={options} placeholder={t("settings.project.playerPick")} disabled={!canEdit || found.state !== "ready"} className="w-56" onValueChange={pick} />
        {canEdit && player !== undefined ? <IconButton size="compact" label={t("settings.project.nobody")} icon={<X aria-hidden />} onClick={() => pick(undefined)} /> : null}
      </div>
      {found.state === "absent" ? (
        <Hint>{t("settings.project.noCharacters")}</Hint>
      ) : player === undefined ? (
        <Hint>{t("settings.project.nobodyHint")}</Hint>
      ) : chosen !== null && chosen.state === "missing" ? (
        <Hint problem>{t("settings.project.playerGone")}</Hint>
      ) : found.state === "loading" ? (
        <Hint>{t("settings.project.charactersLoading")}</Hint>
      ) : null}
      <Conflicts conflicts={conflictsAt(conflicts, ["player"])} describe={nameOf} />
    </div>
  );
}

/**
 * How much the game shows: typed, or taken from an engine; a typed size is kept while it is no size yet.
 *
 * @param props - the settings and how to change them
 * @returns the field
 */
function PictureField({ settings, offers, canEdit, change, conflicts }: FieldsProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const found = pictureFor(settings, offers);
  const [draft, setDraft] = useState<{ readonly width: string; readonly height: string } | null>(null);
  const shown = draft ?? { width: String(found.size.width), height: String(found.size.height) };
  const typed = draft === null ? undefined : sizeFrom(draft.width, draft.height);
  const take = (size: PictureSize | undefined): void => change((now) => withPicture(now, size), t("settings.project.changePicture"));
  const commit = (): void => {
    if (draft === null || typed === undefined) return;
    setDraft(null);
    if (found.from !== "person" || typed.width !== found.size.width || typed.height !== found.size.height) take(typed);
  };
  const side = (axis: "width" | "height"): ReactElement => (
    <Input
      id={`${id}-${axis}`}
      type="number"
      inputMode="numeric"
      min={1}
      max={LARGEST_SIDE}
      step={1}
      aria-label={t(`settings.project.${axis}`)}
      aria-invalid={draft !== null && typed === undefined}
      aria-describedby={`${id}-hint`}
      disabled={!canEdit}
      value={shown[axis]}
      className="w-24 font-mono tabular-nums"
      onChange={(event) => setDraft({ ...shown, [axis]: event.target.value })}
      onBlur={commit}
      onKeyDown={(event) => {
        if (event.key === "Enter") commit();
        if (event.key === "Escape" && draft !== null) {
          event.stopPropagation();
          setDraft(null);
        }
      }}
    />
  );
  const size = (each: PictureSize): string => `${String(each.width)} × ${String(each.height)}`;
  return (
    <fieldset className="flex flex-col gap-1.5" aria-describedby={`${id}-hint`}>
      <legend className="text-ui mb-1.5 text-foreground">{t("settings.project.picture")}</legend>
      <div className="text-ui flex flex-wrap items-center gap-2 text-text-secondary">
        {side("width")}
        <span aria-hidden>×</span>
        {side("height")}
        <span>{t("settings.project.pixels")}</span>
      </div>
      <div id={`${id}-hint`}>
        {draft !== null && typed === undefined ? (
          <Hint problem>{t("settings.project.badSize", { largest: String(LARGEST_SIDE) })}</Hint>
        ) : (
          <Hint>{found.from === "person" ? t("settings.project.chosen") : found.from === "engine" ? t("settings.project.engine", { engine: found.offer.title.en ?? found.offer.format }) : t("settings.project.assumed")}</Hint>
        )}
      </div>
      {canEdit ? (
        <div className="flex flex-wrap gap-2">
          {found.from === "person" ? (
            <Button type="button" variant="secondary" size="sm" onClick={() => take(undefined)}>
              {t("settings.project.forget")}
            </Button>
          ) : null}
          {found.from === "assumed"
            ? found.offers.map((offer) =>
                offer.picture === undefined ? null : (
                  <Button key={offer.format} type="button" variant="secondary" size="sm" onClick={() => take(offer.picture)}>
                    {t("settings.project.offer", { engine: offer.title.en ?? offer.format, width: String(offer.picture.width), height: String(offer.picture.height) })}
                  </Button>
                ),
              )
            : null}
        </div>
      ) : null}
      <Conflicts conflicts={conflictsAt(conflicts, ["picture"])} describe={(value) => { const each = pictureFor({ picture: value }, []); return each.from === "person" ? size(each.size) : t("settings.project.noSize"); }} />
    </fieldset>
  );
}

/**
 * Says where someone else changed the same setting at the same time, and lets the person decide.
 *
 * @param props - the conflicts and how their values read
 * @returns the notes, or nothing
 */
function Conflicts({ conflicts, describe }: { readonly conflicts: readonly DocumentConflict[]; readonly describe: (value: unknown) => string }): ReactElement | null {
  const t = messages.useT();
  if (conflicts.length === 0) return null;
  return (
    <>
      {conflicts.map((conflict) => (
        <div key={conflict.id} className="flex flex-col gap-1.5">
          <Hint problem>{t("settings.project.sameTime", { name: conflict.by?.displayName ?? t("settings.project.someone"), theirs: describe(conflict.theirs) })}</Hint>
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="secondary" size="sm" onClick={() => conflict.keepMine()}>
              {t("settings.project.keepMine")}
            </Button>
            <Button type="button" variant="secondary" size="sm" onClick={() => conflict.takeTheirs()}>
              {t("settings.project.takeTheirs")}
            </Button>
          </div>
        </div>
      ))}
    </>
  );
}
