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

package de.splatgames.parison.translation.agent;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.scope.ScopeContext;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The language scope of translation tables: which language a change of a table touches, and which languages a
 * project offers to narrow someone to.
 *
 * <h2>What a change touches</h2>
 * The resolver sees the place of a changed value, as the history names it, and decides by that place alone:
 * <ul>
 *   <li>{@code /entries/{id}/texts/<language>} and every value inside it (the text, its basis, approval, draft
 *       mark, dismissed warnings and reason) touch {@code <language>};</li>
 *   <li>{@code /entries/{id}/earlierSources/...} touches nothing: an entry keeps an earlier source text exactly while
 *       a translation's basis names it, so the values follow from the translations and change when a translation is
 *       refreshed. Scoping them would refuse a translator narrowed to Japanese the refreshing of an outdated Japanese
 *       translation;</li>
 *   <li>every other value touches the scope as a whole: what all languages of a string share (the string itself when
 *       it is added or removed, its id, key, note, speaker, maximum length and the data other modules keep on it,
 *       values this version does not know) and the table's own settings (its languages, its source language, whether
 *       it asks for reviews). Only someone not narrowed by language may change them.</li>
 * </ul>
 * Tables are stored whole, so parts, objects and cells never occur; the resolver answers them with the whole scope,
 * which refuses them to everyone narrowed rather than letting them pass.
 *
 * <h2>The values offered</h2>
 * The project's languages in their order, then the languages only tables have, each once, named in English, such as
 * {@code Japanese}; a code Java does not know is its own name.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationAgents#LANGUAGE
 */
public final class LanguageScope {

    /**
     * The scope resolver of translation tables.
     */
    @NotNull
    public static final ScopeResolver RESOLVER = LanguageScope::touched;

    /**
     * The name of the entries of a table.
     */
    @NotNull
    private static final String ENTRIES = "entries";

    /**
     * The name of the texts of an entry.
     */
    @NotNull
    private static final String TEXTS = "texts";

    /**
     * The name of the earlier source texts of an entry.
     */
    @NotNull
    private static final String EARLIER_SOURCES = "earlierSources";

    /**
     * Prevents instantiation; the class only has static members.
     */
    private LanguageScope() {
    }

    /**
     * Returns what a change of a table touches, by the rules described on the class.
     *
     * @param target the changed place
     * @return the language of a text, nothing for an earlier source text, the whole scope otherwise
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    public static ScopeTouch touched(@NotNull final ScopeTarget target) {
        if (!(Objects.requireNonNull(target, "target") instanceof final ScopeTarget.Leaf leaf)) {
            return ScopeTouch.all(TranslationAgents.LANGUAGE);
        }
        final List<DocumentPath.Segment> segments = leaf.path().segments();
        if (segments.size() >= 3 && isProperty(segments.getFirst(), ENTRIES) && segments.get(1).element()) {
            final DocumentPath.Segment field = segments.get(2);
            if (segments.size() >= 4 && isProperty(field, TEXTS) && !segments.get(3).element()) {
                return ScopeTouch.of(TranslationAgents.LANGUAGE, segments.get(3).name());
            }
            if (isProperty(field, EARLIER_SOURCES)) {
                return ScopeTouch.none();
            }
        }
        return ScopeTouch.all(TranslationAgents.LANGUAGE);
    }

    /**
     * Lists the languages a project offers to narrow someone to.
     *
     * @param context the project's languages and the tables the caller may read
     * @return the project's languages, then those only tables have, each once
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<ScopeValue> values(@NotNull final ScopeContext context) {
        final Set<String> languages = new LinkedHashSet<>(context.languages().languages());
        for (final ProjectDocument<TranslationTable> table : context.documents().documents(TranslationModule.TABLE)) {
            languages.addAll(table.content().locales());
        }
        final List<ScopeValue> values = new ArrayList<>(languages.size());
        for (final String language : languages) {
            values.add(new ScopeValue(language, name(language)));
        }
        return List.copyOf(values);
    }

    /**
     * Returns the English name of a language, such as {@code Japanese} for {@code ja}.
     *
     * @param language the language code
     * @return the name, or the code itself when Java does not know it
     * @throws NullPointerException if {@code language} is {@code null}
     */
    @NotNull
    public static String name(@NotNull final String language) {
        final String name = Locale.forLanguageTag(language).getDisplayName(Locale.ENGLISH);
        return name.isBlank() ? language : name;
    }

    /**
     * Tells whether a segment is the property of a name.
     *
     * @param segment the segment
     * @param name    the property's name
     * @return {@code true} if the segment names that property
     */
    private static boolean isProperty(@NotNull final DocumentPath.Segment segment, @NotNull final String name) {
        return !segment.element() && segment.name().equals(name);
    }
}
