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
 * Suggestions: edits of an agent that wait for a person instead of being stored.
 *
 * <h2>Kinds and their shapes</h2>
 * A suggestion's {@code target}, {@code base} and {@code proposed} are JSON in the encodings the rest of Parison
 * already uses; there is no encoding of its own.
 * <ul>
 *   <li>{@code PATH}: a value of a whole document. {@code target} is {@code {"path": "<path>"}} in the history's path
 *       form, such as {@code /entries/{019a}/texts/ja/text}; {@code base} and {@code proposed} are the value before and
 *       after, absent ({@code null}) for "no value".</li>
 *   <li>{@code OBJECT}: an object of an object set. {@code target} is
 *       {@code {"part": "<object kind>", "layer": "<layer>", "id": "<object id>"}}, as the live operations name an
 *       object, with the object's {@code "name"} as Parison knew it when the change was proposed where it had one,
 *       for the people who review it and never compared; {@code base} holds the object's properties the agent read
 *       (the whole object for a deletion, absent for a creation); {@code proposed} is
 *       {@code {"kind": "objects.create|objects.update|objects.move|objects.delete", "data": <payload>}} with the
 *       payload exactly as the live operation of that kind carries it.</li>
 *   <li>{@code CELLS}: painted cells, <em>one suggestion per 32 by 32 chunk</em> a call touches. {@code target} is
 *       {@code {"part": "<grid kind>", "layer": "<layer>", "x": <chunk x>, "y": <chunk y>}}; {@code base} and
 *       {@code proposed} are flat arrays {@code [x, y, value, x, y, value, ...]} of the touched cells in chunk-local
 *       coordinates (0 to 31), the same cells in the same order, values unsigned 32-bit numbers, as {@code grid.set}
 *       writes cells. All chunks of one call share its call id and are reviewed together. A chunk is stale as soon as
 *       one of its cells no longer holds its base, so one unrelated stroke stales one chunk, not a whole
 *       suggestion.</li>
 *   <li>{@code DOCUMENT}: a document as a whole. {@code target} is {@code {"action": "create|delete|rename|move"}};
 *       {@code base} is {@code {"version": <n>}}, absent for a creation; {@code proposed} is
 *       {@code {"type", "folder", "name", "content"}} for a creation, {@code {}} for a deletion, {@code {"name"}} for a
 *       renaming and {@code {"folder"}} for a move.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Accepting applies exactly the proposal or nothing, through the same paths a person's edit takes, attributed to
 *       the agent and its person and to the person who accepted.</li>
 *   <li>A suggestion whose base no longer matches is stale: it cannot be accepted, but it can be read, rejected and
 *       cleared in bulk. Suggestions do not expire.</li>
 *   <li>Rejecting changes no document.</li>
 *   <li>Pending suggestions are shown to everyone who sees the document, marked as pending, and never appear in
 *       document reads, exports, archives, resources or what tools and other agents read.</li>
 *   <li>Anyone who may change the place may accept, the person behind the agent included, unless the project's agent
 *       policy requires someone else; accepting checks the accepting person's access as well.</li>
 *   <li>A new suggestion of a connection replaces its own open one on the same target; suggestions of different
 *       connections on one target coexist, and accepting one makes the others stale.</li>
 *   <li>Suggestions of a connection revoked or narrowed since stay decidable: accepting one, the accepting person
 *       takes it over and the change is written in their own name, within their own rights; the suggestion still
 *       names the agent and its person. Any id handed to an agent is useless to another person or connection.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.suggestion.service;
