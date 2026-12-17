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

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Says which texts the documents of a type have, so that Translation keeps their rows in step with the documents.
 *
 * <p>This is all a module with texts writes. Its integration with Translation contributes one function:
 * {@snippet lang=java id=contributeTextOwner :
 * spec.contribute(TranslationApi.TEXT_OWNERS, TextOwner.of(LettersModule.LETTER, LetterTexts::of));
 * }
 * Whoever changes the document then, a person, an agent, a restored version, an accepted suggestion or an import, the
 * rows follow in the same transaction: a row takes the place, the speaker, the context and the limit its slot has in
 * the document; the row of a deleted line is {@linkplain AsideReason#SLOT_GONE set aside} with its text and its
 * translations, and is back when the line is. Nothing is ever deleted, and no text is changed. A text a person types is
 * written by the module's own action with
 * {@link OwnedText#write(de.splatgames.parison.module.api.reference.DocumentRef,
 * de.splatgames.parison.module.api.ModuleId, String, java.util.List)}.
 *
 * <h2>When one person writes a line and another deletes it</h2>
 * Typing a text does not change the document, so the document's own merge cannot notice the two. These rules make sure
 * that the words do not disappear without anyone knowing:
 * <ul>
 *   <li>A text is stored whether its line is there or not, in whichever order the two arrive. Writing one for a line
 *       that was deleted fills the row that is set aside; it is neither refused nor made visible in the game.</li>
 *   <li>The document decides alone what is in use. The line needs no mark of its own, and nothing has to be sent to
 *       undo the deletion: whoever puts the element back into the document, with the same id, has the row with its
 *       text and every translation back.</li>
 *   <li>The editor knows that a line went while somebody wrote it, because the element is missing in the open
 *       document, and says so to the person who wrote. It keeps the element as it was when the writing began beside
 *       the typed text, so that bringing both back is one change of the document. Translation's field for owned texts
 *       does all of this; a module gives it only the place of the element.</li>
 * </ul>
 * The module does nothing for it but to name its slots after the stable ids of their elements.
 *
 * <h2>Contract</h2>
 * The function is pure and quick, and it may be called from any thread. A row is judged by it alone, so it says
 * {@link DocumentTexts.Builder#keep} about what it cannot read. When it throws, all rows of the document stay as they
 * are and Parison tries again later. While the module is turned off, the rows of its documents stay as they are too.
 * Only the module that declares a document type names its texts; what another module says about it is ignored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.translation.api.TranslationApi#TEXT_OWNERS
 */
public interface TextOwner {

    /**
     * Returns the document type whose texts this names.
     *
     * @return a type of the contributing module
     */
    @NotNull
    DocumentType<?> type();

    /**
     * Returns the texts of a document.
     *
     * @param document   a document of {@link #type()}
     * @param extensions what the modules of the project contribute, for a document whose elements other modules define
     * @return the texts
     * @throws RuntimeException if the document cannot be read; its rows stay as they are then
     */
    @NotNull
    DocumentTexts texts(@NotNull final StoredDocument document, @NotNull final Extensions extensions);

    /**
     * Returns the owner of a type whose documents say by themselves which texts they have.
     *
     * @param <T>   the Java type of the content
     * @param type  the document type
     * @param texts lists the texts of a document
     * @return the owner
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    static <T> TextOwner of(@NotNull final DocumentType<T> type,
                            @NotNull final Function<? super T, DocumentTexts> texts) {
        Objects.requireNonNull(texts, "texts");
        return of(type, (content, extensions) -> texts.apply(content));
    }

    /**
     * Returns the owner of a type with elements other modules define, such as the steps of a scene.
     *
     * @param <T>   the Java type of the content
     * @param type  the document type
     * @param texts lists the texts of a document, given what the modules of the project contribute
     * @return the owner
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    static <T> TextOwner of(@NotNull final DocumentType<T> type,
                            @NotNull final BiFunction<? super T, ? super Extensions, DocumentTexts> texts) {
        return new TypedTextOwner<>(type, texts);
    }
}
