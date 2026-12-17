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
package de.splatgames.parison.dialog.api.document;

import de.splatgames.parison.npc.api.speech.Participant;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A conversation, as other modules read it: the content of a
 * {@link de.splatgames.parison.dialog.api.DialogApi#TYPE core.dialog:dialog} document.
 *
 * <p>It says who takes part, who speaks and what the player can answer. Its nodes are not listed, because which kinds
 * there are grows with every version and every module that adds some. None of the methods depends on that: a node of a
 * kind nobody knows is left out of the answers and the speakers, and everything else is returned as before.
 *
 * <p>The texts are not part of it. {@link DialogAnswer#text()} names the place of one in Translation.
 *
 * <p>The Dialogs module implements the interface; methods are added to it in later versions. Instances are immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface Dialog {

    /**
     * Returns the name the game knows the conversation by.
     *
     * @return the name; empty text until somebody gives one
     */
    @NotNull
    String key();

    /**
     * Returns where and when the conversation happens, as a note for translators.
     *
     * @return the note, or empty if there is none
     */
    @NotNull
    Optional<String> note();

    /**
     * Returns who takes part.
     *
     * @return the participants, in the order people gave them; also those who never speak, but not one this version
     *         cannot read
     */
    @NotNull
    @Unmodifiable
    List<Participant> cast();

    /**
     * Returns who says at least one line.
     *
     * @return those participants in the order of the {@linkplain #cast() cast}, each once; a line of somebody who left
     *         the cast is left out, and the player is among them only for a line, not for an answer
     */
    @NotNull
    @Unmodifiable
    List<Participant> speakers();

    /**
     * Returns everything the player can answer, such as for a scene that goes on differently after each answer.
     *
     * @return the answers of every choice, in the order the choices are stored and the answers are offered; also
     *         answers whose condition may never hold and those of a choice no way leads to; an answer this version
     *         cannot read, or whose id another answer of its choice also has, is left out
     */
    @NotNull
    @Unmodifiable
    List<DialogAnswer> answers();
}
