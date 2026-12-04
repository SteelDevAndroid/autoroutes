package fr.autoroutes.collector.datex;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;

/**
 * Arbre minimal d'un enregistrement DATEX II, lu par StAX sans gestion des espaces de noms. Les flux DIR emploient
 * tantôt un espace par défaut, tantôt le préfixe {@code ns2:}, et un enregistrement découpé du document perd ses
 * déclarations : les noms sont donc réduits à leur partie locale, valeurs de {@code xsi:type} comprises.
 */
public final class XmlNode {

    private static final XMLInputFactory FACTORY = XMLInputFactory.newFactory();

    static {
        FACTORY.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
        // Document d'un tiers : ni DTD ni entité externe.
        FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        FACTORY.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    }

    private final String name;
    private final Map<String, String> attributes;
    private final List<XmlNode> children = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();

    private XmlNode(String name, Map<String, String> attributes) {
        this.name = name;
        this.attributes = attributes;
    }

    /** Lit un fragment bien formé ; lève {@link XMLStreamException} sinon. */
    public static XmlNode parse(String xml) throws XMLStreamException {
        var reader = FACTORY.createXMLStreamReader(new StringReader(xml));
        var stack = new ArrayList<XmlNode>();
        XmlNode root = null;
        try {
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        var attrs = new LinkedHashMap<String, String>();
                        for (var i = 0; i < reader.getAttributeCount(); i++) {
                            var attribute = local(reader.getAttributeLocalName(i));
                            var value = reader.getAttributeValue(i);
                            attrs.put(attribute, "type".equals(attribute) ? local(value) : value);
                        }
                        var node = new XmlNode(local(reader.getLocalName()), attrs);
                        if (stack.isEmpty()) {
                            root = node;
                        } else {
                            stack.getLast().children.add(node);
                        }
                        stack.add(node);
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (!stack.isEmpty()) {
                            stack.getLast().text.append(reader.getText());
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> stack.removeLast();
                    default -> { }
                }
            }
        } finally {
            reader.close();
        }
        if (root == null) {
            throw new XMLStreamException("aucun élément");
        }
        return root;
    }

    /** {@code ns2:speed} → {@code speed} ; s'applique aussi aux valeurs {@code xsi:type="ns2:Accident"}. */
    static String local(String qualified) {
        var colon = qualified.indexOf(':');
        return colon < 0 ? qualified : qualified.substring(colon + 1);
    }

    public String name() {
        return name;
    }

    public Optional<String> attribute(String localName) {
        return Optional.ofNullable(attributes.get(localName));
    }

    public String text() {
        return text.toString().strip();
    }

    public List<XmlNode> children(String localName) {
        return children.stream().filter(c -> c.name.equals(localName)).toList();
    }

    public Optional<XmlNode> child(String localName) {
        return children.stream().filter(c -> c.name.equals(localName)).findFirst();
    }

    /** Premier descendant de ce nom, en profondeur d'abord. */
    public Optional<XmlNode> find(String localName) {
        return descendants().filter(n -> n.name.equals(localName)).findFirst();
    }

    public List<XmlNode> findAll(String localName) {
        return descendants().filter(n -> n.name.equals(localName)).toList();
    }

    /** Texte du premier descendant suivant ce chemin de noms locaux, ou vide. */
    public Optional<String> textAt(String... path) {
        XmlNode current = this;
        for (var step : path) {
            var next = current.child(step);
            if (next.isEmpty()) {
                return Optional.empty();
            }
            current = next.get();
        }
        var value = current.text();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private Stream<XmlNode> descendants() {
        return children.stream().flatMap(c -> Stream.concat(Stream.of(c), c.descendants()));
    }
}
