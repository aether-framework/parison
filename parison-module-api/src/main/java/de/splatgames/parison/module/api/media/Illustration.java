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

package de.splatgames.parison.module.api.media;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.internal.IdSyntax;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.ByteArrayInputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A checked illustration file: the picture of an {@link IllustrationDefinition}, read from the module's jar and
 * reduced to the elements and attributes Parison draws.
 *
 * <p>Parison draws an illustration inline in its pages, rebuilt element by element from this checked tree and never
 * from the file's text, and colors it from the theme. A file is therefore pictures only, never code, styles, words or
 * a way out of the server. {@link #check(IllustrationDefinition, byte[])} accepts a small, plain SVG and refuses:
 * <ul>
 *   <li>a file above {@value #MAX_BYTES} bytes, or one that is not well-formed XML;</li>
 *   <li>a document type declaration, entity references and processing instructions;</li>
 *   <li>a root element other than {@code svg} in the SVG namespace, or one without a {@code viewBox} of four numbers
 *       with a positive width and height;</li>
 *   <li>any element outside the SVG namespace, and every SVG element outside shapes ({@code path}, {@code rect},
 *       {@code circle}, {@code ellipse}, {@code line}, {@code polyline}, {@code polygon}), groups ({@code g},
 *       {@code defs}), {@code clipPath}, {@code mask}, and {@code title} and {@code desc}, which are dropped; that
 *       leaves out {@code text}, {@code script}, {@code style}, {@code image}, {@code foreignObject}, {@code a},
 *       {@code use}, {@code symbol}, gradients, filters and every animation element ({@code animate},
 *       {@code animateTransform}, {@code animateMotion}, {@code set}, {@code discard}), the elements through which
 *       SVG sanitizers are known to be bypassed; motion comes only from the steps of a scene;</li>
 *   <li>text outside {@code title} and {@code desc}: words belong in the module's messages, so one picture serves
 *       every language;</li>
 *   <li>an event handler attribute such as {@code onload}, {@code class} and {@code style}, any {@code data-}
 *       attribute other than {@code data-layer} and {@code data-scene}, and any attribute in a namespace, XLink
 *       included, other than XML;</li>
 *   <li>every {@code href}, also one that points into the file, a {@code url(…)} that does not point into the file
 *       ({@code url(#id)}, as a clip path or mask uses it), {@code javascript:} or {@code @import} anywhere in an
 *       attribute value, and a backslash in one, with which a CSS escape could hide a reference.</li>
 * </ul>
 *
 * <h2>Layers</h2>
 * <ul>
 *   <li>{@code data-layer} names the color role of an element and everything in it: {@code ink} for the lines and
 *       the foreground, {@code accent} for what the picture is about, drawn in the module's color, and {@code wash}
 *       for a quiet tint of it behind. Every shape outside {@code defs}, {@code clipPath} and {@code mask} lies in
 *       such a layer. Parison replaces every {@code fill} and {@code stroke} other than {@code none} with the role's
 *       color of the current theme; opacity attributes stay, so shades come from opacity.</li>
 *   <li>{@code data-scene} names an element the steps of a scene move, in the form of an activity id, each name
 *       once in the file and never inside {@code defs}, {@code clipPath} or {@code mask}, which are not drawn where
 *       they stand. Every layer a step of the definition names must be in the file.</li>
 * </ul>
 * {@snippet lang=xml :
 * <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 100">
 *   <g data-layer="wash"><rect x="8" y="8" width="144" height="84" rx="10" fill="#000" opacity="0.4"/></g>
 *   <g data-layer="ink" data-scene="spawn-tile"><rect x="64" y="40" width="20" height="20" fill="none"
 *       stroke="#000" stroke-width="2"/></g>
 *   <g data-layer="accent" data-scene="spawn-point"><circle cx="74" cy="50" r="6" fill="#000"/></g>
 * </svg>
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#illustration(String)
 * @see ModuleTester#illustrations()
 */
public final class Illustration {

    /**
     * The largest illustration file accepted, in bytes.
     */
    public static final int MAX_BYTES = 24 * 1024;

    /**
     * The color roles a {@code data-layer} attribute may name.
     */
    @NotNull
    @Unmodifiable
    public static final Set<String> ROLES = Set.of("ink", "accent", "wash");

    /**
     * The namespace of SVG elements.
     */
    private static final String SVG_NAMESPACE = "http://www.w3.org/2000/svg";

    /**
     * The elements kept in the checked tree.
     */
    private static final Set<String> ELEMENTS = Set.of("svg", "g", "defs", "path", "rect", "circle", "ellipse",
            "line", "polyline", "polygon", "clipPath", "mask");

    /**
     * The elements accepted but dropped with their content, because Parison shows illustrations to assistive
     * technology as decoration.
     */
    private static final Set<String> DROPPED = Set.of("title", "desc");

    /**
     * The elements that draw.
     */
    private static final Set<String> SHAPES = Set.of("path", "rect", "circle", "ellipse", "line", "polyline",
            "polygon");

    /**
     * The elements whose content is drawn only where it is referenced, so it needs no color role of its own.
     */
    private static final Set<String> REFERENCED = Set.of("defs", "clipPath", "mask");

    /**
     * A {@code viewBox} value: four numbers separated by white space or commas.
     */
    private static final Pattern VIEW_BOX = Pattern.compile(
            "\\s*(-?[0-9.]+(?:e-?[0-9]+)?)[\\s,]+(-?[0-9.]+(?:e-?[0-9]+)?)[\\s,]+([0-9.]+(?:e-?[0-9]+)?)[\\s,]+"
                    + "([0-9.]+(?:e-?[0-9]+)?)\\s*");

    /**
     * The definition the file was checked against.
     */
    @NotNull
    private final IllustrationDefinition definition;

    /**
     * The checked root element.
     */
    @NotNull
    private final Element root;

    /**
     * The names of the file's {@code data-scene} layers, in document order.
     */
    @NotNull
    private final Set<String> layers;

    /**
     * The size of the file in bytes.
     */
    private final int size;

    /**
     * Creates a checked illustration.
     *
     * @param definition the definition
     * @param root       the checked root element
     * @param layers     the file's scene layers in document order
     * @param size       the file's size in bytes
     */
    private Illustration(@NotNull final IllustrationDefinition definition,
                         @NotNull final Element root,
                         @NotNull final Set<String> layers,
                         final int size) {
        this.definition = definition;
        this.root = root;
        this.layers = Collections.unmodifiableSet(new LinkedHashSet<>(layers));
        this.size = size;
    }

    /**
     * Checks an illustration file against its definition and returns the checked illustration.
     *
     * @param definition the declared illustration
     * @param content    the file's bytes; they are not kept
     * @return the checked illustration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is too large, not well-formed, contains anything the class
     *                                  description refuses, or lacks a layer a step of the scene names; the message
     *                                  names the file, what is wrong and how to fix it
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Illustration check(@NotNull final IllustrationDefinition definition,
                                     @NotNull final byte[] content) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(content, "content");
        final String entry = definition.entry();
        if (content.length > MAX_BYTES) {
            throw new IllegalArgumentException("The illustration " + entry + " is " + content.length + " bytes; an "
                    + "illustration has at most " + MAX_BYTES + " bytes");
        }
        final XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        final Reading reading = new Reading(entry);
        try {
            final XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(content));
            try {
                reading.read(reader);
            } finally {
                reader.close();
            }
        } catch (final XMLStreamException | IllegalStateException exception) {
            throw new IllegalArgumentException("The illustration " + entry + " is not well-formed XML: "
                    + exception.getMessage(), exception);
        }
        final Element root = Objects.requireNonNull(reading.root, "root");
        for (final String layer : definition.layers()) {
            if (!reading.layers.contains(layer)) {
                throw new IllegalArgumentException("The scene of illustration " + definition.name() + " names the "
                        + "layer " + layer + ", but " + entry + " has no element with data-scene=\"" + layer + "\"; "
                        + "add the attribute to the element the step moves");
            }
        }
        return new Illustration(definition, root, reading.layers, content.length);
    }

    /**
     * Returns the definition the file was checked against.
     *
     * @return the declared illustration with its scene
     */
    @NotNull
    public IllustrationDefinition definition() {
        return this.definition;
    }

    /**
     * Returns the checked picture, reduced to the elements and attributes Parison draws.
     *
     * @return the {@code svg} root element
     */
    @NotNull
    public Element root() {
        return this.root;
    }

    /**
     * Returns the names of the file's scene layers.
     *
     * @return the {@code data-scene} values in document order
     */
    @NotNull
    @Unmodifiable
    public Set<String> layers() {
        return this.layers;
    }

    /**
     * Returns the size of the file.
     *
     * @return the number of bytes
     */
    public int size() {
        return this.size;
    }

    /**
     * Returns a short description for logs and test failures.
     *
     * @return the name, the size and the number of scene steps
     */
    @NotNull
    @Override
    public String toString() {
        return "Illustration[" + this.definition.name() + ", " + this.size + " bytes, "
                + this.definition.steps().size() + " steps]";
    }

    /**
     * One element of a checked illustration.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name       the SVG element name, such as {@code rect}
     * @param attributes the kept attributes by name, sorted
     * @param children   the child elements in document order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Element(@NotNull String name,
                          @NotNull @Unmodifiable Map<String, String> attributes,
                          @NotNull @Unmodifiable List<Element> children) {

        /**
         * Validates the components and copies the attributes and children.
         *
         * @throws NullPointerException if a component is {@code null} or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Element {
            Objects.requireNonNull(name, "name");
            attributes = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(attributes,
                    "attributes")));
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }

    /**
     * Reads one file into a checked tree, keeping track of what the rules need across elements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reading {

        /**
         * The jar entry, for messages.
         */
        @NotNull
        private final String entry;

        /**
         * The scene layer names seen, in document order.
         */
        @NotNull
        private final Set<String> layers = new LinkedHashSet<>();

        /**
         * The open elements, innermost last.
         */
        @NotNull
        private final Deque<Open> open = new ArrayDeque<>();

        /**
         * The finished root, once the document is read.
         */
        @Nullable
        private Element root;

        /**
         * How deep the reader is inside a dropped element; {@code 0} outside.
         */
        private int dropped;

        /**
         * Creates a reading.
         *
         * @param entry the jar entry, for messages
         */
        Reading(@NotNull final String entry) {
            this.entry = entry;
        }

        /**
         * Reads the document.
         *
         * @param reader the reader at the start of the document
         * @throws XMLStreamException if the XML is not well-formed
         * @throws IllegalArgumentException for content an illustration may not have
         */
        void read(@NotNull final XMLStreamReader reader) throws XMLStreamException {
            while (reader.hasNext()) {
                final int event = reader.next();
                switch (event) {
                    case XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE,
                         XMLStreamConstants.ENTITY_DECLARATION, XMLStreamConstants.NOTATION_DECLARATION ->
                            throw this.refused("a document type declaration or an entity");
                    case XMLStreamConstants.PROCESSING_INSTRUCTION -> throw this.refused("a processing instruction");
                    case XMLStreamConstants.START_ELEMENT -> this.start(reader);
                    case XMLStreamConstants.END_ELEMENT -> this.end();
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (this.dropped == 0 && !reader.isWhiteSpace() && !reader.getText().isBlank()) {
                            throw this.refused("the text \"" + abbreviated(reader.getText().strip()) + "\"; an "
                                    + "illustration has no words, which belong in the module's messages");
                        }
                    }
                    default -> {
                        // Comments, white space and the end of the document carry nothing that is drawn.
                    }
                }
            }
        }

        /**
         * Handles the start of an element.
         *
         * @param reader the reader at the start tag
         */
        private void start(@NotNull final XMLStreamReader reader) {
            final QName qualified = reader.getName();
            if (!SVG_NAMESPACE.equals(qualified.getNamespaceURI())) {
                throw this.refused("the element <" + display(qualified) + "> outside the SVG namespace");
            }
            final String name = qualified.getLocalPart();
            if (this.dropped > 0 || DROPPED.contains(name)) {
                this.dropped++;
                return;
            }
            final boolean isRoot = this.open.isEmpty() && this.root == null;
            if (isRoot != "svg".equals(name)) {
                throw this.refused(isRoot ? "the root element <" + name + ">; the root is <svg>"
                        : "a nested <svg>; draw everything in the one root");
            }
            if (!ELEMENTS.contains(name)) {
                throw this.refused("the element <" + name + ">");
            }
            final Map<String, String> attributes = new TreeMap<>();
            for (int index = 0; index < reader.getAttributeCount(); index++) {
                this.attribute(reader.getAttributeName(index), reader.getAttributeValue(index), attributes);
            }
            if (isRoot) {
                checkViewBox(attributes.get("viewBox"));
            }
            final Open parent = this.open.peekLast();
            final boolean colored = attributes.containsKey("data-layer") || (parent != null && parent.colored);
            final boolean referenced = REFERENCED.contains(name) || (parent != null && parent.referenced);
            if (SHAPES.contains(name) && !colored && !referenced) {
                throw this.refused("a <" + name + "> outside any layer; put it into an element with "
                        + "data-layer=\"ink\", \"accent\" or \"wash\"");
            }
            if (referenced && attributes.containsKey("data-scene")) {
                throw this.refused("the scene layer " + attributes.get("data-scene") + " inside <defs>, "
                        + "<clipPath> or <mask>, which are drawn only where they are referenced; name a layer "
                        + "that is drawn");
            }
            this.open.addLast(new Open(name, attributes, colored, referenced));
        }

        /**
         * Handles the end of an element.
         */
        private void end() {
            if (this.dropped > 0) {
                this.dropped--;
                return;
            }
            final Open finished = this.open.removeLast();
            final Element element = new Element(finished.name, finished.attributes, finished.children);
            final Open parent = this.open.peekLast();
            if (parent == null) {
                this.root = element;
            } else {
                parent.children.add(element);
            }
        }

        /**
         * Checks one attribute and keeps it.
         *
         * @param name   the attribute's qualified name
         * @param value  its value
         * @param target receives the kept attribute
         */
        private void attribute(@NotNull final QName name,
                               @NotNull final String value,
                               @NotNull final Map<String, String> target) {
            final String namespace = name.getNamespaceURI();
            final String local = name.getLocalPart();
            final boolean plain = namespace == null || namespace.isEmpty();
            if (XMLConstants.XML_NS_URI.equals(namespace)) {
                return;
            }
            if (!plain) {
                throw this.refused("the attribute " + display(name));
            }
            final String lower = local.toLowerCase(Locale.ROOT);
            if (lower.startsWith("on")) {
                throw this.refused("the event handler " + local);
            }
            if ("class".equals(lower) || "style".equals(lower)) {
                throw this.refused("the attribute " + local + "; use presentation attributes such as fill, stroke "
                        + "and opacity instead");
            }
            final String text = value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
            if (value.indexOf('\\') >= 0) {
                throw this.refused("a backslash in the attribute " + local + "; a CSS escape could hide a reference "
                        + "to somewhere else, and no attribute of an illustration needs one");
            }
            if (text.contains("javascript:") || text.contains("@import")) {
                throw this.refused("a script or import in the attribute " + local);
            }
            if ("href".equals(lower)) {
                throw this.refused("the reference " + local + "=\"" + value + "\"; an illustration has no links "
                        + "and reuses no elements, so draw each shape where it appears");
            }
            int at = text.indexOf("url(");
            while (at >= 0) {
                final String rest = text.substring(at + "url(".length());
                if (!rest.startsWith("#") && !rest.startsWith("'#") && !rest.startsWith("\"#")) {
                    throw this.refused("the external reference url(…) in the attribute " + local + "; an "
                            + "illustration only refers to itself, as url(#id)");
                }
                at = text.indexOf("url(", at + 1);
            }
            if (lower.startsWith("data-")) {
                this.dataAttribute(local, value);
            }
            target.put(local, value);
        }

        /**
         * Checks a {@code data-} attribute.
         *
         * @param name  the attribute's name
         * @param value its value
         */
        private void dataAttribute(@NotNull final String name, @NotNull final String value) {
            switch (name) {
                case "data-layer" -> {
                    if (!ROLES.contains(value)) {
                        throw this.refused("data-layer=\"" + value + "\"; a layer's role is ink, accent or wash");
                    }
                }
                case "data-scene" -> {
                    if (value.length() > DocumentType.MAX_NAME_LENGTH || !IdSyntax.isValidSegment(value)) {
                        throw this.refused("data-scene=\"" + value + "\"; a scene layer is named with lower-case "
                                + "letters, digits and single inner hyphens, starting with a letter");
                    }
                    if (!this.layers.add(value)) {
                        throw this.refused("the scene layer " + value + " more than once; name each layer once");
                    }
                }
                default -> throw this.refused("the attribute " + name + "; the only data attributes are "
                        + "data-layer and data-scene");
            }
        }

        /**
         * Describes refused content.
         *
         * @param what what the file contains
         * @return the exception to throw
         */
        @NotNull
        private IllegalArgumentException refused(@NotNull final String what) {
            return new IllegalArgumentException("The illustration " + this.entry + " contains " + what + "; an "
                    + "illustration is a plain SVG of shapes in color layers, without text, scripts, styles, "
                    + "embedded content or external references (export it as plain or optimized SVG)");
        }

        /**
         * Checks the root's {@code viewBox}.
         *
         * @param value the attribute's value, or {@code null} if the root has none
         */
        private void checkViewBox(@Nullable final String value) {
            if (value == null || !validViewBox(value)) {
                throw this.refused(value == null ? "a root <svg> without a viewBox; give it one, such as viewBox=\"0 "
                        + "0 160 100\", so it scales to its card" : "the viewBox \"" + value + "\"; use four numbers "
                        + "with a positive width and height");
            }
        }
    }

    /**
     * An element being read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Open {

        /**
         * The element name.
         */
        @NotNull
        private final String name;

        /**
         * The kept attributes.
         */
        @NotNull
        private final Map<String, String> attributes;

        /**
         * The finished children so far.
         */
        @NotNull
        private final List<Element> children = new ArrayList<>();

        /**
         * Whether the element or an ancestor names a color role.
         */
        private final boolean colored;

        /**
         * Whether the element is drawn only where it is referenced.
         */
        private final boolean referenced;

        /**
         * Creates an open element.
         *
         * @param name       the element name
         * @param attributes the kept attributes
         * @param colored    whether it or an ancestor names a color role
         * @param referenced whether it is drawn only where referenced
         */
        Open(@NotNull final String name,
             @NotNull final Map<String, String> attributes,
             final boolean colored,
             final boolean referenced) {
            this.name = name;
            this.attributes = attributes;
            this.colored = colored;
            this.referenced = referenced;
        }
    }

    /**
     * Tells whether a {@code viewBox} value has four finite numbers with a positive width and height.
     *
     * @param value the attribute's value
     * @return whether it is valid
     */
    private static boolean validViewBox(@NotNull final String value) {
        final Matcher matcher = VIEW_BOX.matcher(value);
        if (!matcher.matches()) {
            return false;
        }
        try {
            final double x = Double.parseDouble(matcher.group(1));
            final double y = Double.parseDouble(matcher.group(2));
            final double width = Double.parseDouble(matcher.group(3));
            final double height = Double.parseDouble(matcher.group(4));
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(width) && Double.isFinite(height)
                    && width > 0 && height > 0;
        } catch (final NumberFormatException exception) {
            return false;
        }
    }

    /**
     * Returns a qualified name the way it was written.
     *
     * @param name the name
     * @return {@code prefix:local}, or the local part without a prefix
     */
    @NotNull
    private static String display(@NotNull final QName name) {
        return name.getPrefix() == null || name.getPrefix().isEmpty() ? name.getLocalPart()
                : name.getPrefix() + ":" + name.getLocalPart();
    }

    /**
     * Shortens a text for a message.
     *
     * @param text the text
     * @return at most 40 characters of it
     */
    @NotNull
    private static String abbreviated(@NotNull final String text) {
        return text.length() <= 40 ? text : text.substring(0, 40) + "…";
    }
}
