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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.dialogue.Conversation;
import de.splatgames.parison.examples.dialogue.DialogueModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for the project's languages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LanguageExamplesTest {

    @Test
    @DisplayName("a document voiced in English and Japanese lacks German")
    void findsTheMissingLanguage() {
        assertThat(LanguageExamples.projectLanguages()).containsExactly("de");
    }

    @Test
    @DisplayName("the conversation takes on the project's languages and keeps its own")
    void adoptsTheLanguages() {
        final DocumentDefinition<Conversation> conversation = ModuleDefinition.of(new DialogueModule())
                .document(DialogueModule.CONVERSATION).orElseThrow();
        final Conversation voiced = new Conversation(List.of("Hello"), List.of("fr"));

        final Conversation adopted = conversation.adoptLanguages(voiced, ProjectLanguages.of("en", "ja"));

        assertThat(conversation.worksInLanguages()).isTrue();
        assertThat(conversation.languagesOf(adopted)).containsExactly("fr", "en", "ja");
        assertThat(adopted.lines()).containsExactly("Hello");
    }
}
