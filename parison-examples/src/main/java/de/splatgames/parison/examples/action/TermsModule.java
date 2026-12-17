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

import de.splatgames.parison.examples.action.TermsApi.Translate;
import de.splatgames.parison.examples.action.TermsApi.Translated;
import de.splatgames.parison.examples.agent.Glossary;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * An example module whose glossary view sets translations through an action.
 *
 * <p>The action runs on the server as the person who clicked: the host checks each edit against the person's rights,
 * stores all of them or none, and records them in the history under the person. A refusal the person can act on is an
 * {@link ActionFailure} with a sentence; it changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TermsModule implements ParisonModule {

    /**
     * Creates the module; Parison calls it.
     */
    public TermsModule() {
    }

    /**
     * Declares the glossary document type and the translate action.
     *
     * @param module the specification to fill
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(TermsApi.ID).version("1.0.0").requiresHost("^0.1").displayName("Terms");
        module.document(TermsApi.GLOSSARY).data(TilemapData.CURRENT, new TilemapData()).initial(Glossary::empty);
        module.action(TermsApi.TRANSLATE, TermsModule::translate)
                .title("Translate a term")
                .intent(ToolIntent.CHANGE)
                .documents(TermsApi.GLOSSARY);
    }

    /**
     * Sets one translation of one term, naming the text it replaces so that a concurrent change is not overwritten.
     *
     * @param call the run, with the input and the person's view of the project
     * @return the replaced translation and who ran the action
     * @throws ActionFailure if the glossary or the term does not exist
     */
    @NotNull
    static Translated translate(@NotNull final ActionCall<Translate> call) throws ActionFailure {
        final Translate input = call.input();
        final ProjectDocument<Glossary> glossary = call.find(TermsApi.GLOSSARY, DocumentRef.of(input.glossary()))
                .orElseThrow(() -> new ActionFailure("There is no glossary " + input.glossary() + "."));
        final Glossary.Term term = glossary.content().terms().stream()
                .filter(candidate -> candidate.id().equals(input.term()))
                .findFirst()
                .orElseThrow(() -> new ActionFailure("The glossary has no term " + input.term() + "."));
        final String previous = term.translations().get(input.language());
        call.edits().setText(DocumentRef.of(input.glossary()), DocumentPath.ROOT.property("terms").element(term.id())
                .property("translations").property(input.language()), previous, input.text());
        return new Translated(previous == null ? "" : previous, call.caller().person());
    }
}
