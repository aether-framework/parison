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

package de.splatgames.parison.npc.api.character;

import de.splatgames.parison.npc.api.internal.Checks;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules of export keys: how a key is made from a name, how it changes, and which keys a character holds.
 *
 * <p>The export key is what a game and a migration name a character by. It is made from the name when the character
 * is created and can be edited, and it is unique per project. When it changes, the old key becomes a former key, so a
 * migration can still find the character by it; a former key is never dropped and never goes to another character.
 * A character may take one of its own former keys back, which moves it from the former keys to the key and the
 * current key to the former keys: the set of keys a character holds only ever grows.
 *
 * <p>Parison keeps the keys of all characters of a project distinct with the keys {@link #held(CharacterContent)}
 * returns, trashed characters included, and refuses a write that drops a held key with
 * {@link #refusal(CharacterContent, CharacterContent)}.
 * {@snippet lang=java :
 * String key = ExportKeys.unique(ExportKeys.fromName("Jörg Müller"), taken::contains); // "jorg_muller"
 * CharacterContent renamed = ExportKeys.rename(character, "joerg");  // "jorg_muller" becomes a former key
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportKeys {

    /**
     * The most characters of an export key.
     */
    public static final int MAX_LENGTH = 64;

    /**
     * The key {@link #fromName(String)} makes from a name that has no letter or digit it can use, such as a name in
     * Japanese script.
     */
    @NotNull
    public static final String FALLBACK = "character";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ExportKeys() {
    }

    /**
     * Makes an export key from a name: accents are dropped, letters lower-cased, every run of other characters becomes
     * one underscore, and a key that would start with a digit gets the prefix {@code c_}.
     *
     * <p>{@code "Mira"} becomes {@code mira}, {@code "Jörg Müller"} {@code jorg_muller}, {@code "Straße 7"}
     * {@code strasse_7}, {@code "7 Seas"} {@code c_7_seas}; a name without a usable letter or digit becomes
     * {@value #FALLBACK}. The key is cut to {@value #MAX_LENGTH} characters.
     *
     * @param name the name, as people typed it
     * @return a valid key; not necessarily unique, see {@link #unique(String, Predicate)}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String fromName(@NotNull final String name) {
        final String spelled = Objects.requireNonNull(name, "name")
                .replace("ß", "ss").replace("ẞ", "SS").replace("æ", "ae").replace("Æ", "AE")
                .replace("œ", "oe").replace("Œ", "OE").replace("ø", "o").replace("Ø", "O")
                .replace("ł", "l").replace("Ł", "L").replace("đ", "d").replace("Đ", "D");
        final String plain = Normalizer.normalize(spelled, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        final StringBuilder key = new StringBuilder();
        boolean gap = false;
        for (int index = 0; index < plain.length(); index++) {
            final char letter = plain.charAt(index);
            if ((letter >= 'a' && letter <= 'z') || (letter >= '0' && letter <= '9')) {
                if (gap && !key.isEmpty()) {
                    key.append('_');
                }
                key.append(letter);
                gap = false;
            } else {
                gap = true;
            }
        }
        if (key.isEmpty()) {
            return FALLBACK;
        }
        if (key.charAt(0) >= '0' && key.charAt(0) <= '9') {
            key.insert(0, "c_");
        }
        return trim(key.toString(), MAX_LENGTH);
    }

    /**
     * Returns a key that is not taken: the wanted key itself, or the wanted key with the first free suffix
     * {@code _2}, {@code _3} and so on, cut so the result keeps {@value #MAX_LENGTH} characters.
     *
     * @param wanted the wanted key, a valid key
     * @param taken  tells whether a key is held by any character of the project, former keys and trashed characters
     *               included
     * @return a valid key {@code taken} does not hold
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code wanted} is not a valid key
     */
    @NotNull
    public static String unique(@NotNull final String wanted, @NotNull final Predicate<String> taken) {
        Checks.key(wanted, "an export");
        Objects.requireNonNull(taken, "taken");
        if (wanted.length() <= MAX_LENGTH && !taken.test(wanted)) {
            return wanted;
        }
        for (long number = 2; ; number++) {
            final String suffix = "_" + number;
            final String candidate = trim(wanted, MAX_LENGTH - suffix.length()) + suffix;
            if (!taken.test(candidate)) {
                return candidate;
            }
        }
    }

    /**
     * Gives a character a new export key, keeping its current key as a former key.
     *
     * <p>A key that is one of the character's former keys comes back: it leaves the former keys and the current key
     * joins them. The new key's uniqueness in the project is checked when the character is stored.
     *
     * @param character the character
     * @param key       the new key, a valid key
     * @return the character with the new key; the character itself if the key does not change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a valid key
     */
    @NotNull
    public static CharacterContent rename(@NotNull final CharacterContent character, @NotNull final String key) {
        Objects.requireNonNull(character, "character");
        Checks.key(key, "an export");
        if (character.key().equals(key)) {
            return character;
        }
        final List<String> former = new ArrayList<>(character.formerKeys());
        former.remove(key);
        former.add(character.key());
        return new CharacterContent(key, former, character.inherits(), character.values(), character.aspects(),
                character.fields(), character.instanceLimit());
    }

    /**
     * Returns every key a character holds: its key and its former keys.
     *
     * @param character the character
     * @return the key first, then the former keys in their order
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static Set<String> held(@NotNull final CharacterContent character) {
        final Set<String> keys = new LinkedHashSet<>();
        keys.add(Objects.requireNonNull(character, "character").key());
        keys.addAll(character.formerKeys());
        return Collections.unmodifiableSet(keys);
    }

    /**
     * Tells why a change of a character or an archetype may not be stored because it drops a key the document held:
     * a key that changes without becoming a former key, or a former key that disappears. The sentence names the
     * document neutrally, so it reads right for both.
     *
     * @param before the character as stored
     * @param after  the character as it would be stored
     * @return a sentence naming the dropped keys, or {@code null} if every key held before is still held
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String refusal(@NotNull final CharacterContent before, @NotNull final CharacterContent after) {
        final Set<String> dropped = new LinkedHashSet<>(held(before));
        dropped.removeAll(held(Objects.requireNonNull(after, "after")));
        if (dropped.isEmpty()) {
            return null;
        }
        return "The export key" + (dropped.size() == 1 ? " " : "s ") + String.join(", ", dropped)
                + (dropped.size() == 1 ? " was" : " were") + " held by this document and "
                + (dropped.size() == 1 ? "stays" : "stay") + " with it, so games and migrations can still find it; "
                + "keep " + (dropped.size() == 1 ? "it as a former key." : "them as former keys.");
    }

    /**
     * Cuts a key to a length without leaving an underscore at its end.
     *
     * @param key    a valid key
     * @param length the most characters, at least one
     * @return the key, cut
     */
    @NotNull
    private static String trim(@NotNull final String key, final int length) {
        String cut = key.length() <= length ? key : key.substring(0, length);
        while (cut.length() > 1 && cut.endsWith("_")) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut;
    }
}
