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

package de.splatgames.parison.server.platform.modules.loading;

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

/**
 * A module's own icon: an SVG file in its jar at {@value #ENTRY}, checked when the module is scanned.
 *
 * <h2>What an icon may contain</h2>
 * The shell draws the icon as a mask in the module's identity color, so only its shapes count; an icon is pictures,
 * never code or a way out of the server. {@link #check(byte[])} therefore accepts a small, plain SVG and refuses:
 * <ul>
 *   <li>a file above {@value #MAX_BYTES} bytes, or one that is not well-formed XML;</li>
 *   <li>a document type declaration, entity references and processing instructions, so no entity can expand and no
 *       style sheet can be linked;</li>
 *   <li>a root element other than {@code svg} in the SVG namespace;</li>
 *   <li>any element outside the SVG namespace, which covers embedded HTML, and every SVG element outside a fixed set
 *       of shapes, groups, gradients, clips and masks: {@code script}, {@code foreignObject}, {@code style},
 *       {@code image}, {@code a}, animation elements and everything else that runs, links or loads;</li>
 *   <li>an event handler attribute such as {@code onload}, and any attribute in a namespace other than XLink and
 *       XML, as editors' own attributes;</li>
 *   <li>an external reference: an {@code href} that does not point into the file ({@code #id}), and a {@code url(…)}
 *       in any attribute that does not, as well as {@code javascript:} or {@code @import} anywhere in an attribute
 *       value.</li>
 * </ul>
 * The XML parser reads no DTD and resolves no external entity; the check runs once, at scan time, so a refused
 * icon makes the module fail with the reason instead of being served.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleIcon {

    /**
     * The jar entry of a module's icon.
     */
    public static final String ENTRY = "META-INF/parison/icon.svg";

    /**
     * The largest icon accepted, in bytes.
     */
    public static final int MAX_BYTES = 8 * 1024;

    /**
     * The content type the icon is served with.
     */
    public static final String CONTENT_TYPE = "image/svg+xml";

    /**
     * The namespace of SVG elements.
     */
    private static final String SVG_NAMESPACE = "http://www.w3.org/2000/svg";

    /**
     * The namespace of XLink attributes, as in {@code xlink:href}.
     */
    private static final String XLINK_NAMESPACE = "http://www.w3.org/1999/xlink";

    /**
     * The SVG elements an icon may use: shapes, structure, gradients, clips, masks and descriptions.
     */
    private static final Set<String> ELEMENTS = Set.of("svg", "g", "defs", "title", "desc", "path", "rect",
            "circle", "ellipse", "line", "polyline", "polygon", "linearGradient", "radialGradient", "stop",
            "clipPath", "mask", "symbol", "use");

    /**
     * The file's bytes, never changed after construction.
     */
    @NotNull
    private final byte[] content;

    /**
     * The file's hash in Subresource Integrity form.
     */
    @NotNull
    private final String hash;

    /**
     * Creates an icon from checked bytes.
     *
     * @param content the bytes, which the icon takes over without copying
     */
    private ModuleIcon(@NotNull final byte[] content) {
        this.content = content;
        this.hash = ModuleManifest.Ui.hashOf(content);
    }

    /**
     * Checks an icon file and returns it.
     *
     * @param content the file's bytes; they are copied
     * @return the icon
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws IllegalArgumentException if the file is too large, not well-formed, or contains anything the class
     *                                  description refuses; the message names what and how to fix it
     */
    @NotNull
    public static ModuleIcon check(@NotNull final byte[] content) {
        Objects.requireNonNull(content, "content");
        if (content.length > MAX_BYTES) {
            throw new IllegalArgumentException("The icon " + ENTRY + " is " + content.length + " bytes; an icon has "
                    + "at most " + MAX_BYTES + " bytes");
        }
        final byte[] copy = content.clone();
        final XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        try {
            final XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(copy));
            try {
                checkDocument(reader);
            } finally {
                reader.close();
            }
        } catch (final XMLStreamException exception) {
            throw new IllegalArgumentException("The icon " + ENTRY + " is not well-formed XML: "
                    + exception.getMessage(), exception);
        }
        return new ModuleIcon(copy);
    }

    /**
     * Walks the document and refuses what an icon may not contain.
     *
     * @param reader the reader at the start of the document
     * @throws XMLStreamException if the XML is not well-formed
     * @throws IllegalArgumentException for content an icon may not have
     */
    private static void checkDocument(@NotNull final XMLStreamReader reader) throws XMLStreamException {
        boolean root = true;
        while (reader.hasNext()) {
            final int event = reader.next();
            switch (event) {
                case XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE,
                     XMLStreamConstants.ENTITY_DECLARATION, XMLStreamConstants.NOTATION_DECLARATION ->
                        throw refused("a document type declaration or an entity");
                case XMLStreamConstants.PROCESSING_INSTRUCTION -> throw refused("a processing instruction");
                case XMLStreamConstants.START_ELEMENT -> {
                    checkElement(reader.getName(), root);
                    root = false;
                    for (int index = 0; index < reader.getAttributeCount(); index++) {
                        checkAttribute(reader.getAttributeName(index), reader.getAttributeValue(index));
                    }
                }
                default -> {
                    // Text, comments, white space and end tags carry nothing that runs or loads.
                }
            }
        }
    }

    /**
     * Refuses an element an icon may not use.
     *
     * @param name the element's qualified name
     * @param root whether it is the document's root element
     * @throws IllegalArgumentException if the element is not allowed there
     */
    private static void checkElement(@NotNull final QName name, final boolean root) {
        if (!SVG_NAMESPACE.equals(name.getNamespaceURI())) {
            throw refused("the element <" + display(name) + "> outside the SVG namespace");
        }
        final String local = name.getLocalPart();
        if (root && !"svg".equals(local)) {
            throw refused("the root element <" + local + ">; the root is <svg>");
        }
        if (!ELEMENTS.contains(local)) {
            throw refused("the element <" + local + ">");
        }
    }

    /**
     * Refuses an attribute that runs code, belongs to an editor, or points outside the file.
     *
     * @param name  the attribute's qualified name
     * @param value its value
     * @throws IllegalArgumentException if the attribute is not allowed
     */
    private static void checkAttribute(@NotNull final QName name, @NotNull final String value) {
        final String namespace = name.getNamespaceURI();
        final String local = name.getLocalPart();
        final boolean plain = namespace == null || namespace.isEmpty();
        if (!plain && !XLINK_NAMESPACE.equals(namespace) && !XMLConstants.XML_NS_URI.equals(namespace)) {
            throw refused("the attribute " + display(name));
        }
        final String lower = local.toLowerCase(Locale.ROOT);
        if (lower.startsWith("on")) {
            throw refused("the event handler " + local);
        }
        final String text = value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (text.contains("javascript:") || text.contains("@import")) {
            throw refused("a script or import in the attribute " + local);
        }
        if ("href".equals(lower) && !value.strip().startsWith("#")) {
            throw refused("the external reference " + local + "=\"" + value + "\"; an icon only refers to itself, "
                    + "as href=\"#id\"");
        }
        int at = text.indexOf("url(");
        while (at >= 0) {
            final String rest = text.substring(at + "url(".length());
            if (!rest.startsWith("#") && !rest.startsWith("'#") && !rest.startsWith("\"#")) {
                throw refused("the external reference url(…) in the attribute " + local + "; an icon only refers to "
                        + "itself, as url(#id)");
            }
            at = text.indexOf("url(", at + 1);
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
     * Describes refused content.
     *
     * @param what what the icon contains
     * @return the exception to throw
     */
    @NotNull
    private static IllegalArgumentException refused(@NotNull final String what) {
        return new IllegalArgumentException("The icon " + ENTRY + " contains " + what + "; an icon is a plain SVG "
                + "of shapes, without scripts, event handlers, embedded content or external references (export it "
                + "as plain or optimized SVG)");
    }

    /**
     * Returns the file's hash, which is also its entity tag without the quotes.
     *
     * @return {@code sha256-} followed by the Base64 encoding of the SHA-256 hash
     */
    @NotNull
    public String hash() {
        return this.hash;
    }

    /**
     * Returns the stamp in the icon's URL: the first eight hexadecimal digits of its SHA-256 hash, so the URL
     * changes with the file and the file can be cached as immutable.
     *
     * @return eight lower-case hexadecimal digits
     */
    @NotNull
    public String stamp() {
        final byte[] digest = Base64.getDecoder().decode(this.hash.substring("sha256-".length()));
        return HexFormat.of().formatHex(digest, 0, 4);
    }

    /**
     * Returns the file's size.
     *
     * @return the number of bytes
     */
    public int size() {
        return this.content.length;
    }

    /**
     * Returns the file as a resource to send; reading it never changes the icon.
     *
     * @return a resource over the file's bytes
     */
    @NotNull
    public Resource resource() {
        return new ByteArrayResource(this.content);
    }
}
