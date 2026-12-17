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
 * The words every module that lets characters talk shares: who takes part
 * ({@link de.splatgames.parison.npc.api.speech.Participant}), a spoken
 * {@link de.splatgames.parison.npc.api.speech.Line}, a {@link de.splatgames.parison.npc.api.speech.Choice} with its
 * {@link de.splatgames.parison.npc.api.speech.Answer answers}, and the
 * {@link de.splatgames.parison.npc.api.speech.TextSlot texts} they need.
 *
 * <p>Everything in a conversation or a scene that has an id has one of the same form
 * ({@link de.splatgames.parison.npc.api.speech.PartId}), also the parts of the module that stores it.
 *
 * <p>None of them holds a text. The texts are kept by Translation under the document they belong to, and a
 * {@code TextSlot} names the place of each one. What happens after an answer is not here either: the module that
 * stores the choice says what follows.
 *
 * <p>Later versions add fields and kinds of participants. A value that was read with something this version does not
 * know keeps it, names it and writes it back, also after it was changed through its builder.
 *
 * <p>The types belong to the Characters module although conversations and scenes are what uses them: a line names who
 * speaks and with which expression, and every module that stores one depends on Characters anyway. So there is exactly
 * one copy of them on a server, whichever of those modules is installed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.api.speech;
