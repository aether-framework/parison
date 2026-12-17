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
package de.splatgames.parison.module.api.resource;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.internal.ResourceTemplates;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The name, the address template and the media type of resources a module offers to agents: documents or views of
 * them a client can attach as context, such as a translation table as CSV.
 *
 * <p>The module declares the resource with {@link ModuleSpec#resource(ResourceRef, ResourceProvider)}:
 * {@snippet lang=java id=declareResourceRef :
 * public static final ResourceRef GLOSSARY_CSV = ResourceRef.of(GlossaryModule.ID, "glossary_csv",
 *         "glossaries/{glossary}.csv", "text/csv");
 * }
 *
 * <h2>Template</h2>
 * The template is the path below {@code parison://projects/<project>/modules/<module>/}: segments of letters, digits,
 * {@code . _ -} and variables in braces, such as {@code glossaries/{glossary}.csv}. A variable matches one path
 * segment's worth of text without {@code /} and is handed to the provider by name. The name follows the rules of a
 * {@link ToolRef tool's name}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module      the module that offers the resources
 * @param name        the name within the module
 * @param uriTemplate the path template below the module's address
 * @param mimeType    the media type of the content, for example {@code text/csv}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceProvider
 */
public record ResourceRef(@NotNull ModuleId module,
                          @NotNull String name,
                          @NotNull String uriTemplate,
                          @NotNull String mimeType) {

    /**
     * The form of a resource's name, that of a tool's name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0," + (ToolRef.MAX_NAME_LENGTH - 1) + "}");

    /**
     * The form of a template.
     */
    @NotNull
    private static final Pattern TEMPLATE = Pattern.compile(
            "(?:[A-Za-z0-9._-]|\\{[a-z][a-z0-9_]{0,31}})+(?:/(?:[A-Za-z0-9._-]|\\{[a-z][a-z0-9_]{0,31}})+)*");

    /**
     * A variable of a template.
     */
    @NotNull
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z][a-z0-9_]{0,31})}");

    /**
     * The form of a media type.
     */
    @NotNull
    private static final Pattern MIME = Pattern.compile("[a-z]+/[A-Za-z0-9.+_-]+");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a component breaks its rules
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResourceRef {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(uriTemplate, "uriTemplate");
        Objects.requireNonNull(mimeType, "mimeType");
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid resource name \"" + name + "\": use the rules of a tool's "
                    + "name, for example table_csv");
        }
        if (!TEMPLATE.matcher(uriTemplate).matches()) {
            throw new IllegalArgumentException("Invalid resource template \"" + uriTemplate + "\": use segments of "
                    + "letters, digits, . _ - and variables in braces, for example tables/{table}.csv");
        }
        if (!MIME.matcher(mimeType).matches()) {
            throw new IllegalArgumentException("Invalid media type \"" + mimeType + "\", for example text/csv");
        }
    }

    /**
     * Returns the reference of a module's resources.
     *
     * @param module      the module that offers the resources
     * @param name        the name within the module, for example {@code table_csv}
     * @param uriTemplate the path template, for example {@code tables/{table}.csv}
     * @param mimeType    the media type, for example {@code text/csv}
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an argument breaks its rules
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static ResourceRef of(@NotNull final ModuleId module,
                                 @NotNull final String name,
                                 @NotNull final String uriTemplate,
                                 @NotNull final String mimeType) {
        return new ResourceRef(module, name, uriTemplate, mimeType);
    }

    /**
     * Returns the names of the template's variables.
     *
     * @return the names in the order they appear
     */
    @NotNull
    @Unmodifiable
    public List<String> variables() {
        final List<String> names = new ArrayList<>();
        final Matcher matcher = VARIABLE.matcher(this.uriTemplate);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return List.copyOf(names);
    }

    /**
     * Returns the address of one of these resources in a project, with the template's variables filled in.
     *
     * <p>A provider lists its resources with it, so every listed address matches the template:
     * {@snippet lang=java id=resourceAddress :
     * final ResourceUri address = GlossaryApi.GLOSSARY_CSV.uri("p1", Map.of("glossary", "g1"));
     * // parison://projects/p1/modules/acme.glossary/glossaries/g1.csv
     * }
     * A value may hold any character; it is percent-encoded in the address and handed back decoded to
     * {@link ResourceProvider#read(ResourceCall, Map)}.
     *
     * @param project   the project's id
     * @param variables the values of the template's variables by name, each at least one character
     * @return the address
     * @throws NullPointerException     if an argument or a value is {@code null}
     * @throws IllegalArgumentException if a variable of the template has no value or an empty one, or a value is
     *                                  given for a name the template does not have
     */
    @NotNull
    @Contract("_, _ -> new")
    public ResourceUri uri(@NotNull final String project, @NotNull final Map<String, String> variables) {
        return ResourceUri.module(Objects.requireNonNull(project, "project"), this.module,
                ResourceTemplates.expand(this, variables));
    }

    /**
     * Returns the id agents see.
     *
     * @return {@code <module>.<name>}
     */
    @NotNull
    public String id() {
        return this.module.value() + "." + this.name;
    }
}
