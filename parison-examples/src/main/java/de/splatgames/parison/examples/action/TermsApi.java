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
package de.splatgames.parison.examples.action;

import de.splatgames.parison.examples.agent.Glossary;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.tool.ToolField;
import org.jetbrains.annotations.NotNull;

/**
 * The parts of the example terms module that its browser code and other modules share: its id, its document type and
 * its action with input and output.
 *
 * <p>The browser declares the same action with {@code actionRef<Translate, Translated>("acme.terms.term_translate", 1)}
 * and runs it with {@code useAction}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TermsApi {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.terms");

    /**
     * The module's glossaries.
     */
    @NotNull
    public static final DocumentType<Glossary> GLOSSARY = DocumentType.of(ID, "glossary", Glossary.class);

    /**
     * The action that sets one translation of one term, {@code acme.terms.term_translate}.
     */
    @NotNull
    public static final ActionRef<Translate, Translated> TRANSLATE =
            ActionRef.of(ID, "term_translate", 1, Translate.class, Translated.class);

    /**
     * Not instantiable.
     */
    private TermsApi() {
    }

    /**
     * The input of {@link #TRANSLATE}.
     *
     * @param glossary the glossary's document id
     * @param term     the term's id
     * @param language the language, a BCP 47 tag
     * @param text     the new translation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Translate(@ToolField("The glossary's document id") @NotNull String glossary,
                            @ToolField("The term's id") @NotNull String term,
                            @ToolField("The language, a BCP 47 tag") @NotNull String language,
                            @ToolField("The new translation") @NotNull String text) {
    }

    /**
     * The output of {@link #TRANSLATE}.
     *
     * @param previous the translation it replaced; empty if the term had none in the language
     * @param by       the display name of the person who ran the action
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Translated(
            @ToolField("The translation it replaced; empty if there was none") @NotNull String previous,
            @ToolField("Who ran the action") @NotNull String by) {
    }
}
