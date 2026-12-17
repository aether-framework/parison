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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * A translator saves whole tables with random changes of random languages, as herself over HTTP and through agents
 * with random grants, while the owner changes her language rule, saves himself, and she saves stale copies.
 *
 * <p>After every step the stored table is exactly what a reference model says: a save whose every changed value lies
 * in the languages the writer may change is stored whole; any other save stores nothing, and a refusal by scope names
 * exactly the values outside them. Nothing she was allowed to store is lost, nothing she was not allowed is stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopedSaveChaosTest extends LingoServer {

    /**
     * The languages of the table.
     */
    private static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The steps of one run.
     */
    private static final int STEPS = 40;

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Creates the test class.
     */
    ScopedSaveChaosTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 11, 23, 37, 41, 59, 61, 73, 89, 97, 101);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("whole saves under changing language rules store exactly what the writer may change")
    void scopedSaves(final long seed) {
        this.start();
        final ChaosRun run = new ChaosRun("scoped saves", seed);
        final UserEntity olga = this.olga();
        final DocumentEntity created = this.documents.create(this.projectId, LingoModule.ID.value(), "table",
                "Table", olga);
        LingoModule.Table model = table("Title", texts("a", 0), texts("b", 0), texts("c", 0));
        long version = this.documents.replace(this.projectId, created.id(), content(model), 1, created.version(),
                olga).document().version();
        List<String> rule = null;
        long stale = version;
        LingoModule.Table staleModel = model;
        for (int step = 0; step < STEPS; step++) {
            final int choice = run.below(10);
            if (choice < 2) {
                rule = switch (run.below(4)) {
                    case 0 -> null;
                    case 1 -> List.of("ja");
                    case 2 -> List.of("ja", "de");
                    default -> List.of();
                };
                run.step("rule " + rule);
                this.narrow(rule);
                continue;
            }
            if (choice == 2) {
                final LingoModule.Table wanted = changed(run, model, true);
                run.step("owner saves");
                version = this.documents.replace(this.projectId, created.id(), content(wanted), 1, version, olga)
                        .document().version();
                model = wanted;
                this.check(run, created, model, version);
                continue;
            }
            if (choice == 3) {
                run.step("stale save at " + stale);
                final LingoModule.Table wanted = changed(run, staleModel, false);
                final Outcome outcome = this.save(run, created, wanted, stale, null, null);
                // Who may not change the module at all learns that first, before any version is compared.
                final boolean mayNotChange = rule != null && rule.isEmpty();
                run.require(stale == version || outcome.status() == (mayNotChange ? 403 : 409), () -> "a stale save "
                        + "was not refused as a conflict: " + outcome);
                if (outcome.status() == 200) {
                    version = outcome.version();
                    model = wanted;
                }
                this.check(run, created, model, version);
                continue;
            }
            final boolean agent = choice >= 8;
            final List<String> grant = agent && run.chance(0.5) ? List.of("ja") : null;
            final LingoModule.Table wanted = changed(run, model, run.chance(0.15));
            final Set<String> refused = new TreeSet<>();
            final boolean whole = !entryIds(wanted).equals(entryIds(model));
            for (final LingoModule.Entry entry : wanted.entries()) {
                final LingoModule.Entry before = model.entries().stream().filter(old -> old.id().equals(entry.id()))
                        .findFirst().orElse(null);
                for (final String language : LANGUAGES) {
                    final String old = before == null ? null : before.texts().get(language);
                    if (before != null && !entry.texts().get(language).equals(old)
                            && !(allows(rule, language) && allows(grant, language))) {
                        refused.add("/entries/{" + entry.id() + "}/texts/" + language);
                    }
                }
            }
            final boolean readOnly = rule != null && rule.isEmpty();
            final boolean wholeRefused = whole && (rule != null || grant != null);
            run.step((agent ? "agent " + grant : "person") + " saves; refused " + refused + (whole ? " +entries" : ""));
            final Outcome outcome = this.save(run, created, wanted, version, agent ? this.agent(grant) : null,
                    agent ? null : this.translator);
            if (readOnly) {
                run.require(outcome.status() == 403 && outcome.refused() == null, () -> "a person without change "
                        + "rights was not refused plainly: " + outcome);
            } else if (refused.isEmpty() && !wholeRefused) {
                run.require(outcome.status() == 200, () -> "an allowed save was not stored: " + outcome);
                stale = version;
                staleModel = model;
                version = outcome.version();
                model = wanted;
            } else {
                run.require(outcome.status() == 403 && outcome.refused() != null, () -> "a save outside the scopes "
                        + "was not refused by scope: " + outcome);
                final Set<String> named = new TreeSet<>(outcome.refused());
                run.require(named.containsAll(refused), () -> "the refusal " + named + " misses " + refused);
                run.require(whole || named.equals(refused), () -> "the refusal " + named + " names more than "
                        + refused);
            }
            this.check(run, created, model, version);
        }
    }

    /**
     * Saves a table and describes the answer.
     *
     * @param run      the run
     * @param document the table
     * @param wanted   the content to save
     * @param version  the version the save is based on
     * @param agent    the agent that saves, or {@code null}
     * @param browser  the translator's browser to save over HTTP with, or {@code null} to call the service
     * @return the outcome
     */
    @NotNull
    private Outcome save(@NotNull final ChaosRun run,
                         @NotNull final DocumentEntity document,
                         @NotNull final LingoModule.Table wanted,
                         final long version,
                         @Nullable final Actor agent,
                         @Nullable final HttpTestClient browser) {
        if (browser != null && run.chance(0.5)) {
            final HttpTestClient.Answer answer = browser.send("PUT", this.project + "/documents/" + document.id()
                    + "/content", HttpTestClient.json(Map.of("content", content(wanted), "version", version,
                    "dataVersion", 1)));
            if (answer.status() == 200) {
                return new Outcome(200, this.stored(document).document().version(), null);
            }
            final JsonNode refused = answer.tree().get("refused");
            if (refused == null) {
                return new Outcome(answer.status(), -1, null);
            }
            final List<String> paths = new ArrayList<>();
            refused.forEach(entry -> paths.add(entry.get("path").stringValue()));
            return new Outcome(answer.status(), -1, paths);
        }
        try {
            final DocumentContent stored = agent == null
                    ? this.documents.replace(this.projectId, document.id(), content(wanted), 1, version, this.aiko())
                    : ActingAs.call(agent, () -> this.documents.replace(this.projectId, document.id(),
                            content(wanted), 1, version, this.aiko()));
            return new Outcome(200, stored.document().version(), null);
        } catch (final WriteRefused refusal) {
            return new Outcome(403, -1, refusal.refused().stream().map(change -> ((DocumentChange.Leaf) change)
                    .path().toString()).toList());
        } catch (final ApiException exception) {
            return new Outcome(exception.status().value(), -1, null);
        }
    }

    /**
     * Checks the stored table against the model.
     *
     * @param run      the run
     * @param document the table
     * @param model    what must be stored
     * @param version  the version it must have
     */
    private void check(@NotNull final ChaosRun run,
                       @NotNull final DocumentEntity document,
                       @NotNull final LingoModule.Table model,
                       final long version) {
        final DocumentContent stored = this.stored(document);
        run.require(stored.document().version() == version, () -> "the version is " + stored.document().version()
                + ", the model says " + version);
        run.require(stored.content().equals(content(model)), () -> "the table is " + stored.content()
                + ", the model says " + content(model));
    }

    /**
     * Reads the table as the owner.
     *
     * @param document the table
     * @return what is stored
     */
    @NotNull
    private DocumentContent stored(@NotNull final DocumentEntity document) {
        return this.documents.read(this.projectId, document.id(), this.olga());
    }

    /**
     * Changes one to three texts of random entries in random languages, the title sometimes, and with
     * {@code entries} sometimes adds or removes an entry.
     *
     * @param run     the run
     * @param table   the table to change
     * @param entries whether entries may come and go
     * @return the changed table
     */
    @NotNull
    private static LingoModule.Table changed(@NotNull final ChaosRun run,
                                             @NotNull final LingoModule.Table table,
                                             final boolean entries) {
        final List<LingoModule.Entry> list = new ArrayList<>();
        for (final LingoModule.Entry entry : table.entries()) {
            list.add(new LingoModule.Entry(entry.id(), new LinkedHashMap<>(entry.texts())));
        }
        final int changes = 1 + run.below(3);
        for (int index = 0; index < changes && !list.isEmpty(); index++) {
            final LingoModule.Entry entry = run.pick(list);
            entry.texts().put(run.pick(LANGUAGES), "t" + run.next());
        }
        String title = table.title();
        if (run.chance(0.2)) {
            title = "Title " + run.below(100);
        }
        if (entries && run.chance(0.5) && list.size() > 1) {
            list.remove(run.below(list.size()));
        } else if (entries) {
            list.add(new LingoModule.Entry("n" + Math.abs(run.next()), texts("n", run.below(100))));
        }
        return new LingoModule.Table(title, list);
    }

    /**
     * Returns the ids of a table's entries.
     *
     * @param table the table
     * @return the ids
     */
    @NotNull
    private static Set<String> entryIds(@NotNull final LingoModule.Table table) {
        final Set<String> ids = new TreeSet<>();
        table.entries().forEach(entry -> ids.add(entry.id()));
        return ids;
    }

    /**
     * Returns a text in every language.
     *
     * @param stem   the start of each text
     * @param number a number to tell texts apart
     * @return the texts by language
     */
    @NotNull
    private static Map<String, String> texts(@NotNull final String stem, final int number) {
        final Map<String, String> texts = new LinkedHashMap<>();
        for (final String language : LANGUAGES) {
            texts.put(language, stem + number + language);
        }
        return texts;
    }

    /**
     * Tells whether a rule allows a language.
     *
     * @param rule     the languages allowed, or {@code null} for every language
     * @param language the language
     * @return {@code true} if it does
     */
    private static boolean allows(@Nullable final List<String> rule, @NotNull final String language) {
        return rule == null || rule.contains(language);
    }

    /**
     * What one save answered.
     *
     * @param status  the status: 200, 403, 404 or 409
     * @param version the stored version after a stored save, otherwise -1
     * @param refused the refused paths of a refusal by scope, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(int status, long version, @Nullable List<String> refused) {
    }
}
