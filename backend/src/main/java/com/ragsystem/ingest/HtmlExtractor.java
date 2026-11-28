package com.ragsystem.ingest;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.List;

/** Saved web pages: headings become Markdown headings, tables become header-labelled rows, chrome is dropped. */
public final class HtmlExtractor {

    private HtmlExtractor() {
    }

    public record Result(String title, String markdown) { }

    public static Result toMarkdown(String html) {
        Document doc = Jsoup.parse(html);
        doc.select("script, style, noscript, nav, header, footer, aside, form, svg, iframe, template").remove();
        String title = doc.title().isBlank() ? null : doc.title().strip();
        StringBuilder out = new StringBuilder();
        walk(doc.body() == null ? doc : doc.body(), out);
        return new Result(title, out.toString().replaceAll("\\n{3,}", "\n\n").strip());
    }

    private static void walk(Element el, StringBuilder out) {
        for (Node n : el.childNodes()) {
            if (n instanceof TextNode t) {
                String s = t.text();
                if (!s.isBlank()) {
                    out.append(s.replaceAll("\\s+", " "));
                }
                continue;
            }
            if (!(n instanceof Element e)) {
                continue;
            }
            String tag = e.tagName();
            switch (tag) {
                case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    String text = e.text().strip();
                    if (!text.isEmpty()) {
                        out.append("\n\n").append("#".repeat(tag.charAt(1) - '0')).append(' ').append(text).append("\n\n");
                    }
                }
                case "table" -> out.append("\n\n").append(TableRows.render(rows(e))).append("\n");
                case "pre" -> out.append("\n\n```\n").append(e.wholeText().strip()).append("\n```\n\n");
                case "li" -> {
                    out.append("\n- ");
                    walk(e, out);
                }
                case "br" -> out.append('\n');
                case "p", "div", "section", "article", "main", "ul", "ol", "dl", "blockquote", "figure" -> {
                    out.append("\n\n");
                    walk(e, out);
                    out.append("\n\n");
                }
                default -> walk(e, out);
            }
        }
    }

    private static List<List<String>> rows(Element table) {
        List<List<String>> rows = new ArrayList<>();
        for (Element tr : table.select("tr")) {
            if (tr.closest("table") != table) {
                continue; // a nested table's rows belong to that table
            }
            List<String> cells = new ArrayList<>();
            for (Element c : tr.children()) {
                if (c.tagName().equals("td") || c.tagName().equals("th")) {
                    cells.add(c.text());
                }
            }
            rows.add(cells);
        }
        return rows;
    }
}
