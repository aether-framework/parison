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
 * Live operations on grids and object sets stored in parts: cells painted, filled and cleared, objects created,
 * changed, moved and deleted while others watch.
 *
 * <p>{@link de.splatgames.parison.server.content.live.parts.PartOpHandler} handles one kind of operation on the live
 * channel; {@link de.splatgames.parison.server.content.live.parts.PartOps} applies it to the stored parts under the
 * document's lock and records its stroke before the channel acknowledges it, so live edits survive a restart although
 * the channel itself keeps nothing. Per cell and per object property, the last write wins; only painting that waited
 * for a lost connection leaves the cells somebody else changed since its sender saw them.
 * {@link de.splatgames.parison.server.content.live.parts.CellWriters} remembers who painted which cells recently, for
 * the notice to a person painted over.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.live.parts.PartOps
 */
package de.splatgames.parison.server.content.live.parts;
