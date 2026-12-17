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

package de.splatgames.parison.server.platform.modules.agent.tool;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.JsonEditApplier;
import de.splatgames.parison.module.api.tool.internal.ModuleEditContext;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One tool a module offers agents, ready to list and to call.
 *
 * <p>The tool is published under its id, {@code <module>.<name>}, with the title, description, intent and the JSON
 * Schemas derived from its input and output records. {@link #input(JsonNode)} turns an agent's arguments into the input
 * record exactly as far as the input schema allows, {@link #output(Record)} turns the output record into structured
 * content that fits the output schema, and {@link #applier(Function, BiFunction)} applies the tool's edits to the
 * module's documents with the same code the module test kit uses.
 *
 * <p>Instances are immutable and thread-safe; each call of {@link #registered()} returns the same schemas, which a
 * caller must not change.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleTools
 */
public final class ModuleTool<I extends Record, O extends Record> {

    /**
     * The module that offers the tool.
     */
    @NotNull
    private final ModuleDefinition module;

    /**
     * The tool's checked declaration.
     */
    @NotNull
    private final ToolDefinition<I, O> definition;

    /**
     * The tool as the agents' endpoint lists it.
     */
    @NotNull
    private final RegisteredTool registered;

    /**
     * Decodes the input.
     */
    @NotNull
    private final Codec<I> inputCodec;

    /**
     * Encodes the output.
     */
    @NotNull
    private final Codec<O> outputCodec;

    /**
     * Creates the tool.
     *
     * @param module     the module that offers the tool
     * @param definition the tool's checked declaration
     * @throws IllegalArgumentException if the input or output record cannot be derived, which the module's
     *                                  declaration check already refuses
     */
    ModuleTool(@NotNull final ModuleDefinition module, @NotNull final ToolDefinition<I, O> definition) {
        this.module = module;
        this.definition = definition;
        this.inputCodec = RecordCodecs.exact(definition.ref().input());
        this.outputCodec = RecordCodecs.exact(definition.ref().output());
        this.registered = new RegisteredTool(definition.ref().id(), definition.title(), definition.description(),
                RecordSchemas.derive(definition.ref().input()), RecordSchemas.derive(definition.ref().output()),
                definition.intent(), definition.idempotent(), module.id().value());
    }

    /**
     * Returns the module that offers the tool.
     *
     * @return the module's definition
     */
    @NotNull
    @Contract(pure = true)
    public ModuleDefinition module() {
        return this.module;
    }

    /**
     * Returns the tool's checked declaration, with its provider.
     *
     * @return the declaration
     */
    @NotNull
    @Contract(pure = true)
    public ToolDefinition<I, O> definition() {
        return this.definition;
    }

    /**
     * Returns the tool as the agents' endpoint lists it.
     *
     * @return the published name, title, description, schemas, intent and module
     */
    @NotNull
    @Contract(pure = true)
    public RegisteredTool registered() {
        return this.registered;
    }

    /**
     * Decodes an agent's arguments into the input record.
     *
     * <p>Everything the input schema accepts decodes, and nothing else; the record's constructor runs, so its own
     * checks apply as well.
     *
     * @param arguments the arguments as the agent sent them; {@code null} counts as no arguments
     * @return the input
     * @throws IllegalArgumentException if the arguments do not fit the input schema or the record refuses them; the
     *                                  message names the field and is meant for the agent
     */
    @NotNull
    public I input(@Nullable final JsonNode arguments) {
        final JsonNode given = arguments == null || arguments.isNull() || arguments.isMissingNode()
                ? JsonNodeOps.INSTANCE.emptyMap() : arguments;
        final DataResult<I> decoded = this.inputCodec.parse(JsonNodeOps.INSTANCE, given);
        return decoded.result().orElseThrow(() -> new IllegalArgumentException("The arguments of "
                + this.registered.name() + " do not fit its input schema: " + decoded.error().orElse("")));
    }

    /**
     * Encodes the tool's output as structured content.
     *
     * @param output the output the tool returned
     * @return the output as JSON, which fits the output schema
     * @throws NullPointerException     if {@code output} is {@code null}
     * @throws IllegalArgumentException if the output does not fit its schema, such as a list longer than its bound;
     *                                  a failure of the module, not of the agent
     */
    @NotNull
    public JsonNode output(@NotNull final O output) {
        Objects.requireNonNull(output, "output");
        final DataResult<JsonNode> encoded = this.outputCodec.encodeStart(JsonNodeOps.INSTANCE, output);
        return encoded.result().orElseThrow(() -> new IllegalArgumentException("The output of "
                + this.registered.name() + " does not fit its output schema: " + encoded.error().orElse("")));
    }

    /**
     * Returns the applier of the tool's edits: the module's parts, stamps and rules, with the host's knowledge of
     * document types and the names of created documents.
     *
     * @param typeOf  the type of a document the call may touch, or {@code null} if the host does not know it
     * @param created names a document the call creates, from the creation and its place in the call, from 1
     * @return the applier
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public JsonEditApplier applier(
            @NotNull final Function<? super DocumentRef, ? extends DocumentType<?>> typeOf,
            @NotNull final BiFunction<? super Edit.DocumentEdit, Integer, DocumentRef> created) {
        return new JsonEditApplier(new ModuleEditContext(this.module, typeOf, created));
    }

    /**
     * Returns the published name.
     *
     * @return a text for debugging
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleTool[" + this.registered.name() + "]";
    }
}
