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
 * The play-through: the conversation as the player meets it, the answers on offer and why others are not, and what
 * the game remembers on the way.
 *
 * @packageDocumentation
 */

import { useEditorContext, useLanguage } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import type { LocalizedTextJson } from "@parison-api/core.world";
import { useEffect, useId, useRef } from "react";
import type { ReactElement } from "react";
import { messages } from "../messages.ts";
import { useHere } from "../outline/here/here.ts";
import type { DialogPlace } from "../outline/tools.ts";
import { beatsOf, startOf } from "./transcript.ts";
import type { Beat } from "./transcript.ts";
import { usePlay, usePlayTexts } from "./usePlay.ts";
import type { Play } from "./usePlay.ts";
import { remembered } from "./remembered.ts";
import type { RememberedRow } from "./remembered.ts";
import type { PlayOption, Played, PlayValue } from "./wire.ts";

/**
 * Picks the words of a module or of World in the person's language.
 *
 * @param text - the words
 * @param language - the language
 * @returns the words
 */
function said(text: LocalizedTextJson, language: string): string {
  return text.translations[language] ?? text.text;
}

/**
 * Plays the conversation on the screen.
 *
 * @param props - the conversation editor's place
 * @returns the play-through
 */
export function PlayView(props: DialogPlace): ReactElement {
  const t = messages.useT();
  const id = useId();
  const { document } = useEditorContext();
  const textOf = usePlayTexts(document.id);
  const at = useHere(props.tools.here, (state) => state.at);
  const here = startOf(at, props.dialog.nodes);
  const play = usePlay(props.dialog);
  const { from } = play;
  const { played } = play;
  const beats = played === null ? [] : beatsOf(played, props.dialog.nodes);
  const spoken = beats.findLast((beat) => beat.is === "line");
  const words = spoken === undefined ? undefined : textOf(spoken.slot);
  const last =
    spoken === undefined
      ? ""
      : `${spoken.speaker === undefined ? t("play.narrator") : props.nameOf(spoken.speaker).text}: ${words === undefined || words === "" ? t("play.noWords") : words}`;
  return (
    <div className="flex flex-col gap-6 lg:flex-row lg:items-start">
      <section aria-labelledby={`${id}said`} className="flex min-w-0 max-w-prose flex-1 flex-col gap-4">
        <div className="flex flex-col gap-1">
          <h2 id={`${id}said`} className="text-heading text-foreground">
            {t("play.transcript")}
          </h2>
          <p className="text-ui text-text-secondary">{t("play.intro")}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button variant="secondary" size="sm" onClick={play.restart} disabled={play.picks.length === 0}>
            {t("play.restart")}
          </Button>
          <Button variant="tertiary" size="sm" onClick={play.back} disabled={play.picks.length === 0}>
            {t("play.back")}
          </Button>
          {from === undefined ? (
            <Button variant="tertiary" size="sm" onClick={() => play.startAt(here ?? undefined)} disabled={here === null}>
              {t("play.fromHere")}
            </Button>
          ) : (
            <Button variant="tertiary" size="sm" onClick={() => play.startAt(undefined)}>
              {t("play.fromStart")}
            </Button>
          )}
          <Button variant="tertiary" size="sm" onClick={play.goOn} disabled={played === null} title={t("play.goOnHint")}>
            {t("play.goOn")}
          </Button>
          <Button variant="tertiary" size="sm" onClick={play.reset} disabled={!play.goesOn && from === undefined && play.picks.length === 0}>
            {t("play.reset")}
          </Button>
        </div>
        {play.goesOn ? (
          <p role="status" className="text-caption text-text-secondary">
            {t("play.goesOn")}
          </p>
        ) : null}
        {play.failure === null ? null : (
          <p role="alert" className="text-ui text-state-problem-text">
            {t("play.failed", { reason: play.failure })}
          </p>
        )}
        {played === null ? (
          <p role="status" className="text-ui text-text-secondary">
            {t("play.running")}
          </p>
        ) : (
          <>
            <ol className="flex flex-col gap-3" aria-busy={play.running}>
              {beats.map((beat, index) => (
                <li key={`${index}:${beat.is}`}>
                  <BeatView beat={beat} place={props} words={textOf(beat.is === "note" ? undefined : beat.slot)} />
                </li>
              ))}
            </ol>
            <Stop played={played} play={play} textOf={textOf} last={last} />
          </>
        )}
      </section>
      {played === null ? null : <Remembered played={played} />}
    </div>
  );
}

/** The notes the play-through has words for. */
const NOTES = ["picked-maybe", "no-answer", "module-off", "unknown-node", "unreadable", "unknown-change", "call", "not-counted", "unsure"] as const;

/** The properties of {@link BeatView}. */
interface BeatProps {
  /** What is shown. */
  readonly beat: Beat;
  /** The conversation editor's place. */
  readonly place: DialogPlace;
  /** The stored words of a line or answer, if any. */
  readonly words: string | undefined;
}

/**
 * Shows one line, answer or note of the play-through.
 *
 * @param props - the beat
 * @returns the beat
 */
function BeatView({ beat, place, words }: BeatProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  if (beat.is === "note") {
    const why = NOTES.find((each) => each === beat.note.why) ?? "other";
    return (
      <p className="rounded-md bg-state-outdated-wash px-3 py-2 text-caption text-state-outdated-text">
        {t(`play.note.${why}`)}
        {beat.note.reason === undefined ? null : <> {said(beat.note.reason, language)}</>}
      </p>
    );
  }
  const who = beat.is === "answer" ? t("play.you") : beat.speaker === undefined ? t("play.narrator") : place.nameOf(beat.speaker).text;
  return (
    <p className={beat.is === "answer" ? "pl-6 text-reading text-foreground" : "text-reading text-foreground"}>
      <span className="block text-caption text-text-secondary">{who}</span>
      {words === undefined || words === "" ? <span className="text-text-secondary italic">{t("play.noWords")}</span> : words}
    </p>
  );
}

