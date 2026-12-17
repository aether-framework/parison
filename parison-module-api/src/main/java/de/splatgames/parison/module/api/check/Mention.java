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

package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Words in a problem's message that belong to another document, shown only to the people and agents who may read
 * that document.
 *
 * <p>A check runs for the project and sees every document, but the problems list is read by people who may not see
 * them all. A message must therefore never write the name, or anything else, of a document other than the one the
 * problem lies in. It writes a slot {@code {key}} instead and adds a mention for it: Parison fills the slot, for each
 * reader, with the mention's {@link #text()} if the reader may read the mention's document, and with its
 * {@link #hidden()} words otherwise. A mention without hidden words is {@linkplain #withheld withheld}: a reader who
 * may not read its document does not see the problem at all, for problems that would tell something of the other
 * document merely by being there.
 *
 * <pre>{@code
 * context.report(Problem.error("shared-key", Place.of(character, DocumentPath.ROOT.property("key")),
 *                 "The export key " + key + " is also held by {holder}. Give one of them another key.")
 *         .mentioning(Mention.of("holder", holder, "another archetype")));
 * }</pre>
 *
 * <p>A reader who may read the holder reads "... also held by Final Boss ..."; anyone else reads "... also held by
 * another archetype ...". A module's tests read the message with every slot filled through {@link Problem#text()}.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The key is 1 to {@value #MAX_KEY_LENGTH} lower-case letters, digits and single inner hyphens, starting with a
 *       letter; the message holds its slot {@code {key}}.</li>
 *   <li>The text and the hidden words are not blank, at most {@value #MAX_TEXT_LENGTH} characters, and have no line
 *       breaks. The hidden words say what kind of thing it is without telling which one, such as "another
 *       archetype" or "a place on a map"; {@link #HIDDEN} is the neutral default.</li>
 *   <li>Slots are filled in one pass: the words of one mention never open another slot, and braces that name no
 *       mention stay as written.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key      the slot's name in the message, written {@code {key}} there
 * @param document the document the words belong to
 * @param text     what a reader who may read the document reads in the slot, such as its name
 * @param hidden   what anyone else reads in the slot, or {@code null} to withhold the problem from them
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Problem#mentioning(Mention)
 * @see CheckContext
 */
public record Mention(@NotNull String key,
                      @NotNull DocumentRef document,
                      @NotNull String text,
                      @Nullable String hidden) {

    /**
     * The words a reader reads in place of a document they may not read, unless the mention says more.
     */
    @NotNull
    public static final String HIDDEN = "a document you cannot see";

    /**
     * The most characters of a mention's key.
     */
    public static final int MAX_KEY_LENGTH = 32;

    /**
     * The most characters of a mention's text and of its hidden words.
     */
    public static final int MAX_TEXT_LENGTH = 200;

    /**
     * The form of a key.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component other than {@code hidden} is {@code null}
     * @throws IllegalArgumentException if the key, the text or the hidden words break the rules
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Mention {
        Objects.requireNonNull(key, "key");
        if (key.length() > MAX_KEY_LENGTH || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid mention key \"" + key + "\": use 1 to " + MAX_KEY_LENGTH
                    + " lower-case letters, digits and single inner hyphens, starting with a letter, for example "
                    + "holder");
        }
        Objects.requireNonNull(document, "document");
        Problem.checkText(Objects.requireNonNull(text, "text"), "mention text", MAX_TEXT_LENGTH);
        if (hidden != null) {
            Problem.checkText(hidden, "mention's hidden words", MAX_TEXT_LENGTH);
        }
    }

    /**
     * Returns a mention of a document by its name, read as {@link #HIDDEN} by anyone who may not read it.
     *
     * @param key      the slot's name in the message
     * @param document the document
     * @return the mention
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key or the document's name breaks the rules
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Mention of(@NotNull final String key, @NotNull final ProjectDocument<?> document) {
        Objects.requireNonNull(document, "document");
        return new Mention(key, DocumentRef.of(document.id()), document.name(), HIDDEN);
    }

    /**
     * Returns a mention of a document by its name, read as the given words by anyone who may not read it.
     *
     * @param key      the slot's name in the message
     * @param document the document
     * @param hidden   what anyone who may not read the document reads, such as "another archetype"
     * @return the mention
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key, the document's name or the hidden words break the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Mention of(@NotNull final String key,
                             @NotNull final ProjectDocument<?> document,
                             @NotNull final String hidden) {
        Objects.requireNonNull(document, "document");
        return new Mention(key, DocumentRef.of(document.id()), document.name(), Objects.requireNonNull(hidden,
                "hidden"));
    }

    /**
     * Returns a mention of words that belong to a document, read as {@link #HIDDEN} by anyone who may not read it.
     *
     * @param key      the slot's name in the message
     * @param document the document the words belong to
     * @param text     what a reader who may read the document reads, such as the name of an object on a map
     * @return the mention
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key or the text breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Mention of(@NotNull final String key, @NotNull final DocumentRef document,
                             @NotNull final String text) {
        return new Mention(key, document, text, HIDDEN);
    }

    /**
     * Returns a mention of words that belong to a document, read as the given words by anyone who may not read it.
     *
     * @param key      the slot's name in the message
     * @param document the document the words belong to
     * @param text     what a reader who may read the document reads
     * @param hidden   what anyone else reads, such as "a place on a map"
     * @return the mention
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key, the text or the hidden words break the rules
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static Mention of(@NotNull final String key, @NotNull final DocumentRef document,
                             @NotNull final String text, @NotNull final String hidden) {
        return new Mention(key, document, text, Objects.requireNonNull(hidden, "hidden"));
    }

    /**
     * Returns a mention that withholds the whole problem from anyone who may not read the document: for a problem
     * whose mere presence would tell something of the other document, such as a relation the other character states
     * back.
     *
     * @param key      the slot's name in the message
     * @param document the document the words belong to
     * @param text     what a reader who may read the document reads
     * @return the mention
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key or the text breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Mention withheld(@NotNull final String key, @NotNull final DocumentRef document,
                                   @NotNull final String text) {
        return new Mention(key, document, text, null);
    }

    /**
     * Fills the slots of a message for one reader.
     *
     * <p>Parison calls this for each reader of the problems list; a module's tests reach it through
     * {@link Problem#text(Predicate)}.
     *
     * @param message  the message with its slots
     * @param mentions the mentions, at most one per key
     * @param reads    tells whether the reader may read a document
     * @return the message as the reader reads it, or empty if a withheld mention's document is hidden from them
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if two mentions share a key
     */
    @NotNull
    public static Optional<String> render(@NotNull final String message,
                                          @NotNull final List<Mention> mentions,
                                          @NotNull final Predicate<DocumentRef> reads) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(reads, "reads");
        final Map<String, String> words = new HashMap<>();
        for (final Mention mention : mentions) {
            final String shown;
            if (reads.test(mention.document())) {
                shown = mention.text();
            } else if (mention.hidden() == null) {
                return Optional.empty();
            } else {
                shown = mention.hidden();
            }
            if (words.put(mention.key(), shown) != null) {
                throw new IllegalArgumentException("Two mentions share the key " + mention.key());
            }
        }
        if (words.isEmpty()) {
            return Optional.of(message);
        }
        final StringBuilder out = new StringBuilder(message.length() + 32);
        int at = 0;
        while (at < message.length()) {
            final int open = message.indexOf('{', at);
            final int close = open < 0 ? -1 : message.indexOf('}', open + 1);
            if (close < 0) {
                out.append(message, at, message.length());
                break;
            }
            final String filled = words.get(message.substring(open + 1, close));
            if (filled == null) {
                out.append(message, at, open + 1);
                at = open + 1;
            } else {
                out.append(message, at, open).append(filled);
                at = close + 1;
            }
        }
        return Optional.of(out.toString());
    }

    /**
     * Tells whether a message holds this mention's slot.
     *
     * @param message the message
     * @return whether {@code {key}} occurs in it
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @Contract(pure = true)
    boolean placedIn(@NotNull final String message) {
        return message.contains("{" + this.key + "}");
    }
}
