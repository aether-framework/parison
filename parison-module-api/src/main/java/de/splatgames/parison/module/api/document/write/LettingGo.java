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
package de.splatgames.parison.module.api.document.write;

import org.jetbrains.annotations.NotNull;

/**
 * Lets a document go on without documents it is built on, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#letsGo(LettingGo)}.
 *
 * <p>Some documents are built on others: a character inherits its role and its schedule from an archetype, an item
 * its price from an item class. Deleting the archetype would take from every such character what it never held
 * itself. A type that others are built on declares {@linkplain
 * de.splatgames.parison.module.api.document.DocumentSpec#heldBy(
 * de.splatgames.parison.module.api.reference.ReferenceKind...) which references hold it}; Parison then refuses to
 * delete such a document while others refer to it, and names them. When the person has seen the names and decides to
 * go on, Parison asks the type of each of those documents for its content without the leaving ones: the same
 * document as before to everyone who reads it, with the values it was given now its own.
 * <pre>{@code
 * spec.letsGo((item, leaving) -> item.itemClass()
 *         .flatMap(ref -> leaving.find(ItemsModule.ITEM_CLASS, ref.id()))
 *         .map(gone -> Released.of(item.withPrice(item.price().or(gone::price)).withoutClass()))
 *         .orElseGet(() -> Released.of(item)));
 * }</pre>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The rule is pure and fast and called from any thread. It returns the content itself, or an equal value, when
 *       it has nothing to take over.</li>
 *   <li>What leaves with a document is {@linkplain Leaving#leaves(String) told together}: follow a chain of documents
 *       through those that leave, take what each of them gives, and stay built on the first one that stays.</li>
 *   <li>Texts another document keeps for a leaving one, such as its name in a translation table, belong to it and
 *       cannot be shared: name a new id in the content and return a {@link RowCopy}.</li>
 *   <li>The change is stored in the transaction of the deletion, and undoing the deletion takes it back where nobody
 *       changed it since. The type's guards are not asked, since the rule keeps what they protect.</li>
 *   <li>A rule that throws refuses the deletion; nothing is deleted and nothing is taken over.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface LettingGo<T> {

    /**
     * Returns a document's content without the documents that leave.
     *
     * @param content the stored content
     * @param leaving the documents that leave, with their contents
     * @return the content that holds itself what it was given, and the texts to copy for it
     */
    @NotNull
    Released<T> letGo(@NotNull final T content, @NotNull final Leaving leaving);
}
