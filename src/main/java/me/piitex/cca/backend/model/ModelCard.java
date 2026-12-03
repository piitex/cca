package me.piitex.cca.backend.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a Hugging Face README into the plain Markdown the engine can lay out. Model cards carry a block of metadata
 * at the top and are often half HTML, with badges, pictures and quotes that would otherwise show up as their source.
 * <p>
 * Pictures are left out, HTML links, headings, lists and tables become their Markdown forms, and links relative
 * to the repo are made whole. Code is left exactly as written.
 *
 * @param markdown  what to show, empty if there's nothing to read
 * @param shortened true if the end was cut off for being too long to lay out
 */
public record ModelCard(String markdown, boolean shortened) {
    private static final int LIMIT = 40_000;
    private static final String SITE = "https://huggingface.co";

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---[ \\t]*\\n.*?\\n---[ \\t]*(\\n|\\z)", Pattern.DOTALL);
    private static final Pattern FENCE = Pattern.compile("^\\s*(`{3,}|~{3,})(.*)$");
    private static final Pattern CODE_SPAN = Pattern.compile("`[^`\\n]+`");
    private static final Pattern HELD = Pattern.compile("\u0001(\\d+)\u0001");

    // A web address that may have a pair of brackets in it.
    private static final String TARGET = "((?:[^()\\s<>]|\\([^()\\s]*\\))+)";
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*](\\(\\s*<?" + TARGET + ">?(\\s+\"[^\"]*\")?\\s*\\)|\\[[^\\]]*])");
    private static final Pattern LINK = Pattern.compile("\\[((?:[^\\[\\]]|\\[[^\\[\\]]*])*)]\\(\\s*<?" + TARGET + ">?(?:\\s+\"[^\"]*\")?\\s*\\)");
    private static final Pattern REFERENCE = Pattern.compile("(?m)^ {0,3}\\[([^\\]^\\n][^\\]\\n]*)]:[ \\t]*<?([^\\s>]+)>?.*$");
    private static final Pattern REFERENCE_USE = Pattern.compile("\\[([^\\[\\]\\n]+)]\\[([^\\[\\]\\n]*)]");
    private static final Pattern AUTOLINK = Pattern.compile("<(https?://[^\\s<>]+)>");
    // A whole link, or else an address written out on its own (group 1).
    private static final Pattern BARE_ADDRESS = Pattern.compile("\\[(?:[^\\[\\]]|\\[[^\\[\\]]*])*]\\([^)\\n]*\\)"
            + "|(?<![\\w/=\"'(\\[])(https?://[^\\s<>()\\[\\]|\u0001]*[^\\s<>()\\[\\]|\u0001.,;:!?\"'*_])");

    private static final Pattern HTML_LINK = Pattern.compile("(?is)<a\\b[^>]*?\\bhref\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a\\s*>");
    private static final Pattern HTML_BOLD = Pattern.compile("(?i)<(strong|b)>([^<\\n]+)</\\1>");
    private static final Pattern HTML_ITALIC = Pattern.compile("(?i)<(em|i)>([^<\\n]+)</\\1>");
    private static final Pattern HTML_CODE = Pattern.compile("(?i)<(code|kbd)>([^<\\n`]+)</\\1>");
    private static final Pattern HTML_HEADING = Pattern.compile("(?is)<h([1-6])\\b[^>]*>(.*?)</h\\1\\s*>");
    private static final Pattern HTML_SUMMARY = Pattern.compile("(?is)<summary\\b[^>]*>(.*?)</summary\\s*>");
    private static final Pattern HTML_TABLE = Pattern.compile("(?is)<table\\b[^>]*>(.*?)</table\\s*>");
    private static final Pattern HTML_ROW = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)(?=</tr\\s*>|<tr\\b|\\z)");
    private static final Pattern HTML_CELL = Pattern.compile("(?is)<t[hd]\\b([^>]*)>(.*?)(?=</t[hd]\\s*>|<t[hd]\\b|\\z)");
    private static final Pattern COLSPAN = Pattern.compile("(?i)\\bcolspan\\s*=\\s*[\"']?(\\d{1,2})");
    private static final Pattern HTML_BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern HTML_ITEM = Pattern.compile("(?i)<li\\b[^>]*>\\s*");
    private static final Pattern HTML_BLOCK = Pattern.compile("(?i)</?(p|div|details|ul|ol|hr|table|center|blockquote)\\b[^<>]*>");
    // Only names that are really HTML, so something like <think> in a sentence stays.
    private static final Pattern HTML_TAG = Pattern.compile("(?i)</?(a|abbr|b|big|br|button|caption|center|code|col|colgroup|dd|del|dl|dt|em"
            + "|figcaption|figure|font|footer|h[1-6]|header|i|iframe|img|ins|kbd|li|mark|nav|picture|pre|section|small|source|span|strike|strong"
            + "|sub|summary|sup|svg|path|tbody|td|tfoot|th|thead|tr|u|video)(?=[\\s/>])[^<>]*>");

    private static final Pattern QUOTE = Pattern.compile("(?m)^ {0,3}(>[ \\t]?)+");
    private static final Pattern CALLOUT = Pattern.compile("(?mi)^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]");
    private static final Pattern ENTITY = Pattern.compile("&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});");
    private static final Map<String, String> ENTITIES = Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'",
            "nbsp", " ", "mdash", "\u2014", "ndash", "\u2013", "times", "\u00d7", "hellip", "...");

    public static ModelCard from(String readme, String repo, String revision) {
        String text = readme.replace("\r\n", "\n").replace('\r', '\n').replace("\u0001", "").replace("\uFEFF", "");
        text = FRONT_MATTER.matcher(text).replaceFirst("");

        // Where reference links point is usually listed at the very end, so these are gathered first.
        Map<String, String> references = new HashMap<>();
        Matcher definition = REFERENCE.matcher(text);
        while (definition.find()) references.put(definition.group(1).toLowerCase(Locale.ROOT), definition.group(2));

        StringBuilder out = new StringBuilder();
        StringBuilder prose = new StringBuilder();
        String fence = null; // The mark that opened the code block we're in.
        boolean comment = false;
        for (String line : text.split("\n", -1)) {
            Matcher mark = FENCE.matcher(line);
            if (fence != null) {
                if (mark.matches() && mark.group(1).startsWith(fence) && mark.group(2).isBlank()) {
                    out.append("```\n");
                    fence = null;
                } else {
                    // A line of backticks inside a longer fence mustn't close it early.
                    out.append(line.strip().startsWith("```") ? "\u200B" + line : line).append('\n');
                }
                continue;
            }
            if (comment) {
                int end = line.indexOf("-->");
                if (end < 0) continue;
                line = line.substring(end + 3);
                comment = false;
                mark = FENCE.matcher(line);
            }
            if (mark.matches()) {
                out.append(convert(prose.toString(), repo, revision, references)).append("\n```\n");
                prose.setLength(0);
                fence = mark.group(1);
                continue;
            }
            int start = line.indexOf("<!--");
            while (start >= 0) {
                int end = line.indexOf("-->", start + 4);
                if (end < 0) {
                    line = line.substring(0, start);
                    comment = true;
                    break;
                }
                line = line.substring(0, start) + line.substring(end + 3);
                start = line.indexOf("<!--");
            }
            prose.append(line).append('\n');
        }
        out.append(convert(prose.toString(), repo, revision, references));

        String markdown = out.toString().replaceAll("\n{3,}", "\n\n").strip();
        if (markdown.length() <= LIMIT) return new ModelCard(markdown, false);
        int end = markdown.lastIndexOf("\n\n", LIMIT);
        if (end < LIMIT / 2) end = markdown.lastIndexOf('\n', LIMIT);
        return new ModelCard(markdown.substring(0, end > 0 ? end : LIMIT).stripTrailing(), true);
    }

    // A stretch of the card with no code blocks in it.
    private static String convert(String text, String repo, String revision, Map<String, String> references) {
        // Code in the middle of a line is set aside so none of this touches it.
        List<String> held = new ArrayList<>();
        text = replace(CODE_SPAN, text, m -> {
            held.add(m.group());
            return "\u0001" + (held.size() - 1) + "\u0001";
        });

        text = IMAGE.matcher(text).replaceAll("");
        text = replace(AUTOLINK, text, m -> "[" + m.group(1) + "](" + m.group(1) + ")");

        text = replace(HTML_BOLD, text, m -> "**" + m.group(2).strip() + "**");
        text = replace(HTML_ITALIC, text, m -> "*" + m.group(2).strip() + "*");
        text = replace(HTML_CODE, text, m -> "`" + m.group(2) + "`");
        text = replace(HTML_LINK, text, m -> {
            String label = oneLine(m.group(2));
            return label.isEmpty() ? "" : "[" + label + "](" + m.group(1).strip().replace(" ", "%20") + ")";
        });
        text = replace(HTML_TABLE, text, m -> table(m.group(1)));
        text = replace(HTML_HEADING, text, m -> {
            String title = oneLine(m.group(2));
            return title.isEmpty() ? "" : "\n\n" + "#".repeat(Integer.parseInt(m.group(1))) + " " + title + "\n\n";
        });
        text = replace(HTML_SUMMARY, text, m -> "\n\n**" + oneLine(m.group(1)).replace("**", "") + "**\n\n");
        // A break in a table row would split the row.
        text = replace(Pattern.compile("(?m)^\\s*\\|.*$"), text, m -> HTML_BREAK.matcher(m.group()).replaceAll(" "));
        text = HTML_BREAK.matcher(text).replaceAll("\n");
        text = HTML_ITEM.matcher(text).replaceAll("\n- ");
        text = HTML_BLOCK.matcher(text).replaceAll("\n\n");
        text = HTML_TAG.matcher(text).replaceAll("");

        text = QUOTE.matcher(text).replaceAll("");
        text = replace(CALLOUT, text, m -> "**" + m.group(1).substring(0, 1).toUpperCase(Locale.ROOT) + m.group(1).substring(1).toLowerCase(Locale.ROOT) + ":**");

        text = REFERENCE.matcher(text).replaceAll("");
        text = replace(REFERENCE_USE, text, m -> {
            String name = m.group(2).isEmpty() ? m.group(1) : m.group(2);
            String target = references.get(name.toLowerCase(Locale.ROOT));
            return target == null ? m.group() : "[" + m.group(1) + "](" + target + ")";
        });
        text = replace(LINK, text, m -> {
            String label = m.group(1).strip();
            if (label.isEmpty()) return ""; // It was around a picture.
            String address = address(m.group(2), repo, revision);
            return address == null ? label : "[" + label + "](" + address.replace("(", "%28").replace(")", "%29") + ")";
        });

        text = replace(BARE_ADDRESS, text, m -> m.group(1) == null ? m.group()
                : "[" + m.group(1).replace("_", "\\_").replace("*", "\\*") + "](" + m.group(1) + ")");

        // Indented HTML leaves headings indented, which would stop them being headings.
        text = text.replaceAll("(?m)^[ \\t]+(?=#{1,6} )", "").replaceAll("(?m)^[ \\t]+$", "");
        text = replace(ENTITY, text, m -> entity(m.group(1), m.group()));

        return replace(HELD, text, m -> held.get(Integer.parseInt(m.group(1))));
    }

    // An HTML table as a pipe table. Rows that only held pictures or buttons are dropped.
    private static String table(String html) {
        List<List<String>> rows = new ArrayList<>();
        int columns = 0;
        Matcher row = HTML_ROW.matcher(html);
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = HTML_CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(oneLine(cell.group(2)).replace("|", "\\|"));
                Matcher span = COLSPAN.matcher(cell.group(1));
                if (span.find()) {
                    for (int i = 1; i < Integer.parseInt(span.group(1)); i++) cells.add("");
                }
            }
            if (cells.stream().allMatch(String::isEmpty)) continue;
            columns = Math.max(columns, cells.size());
            rows.add(cells);
        }
        if (rows.isEmpty()) return "";
        if (columns == 1) return "\n\n" + String.join("\n\n", rows.stream().map(List::getFirst).toList()) + "\n\n";

        StringBuilder out = new StringBuilder("\n\n");
        for (int i = 0; i < rows.size(); i++) {
            List<String> cells = rows.get(i);
            while (cells.size() < columns) cells.add("");
            out.append("| ").append(String.join(" | ", cells)).append(" |\n");
            if (i == 0) out.append("|").append(" --- |".repeat(columns)).append('\n');
        }
        return out.append('\n').toString();
    }

    // The words of a piece of HTML, without its tags or line breaks.
    private static String oneLine(String html) {
        String text = HTML_BREAK.matcher(html).replaceAll(" ");
        text = HTML_BLOCK.matcher(text).replaceAll(" ");
        return HTML_TAG.matcher(text).replaceAll("").replaceAll("\\s+", " ").strip();
    }

    // Where a link goes on the web, or null if it only means something on the page itself.
    private static String address(String target, String repo, String revision) {
        String lower = target.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) return target;
        if (target.startsWith("//")) return "https:" + target;
        if (target.startsWith("#") || target.matches("(?i)[a-z][a-z0-9+.-]*:.*")) return null;
        if (target.startsWith("/")) return SITE + target;
        return SITE + "/" + repo + "/blob/" + revision + "/" + (target.startsWith("./") ? target.substring(2) : target);
    }

    private static String entity(String name, String written) {
        if (name.startsWith("#")) {
            boolean hex = name.startsWith("#x") || name.startsWith("#X");
            int code = Integer.parseInt(name.substring(hex ? 2 : 1), hex ? 16 : 10);
            // Control characters would upset the layout.
            return Character.isValidCodePoint(code) && code >= 32 ? Character.toString(code) : "";
        }
        return ENTITIES.getOrDefault(name, written);
    }

    // replaceAll with the replacement taken literally.
    private static String replace(Pattern pattern, String text, java.util.function.Function<Matcher, String> with) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) matcher.appendReplacement(out, Matcher.quoteReplacement(with.apply(matcher)));
        return matcher.appendTail(out).toString();
    }
}
