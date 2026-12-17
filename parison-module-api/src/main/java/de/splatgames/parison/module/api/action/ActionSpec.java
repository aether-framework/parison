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


package de.splatgames.parison.module.api.action;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one action after {@link de.splatgames.parison.module.api.ModuleSpec#action}.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The action belongs to the module and each action id is declared once.</li>
 *   <li>{@link #title(String)} and {@link #intent(ToolIntent)} are required, each declared once; the title follows a
 *       tool's title rules.</li>
 *   <li>Input and output are records whose codecs can be derived.</li>
 *   <li>{@link #documents(DocumentType[])} names only the module's own document types, {@link #scope(ScopeRef)} only
 *       scopes the module declares.</li>
 *   <li>{@link #nestedOnly()} may be declared once or not at all.</li>
 *   <li>{@link #creates(DocumentType, Function)} and {@link #writesTexts(DocumentType, TextSlots, Function)} name a
 *       type the action names in {@link #documents(DocumentType[])}, each type once, with the intent {@code ADD} and
 *       {@code CHANGE} respectively.</li>
 * </ul>
 * {@link ModuleDefinition#of(ParisonModule)} reports every broken rule.
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionDefinition
 */
@ApiStatus.NonExtendable
public interface ActionSpec<I extends Record, O extends Record> {

    /**
     * Declares the name people see for the action in Parison's history, next to the changes it made.
     *
     * @param title the name, for example {@code Rename export key}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActionSpec<I, O> title(@NotNull final String title);

    /**
     * Declares what the action does to documents, which the host holds it to: an action whose intent is
     * {@link ToolIntent#READ} makes no edit.
     *
     * @param intent the intent
     * @return this specification
     * @throws NullPointerException if {@code intent} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActionSpec<I, O> intent(@NotNull final ToolIntent intent);

    /**
     * Declares the module's document types the action edits; may be called more than once.
     *
     * @param types the document types, the module's own
     * @return this specification
     * @throws NullPointerException if {@code types} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActionSpec<I, O> documents(@NotNull final DocumentType<?>... types);

    /**
     * Declares a scope of the module the action's changes fall in; may be called more than once. The host checks every
     * edit against the scope rules either way.
     *
     * @param scope the scope, declared by the module
     * @return this specification
     * @throws NullPointerException if {@code scope} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActionSpec<I, O> scope(@NotNull final ScopeRef scope);

    /**
     * Declares that only actions and agent tools run the action inside their own calls, never a person's browser code
     * directly.
     *
     * <p>Such an action serves other modules: for example Translation keeps the texts a character owns only when the
     * character module asks for them. The browser's endpoint answers such an action as if it did not exist, and
     * {@link ActionCall#callingModule()} always names the module that runs it, so the action can check that the
     * module may ask for what it asks. A module test runs it with
     * {@link de.splatgames.parison.module.api.testing.ActionRun#calledBy}.
     * {@snippet lang=java :
     * module.action(OwnedText.ACTION, new OwnedTextAction())
     *         .title("Keep the texts of other modules")
     *         .intent(ToolIntent.CHANGE)
     *         .nestedOnly();
     * }
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ActionSpec<I, O> nestedOnly();

    /**
     * Declares that the action is how the module makes a new document of a type, so that an agent's generic
     * creation tool makes such a document with the same code as the module's editor.
     *
     * <p>Without this declaration the creation tool makes the document itself from the type's initial content. A
     * module declares it when its editor creates documents through an action, for example to give each new
     * character a unique export key. The action must have the intent {@link ToolIntent#ADD} and name the type in
     * {@link #documents(DocumentType[])}; a type is made by at most one action of its module. The created document
     * is the one the action creates, and the tool answers its id.
     * {@snippet lang=java :
     * module.action(CreateCharacter.ACTION, CharacterCreation::create)
     *         .title("Make a character or archetype with its name and home")
     *         .intent(ToolIntent.ADD)
     *         .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE)
     *         .creates(NpcApi.CHARACTER, wanted -> new CreateCharacter(wanted.name(), Optional.empty(),
     *                 Optional.empty(), Optional.empty(), Optional.empty(), wanted.folder(), Optional.empty()));
     * }
     *
     * @param type  the document type the action makes
     * @param input turns the agent's request into the action's input; it must not return {@code null}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ActionSpec<I, O> creates(@NotNull final DocumentType<?> type,
                             @NotNull final Function<? super NewDocument, ? extends I> input);

    /**
     * Declares that the action is how the module's editor writes the texts a document of a type owns, so that an
     * agent's generic text tool writes them with the same code.
     *
     * <p>The texts a document owns, such as a character's name or a dialog line, live in translation rows the
     * document owns, not in the document. An action that writes them keeps the row, the document's links to it and
     * the conflict check together; declaring it here lets an agent write the same texts without a tool of its own
     * per module. The action must have the intent {@link ToolIntent#CHANGE} and name the type in
     * {@link #documents(DocumentType[])}; a type's texts are written by at most one action of its module.
     *
     * <p>{@code slots} tells which text slots a document has. The host asks it for every slot an agent names, with
     * the document as it is stored, and refuses the whole call before anything is written when one is unknown, so a
     * module never sees a text for a slot its document lacks. The action itself must still refuse a text whose
     * {@link DocumentText#shown()} no longer matches the stored text, as its editor's conflict check does.
     * {@snippet lang=java :
     * module.action(CharacterTextActions.WRITE, CharacterTextActions::write)
     *         .title("Write the name or description of a character")
     *         .intent(ToolIntent.CHANGE)
     *         .documents(NpcApi.CHARACTER)
     *         .writesTexts(NpcApi.CHARACTER, (character, extensions, slot) -> SLOTS.contains(slot),
     *                 text -> new WriteText(text.document(), text.slot(), text.text(), Optional.of(text.shown())));
     * }
     *
     * @param <T>   the content type of the documents
     * @param type  the document type whose texts the action writes
     * @param slots tells which text slots a document of the type has
     * @param input turns one text the agent writes into the action's input; it must not return {@code null}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> this")
    <T> ActionSpec<I, O> writesTexts(@NotNull final DocumentType<T> type,
                                     @NotNull final TextSlots<? super T> slots,
                                     @NotNull final Function<? super DocumentText, ? extends I> input);
}
