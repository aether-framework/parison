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
 * How people and the agents acting for them are named in notices, presence, history and conflict notes.
 *
 * @packageDocumentation
 */

/**
 * Whoever acted, as far as naming needs: a person, or an agent acting for one.
 *
 * @remarks
 * `LivePerson`, `UserReferenceView`, `HistoryPerson` and `AvatarPerson` all fit: `displayName` is always the person's
 * name, and `agent` is present when an agent acted for them.
 *
 * @category Collaboration
 */
export interface NamedActor {
  /** The name people see for the person. */
  readonly displayName: string;
  /** The agent that acted for the person, absent when the person acted themselves. */
  readonly agent?: {
    /** The agent's name, such as `Claude` or `Lektor-Bot`. */
    readonly name: string;
    /** Whether it appears as a participant of its own rather than as a badge on its person. */
    readonly ownParticipant: boolean;
  };
}

/**
 * The options of {@link actorName}.
 *
 * @category Collaboration
 */
export interface ActorNameOptions {
  /**
   * Adds the form of address the language puts after a person's name in a sentence (Japanese `さん`), so a sentence
   * template writes `{{person}}が` and never addresses an agent as a person.
   *
   * @defaultValue false
   */
  readonly honorific?: boolean;
}

/** The forms per language: the person alone, through an agent, and an agent of its own. */
const FORMS: Readonly<Record<string, { readonly via: string; readonly for: string; readonly honorific: string }>> = {
  en: { via: "{{person}} (via {{agent}})", for: "{{agent}} (for {{person}})", honorific: "{{person}}" },
  de: { via: "{{person}} (über {{agent}})", for: "{{agent}} (für {{person}})", honorific: "{{person}}" },
  ja: { via: "{{person}}（{{agent}}経由）", for: "{{agent}}（{{person}}の代理）", honorific: "{{person}}さん" },
};

/**
 * Names whoever acted, so an agent is never mistaken for its person: "Aiko", "Aiko (via Claude)" or
 * "Lektor-Bot (for Jonas)".
 *
 * @remarks
 * An agent that does not appear as a participant of its own is named after its person with the agent beside it; one
 * that does is named first, with its person beside it. Wherever a view names who changed, painted, holds or suggested
 * something, it names them with this function, so an agent is never hidden behind its person. English, German and
 * Japanese have their own forms; other languages take the English one. In Japanese the person is addressed with `さん`
 * where a sentence speaks about them ({@link ActorNameOptions.honorific}), and an agent never is.
 *
 * @example
 * ```ts
 * actorName({ displayName: "Aiko" }, "en");                                                         // "Aiko"
 * actorName({ displayName: "Aiko", agent: { name: "Claude", ownParticipant: false } }, "en");      // "Aiko (via Claude)"
 * actorName({ displayName: "Jonas", agent: { name: "Lektor-Bot", ownParticipant: true } }, "de");  // "Lektor-Bot (für Jonas)"
 * actorName({ displayName: "Aiko" }, "ja", { honorific: true });                                    // "Aikoさん"
 * ```
 *
 * @param actor - the person, with the agent that acted for them if one did
 * @param language - the interface language, as a BCP 47 tag
 * @param options - whether to address a person the way a sentence does
 * @returns the name
 * @category Collaboration
 */
export function actorName(actor: NamedActor, language: string, options: ActorNameOptions = {}): string {
  const forms = FORMS[language.split("-")[0] ?? "en"] ?? FORMS["en"];
  if (forms === undefined) {
    return actor.displayName;
  }
  const agent = actor.agent;
  if (agent === undefined) {
    return options.honorific === true ? fill(forms.honorific, { person: actor.displayName }) : actor.displayName;
  }
  // Inside an agent's name the person is always addressed politely, as someone the agent acts for.
  const person = fill(forms.honorific, { person: actor.displayName });
  return fill(agent.ownParticipant ? forms.for : forms.via, { person, agent: agent.name });
}

/**
 * Fills a form's placeholders.
 *
 * @param form - the form
 * @param values - the values by placeholder
 * @returns the text
 */
function fill(form: string, values: Readonly<Record<string, string>>): string {
  return form.replace(/\{\{(\w+)\}\}/g, (placeholder: string, name: string) => values[name] ?? placeholder);
}
