package dev.nexus.export;

import dev.nexus.domain.CallGraph;
import dev.nexus.domain.GraphEdge;
import dev.nexus.domain.GraphNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/** Writes the call-reference graph as GraphML using the JDK StAX writer, which escapes markup characters. */
public final class GraphMlExporter {

    private static final String NAMESPACE = "http://graphml.graphdrawing.org/xmlns";

    private static final String[][] KEYS = {
            {"n_kind", "node", "kind", "string"},
            {"n_label", "node", "label", "string"},
            {"n_class", "node", "className", "string"},
            {"n_entry", "node", "entry", "string"},
            {"e_kind", "edge", "kind", "string"},
            {"e_resolution", "edge", "resolution", "string"},
            {"e_opcode", "edge", "opcode", "string"},
            {"e_ordinal", "edge", "instructionOrdinal", "int"},
            {"e_line", "edge", "sourceLine", "int"},
    };

    public byte[] export(CallGraph graph) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            XMLStreamWriter xml = XMLOutputFactory.newFactory()
                    .createXMLStreamWriter(bytes, StandardCharsets.UTF_8.name());
            xml.writeStartDocument("UTF-8", "1.0");
            xml.writeCharacters("\n");
            xml.writeStartElement("graphml");
            xml.writeDefaultNamespace(NAMESPACE);
            xml.writeCharacters("\n");
            for (String[] key : KEYS) {
                xml.writeEmptyElement("key");
                xml.writeAttribute("id", key[0]);
                xml.writeAttribute("for", key[1]);
                xml.writeAttribute("attr.name", key[2]);
                xml.writeAttribute("attr.type", key[3]);
                xml.writeCharacters("\n");
            }
            xml.writeStartElement("graph");
            xml.writeAttribute("id", "call-references");
            xml.writeAttribute("edgedefault", "directed");
            xml.writeCharacters("\n");
            for (GraphNode node : graph.nodes()) {
                xml.writeStartElement("node");
                xml.writeAttribute("id", node.id());
                data(xml, "n_kind", node.kind());
                data(xml, "n_label", node.label());
                data(xml, "n_class", node.className());
                data(xml, "n_entry", node.entry());
                xml.writeEndElement();
                xml.writeCharacters("\n");
            }
            for (GraphEdge edge : graph.edges()) {
                xml.writeStartElement("edge");
                xml.writeAttribute("id", edge.id());
                xml.writeAttribute("source", edge.source());
                xml.writeAttribute("target", edge.target());
                data(xml, "e_kind", edge.kind().name());
                data(xml, "e_resolution", edge.resolution().name());
                data(xml, "e_opcode", edge.opcode());
                data(xml, "e_ordinal", String.valueOf(edge.instructionOrdinal()));
                data(xml, "e_line", edge.sourceLine() == null ? null : String.valueOf(edge.sourceLine()));
                xml.writeEndElement();
                xml.writeCharacters("\n");
            }
            xml.writeEndElement();
            xml.writeCharacters("\n");
            xml.writeEndElement();
            xml.writeCharacters("\n");
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IllegalStateException("graph could not be serialized", e);
        }
        return bytes.toByteArray();
    }

    /** Absent values are omitted rather than written as empty or zero. */
    private static void data(XMLStreamWriter xml, String key, String value) throws XMLStreamException {
        if (value == null) {
            return;
        }
        xml.writeStartElement("data");
        xml.writeAttribute("key", key);
        xml.writeCharacters(TextSanitizer.visible(value));
        xml.writeEndElement();
    }
}
