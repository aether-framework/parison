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

package de.splatgames.parison.examples.dialog;

import de.splatgames.parison.dialog.api.NodeType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * The compiled examples of the dialog API's documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogExamples {

    /**
     * Not instantiated.
     */
    private DialogExamples() {
    }

    // @start region="checkedIds"
    /**
     * Gives a part the id it is stored with.
     *
     * @param id the id, such as one of {@code StableIds}
     * @return the id
     * @throws IllegalArgumentException if the id does not have the form
     */
    @NotNull
    public static String partWithId(@NotNull final String id) {
        return PartId.require(id, "a node");
    }
    // @end

    // @start region="nameOfAParticipant"
    /**
     * Names a participant, also one of a kind a later version adds.
     *
     * @param participant the participant
     * @param characters  names a character
     * @return the name
     */
    @NotNull
    public static String nameOf(@NotNull final Participant participant,
                                @NotNull final Function<CharacterRef, String> characters) {
        return participant.isPlayer() ? "The player"
                : participant.character().map(characters).or(participant::extra).orElse("Somebody");
    }
    // @end

    // @start region="spokenLine"
    /**
     * Creates a line with a recording.
     *
     * @param speaker who says it
     * @param voice   the recording
     * @return the line
     */
    @NotNull
    public static Line recorded(@NotNull final Participant speaker, @NotNull final AssetRef voice) {
        return Line.builder().speaker(speaker.id()).voice(voice).build();
    }
    // @end

    // @start region="choiceWithAnswers"
    /**
     * Creates the choice whether to dance.
     *
     * @param danced the flag a yes switches on
     * @return the choice
     */
    @NotNull
    public static Choice invitation(@NotNull final FlagRef danced) {
        return Choice.builder().answers(List.of(
                Answer.builder("yes").effects(List.of(Effect.flag(danced, true))).build(),
                Answer.builder("no").build())).build();
    }
    // @end

    // @start region="textsOfAChoice"
    /**
     * Names the texts of a choice.
     *
     * @param choice the choice
     * @param player the participant who is the player
     * @return one slot per answer
     */
    @NotNull
    public static List<TextSlot> textsOf(@NotNull final Choice choice, @NotNull final Participant player) {
        return choice.answers().stream().map(answer -> TextSlot.builder("answer." + answer.id())
                .speaker(player.id()).maxLength(60).context("An answer of the player").build()).toList();
    }
    // @end

    /**
     * Writes the data of a node and reads it back.
     *
     * @return the song, or empty if it cannot be read
     */
    @NotNull
    public static Optional<Song> songAgain() {
        // @start region="typeOfSong"
        NodeType<Song> type = NodeType.of(PayloadType.of(SongsModule.ID, "song"), 1, Song.class);
        ContributedPayload stored = type.node(new Song("The old mill", true));
        Optional<Song> read = type.read(stored);
        // @end
        return read;
    }
}
