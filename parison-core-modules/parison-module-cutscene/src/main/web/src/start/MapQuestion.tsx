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
 * Asks where the scene plays, and lists what has to be chosen again before the scene moves to another map.
 *
 * @packageDocumentation
 */

import { useModuleDocuments, useService } from "@parison/module-sdk";
import { Button, Combobox, Dialog } from "@parison/ui";
import { MapPin } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { SCENE_DOCUMENT } from "../scene/document.ts";
import { Hint } from "../details/editors/Hint.tsx";
import { changeMap, leftOver, pairsOf } from "./changeMap.ts";
import { namesOn } from "./places.ts";
import { Row } from "./Row.tsx";
import { sceneMap, useMaps } from "./useMaps.ts";

/** The most steps listed by name before the rest is counted. */
const MOST_LISTED = 6;

/** The value that takes the map away. */
const NONE = "";

/** A move to another map that waits for a yes. */
interface Move {
  /** The map the scene leaves. */
  readonly from: string;
  /** The map it goes to. */
  readonly to: string;
  /** Which places go along; `null` while they could not be read. */
  readonly pairs: ReadonlyMap<string, string> | null;
}

/**
 * Asks where the scene plays.
 *
 * @param props - the scene, and whether it is still empty
 * @returns the question
 */
export function MapQuestion({ id, name, scene, kinds, canEdit, edit, say, nameOf, first }: PlaceProps & { readonly first: boolean }): ReactElement {
  const t = messages.useT();
  const found = useMaps();
  const service = useService("core.map/maps@1", "^1.1");
  const scenes = useModuleDocuments(SCENE_DOCUMENT);
  const [move, setMove] = useState<Move | null>(null);
  const [reads, setReads] = useState(false);
  const now = sceneMap(scene);
  const maps = found.state === "ready" ? found.value : [];
  const named = (map: string): string | undefined => maps.find((each) => each.id === map)?.name;
  const gone = now !== null && found.state === "ready" && named(now) === undefined;
  const put = (to: string | null, pairs: ReadonlyMap<string, string> | null): void => void edit(changeMap(now, to, kinds, pairs));
  const choose = async (to: string | null): Promise<void> => {
    if (to === now) return;
    const left = leftOver(scene, kinds, new Map());
    if (now === null || to === null || (left.steps.length === 0 && left.cast.length === 0 && !left.trigger)) return put(to, null);
    setReads(true);
    let pairs: Move["pairs"] = null;
    try {
      if (service !== null) pairs = pairsOf((await namesOn(service, now)).names, (await namesOn(service, to)).names);
    } catch {
      // The person is told that the places could not be compared, and decides.
    }
    setReads(false);
    setMove({ from: now, to, pairs });
  };
  // What a scene beside this one is called and where it plays, for a scene that goes on there.
  const neighbor = now !== null || scenes.status !== "ready" ? undefined : scenes.documents.findLast((each) => each.id !== id && named(sceneMap(each.content) ?? "") !== undefined);
  const there = neighbor === undefined ? null : sceneMap(neighbor.content);
  const lower = name.toLocaleLowerCase();
  const told = now === null ? maps.filter((each) => each.name.length > 2 && lower.includes(each.name.toLocaleLowerCase())).slice(0, 3) : [];
  const left = move === null ? null : leftOver(scene, kinds, move.pairs ?? new Map());
  const lines = left === null ? [] : [...left.steps.flatMap((step) => scene.steps.filter((each) => each.id === step).map(say)), ...left.cast.map((member) => t("map.startOf", { name: nameOf(member).text })), ...(left.trigger ? [t("map.trigger")] : [])];
  return (
    <Row icon={MapPin} label={t("map.question")} first={first} open={now === null} value={now === null ? t("map.open") : (named(now) ?? t(gone ? "form.goneDocument" : found.state === "loading" ? "speaker.loading" : "map.kept"))}>
      {found.state === "absent" ? (
        <Hint>{t(now === null ? "map.absent" : "form.mapsAbsent")}</Hint>
      ) : (
        <Combobox
          aria-label={t("map.question")}
          value={now}
          disabled={!canEdit || reads}
          placeholder={t("map.choose")}
          emptyText={t(found.state === "ready" ? "map.none" : found.state === "failed" ? "map.failed" : "speaker.loading")}
          aria-invalid={gone || undefined}
          className="w-full max-w-80"
          options={[
            ...(now !== null && named(now) === undefined ? [{ value: now, label: t(gone ? "form.goneDocument" : found.state === "loading" ? "speaker.loading" : "map.kept"), disabled: true }] : []),
            ...maps.map((each) => ({ value: each.id, label: each.name === "" ? t("form.unnamed") : each.name })),
            ...(now === null ? [] : [{ value: NONE, label: t("map.leaveOpen") }]),
          ]}
          onValueChange={(picked) => void choose(picked === NONE ? null : picked)}
        />
      )}
      {gone ? <Hint problem>{t("map.gone")}</Hint> : null}
      {found.state === "failed" ? (
        <div className="flex flex-wrap items-center gap-2">
          <Hint problem>{t("map.failed")}</Hint>
          <Button type="button" variant="secondary" size="sm" onClick={found.retry}>
            {t("map.again")}
          </Button>
        </div>
      ) : null}
      {canEdit && (told.length > 0 || there !== null) ? (
        <div className="flex flex-wrap gap-2">
          {told.map((each) => (
            <Button key={each.id} type="button" variant="secondary" size="sm" onClick={() => void choose(each.id)}>
              {t("map.here", { name: each.name })}
            </Button>
          ))}
          {there === null || neighbor === undefined || told.some((each) => each.id === there) ? null : (
            <Button type="button" variant="secondary" size="sm" onClick={() => void choose(there)}>
              {t("map.same", { map: named(there) ?? "", scene: neighbor.name })}
            </Button>
          )}
        </div>
      ) : null}
      <Dialog
        open={move !== null}
        onOpenChange={(open) => {
          if (!open) setMove(null);
        }}
        title={t("map.move", { name: move === null ? "" : (named(move.to) ?? "") })}
        description={t(move?.pairs === null ? "map.unread" : lines.length === 0 ? "map.allAlong" : "map.notAlong")}
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setMove(null)}>
              {t("map.stay")}
            </Button>
            <Button
              type="button"
              variant="primary"
              onClick={() => {
                if (move !== null) void edit(changeMap(move.from, move.to, kinds, move.pairs));
                setMove(null);
              }}
            >
              {t(move?.pairs === null ? "map.onlyMap" : "map.doMove")}
            </Button>
          </>
        }
      >
        {lines.length === 0 || move?.pairs === null ? null : (
          <ul className="text-ui flex list-disc flex-col gap-1 ps-5 text-foreground">
            {lines.slice(0, MOST_LISTED).map((line, index) => (
              <li key={index}>{line}</li>
            ))}
            {lines.length > MOST_LISTED ? <li>{t("map.more", { count: lines.length - MOST_LISTED })}</li> : null}
          </ul>
        )}
      </Dialog>
    </Row>
  );
}
