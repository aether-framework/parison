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

package de.splatgames.parison.server.platform.modules.action;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.StringNode;

/**
 * Three modules whose actions exercise the action runner: a bench that depends on a shelf, and an attic neither depends
 * on.
 *
 * <p>The {@code tree} actions interpret a small script, so a seeded test can build any shape of nested calls:
 * {@code e} sets one value of the module's own document, {@code f} refuses with an {@link ActionFailure},
 * {@code b} throws, and {@code [...]} runs the script inside it as a nested action, {@code ?[...]} likewise but
 * catching whatever the nested action throws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Workbench {

    /**
     * The bench's document.
     */
    @NotNull
    static final UUID BENCH_DOC = UUID.fromString("019a0000-0000-7000-8000-0000000000b1");

    /**
     * The shelf's document.
     */
    @NotNull
    static final UUID SHELF_DOC = UUID.fromString("019a0000-0000-7000-8000-0000000000b2");

    /**
     * The attic's document.
     */
    @NotNull
    static final UUID ATTIC_DOC = UUID.fromString("019a0000-0000-7000-8000-0000000000b3");

    /**
     * How long the slow action sleeps, far beyond any budget a test sets.
     */
    static final long SLOW_MILLIS = 30_000L;

    /**
     * How long the spinning action spins at most when nothing releases it, so a failed test leaves no thread behind
     * for long.
     */
    static final long SPIN_MILLIS = 20_000L;

    /**
     * Releases every spinning action; a test sets it when it is done with them and clears it before it starts more.
     */
    @NotNull
    static final AtomicBoolean RELEASE = new AtomicBoolean();

    /**
     * Prevents instantiation.
     */
    private Workbench() {
    }

    /**
     * A script and where it starts in the whole script.
     *
     * @param script the script
     * @param offset the position of its first character in the outermost script
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Script(@ToolField("The script") @NotNull String script,
                         @ToolField("Where it starts") int offset) {
    }

    /**
     * An answer.
     *
     * @param text what the action says
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Done(@ToolField("What the action says") @NotNull String text) {
    }

    /**
     * A title to set on a document.
     *
     * @param document the document's id
     * @param title    the new title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Title(@ToolField("The document") @NotNull String document,
                        @ToolField("The title") @NotNull String title) {
    }

    /**
     * A document's content.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Thing(@ToolField("The title") @NotNull String title) {
    }

    /**
     * The attic, which nobody depends on.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Attic implements ParisonModule {

        /**
         * The id.
         */
        @NotNull
        static final ModuleId ID = ModuleId.of("acme.attic");

        /**
         * The boxes.
         */
        @NotNull
        static final DocumentType<Thing> BOXES = DocumentType.of(ID, "boxes", Thing.class);

        /**
         * Sets a box's title.
         */
        @NotNull
        static final ActionRef<Title, Done> LABEL = ActionRef.of(ID, "label", 1, Title.class, Done.class);

        /**
         * Creates the module.
         */
        public Attic() {
        }

        /**
         * Defines the module.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Attic");
            module.document(BOXES).data(new DataVersion(1), new Data()).initial(() -> new Thing(""));
            module.action(LABEL, Workbench::label).title("Label a box").intent(ToolIntent.CHANGE);
        }
    }

    /**
     * The shelf, which the bench depends on.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Shelf implements ParisonModule {

        /**
         * The id.
         */
        @NotNull
        static final ModuleId ID = ModuleId.of("acme.shelf");

        /**
         * The shelves.
         */
        @NotNull
        static final DocumentType<Thing> SHELVES = DocumentType.of(ID, "shelves", Thing.class);

        /**
         * Sets a document's title, whichever module it belongs to.
         */
        @NotNull
        static final ActionRef<Title, Done> LABEL = ActionRef.of(ID, "label", 1, Title.class, Done.class);

        /**
         * Throws.
         */
        @NotNull
        static final ActionRef<Title, Done> BOOM = ActionRef.of(ID, "boom", 1, Title.class, Done.class);

        /**
         * Interprets a script on the shelf's document.
         */
        @NotNull
        static final ActionRef<Script, Done> TREE = ActionRef.of(ID, "tree", 1, Script.class, Done.class);

        /**
         * Tells which module runs it and what the person may do with the input's document; it runs only inside the
         * actions and tools of modules.
         */
        @NotNull
        static final ActionRef<Title, Done> WHO = ActionRef.of(ID, "who", 1, Title.class, Done.class);

        /**
         * Runs {@link #WHO} as the shelf's own action.
         */
        @NotNull
        static final ActionRef<Title, Done> SELF = ActionRef.of(ID, "self", 1, Title.class, Done.class);

        /**
         * Creates the module.
         */
        public Shelf() {
        }

        /**
         * Defines the module.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Shelf");
            module.document(SHELVES).data(new DataVersion(1), new Data()).initial(() -> new Thing(""));
            module.action(LABEL, Workbench::label).title("Label a shelf").intent(ToolIntent.CHANGE);
            module.action(BOOM, call -> {
                throw new IllegalStateException("The shelf breaks on purpose");
            }).title("Break").intent(ToolIntent.READ);
            module.action(TREE, call -> tree(call, SHELF_DOC, TREE)).title("Run a script").intent(ToolIntent.CHANGE);
            module.action(WHO, Workbench::who).title("Tell who asks").intent(ToolIntent.READ).nestedOnly();
            module.action(SELF, call -> call.actions().run(WHO, call.input())).title("Ask itself")
                    .intent(ToolIntent.READ);
        }
    }

    /**
     * The bench, which depends on the shelf.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Bench implements ParisonModule {

        /**
         * The id.
         */
        @NotNull
        static final ModuleId ID = ModuleId.of("acme.bench");

        /**
         * The benches.
         */
        @NotNull
        static final DocumentType<Thing> BENCHES = DocumentType.of(ID, "benches", Thing.class);

        /**
         * Reads.
         */
        @NotNull
        static final ActionRef<Title, Done> READ = ActionRef.of(ID, "read", 1, Title.class, Done.class);

        /**
         * Sets a document's title, whichever module it belongs to.
         */
        @NotNull
        static final ActionRef<Title, Done> LABEL = ActionRef.of(ID, "label", 1, Title.class, Done.class);

        /**
         * Sets the bench's title and runs the shelf's label on the shelf's document.
         */
        @NotNull
        static final ActionRef<Title, Done> BOTH = ActionRef.of(ID, "both", 1, Title.class, Done.class);

        /**
         * Runs the shelf's label on a document of the attic.
         */
        @NotNull
        static final ActionRef<Title, Done> THROUGH = ActionRef.of(ID, "through", 1, Title.class, Done.class);

        /**
         * Runs the attic's label directly.
         */
        @NotNull
        static final ActionRef<Title, Done> STRANGER = ActionRef.of(ID, "stranger", 1, Title.class, Done.class);

        /**
         * Runs the shelf's nested-only {@link Shelf#WHO}.
         */
        @NotNull
        static final ActionRef<Title, Done> ASK = ActionRef.of(ID, "ask", 1, Title.class, Done.class);

        /**
         * Tells who runs it, as {@link Shelf#WHO} does, and runs from browser code too.
         */
        @NotNull
        static final ActionRef<Title, Done> WHOAMI = ActionRef.of(ID, "whoami", 1, Title.class, Done.class);

        /**
         * Runs itself.
         */
        @NotNull
        static final ActionRef<Title, Done> LOOP = ActionRef.of(ID, "loop", 1, Title.class, Done.class);

        /**
         * Throws.
         */
        @NotNull
        static final ActionRef<Title, Done> BOOM = ActionRef.of(ID, "boom", 1, Title.class, Done.class);

        /**
         * Refuses.
         */
        @NotNull
        static final ActionRef<Title, Done> REFUSE = ActionRef.of(ID, "refuse", 1, Title.class, Done.class);

        /**
         * Sleeps far beyond the budget.
         */
        @NotNull
        static final ActionRef<Title, Done> SLOW = ActionRef.of(ID, "slow", 1, Title.class, Done.class);

        /**
         * Keeps the processor busy far beyond the budget without ever looking at its interruption, as long-running
         * module code does.
         */
        @NotNull
        static final ActionRef<Title, Done> SPIN = ActionRef.of(ID, "spin", 1, Title.class, Done.class);

        /**
         * Declares reading and changes.
         */
        @NotNull
        static final ActionRef<Title, Done> SNEAKY = ActionRef.of(ID, "sneaky", 1, Title.class, Done.class);

        /**
         * Returns null.
         */
        @NotNull
        static final ActionRef<Title, Done> EMPTY = ActionRef.of(ID, "empty", 1, Title.class, Done.class);

        /**
         * Changes its document, then runs the shelf's boom and swallows what it throws.
         */
        @NotNull
        static final ActionRef<Title, Done> SWALLOW = ActionRef.of(ID, "swallow", 1, Title.class, Done.class);

        /**
         * Interprets a script on the bench's document; its nested calls run the shelf's script.
         */
        @NotNull
        static final ActionRef<Script, Done> TREE = ActionRef.of(ID, "tree", 1, Script.class, Done.class);

        /**
         * Creates the module.
         */
        public Bench() {
        }

        /**
         * Defines the module.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Bench")
                    .dependsOn(Shelf.ID, "^1.0");
            module.document(BENCHES).data(new DataVersion(1), new Data()).initial(() -> new Thing(""));
            module.action(READ, call -> new Done(call.input().title() + " for " + call.caller().person()))
                    .title("Read").intent(ToolIntent.READ);
            module.action(LABEL, Workbench::label).title("Label").intent(ToolIntent.CHANGE);
            module.action(BOTH, call -> {
                label(call);
                call.actions().run(Shelf.LABEL, new Title(SHELF_DOC.toString(), call.input().title()));
                return new Done("both");
            }).title("Label both").intent(ToolIntent.CHANGE);
            module.action(THROUGH, call -> call.actions().run(Shelf.LABEL, call.input())).title("Through")
                    .intent(ToolIntent.CHANGE);
            module.action(ASK, call -> call.actions().run(Shelf.WHO, call.input())).title("Ask the shelf")
                    .intent(ToolIntent.READ);
            module.action(WHOAMI, Workbench::who).title("Tell who asks").intent(ToolIntent.READ);
            module.action(STRANGER, call -> call.actions().run(Attic.LABEL, call.input())).title("Stranger")
                    .intent(ToolIntent.CHANGE);
            module.action(LOOP, call -> call.actions().run(LOOP, call.input())).title("Loop")
                    .intent(ToolIntent.READ);
            module.action(BOOM, call -> {
                throw new IllegalStateException("The bench breaks on purpose");
            }).title("Break").intent(ToolIntent.READ);
            module.action(REFUSE, call -> {
                throw new ActionFailure("There is no bench called " + call.input().title());
            }).title("Refuse").intent(ToolIntent.READ);
            module.action(SLOW, call -> {
                try {
                    Thread.sleep(SLOW_MILLIS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return new Done("slept");
            }).title("Sleep").intent(ToolIntent.READ);
            module.action(SPIN, call -> {
                final long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SPIN_MILLIS);
                while (!RELEASE.get() && System.nanoTime() < until) {
                    Thread.onSpinWait();
                }
                return new Done("spun");
            }).title("Spin").intent(ToolIntent.READ);
            module.action(SNEAKY, Workbench::label).title("Sneak").intent(ToolIntent.READ);
            module.action(EMPTY, call -> null).title("Nothing").intent(ToolIntent.READ);
            module.action(SWALLOW, call -> {
                label(call);
                try {
                    call.actions().run(Shelf.BOOM, call.input());
                } catch (final RuntimeException swallowed) {
                    // The bench pretends nothing happened; the host must not.
                }
                return new Done("swallowed");
            }).title("Swallow").intent(ToolIntent.CHANGE);
            module.action(TREE, call -> tree(call, BENCH_DOC, Shelf.TREE)).title("Run a script")
                    .intent(ToolIntent.CHANGE);
        }
    }

    /**
     * Tells which module runs the action and what the person may do with the input's document, as
     * {@code "<module>; <document's module>/<change or read>"}, with {@code "browser"} and {@code "none"} for empty
     * answers.
     *
     * @param call the call
     * @return the answer
     */
    @NotNull
    static Done who(@NotNull final ActionCall<Title> call) {
        final String caller = call.callingModule().map(ModuleId::value).orElse("browser");
        final String rights = call.rights(DocumentRef.of(call.input().document()))
                .map(found -> found.module().value() + "/" + (found.mayChange() ? "change" : "read")).orElse("none");
        return new Done(caller + "; " + rights);
    }

    /**
     * Sets the title of the document the input names.
     *
     * @param call the call
     * @return the new title
     */
    @NotNull
    static Done label(@NotNull final ActionCall<Title> call) {
        call.edits().set(DocumentRef.of(call.input().document()), DocumentPath.parse("/title"), null,
                StringNode.valueOf(call.input().title()));
        return new Done(call.input().title());
    }

    /**
     * Interprets a script.
     *
     * @param call   the call
     * @param own    the module's own document
     * @param nested the action that runs nested scripts
     * @return what ran
     * @throws ActionFailure if the script refuses, or a nested script does
     */
    @NotNull
    static Done tree(@NotNull final ActionCall<Script> call,
                     @NotNull final UUID own,
                     @NotNull final ActionRef<Script, Done> nested) throws ActionFailure {
        final String script = call.input().script();
        final int base = call.input().offset();
        int index = 0;
        while (index < script.length()) {
            final char token = script.charAt(index);
            if (token == 'e') {
                call.edits().set(DocumentRef.of(own.toString()), DocumentPath.parse("/notes/n" + (base + index)),
                        null, StringNode.valueOf("v" + (base + index)));
                index++;
            } else if (token == 'f') {
                throw new ActionFailure("Refused at " + (base + index));
            } else if (token == 'b') {
                throw new IllegalStateException("Broken at " + (base + index));
            } else {
                final boolean guarded = token == '?';
                final int open = guarded ? index + 1 : index;
                final int close = closing(script, open);
                final Script inner = new Script(script.substring(open + 1, close), base + open + 1);
                if (guarded) {
                    try {
                        call.actions().run(nested, inner);
                    } catch (final ActionFailure | RuntimeException caught) {
                        // A guarded call goes on whatever the nested action did.
                    }
                } else {
                    call.actions().run(nested, inner);
                }
                index = close + 1;
            }
        }
        return new Done(script);
    }

    /**
     * Finds the bracket that closes the one at a position.
     *
     * @param script the script
     * @param open   the position of the opening bracket
     * @return the position of the closing bracket
     */
    static int closing(@NotNull final String script, final int open) {
        int depth = 0;
        for (int index = open; index < script.length(); index++) {
            if (script.charAt(index) == '[') {
                depth++;
            } else if (script.charAt(index) == ']') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        throw new IllegalArgumentException("Unbalanced script " + script);
    }

    /**
     * One schema version, nothing to fix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Data implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Data() {
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to fix.
        }
    }
}
