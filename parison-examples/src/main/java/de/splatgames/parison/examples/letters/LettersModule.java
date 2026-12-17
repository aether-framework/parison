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
package de.splatgames.parison.examples.letters;

import de.splatgames.parison.examples.quest.QuestLogData;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * An example module of letters the player finds, whose paragraphs are written in the letter and translated in
 * Translation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LettersModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.letters");

    /**
     * The document type of a letter.
     */
    public static final DocumentType<Letter> LETTER = DocumentType.of(ID, "letter", Letter.class);

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public LettersModule() {
    }

    /**
     * Declares the letters, their dependency on Translation and the action that stores their texts.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        final ModuleId translation = ModuleId.of("core.translation");
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Letters")
                .dependsOn(translation, "^0.1")
                .integration(translation, () -> new LettersOnTranslation());
        module.document(LETTER).data(QuestLogData.CURRENT, new QuestLogData()).initial(Letter::empty);
        module.action(LetterTexts.WRITE, LetterTexts::write)
                .title("Write the texts of a letter")
                .intent(ToolIntent.CHANGE)
                .documents(LETTER)
                .writesTexts(LETTER, (letter, extensions, slot) -> LetterTexts.of(letter).mayHold(slot),
                        text -> new LetterTexts.WriteTexts(text.document(),
                                List.of(new LetterTexts.Typed(text.slot(), text.text(), text.shown()))));
    }
}
