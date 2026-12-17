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
 * How the table names the people and agents it talks about: in notices, conflict notes, presence lines and
 * suggestions, an agent is always named with the person it acts for.
 *
 * @packageDocumentation
 */

import { actorName } from "@parison/module-sdk";
import type { AgentReference, NamedActor } from "@parison/module-sdk";

/**
 * Names someone inside a sentence: a person as people address them ("Ada", Japanese "Adaさん"), an agent with its
 * person ("Ada (via Claude)", "Lektor-Bot (for Jonas)").
 *
 * @remarks
 * Sentence templates write the name bare (`{{person}}が`), because the Japanese form of address belongs to a person
 * and never to an agent; this function adds it where it belongs.
 *
 * @example
 * ```ts
 * nameInSentence({ displayName: "Aiko", agent: { name: "Claude", ownParticipant: false } }, "ja"); // "Aikoさん（Claude経由）"
 * ```
 *
 * @param actor - the person, with the agent that acted for them if any
 * @param language - the interface language
 * @returns the name
 */
export function nameInSentence(actor: NamedActor, language: string): string {
  return actorName(actor, language, { honorific: true });
}

/**
 * Names the agent of a suggestion with the person it acts for.
 *
 * @param agent - the agent
 * @param language - the interface language
 * @returns the name, such as "Aiko (via Claude)"
 */
export function agentName(agent: AgentReference, language: string): string {
  return nameInSentence({ displayName: agent.personName, agent: { name: agent.name, ownParticipant: agent.ownParticipant } }, language);
}

/**
 * Tells whether someone on the table is the signed-in person themselves, in this or another tab: never an agent, even
 * one acting for the person, whose work the person sees like anyone else's.
 *
 * @param person - the person on the table: their login name, and the agent acting for them if any
 * @param me - the signed-in person's login name
 * @returns `true` for the person themselves
 */
export function isMe(person: { readonly username: string; readonly agent?: AgentReference }, me: string): boolean {
  return person.agent === undefined && person.username === me;
}
