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
 * How an agent is named wherever it acted: an AI client a person connected to Parison, which reads and changes
 * project data for that person.
 *
 * @packageDocumentation
 */

/**
 * An agent, as presence, history, conflict notes and suggestions name it.
 *
 * @remarks
 * An agent always acts for one person and never has more rights than that person. It is never hidden: wherever its
 * work shows, it is named. How it appears is the person's choice:
 *
 * - With `ownParticipant` off, it shows as a badge on its person: "Aiko (via Claude)". Its presence merges into the
 *   person's avatar, which carries the badge.
 * - With `ownParticipant` on, it shows with an avatar and name of its own, with the person in brackets:
 *   "Lektor-Bot (for Jonas)".
 *
 * The connection id is the key that tells agents apart. One person may connect several agents, and each one's work,
 * history and suggestions stay its own; the name is a snapshot taken when the agent acted, so a later rename or a
 * revoked connection leaves earlier entries readable.
 *
 * @example
 * ```ts
 * function agentLabel(agent: AgentReference): string {
 *   return agent.ownParticipant ? `${agent.name} (for ${agent.personName})` : `${agent.personName} (via ${agent.name})`;
 * }
 * ```
 *
 * @category Collaboration
 */
export interface AgentReference {
  /** The id of the agent's connection; stable, and the key for telling agents apart. */
  readonly connectionId: string;
  /** The agent's name, as the person chose it or as the client called itself, such as `Claude` or `Lektor-Bot`. */
  readonly name: string;
  /** Whether the agent appears as a participant of its own rather than as a badge on its person. */
  readonly ownParticipant: boolean;
  /** The account id of the person the agent acts for. */
  readonly personId: string;
  /** The name people see for the person the agent acts for. */
  readonly personName: string;
}
