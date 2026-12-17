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
package de.splatgames.parison.dialog.check;

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import org.jetbrains.annotations.NotNull;

/**
 * Reports what the checks find in one conversation, up to a number somebody can still work through.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Findings {

    /**
     * How many problems of one conversation are reported.
     */
    static final int MAX = 300;

    /**
     * The code of the problem that says there are more.
     */
    @NotNull
    static final String MORE = "more-problems";

    /**
     * The conversation.
     */
    @NotNull
    private final ProjectDocument<Dialog> dialog;

    /**
     * Gets the problems.
     */
    @NotNull
    private final CheckContext context;

    /**
     * How many were found.
     */
    private int found;

    /**
     * Creates findings without a problem.
     *
     * @param dialog  the conversation
     * @param context gets the problems
     */
    Findings(@NotNull final ProjectDocument<Dialog> dialog, @NotNull final CheckContext context) {
        this.dialog = dialog;
        this.context = context;
    }

    /**
     * Reports something that breaks the conversation.
     *
     * @param code  the code
     * @param node  the id of the node
     * @param words what is wrong
     */
    void error(@NotNull final String code, @NotNull final String node, @NotNull final Words words) {
        this.add(Kind.ERROR, code, node(node), words);
    }

    /**
     * Reports something that is most likely not meant.
     *
     * @param code  the code
     * @param node  the id of the node
     * @param words what is wrong
     */
    void warning(@NotNull final String code, @NotNull final String node, @NotNull final Words words) {
        this.add(Kind.WARNING, code, node(node), words);
    }

    /**
     * Reports something worth a look.
     *
     * @param code  the code
     * @param node  the id of the node
     * @param words what there is to see
     */
    void info(@NotNull final String code, @NotNull final String node, @NotNull final Words words) {
        this.add(Kind.INFO, code, node(node), words);
    }

    /**
     * Reports something at any place.
     *
     * @param kind  how bad it is
     * @param code  the code
     * @param path  the place
     * @param words what is wrong
     */
    void add(@NotNull final Kind kind, @NotNull final String code, @NotNull final DocumentPath path,
             @NotNull final Words words) {
        this.found++;
        if (this.found <= MAX) {
            this.context.report(problem(kind, code, Place.of(this.dialog, path), words));
        } else if (this.found == MAX + 1) {
            this.context.report(problem(Kind.INFO, MORE, Place.of(this.dialog, DocumentPath.ROOT), new Words(
                    "This dialog has more than " + MAX + " problems; only the first ones are listed. Solve some of "
                            + "them to see the rest.",
                    "Dieser Dialog hat mehr als " + MAX + " Probleme; nur die ersten stehen in der Liste. Löse einige, "
                            + "um den Rest zu sehen.",
                    "この会話には" + MAX + "件を超える問題があり、最初の分だけを表示しています。いくつか解決すると残りが表示されます。")));
        }
    }

    /**
     * Returns the place of a node.
     *
     * @param id the id of the node
     * @return its path
     */
    @NotNull
    private static DocumentPath node(@NotNull final String id) {
        return DocumentPath.ROOT.property("nodes").element(id);
    }

    /**
     * Makes a problem.
     *
     * @param kind  how bad it is
     * @param code  the code
     * @param place the place
     * @param words what is wrong
     * @return the problem in every language
     */
    @NotNull
    private static Problem problem(@NotNull final Kind kind, @NotNull final String code, @NotNull final Place place,
                                   @NotNull final Words words) {
        return (switch (kind) {
            case ERROR -> Problem.error(code, place, words.en());
            case WARNING -> Problem.warning(code, place, words.en());
            case INFO -> Problem.info(code, place, words.en());
        }).translated("de", words.de()).translated("ja", words.ja());
    }

    /**
     * Counts the problems.
     *
     * @return how many were found
     */
    @NotNull
    @Override
    public String toString() {
        return "Findings[" + this.found + "]";
    }

    /**
     * How bad a problem is.
     */
    enum Kind {

        /**
         * It breaks the conversation.
         */
        ERROR,

        /**
         * It is most likely not meant.
         */
        WARNING,

        /**
         * It is worth a look.
         */
        INFO
    }
}
