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

package de.splatgames.parison.server.content.history.revert;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What an agent and a person wrote in turn into a pair of values that belong together, a character and a plan of it,
 * and what an undo of the agent's work may make of it. It keeps every write, so it knows what the stored history
 * merges away.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReuseModel {

    /**
     * Every pair that stood there.
     */
    @NotNull
    private final Set<List<String>> stood = new HashSet<>();

    /**
     * The writes that changed the character, and those that changed the plan, oldest first.
     */
    @NotNull
    private final List<List<Write>> writes = List.of(new ArrayList<>(), new ArrayList<>());

    /**
     * The pair now.
     */
    @NotNull
    private List<String> now;

    /**
     * The pair before the agent's first write, or {@code null} if it wrote nothing.
     */
    @Nullable
    private List<String> before;

    /**
     * Whether a person wrote after the agent, or undid its work.
     */
    private boolean mixed;

    /**
     * The hours that passed.
     */
    private int hour;

    /**
     * The hour the agent last saved in, whether or not that changed anything.
     */
    private int lastRun;

    /**
     * Creates the model.
     *
     * @param character the character the person chose first
     * @param plan      the plan chosen with it
     */
    ReuseModel(@NotNull final String character, @NotNull final String plan) {
        this.now = List.of(character, plan);
        this.stood.add(this.now);
    }

    /**
     * Lets an hour pass, which ends the agent's run.
     */
    void pass() {
        this.hour++;
    }

    /**
     * Writes into the pair.
     *
     * @param agent     whether the agent writes
     * @param character the character, or {@code null} to keep it
     * @param plan      the plan, or {@code null} to keep it
     */
    void write(final boolean agent, @Nullable final String character, @Nullable final String plan) {
        if (agent) {
            this.lastRun = this.hour;
        }
        final List<String> next = List.of(character == null ? this.now.get(0) : character,
                plan == null ? this.now.get(1) : plan);
        if (next.equals(this.now)) {
            return;
        }
        if (agent && this.before == null) {
            this.before = this.now;
        }
        this.mixed |= !agent && this.before != null;
        this.store(agent, next);
    }

    /**
     * Checks an undo and takes over what it stored.
     *
     * @param all             whether it undid everything, not only the agent's last run
     * @param stored          the pair it left
     * @param characterListed whether it listed the character as left alone
     * @param planListed      whether it listed the plan as left alone
     * @return what is wrong, or {@code null} if nothing is
     */
    @Nullable
    String undone(final boolean all,
                  @NotNull final List<String> stored,
                  final boolean characterListed,
                  final boolean planListed) {
        if (!this.stood.contains(stored)) {
            return "nobody chose this pair";
        }
        if (all && !this.mixed && this.before != null && !stored.equals(this.before)) {
            return "nobody wrote after the agent, but the pair did not go back to " + this.before;
        }
        final int run = all ? 0 : this.lastRun;
        for (int index = 0; index < 2; index++) {
            final String value = stored.get(index);
            // Nothing stays if what a person changed and took back again counts as no change of theirs.
            final boolean stays = value.equals(this.now.get(index)) && !value.equals(this.target(index, run, false))
                    && !value.equals(this.target(index, run, true));
            if (stays && !(index == 0 ? characterListed : planListed)) {
                return (index == 0 ? "the character" : "the plan") + " was kept back without being listed";
            }
        }
        if (!stored.equals(this.now)) {
            this.mixed = true;
            this.store(false, stored);
        }
        return null;
    }

    /**
     * Returns what one of the two values was before the agent's last writes of it.
     *
     * @param index    which value
     * @param run      the hour the undone work began in
     * @param takeBack whether to look past what a person changed and took back within an hour
     * @return the value an undo goes back to
     */
    @NotNull
    private String target(final int index, final int run, final boolean takeBack) {
        final List<Write> all = this.writes.get(index);
        String target = this.now.get(index);
        int next = all.size() - 1;
        while (next >= 0) {
            final Write write = all.get(next);
            if (write.agent() && write.hour() >= run) {
                target = write.before();
                next--;
                continue;
            }
            int first = next;
            while (first >= 0 && !all.get(first).agent() && all.get(first).hour() == write.hour()
                    && !all.get(first).before().equals(target)) {
                first--;
            }
            if (!takeBack || first < 0 || all.get(first).agent() || all.get(first).hour() != write.hour()) {
                break;
            }
            next = first - 1;
        }
        return target;
    }

    /**
     * Stores a pair.
     *
     * @param agent whether the agent stores it
     * @param next  the pair
     */
    private void store(final boolean agent, @NotNull final List<String> next) {
        for (int index = 0; index < 2; index++) {
            if (!next.get(index).equals(this.now.get(index))) {
                this.writes.get(index).add(new Write(agent, this.now.get(index), this.hour));
            }
        }
        this.now = next;
        this.stood.add(next);
    }

    /**
     * One write of one of the two values.
     *
     * @param agent  whether the agent wrote it
     * @param before the value before
     * @param hour   the hour it was written in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Write(boolean agent, @NotNull String before, int hour) {
    }
}
