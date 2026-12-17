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

package de.splatgames.parison.examples.definition;

import static de.splatgames.parison.examples.dialogue.DialogueModule.CONVERSATION;

import de.splatgames.parison.examples.dialogue.Conversation;
import de.splatgames.parison.examples.dialogue.DialogueData;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for the project's languages: {@link ProjectLanguages} and
 * {@link DocumentSpec#languages(java.util.function.Function, java.util.function.BiFunction)}, shown with a dialogue
 * module whose conversations are voiced per language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LanguageExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private LanguageExamples() {
    }

    /**
     * Declares the conversation as a document type that works in the project's languages.
     *
     * @param module the specification to declare into
     */
    public static void declareLanguages(@NotNull final ModuleSpec module) {
        // @start region="declareLanguages"
        module.document(CONVERSATION)
                .data(DialogueData.CURRENT, new DialogueData())
                .initial(Conversation::empty)
                .languages(Conversation::voiced, Conversation::voicedIn);
        // @end
    }

    /**
     * Declares a conversation that starts recorded in the project's languages.
     *
     * @param module the specification to declare into
     */
    public static void declareInitialInLanguages(@NotNull final ModuleSpec module) {
        // @start region="declareInitialInLanguages"
        module.document(CONVERSATION)
                .data(DialogueData.CURRENT, new DialogueData())
                .initial(project -> Conversation.empty().voicedIn(project))
                .languages(Conversation::voiced, Conversation::voicedIn);
        // @end
    }

    /**
     * Builds the languages of a project and finds those a document lacks.
     *
     * @return the project's languages that a document voiced in English and Japanese lacks
     */
    @NotNull
    public static List<String> projectLanguages() {
        // @start region="projectLanguages"
        final ProjectLanguages starely = ProjectLanguages.of("en", "de", "ja");
        final List<String> toAdd = starely.missingFrom(List.of("en", "ja"));
        // @end
        return toAdd;
    }

    /**
     * Reports a problem in English, German and Japanese and reads it as an Austrian reader would.
     *
     * @param character the character the problem lies in
     * @param rig       the rig the character is drawn on, another document
     * @param rigName   the rig's name
     * @param width     the width of the rig's frames
     * @param height    the height of the rig's frames
     * @return the message a reader who chose {@code de-AT} reads, slots unfilled
     */
    @NotNull
    public static String translatedProblem(@NotNull final DocumentRef character,
                                           @NotNull final DocumentRef rig,
                                           @NotNull final String rigName,
                                           final int width,
                                           final int height) {
        // @start region="translatedProblem"
        final Problem problem = Problem.warning("frame-size", Place.of(character),
                        "The rig {rig} draws frames of " + width + " × " + height
                                + " pixels; set Frame size to 48 × 48")
                .translated("de", "Das Rig {rig} hat Frames von " + width + " × " + height
                        + " Pixeln; stelle die Frame-Größe auf 48 × 48")
                .translated("ja", "リグ {rig} のフレームは " + width + " × " + height
                        + " ピクセルです。フレームサイズを 48 × 48 にしてください")
                .mentioning(Mention.of("rig", rig, rigName, "a rig"));
        final String forGerman = problem.messageIn("de-AT");
        // @end
        return forGerman;
    }
}