/** The properties of {@link Stop}. */
interface StopProps {
  /** The server's answer. */
  readonly played: Played;
  /** The play-through. */
  readonly play: Play;
  /**
   * Reads stored words.
   *
   * @param slot - the text's name
   * @returns the words, or `undefined`
   */
  readonly textOf: (slot: string | undefined) => string | undefined;
  /** The last line said, with who says it, read out with where the play-through stands; empty when none was said. */
  readonly last: string;
}

/**
 * Says where the play-through stands, and offers the ways on.
 *
 * @param props - the answer and the play-through
 * @returns where it stands
 */
function Stop({ played, play, textOf, last }: StopProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const id = useId();
  const area = useRef<HTMLElement>(null);
  const picked = useRef(false);
  const { stop } = played;
  useEffect(() => {
    // After an answer the button picked may be gone; the focus moves to the first way on, or to where it stands.
    if (!picked.current) return;
    picked.current = false;
    const first = area.current?.querySelector<HTMLElement>("li button:not([disabled])") ?? area.current?.querySelector<HTMLElement>("h3");
    first?.focus();
  }, [played]);
  const node = stop.node;
  const question: Record<string, string> = {
    choice: t("play.choose"),
    ask: t("play.ask"),
    call: t("play.call"),
    end: t("play.end"),
    over: t("play.over"),
    nowhere: t("play.nowhere"),
    loop: t("play.loop"),
    "too-long": t("play.tooLong"),
  };
  const nameOf = (option: PlayOption): string => {
    if (option.outcome === "*continue") return t("play.continue");
    if (option.outcome === "*none") return t("play.none");
    if (option.outcome === "then") return t("play.then");
    if (option.outcome === "otherwise") return t("play.otherwise");
    const words = textOf(option.text);
    return words === undefined || words === "" ? t("play.noWords") : words;
  };
  const state: Record<PlayOption["state"], string | null> = { offered: null, maybe: t("play.maybe"), "not-now": t("play.notNow"), taken: t("play.taken") };
  return (
    <section ref={area} aria-labelledby={`${id}stop`} className="flex flex-col gap-3 border-t border-border pt-4">
      <h3 id={`${id}stop`} className="text-ui text-foreground outline-none" tabIndex={-1}>
        {question[stop.why] ?? t("play.unknownStop")}
      </h3>
      <p className="sr-only" aria-live="polite">
        {last === "" ? "" : `${last} `}
        {question[stop.why] ?? t("play.unknownStop")}
      </p>
      {stop.options.length === 0 || node === undefined ? null : (
        <ul className="flex flex-col gap-2">
          {stop.options.map((option) => {
            const open = option.state === "offered" || option.state === "maybe";
            const label = state[option.state];
            return (
              <li key={option.outcome} className="flex flex-col gap-1">
                <Button
                  variant={open ? "secondary" : "tertiary"}
                  className="justify-start text-left whitespace-normal"
                  disabled={!open}
                  aria-disabled={play.running || undefined}
                  onClick={() => {
                    if (play.running) return;
                    picked.current = true;
                    play.pick({ node, outcome: option.outcome });
                  }}
                >
                  {nameOf(option)}
                </Button>
                {label === null && option.explanation === undefined ? null : (
                  <p className="pl-3 text-caption text-text-secondary">
                    {label === null ? null : <span className="text-foreground">{label}. </span>}
                    {option.explanation === undefined ? null : said(option.explanation.reason, language)}
                  </p>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}

/**
 * Shows what the game remembers where the play-through stands, what the conversation changed first.
 *
 * @param props - the server's answer
 * @returns the state
 */
function Remembered({ played }: { readonly played: Played }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const id = useId();
  const words = { minute: t("play.minute"), weekday: t("play.weekday"), period: t("play.period"), on: t("play.on"), off: t("play.off") };
  const row = (key: string, value: PlayValue | undefined): RememberedRow => remembered(key, value, language, words);
  const changed = new Set(played.changed);
  const rest = Object.keys(played.now)
    .filter((key) => !changed.has(key))
    .sort();
  return (
    <aside aria-labelledby={`${id}state`} className="flex w-full flex-col gap-3 lg:w-72 lg:shrink-0">
      <h2 id={`${id}state`} className="text-heading text-foreground">
        {t("play.state")}
      </h2>
      {played.sure ? null : <p className="text-caption text-state-outdated-text">{t("play.unsure")}</p>}
      <h3 className="text-ui text-text-secondary">{t("play.changed")}</h3>
      {played.changed.length === 0 ? (
        <p className="text-caption text-text-secondary">{t("play.nothingChanged")}</p>
      ) : (
        <dl className="flex flex-col gap-1">
          {played.changed.map((key) => (
            <div key={key} className="flex justify-between gap-3 text-ui">
              <dt className="truncate text-foreground">{row(key, undefined).name}</dt>
              <dd className="text-right tabular-nums">
                <span className="text-text-secondary line-through">{row(key, played.before[key]).value}</span> <span className="text-accent-text">{row(key, played.now[key]).value}</span>
              </dd>
            </div>
          ))}
        </dl>
      )}
      {rest.length === 0 ? null : (
        <dl className="flex flex-col gap-1 border-t border-border pt-3">
          {rest.map((key) => (
            <div key={key} className="flex justify-between gap-3 text-caption">
              <dt className="truncate text-text-secondary">{row(key, undefined).name}</dt>
              <dd className="text-right text-foreground tabular-nums">{row(key, played.now[key]).value}</dd>
            </div>
          ))}
        </dl>
      )}
    </aside>
  );
}
