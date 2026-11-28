package com.ragsystem.ingest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a Kubernetes-docs (Hugo) Markdown file into plain Markdown: front matter parsed,
 * shortcodes resolved to their readable text, links reduced to their text, comments dropped.
 */
public final class MarkdownCleaner {

    public record Cleaned(String title, Map<String, String> frontMatter, String body) { }

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\s*\\n(.*?)\\n---\\s*\\n", Pattern.DOTALL);
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    // {{< glossary_tooltip text="Pod" term_id="pod" >}}  -> Pod (or the term id)
    private static final Pattern GLOSSARY = Pattern.compile("\\{\\{<\\s*glossary_tooltip\\b([^>]*)>}}");
    // {{% heading "prerequisites" %}}: the docs theme renders these as fixed section titles
    private static final Pattern HEADING_SC = Pattern.compile("\\{\\{[<%]\\s*heading\\s+\"([a-z]+)\"\\s*[>%]}}");
    private static final Map<String, String> HEADINGS = Map.of(
            "prerequisites", "Before you begin", "whatsnext", "What's next", "objectives", "Objectives",
            "cleanup", "Cleaning up", "synopsis", "Synopsis", "options", "Options", "seealso", "See also");
    private static final Pattern FEATURE_STATE = Pattern.compile("\\{\\{<\\s*feature-state\\b([^>]*)>}}");
    // Shortcodes whose content is not useful as prose (code samples are files we don't ship)
    private static final Pattern DROPPED = Pattern.compile(
            "\\{\\{[<%]\\s*(code_sample|codenew|include|glossary_definition|figure|thirdparty-content|youtube|mermaid|table)\\b[^}]*[>%]}}");
    private static final Pattern MERMAID_BLOCK = Pattern.compile("\\{\\{<\\s*mermaid\\s*>}}.*?\\{\\{<\\s*/mermaid\\s*>}}", Pattern.DOTALL);
    private static final Pattern ANY_SHORTCODE = Pattern.compile("\\{\\{[<%]\\s*/?[^}]*?[>%]}}");
    private static final Pattern IMAGE = Pattern.compile("!\\[([^]]*)]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^]]+)]\\([^)]*\\)");
    private static final Pattern REF_LINK = Pattern.compile("\\[([^]]+)]\\[[^]]*]");
    private static final Pattern HTML_TAG = Pattern.compile("</?(?:a|span|div|br|p|em|strong|b|i|code|sup|sub)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("(\\w[\\w-]*)\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern BLANKS = Pattern.compile("\\n{3,}");

    private MarkdownCleaner() {
    }

    public static Cleaned clean(String raw, String fallbackTitle) {
        String text = raw.replace("\r\n", "\n");
        Map<String, String> fm = new LinkedHashMap<>();
        Matcher m = FRONT_MATTER.matcher(text);
        if (m.find()) {
            for (String line : m.group(1).split("\n")) {
                int colon = line.indexOf(':');
                if (colon > 0 && !line.startsWith(" ") && !line.startsWith("-")) {
                    fm.put(line.substring(0, colon).trim(), unquote(line.substring(colon + 1).trim()));
                }
            }
            text = text.substring(m.end());
        }
        String title = fm.getOrDefault("title", "").isBlank() ? fallbackTitle : fm.get("title");

        text = COMMENT.matcher(text).replaceAll("");
        text = MERMAID_BLOCK.matcher(text).replaceAll("");
        text = replace(HEADING_SC, text, g -> HEADINGS.getOrDefault(g.group(1), g.group(1)));
        text = replace(GLOSSARY, text, g -> {
            Map<String, String> a = attrs(g.group(1));
            return a.getOrDefault("text", a.getOrDefault("term_id", ""));
        });
        text = replace(FEATURE_STATE, text, g -> {
            Map<String, String> a = attrs(g.group(1));
            String state = a.getOrDefault("state", "");
            String ver = a.getOrDefault("for_k8s_version", "");
            return state.isEmpty() ? "" : "(feature state: " + state + (ver.isEmpty() ? "" : " since " + ver) + ")";
        });
        text = DROPPED.matcher(text).replaceAll("");
        // note / caution / warning / tabs etc: keep the inner text, drop the markers
        text = ANY_SHORTCODE.matcher(text).replaceAll("");
        text = IMAGE.matcher(text).replaceAll("$1");
        text = LINK.matcher(text).replaceAll("$1");
        text = REF_LINK.matcher(text).replaceAll("$1");
        text = HTML_TAG.matcher(text).replaceAll("");
        text = text.lines().map(MarkdownCleaner::stripTrailing).reduce((a, b) -> a + "\n" + b).orElse("");
        text = BLANKS.matcher(text).replaceAll("\n\n").strip();
        return new Cleaned(title, fm, text);
    }

    private static String stripTrailing(String s) {
        return s.stripTrailing();
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    static Map<String, String> attrs(String s) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = ATTR.matcher(s);
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    private static String replace(Pattern p, String text, java.util.function.Function<Matcher, String> f) {
        Matcher m = p.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(f.apply(m)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
