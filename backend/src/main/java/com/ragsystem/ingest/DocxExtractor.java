package com.ragsystem.ingest;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Word (.docx) text without a heavy Office library: a .docx is a zip whose word/document.xml holds
 * paragraphs (w:p), runs of text (w:t) and tables (w:tbl). Heading styles become Markdown headings so
 * the chunker can follow the document's structure; tables go through {@link TableRows}.
 * Hardened against zip bombs (size cap) and XML entity tricks (DTDs disabled).
 */
public final class DocxExtractor {

    static final long MAX_XML_BYTES = 40L * 1024 * 1024;
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private DocxExtractor() {
    }

    public static String toMarkdown(byte[] docx) throws IOException {
        byte[] xml = documentXml(docx);
        try {
            return parse(xml);
        } catch (XMLStreamException e) {
            throw new IOException("Not a readable Word document: " + e.getMessage(), e);
        }
    }

    private static byte[] documentXml(byte[] docx) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.getName().equals("word/document.xml")) {
                    return readCapped(zip);
                }
            }
        }
        throw new IOException("Not a Word document (no word/document.xml)");
    }

    private static byte[] readCapped(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_XML_BYTES) {
                throw new IOException("Word document content is too large");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static String parse(byte[] xml) throws XMLStreamException {
        XMLInputFactory f = XMLInputFactory.newFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        f.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        XMLStreamReader r = f.createXMLStreamReader(new ByteArrayInputStream(xml));

        StringBuilder out = new StringBuilder();
        StringBuilder para = new StringBuilder();
        String style = null;
        boolean listItem = false;
        int tableDepth = 0;
        List<List<String>> rows = new ArrayList<>();
        List<String> row = null;
        StringBuilder cell = null;

        while (r.hasNext()) {
            int ev = r.next();
            if (ev == XMLStreamConstants.START_ELEMENT && W.equals(r.getNamespaceURI())) {
                switch (r.getLocalName()) {
                    case "tbl" -> {
                        if (tableDepth++ == 0) {
                            rows = new ArrayList<>();
                        }
                    }
                    case "tr" -> {
                        if (tableDepth == 1) {
                            row = new ArrayList<>();
                        }
                    }
                    case "tc" -> {
                        if (tableDepth == 1) {
                            cell = new StringBuilder();
                        }
                    }
                    case "p" -> {
                        para.setLength(0);
                        style = null;
                        listItem = false;
                    }
                    case "pStyle" -> style = r.getAttributeValue(W, "val");
                    case "numPr" -> listItem = true;
                    case "t" -> para.append(r.getElementText());
                    case "tab" -> para.append(' ');
                    case "br" -> para.append('\n');
                    default -> { }
                }
            } else if (ev == XMLStreamConstants.END_ELEMENT && W.equals(r.getNamespaceURI())) {
                switch (r.getLocalName()) {
                    case "p" -> {
                        String text = para.toString().strip();
                        if (tableDepth > 0 && cell != null) {
                            if (!text.isEmpty()) {
                                cell.append(cell.isEmpty() ? "" : " ").append(text);
                            }
                        } else if (!text.isEmpty()) {
                            out.append(prefix(style, listItem)).append(text).append("\n\n");
                        }
                    }
                    case "tc" -> {
                        if (tableDepth == 1 && row != null && cell != null) {
                            row.add(cell.toString());
                            cell = null;
                        }
                    }
                    case "tr" -> {
                        if (tableDepth == 1 && row != null) {
                            rows.add(row);
                            row = null;
                        }
                    }
                    case "tbl" -> {
                        if (--tableDepth == 0) {
                            out.append(TableRows.render(rows)).append('\n');
                        }
                    }
                    default -> { }
                }
            }
        }
        return out.toString().strip();
    }

    /** "Heading1".."Heading6" and "Title" styles become Markdown headings. */
    static String prefix(String style, boolean listItem) {
        if (style != null) {
            String s = style.toLowerCase();
            if (s.equals("title")) {
                return "# ";
            }
            if (s.startsWith("heading") && s.length() > 7 && Character.isDigit(s.charAt(7))) {
                int level = Math.min(6, Math.max(1, s.charAt(7) - '0'));
                return "#".repeat(level) + " ";
            }
        }
        return listItem ? "- " : "";
    }
}
