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

package de.splatgames.parison.module.api;

import de.splatgames.parison.module.api.release.ReleaseEntrySpec;
import de.splatgames.parison.module.api.release.ReleaseTarget;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One of Parison's own places, where the "Show me" of a release entry can lead: a page of a project, of the person,
 * or of the server.
 *
 * <p>Parison's own release notes and every module's notes name these places the same way, with
 * {@link ReleaseEntrySpec#opens(ParisonPlace)}. A module whose change lives on one of Parison's pages, such as lines
 * that follow the project's languages, leads there instead of describing the way:
 *
 * {@snippet lang=java id=opensParisonPlace :
 * module.release("0.9.0")
 *         .entry(ChangeKind.NEW, "line-languages")
 *             .text("Each line has a column per project language. Add a language to the project and its "
 *                     + "column appears.")
 *             .text("de", "Jede Zeile hat eine Spalte pro Projektsprache. Füge dem Projekt eine Sprache hinzu, "
 *                     + "und ihre Spalte erscheint.")
 *             .text("ja", "各セリフには、プロジェクトの言語ごとに列があります。言語を追加すると、その列が表示されます。")
 *             .forActivities("write-dialogue")
 *             .opens(ParisonPlace.PROJECT_LANGUAGES)
 *         .and()
 *         .entry(ChangeKind.NEW, "export-notes")
 *             .text("Server, Modules lists what each update of the dialogue editor changed in its export.")
 *             .text("de", "Server, Module zeigt, was jedes Update des Dialogeditors an seinem Export geändert "
 *                     + "hat.")
 *             .text("ja", "「サーバー」の「モジュール」に、ダイアログエディターの更新ごとの書き出しの変更が表示されます。")
 *             .forAdministrators()
 *             .opens(ParisonPlace.SERVER_MODULES);
 * }
 *
 * <p>A place of the {@linkplain Scope#PROJECT project} opens in the project the person is in and is offered only
 * within one. A place of the {@linkplain Scope#SERVER server} is for the server's administrators: an entry names it
 * only with {@link ReleaseEntrySpec#forAdministrators()} in its audience, and Parison offers it only to an
 * administrator. Wherever a person cannot open a place, Parison offers no "Show me".
 *
 * <p>The constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseTarget.Kind#PARISON_PLACE
 */
public enum ParisonPlace {

    /**
     * The project's start page.
     */
    PROJECT_START("project-start", Scope.PROJECT),

    /**
     * The project's modules, where they are turned on and off.
     */
    PROJECT_MODULES("project-modules", Scope.PROJECT),

    /**
     * The project's members and their roles.
     */
    PROJECT_MEMBERS("project-members", Scope.PROJECT),

    /**
     * The project's languages.
     */
    PROJECT_LANGUAGES("project-languages", Scope.PROJECT),

    /**
     * The project's export.
     */
    PROJECT_EXPORT("project-export", Scope.PROJECT),

    /**
     * The project's settings.
     */
    PROJECT_SETTINGS("project-settings", Scope.PROJECT),

    /**
     * How the person works in the project: their activities and languages.
     */
    HOW_I_WORK("how-i-work", Scope.PROJECT),

    /**
     * The person's account.
     */
    ACCOUNT("account", Scope.PERSON),

    /**
     * The organizations.
     */
    ORGANIZATIONS("organizations", Scope.PERSON),

    /**
     * The server's modules and what their updates changed.
     */
    SERVER_MODULES("server-modules", Scope.SERVER),

    /**
     * The server's people.
     */
    SERVER_PEOPLE("server-people", Scope.SERVER),

    /**
     * The server's sign-in and its providers.
     */
    SERVER_SIGN_IN("server-sign-in", Scope.SERVER),

    /**
     * The server's security log.
     */
    SERVER_SECURITY_LOG("server-security-log", Scope.SERVER),

    /**
     * The server's settings.
     */
    SERVER_SETTINGS("server-settings", Scope.SERVER);

    /**
     * The name of the place in a release's target, which the browser maps to its page.
     */
    @NotNull
    private final String placeName;

    /**
     * Where the place belongs.
     */
    @NotNull
    private final Scope scope;

    /**
     * Creates a constant.
     *
     * @param placeName the name in a release's target
     * @param scope     where the place belongs
     */
    ParisonPlace(@NotNull final String placeName, @NotNull final Scope scope) {
        this.placeName = placeName;
        this.scope = scope;
    }

    /**
     * Returns the name of the place in a release's target, such as {@code project-languages}.
     *
     * <p>The name is what the server sends as the target's name and what the browser maps to the page; it never
     * changes for a constant.
     *
     * @return the name, lower-case words with single hyphens
     */
    @NotNull
    public String placeName() {
        return this.placeName;
    }

    /**
     * Returns where the place belongs, which decides who can open it.
     *
     * @return the scope
     */
    @NotNull
    public Scope scope() {
        return this.scope;
    }

    /**
     * Finds the place of a target name.
     *
     * @param placeName the name, such as {@code server-modules}
     * @return the place, or empty if Parison has no place of that name
     * @throws NullPointerException if {@code placeName} is {@code null}
     */
    @NotNull
    public static Optional<ParisonPlace> byName(@NotNull final String placeName) {
        Objects.requireNonNull(placeName, "placeName");
        for (final ParisonPlace place : values()) {
            if (place.placeName.equals(placeName)) {
                return Optional.of(place);
            }
        }
        return Optional.empty();
    }

    /**
     * Where one of Parison's places belongs, which decides who can open it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Scope {

        /**
         * A page of a project, opened in the project the person is in; every member can open it.
         */
        PROJECT,

        /**
         * A page of the person outside a project: their account, or the organizations.
         */
        PERSON,

        /**
         * A page of the server, which only its administrators can open.
         */
        SERVER
    }
}
