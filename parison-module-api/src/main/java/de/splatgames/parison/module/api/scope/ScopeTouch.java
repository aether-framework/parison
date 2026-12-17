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
package de.splatgames.parison.module.api.scope;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The scope values one change touches, as a {@link ScopeResolver} reports them: by scope id, the values, and the
 * scopes the change touches as a whole.
 *
 * <p>Three answers are possible for each scope:
 * <ul>
 *   <li>The scope is not named: the change touches no value of it, and rules on it do not stop the change.
 *       {@link #none()} names no scope at all.</li>
 *   <li>Some values, {@link #of(ScopeRef, String...)}: the change is allowed where every touched value is allowed,
 *       such as the Japanese text of a string for someone who may change Japanese.</li>
 *   <li>The whole scope, {@link #all(ScopeRef)}: the change reaches every value of the scope at once, such as
 *       removing a string with all its languages. Only someone the project does not narrow on the scope may make it.
 *       A scope touched as a whole is not listed among the values as well.</li>
 * </ul>
 * A change that touches several scopes is allowed only where it is allowed for each of them:
 * {@snippet lang=java id=combineScopeTouches :
 * final ScopeTouch touch = ScopeTouch.of(GlossaryApi.LANGUAGE, "ja")
 *         .plus(ScopeTouch.of(GlossaryApi.LANGUAGE, "de"));
 * final ScopeTouch removal = ScopeTouch.all(GlossaryApi.LANGUAGE);
 * }
 *
 * <p>Instances are immutable and thread-safe; maps and sets are sorted, so equal touches are equal and print alike.
 *
 * @param values the touched values by scope id; never names a scope of {@code whole}
 * @param whole  the ids of the scopes the change touches as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScopeTouch(@NotNull @Unmodifiable Map<String, Set<String>> values,
                         @NotNull @Unmodifiable Set<String> whole) {

    /**
     * Sorts and copies the values and scopes, leaving out scopes with no value and the values of scopes touched as a
     * whole.
     *
     * @throws NullPointerException if a map, a key, a set or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeTouch {
        final Set<String> wholeSorted = new TreeSet<>();
        for (final String scope : Objects.requireNonNull(whole, "whole")) {
            wholeSorted.add(Objects.requireNonNull(scope, "scope"));
        }
        final Map<String, Set<String>> sorted = new TreeMap<>();
        for (final Map.Entry<String, Set<String>> entry : Objects.requireNonNull(values, "values").entrySet()) {
            final String scope = Objects.requireNonNull(entry.getKey(), "scope");
            final Set<String> set = new TreeSet<>();
            for (final String value : Objects.requireNonNull(entry.getValue(), "values")) {
                set.add(Objects.requireNonNull(value, "value"));
            }
            if (!set.isEmpty() && !wholeSorted.contains(scope)) {
                sorted.put(scope, Collections.unmodifiableSet(set));
            }
        }
        values = Collections.unmodifiableMap(sorted);
        whole = Collections.unmodifiableSet(wholeSorted);
    }

    /**
     * Creates a touch of values only, no scope touched as a whole.
     *
     * @param values the touched values by scope id
     * @throws NullPointerException if the map, a key, a set or a value is {@code null}
     */
    public ScopeTouch(@NotNull final Map<String, Set<String>> values) {
        this(values, Set.of());
    }

    /**
     * Returns the touch of a change that touches no scope value.
     *
     * @return the empty touch
     */
    @NotNull
    @Contract(pure = true)
    public static ScopeTouch none() {
        return new ScopeTouch(Map.of(), Set.of());
    }

    /**
     * Returns the touch of values of one scope.
     *
     * @param scope  the scope
     * @param values the values the change touches; none gives {@link #none()}
     * @return the touch
     * @throws NullPointerException if an argument or a value is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ScopeTouch of(@NotNull final ScopeRef scope, @NotNull final String... values) {
        Objects.requireNonNull(scope, "scope");
        return new ScopeTouch(Map.of(scope.id(), Set.of(values)), Set.of());
    }

    /**
     * Returns the touch of a change that reaches every value of a scope at once, such as removing a string with all its
     * languages; only someone the project does not narrow on the scope may make it.
     *
     * @param scope the scope
     * @return the touch
     * @throws NullPointerException if {@code scope} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ScopeTouch all(@NotNull final ScopeRef scope) {
        Objects.requireNonNull(scope, "scope");
        return new ScopeTouch(Map.of(), Set.of(scope.id()));
    }

    /**
     * Returns this touch together with another.
     *
     * @param other the other touch
     * @return a touch with the values and whole scopes of both; a scope touched as a whole by one is touched as a
     *         whole by the result
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ScopeTouch plus(@NotNull final ScopeTouch other) {
        Objects.requireNonNull(other, "other");
        final Map<String, Set<String>> both = new TreeMap<>();
        final Set<String> wholeBoth = new TreeSet<>(this.whole);
        wholeBoth.addAll(other.whole);
        for (final ScopeTouch touch : new ScopeTouch[] {this, other}) {
            touch.values.forEach((scope, set) -> both.computeIfAbsent(scope, key -> new TreeSet<>()).addAll(set));
        }
        return new ScopeTouch(both, wholeBoth);
    }

    /**
     * Returns the ids of every scope the change touches, by value or as a whole.
     *
     * @return the scope ids, sorted
     */
    @NotNull
    @Unmodifiable
    public Set<String> scopes() {
        final Set<String> scopes = new TreeSet<>(this.values.keySet());
        scopes.addAll(this.whole);
        return Collections.unmodifiableSet(scopes);
    }

    /**
     * Tells whether the change touches no scope value.
     *
     * @return {@code true} for {@link #none()}
     */
    public boolean isEmpty() {
        return this.values.isEmpty() && this.whole.isEmpty();
    }
}
