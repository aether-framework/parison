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

package de.splatgames.parison.translation.api.owned;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One request to Translation's action {@link #ACTION}: a module keeps the player-facing texts of one of its documents
 * in a translation table, without asking the person to make keys.
 *
 * <p>A text a module owns is a row of a translation table that names its {@link OwnerRef owner}: the document, the
 * slot in it (such as {@code name} or {@code description}) and the module. Translation keeps the rows of one owner
 * module in one table per project, made on first use, and these rows obey rules no other row has: their key, their
 * owner and their existence change only through this action, so a translator can never break the link between a
 * character and its name. Translators translate, review and export them as every other row.
 *
 * <p>The owner module runs the action inside its own action, so its document and its texts are stored together or
 * not at all:
 * {@snippet lang=java :
 * final OwnedTextResult texts = call.actions().run(OwnedText.ACTION, OwnedText.ensure(character, NpcApi.ID,
 *         "npc.mira", "Characters", Map.of("name", typedName, "description", typedDescription)));
 * // keep texts.string("name").orElseThrow().string() in the character
 * call.actions().run(OwnedText.ACTION, OwnedText.write(character, NpcApi.ID, "name", typed, shownBefore));
 * }
 *
 * <ul>
 *   <li>{@link Operation#ENSURE} finds the row of each slot or adds it, with the key {@code <owner key>.<slot>}, made
 *       unique in the table by a suffix {@code _2}, {@code _3} and so on. The key is never changed later, so a renamed
 *       character keeps the key games already use. A slot's text becomes the source text of a new row; an existing row
 *       keeps its text. Ensure every slot of a document in one request: the first request of a project makes the
 *       table, and a second one in the same action before it is stored fails.</li>
 *   <li>{@link Operation#WRITE} writes the source text of each slot, outdating the translations as an edit in
 *       Translation does. A slot's {@link Slot#base()} is the text the person's editor showed; when the row holds
 *       another text by now, nothing is written and the failure quotes the text the person typed, so it can be written
 *       again. With an owner key the request also adds the rows that are missing and fills rows that are set aside,
 *       so a text is stored whatever became of its line meanwhile, and the rows are brought in step with the document
 *       when the change is stored; without one it fails for them. For a call an agent runs, whose base is the text it
 *       read from the row, a missing row holds no text: with a base that is not empty, the agent read a text that is
 *       gone by now, and nothing is written. A person's text is stored in that case, as above.
 *       An empty text of a slot without a row adds none, and the answer has none for it. See {@link TextOwner}.</li>
 *   <li>A slot of {@link Operation#ENSURE} or {@link Operation#WRITE} may bring its text in more languages, for a
 *       module that ships texts written in several of them: see {@link Slot#inLanguages(Map)}.</li>
 *   <li>{@link Operation#RETIRE} marks every row of the document as belonging to a trashed owner,
 *       {@link Operation#RESTORE} takes the mark away. Rows are never deleted, so no translation is ever lost.</li>
 * </ul>
 *
 * <p>Only the owner module keeps its texts. The action runs only inside the actions and agent tools of modules, never
 * from browser code, and Translation refuses a request unless the module running it is the one {@code module} names,
 * the owner is a document of that module the person can see, and, for {@link Operation#ENSURE},
 * {@link Operation#RETIRE} and {@link Operation#RESTORE}, one the person may change. A refusal stores nothing and
 * quotes the typed texts.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param operation what to do
 * @param document  the id of the owner document
 * @param module    the id of the owner module, the module running the action
 * @param slots     the slots the request is about, each at most once; for {@link Operation#RETIRE} and
 *                  {@link Operation#RESTORE} empty, since they are about every row of the document
 * @param ownerKey  the owner's key, the start of new rows' keys; needed by {@link Operation#ENSURE},
 *                  and by a {@link Operation#WRITE} that may add rows
 * @param tableName the name of the table if the request makes it; empty for the module's id. The module's display name
 *                  in its own language is shown as the module's name in each person's language
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnedTextResult
 */
public record OwnedText(@NotNull Operation operation,
                        @NotNull String document,
                        @NotNull String module,
                        @NotNull List<Slot> slots,
                        @NotNull Optional<String> ownerKey,
                        @NotNull Optional<String> tableName) {

    /**
     * Translation's action for module-owned texts, {@code core.translation.owned_text} in version 1.
     */
    @NotNull
    public static final ActionRef<OwnedText, OwnedTextResult> ACTION =
            ActionRef.of(TranslationApi.ID, "owned_text", 1, OwnedText.class, OwnedTextResult.class);

    /**
     * Checks the components and copies the slots.
     *
     * @throws NullPointerException     if a component is {@code null} or {@code slots} contains {@code null}
     * @throws IllegalArgumentException if {@code document} is not a document id, {@code module} is not a module id,
     *                                  a slot is named twice, an {@link Operation#ENSURE} names no owner key or no
     *                                  slot, a {@link Operation#WRITE} names no slot or a slot without a text, or
     *                                  a {@link Operation#RETIRE} or {@link Operation#RESTORE} names a slot
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OwnedText {
        Objects.requireNonNull(operation, "operation");
        DocumentRef.of(Objects.requireNonNull(document, "document"));
        ModuleId.of(Objects.requireNonNull(module, "module"));
        slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(tableName, "tableName");
        final Set<String> names = new HashSet<>();
        for (final Slot slot : slots) {
            if (!names.add(slot.name())) {
                throw new IllegalArgumentException("The slot " + slot.name() + " is named twice");
            }
        }
        switch (operation) {
            case ENSURE -> {
                if (ownerKey.isEmpty() || slots.isEmpty()) {
                    throw new IllegalArgumentException("Ensuring texts needs the owner's key, the start of the new "
                            + "rows' keys, and at least one slot");
                }
            }
            case WRITE -> {
                if (slots.isEmpty() || slots.stream().anyMatch(slot -> slot.text().isEmpty())) {
                    throw new IllegalArgumentException("Writing texts needs at least one slot, each with its new "
                            + "text; an empty text removes it");
                }
            }
            case RETIRE, RESTORE -> {
                if (!slots.isEmpty()) {
                    throw new IllegalArgumentException("Retiring and restoring are about every text of the "
                            + "document, so they name no slot");
                }
            }
        }
    }

    /**
     * Returns a request that finds the rows of the slots of a document or adds them.
     *
     * @param document  the owner document
     * @param module    the owner module
     * @param ownerKey  the owner's key, the start of new rows' keys
     * @param tableName the name of the table if the request makes it, or {@code null} for the module's id
     * @param texts     the source text of each slot's new row by slot, an empty text for none, in the order of the
     *                  rows
     * @return the request
     * @throws NullPointerException     if an argument but {@code tableName} is {@code null}
     * @throws IllegalArgumentException if {@code texts} is empty or a slot is not valid
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static OwnedText ensure(@NotNull final DocumentRef document,
                                   @NotNull final ModuleId module,
                                   @NotNull final String ownerKey,
                                   @Nullable final String tableName,
                                   @NotNull final Map<String, String> texts) {
        final List<Slot> slots = new ArrayList<>();
        for (final Map.Entry<String, String> text : Objects.requireNonNull(texts, "texts").entrySet()) {
            slots.add(new Slot(text.getKey(), Optional.of(Objects.requireNonNull(text.getValue(), "text"))
                    .filter(given -> !given.isEmpty()), Optional.empty()));
        }
        return new OwnedText(Operation.ENSURE, document.id(), module.value(), slots,
                Optional.of(Objects.requireNonNull(ownerKey, "ownerKey")), Optional.ofNullable(tableName));
    }

    /**
     * Returns a request that finds the rows of the slots of a document or adds them, with slots that may bring their
     * texts in more languages, see {@link Slot#inLanguages(Map)}.
     *
     * @param document  the owner document
     * @param module    the owner module
     * @param ownerKey  the owner's key, the start of new rows' keys
     * @param tableName the name of the table if the request makes it, or {@code null} for the module's id
     * @param slots     the slots in the order of the rows, each at most once; a slot's text is the source text of its
     *                  new row, and its base and copy are not used
     * @return the request
     * @throws NullPointerException     if an argument but {@code tableName} is {@code null}
     * @throws IllegalArgumentException if {@code slots} is empty or names a slot twice
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static OwnedText ensure(@NotNull final DocumentRef document,
                                   @NotNull final ModuleId module,
                                   @NotNull final String ownerKey,
                                   @Nullable final String tableName,
                                   @NotNull final List<Slot> slots) {
        return new OwnedText(Operation.ENSURE, document.id(), module.value(), slots,
                Optional.of(Objects.requireNonNull(ownerKey, "ownerKey")), Optional.ofNullable(tableName));
    }

    /**
     * Returns a request that writes the source text of one slot of a document.
     *
     * @param document the owner document
     * @param module   the owner module
     * @param slot     the slot
     * @param text     the new source text; empty removes it
     * @param base     the source text the person's editor showed, or {@code null} to write over any text
     * @return the request
     * @throws NullPointerException     if an argument but {@code base} is {@code null}
     * @throws IllegalArgumentException if {@code slot} is not valid
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static OwnedText write(@NotNull final DocumentRef document,
                                  @NotNull final ModuleId module,
                                  @NotNull final String slot,
                                  @NotNull final String text,
                                  @Nullable final String base) {
        return new OwnedText(Operation.WRITE, document.id(), module.value(), List.of(new Slot(slot,
                Optional.of(Objects.requireNonNull(text, "text")), Optional.ofNullable(base))), Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns a request that writes the source texts of slots, whether their rows are there, set aside or missing.
     *
     * <p>This is how a module writes the texts of a document it describes with a {@link TextOwner}. The text of a line
     * a colleague has just deleted is stored and set aside, never refused.
     * {@snippet lang=java id=writeOwnedTexts :
     * @NotNull
     * static OwnedTextResult write(@NotNull final ActionCall<WriteTexts> call) throws ActionFailure {
     *     final DocumentRef letter = DocumentRef.of(call.input().document());
     *     final List<OwnedText.Slot> slots = call.input().texts().stream()
     *             .map(typed -> new OwnedText.Slot(typed.name(), Optional.of(typed.text()),
     *                     Optional.of(typed.shown())))
     *             .toList();
     *     return call.actions().run(OwnedText.ACTION,
     *             OwnedText.write(letter, LettersModule.ID, "letter", slots).inTable("Letters"));
     * }
     * }
     *
     * @param document the owner document
     * @param module   the owner module
     * @param ownerKey the owner's key, the start of new rows' keys; a key once made never changes
     * @param slots    the slots with their new texts, at least one
     * @return the request
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code slots} is empty, names a slot twice or has one without a text
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static OwnedText write(@NotNull final DocumentRef document,
                                  @NotNull final ModuleId module,
                                  @NotNull final String ownerKey,
                                  @NotNull final List<Slot> slots) {
        return new OwnedText(Operation.WRITE, document.id(), module.value(), slots,
                Optional.of(Objects.requireNonNull(ownerKey, "ownerKey")), Optional.empty());
    }

    /**
     * Returns the same request with a name for the table it may have to make.
     *
     * <p>The first typed text of a project makes the module's table. Without a name, people find it under the module's
     * id. A table that is already there keeps its name.
     *
     * @param name the name, such as the module's display name in its own language
     * @return the request
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public OwnedText inTable(@NotNull final String name) {
        return new OwnedText(this.operation, this.document, this.module, this.slots, this.ownerKey,
                Optional.of(Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns a request that marks every row of a document as belonging to a trashed owner.
     *
     * @param document the owner document
     * @param module   the owner module
     * @return the request
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static OwnedText retire(@NotNull final DocumentRef document, @NotNull final ModuleId module) {
        return new OwnedText(Operation.RETIRE, document.id(), module.value(),
                List.of(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns a request that takes the mark of a trashed owner from every row of a document.
     *
     * @param document the owner document
     * @param module   the owner module
     * @return the request
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static OwnedText restore(@NotNull final DocumentRef document, @NotNull final ModuleId module) {
        return new OwnedText(Operation.RESTORE, document.id(), module.value(),
                List.of(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns the owner of a slot of the request's document.
     *
     * @param slot the slot
     * @return the owner
     * @throws NullPointerException     if {@code slot} is {@code null}
     * @throws IllegalArgumentException if {@code slot} is not valid
     */
    @NotNull
    @Contract("_ -> new")
    public OwnerRef owner(@NotNull final String slot) {
        return new OwnerRef(this.documentRef(), slot, this.moduleId());
    }

    /**
     * Returns the owner document.
     *
     * @return the owner document
     */
    @NotNull
    public DocumentRef documentRef() {
        return DocumentRef.of(this.document);
    }

    /**
     * Returns the owner module.
     *
     * @return the owner module
     */
    @NotNull
    public ModuleId moduleId() {
        return ModuleId.of(this.module);
    }

    /**
     * What a request does to the rows of its document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Operation {

        /**
         * Finds the rows or adds them.
         */
        ENSURE,

        /**
         * Writes source texts.
         */
        WRITE,

        /**
         * Marks every row as belonging to a trashed owner.
         */
        RETIRE,

        /**
         * Takes the mark of a trashed owner away.
         */
        RESTORE
    }

    /**
     * One slot of a request.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name the slot, valid by {@link OwnerRef#isValidSlot(String)}
     * @param text for {@link Operation#ENSURE} the source text of a new row, for {@link Operation#WRITE} the new source
     *             text, where an empty text removes it
     * @param base for {@link Operation#WRITE}, the source text the person's editor showed; empty writes over any text
     * @param copy for {@link Operation#WRITE}, the string this one was pasted from: its translations come along where
     *             this one has none, as long as it still has the same source text. One that is gone or that the person
     *             may not read is passed over
     * @param languages the text in more languages, by language tag such as {@code de} or {@code ja-JP}; see
     *                  {@link #inLanguages(Map)}. Empty for a text in the source language only
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slot(@NotNull String name, @NotNull Optional<String> text, @NotNull Optional<String> base,
                       @NotNull Optional<StringRef> copy, @NotNull @Unmodifiable Map<String, String> languages) {

        /**
         * Checks the components and copies the languages.
         *
         * @throws NullPointerException     if a component is {@code null} or {@code languages} holds {@code null}
         * @throws IllegalArgumentException if {@code name} is not a valid slot, or a language tag is blank or a text
         *                                  in {@code languages} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Slot {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(base, "base");
            Objects.requireNonNull(copy, "copy");
            languages = Map.copyOf(Objects.requireNonNull(languages, "languages"));
            if (!OwnerRef.isValidSlot(name)) {
                throw new IllegalArgumentException("Invalid slot \"" + name + "\"");
            }
            for (final Map.Entry<String, String> language : languages.entrySet()) {
                if (language.getKey().isBlank() || language.getValue().isEmpty()) {
                    throw new IllegalArgumentException("The slot " + name + " names a language without a tag or "
                            + "without a text");
                }
            }
        }

        /**
         * Creates a slot in the source language only.
         *
         * @param name the slot
         * @param text the text, as for the canonical constructor
         * @param base the source text the person's editor showed, or empty
         * @param copy the string this one was pasted from, or empty
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is not a valid slot
         */
        public Slot(@NotNull final String name, @NotNull final Optional<String> text,
                    @NotNull final Optional<String> base, @NotNull final Optional<StringRef> copy) {
            this(name, text, base, copy, Map.of());
        }

        /**
         * Creates a slot whose text was not pasted.
         *
         * @param name the slot
         * @param text the text, as for the canonical constructor
         * @param base the source text the person's editor showed, or empty
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is not a valid slot
         */
        public Slot(@NotNull final String name, @NotNull final Optional<String> text,
                    @NotNull final Optional<String> base) {
            this(name, text, base, Optional.empty(), Map.of());
        }

        /**
         * Creates a slot with a text a person typed.
         *
         * @param name  the slot
         * @param typed the new source text; empty removes it
         * @param shown the source text the person's editor showed, or {@code null} to write over any text
         * @throws NullPointerException     if {@code name} or {@code typed} is {@code null}
         * @throws IllegalArgumentException if {@code name} is not a valid slot
         */
        public Slot(@NotNull final String name, @NotNull final String typed, @Nullable final String shown) {
            this(name, Optional.of(typed), Optional.ofNullable(shown), Optional.empty(), Map.of());
        }

        /**
         * Returns the slot as pasted from another string, which brings its translations along.
         *
         * @param source the string it was copied from
         * @return the slot
         * @throws NullPointerException if {@code source} is {@code null}
         */
        @NotNull
        @Contract("_ -> new")
        public Slot copyOf(@NotNull final StringRef source) {
            return new Slot(this.name, this.text, this.base, Optional.of(source), this.languages);
        }

        /**
         * Returns the slot with its text in more languages, for a module that ships its texts written in several
         * languages, such as an example it copies into a project.
         *
         * <p>Translation keeps a text in each language the table has, matched by tag without regard to case; a tag
         * without a region, such as {@code de}, also matches the table's regional languages, such as {@code de-AT}.
         * A text in the table's source language is the source text in place of {@link #text()}; the others are
         * written as translations of it, ready for review like any other. A language the table does not have is
         * left out, except in a table the request makes, which starts with the languages its texts are in. Of an
         * existing row, {@link Operation#ENSURE} changes nothing, and {@link Operation#WRITE} writes the
         * translations only for a person who may change the table, since they are a translator's work: otherwise it
         * stores nothing and quotes the typed text. A row the request adds is the owner's, with all it holds.
         * {@snippet lang=java :
         * final OwnedText.Slot line = new OwnedText.Slot("step.s1.text", Optional.of("Hello"), Optional.empty())
         *         .inLanguages(Map.of("en", "Hello", "de", "Hallo", "ja", "こんにちは"));
         * }
         *
         * @param texts the texts by language tag; no tag blank, no text empty
         * @return the slot
         * @throws NullPointerException     if {@code texts} is or holds {@code null}
         * @throws IllegalArgumentException if a tag is blank or a text empty
         */
        @NotNull
        @Contract("_ -> new")
        public Slot inLanguages(@NotNull final Map<String, String> texts) {
            return new Slot(this.name, this.text, this.base, this.copy, texts);
        }
    }
}
