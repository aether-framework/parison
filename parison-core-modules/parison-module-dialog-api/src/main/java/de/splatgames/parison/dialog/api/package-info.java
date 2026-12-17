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
 * The place for what other modules read of a conversation and add to it.
 *
 * <p>{@link de.splatgames.parison.dialog.api.DialogApi} is the entry to the Dialogs module itself: its conversations,
 * read as a {@link de.splatgames.parison.dialog.api.document.Dialog}, and the
 * {@linkplain de.splatgames.parison.dialog.api.NodeKind kinds of nodes} other modules bring. The kinds lie in this
 * package and not in one of their own, so that the server takes the whole API from the Dialogs module and from no
 * other.
 *
 * <p>None of these values holds a text. The texts are kept by Translation under the document they belong to, and a
 * {@code TextSlot} of that package names the place of each one. What happens after an answer is not here either: the
 * module that stores the choice says what follows.
 *
 * <p>The words a conversation is made of, such as a line and a choice, are shared with every module that lets
 * characters talk. They are part of the Characters API, in the package {@code de.splatgames.parison.npc.api.speech}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.dialog.api;
