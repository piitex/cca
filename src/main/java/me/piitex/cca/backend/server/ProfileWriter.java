package me.piitex.cca.backend.server;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks the model to write a character or user from a description: builds the prompt and reads the reply back.
 * <p>
 * The reply is plain text with a "### " heading per part, not JSON. That way it can be shown while it streams and
 * still reads when a small model strays from it. The local server is also held to the headings with a grammar.
 */
public final class ProfileWriter {
    private ProfileWriter() {
    }

    public enum Kind {CHARACTER, USER}

    // In the order they're written.
    public enum Part {
        NAME, PERSONA, FIRST_MESSAGE, SCENARIO, LOREBOOK;

        public String label(Kind kind) {
            return switch (this) {
                case NAME -> "Name";
                case PERSONA -> kind == Kind.USER ? "Personality" : "Persona";
                case FIRST_MESSAGE -> "First message";
                case SCENARIO -> "Scenario";
                case LOREBOOK -> "Lorebook";
            };
        }

        // A user has no opening message or scenario of their own.
        public static List<Part> of(Kind kind) {
            return kind == Kind.USER ? List.of(NAME, PERSONA, LOREBOOK) : List.of(values());
        }
    }

    public enum Length {
        SHORT("Short", 800, "One short paragraph.", "One or two sentences.", 2),
        MEDIUM("Medium", 1400, "Two paragraphs.", "A short paragraph.", 4),
        LONG("Long", 2400, "Three to five detailed paragraphs.", "One or two paragraphs.", 6);

        private final String label;
        private final int tokens;
        private final String persona;
        private final String passage;
        private final int loreEntries;

        Length(String label, int tokens, String persona, String passage, int loreEntries) {
            this.label = label;
            this.tokens = tokens;
            this.persona = persona;
            this.passage = passage;
            this.loreEntries = loreEntries;
        }

        public String label() {
            return label;
        }

        // The most the reply may take.
        public int tokens() {
            return tokens;
        }
    }

    // The character a user is being written to go with. Blank fields are left out.
    public record Companion(String name, String persona, String scenario) {
    }

    /**
     * One thing to ask for.
     *
     * @param parts       what to write, in any order
     * @param written     parts that already have text, in the form or from an earlier reply. The model is told to keep
     *                    to them, and when one of them is also asked for it's the version being replaced
     * @param change      what to change about the written version, blank for none
     * @param companion   null unless a user is being fitted to a character
     * @param replyFormat the character's example reply for the first message to follow, blank for none
     */
    public record Brief(Kind kind, String description, Length length, List<Part> parts, Map<Part, String> written,
                        String change, Companion companion, String replyFormat) {
        public Brief {
            parts = parts.stream().distinct().sorted().toList();
            Map<Part, String> copy = new EnumMap<>(Part.class);
            written.forEach((part, text) -> {
                if (text != null && !text.isBlank()) copy.put(part, text.strip());
            });
            written = copy;
        }
    }

    private static final String ASTERISKS = "Actions go between *asterisks* and speech in \"quotes\".";

    // The system message with the layout to reply in, then what they asked for. A change to an earlier reply follows
    // as another turn after that reply: shown it that way, models revise it instead of copying it back.
    public static JSONArray messages(Brief brief) {
        boolean user = brief.kind() == Kind.USER;
        String self = user ? "{{user}}" : "{{char}}";
        String other = user ? "{{char}}" : "{{user}}";

        StringBuilder system = new StringBuilder()
                .append(user
                        ? "You write profiles for a roleplay chat app. This one is for the person's own role, called {{user}}, who chats with {{char}}."
                        : "You write profiles for a roleplay chat app. This one is for a character, called {{char}}, who chats with {{user}}.")
                .append("\nReply with the sections below and nothing else, no introduction and no closing remarks. Start each section ")
                .append("with its heading on its own line, exactly as written, in this order.\n");
        for (Part part : brief.parts()) {
            system.append("\n### ").append(part.label(brief.kind())).append('\n');
            system.append(switch (part) {
                case NAME -> "Only the name, nothing else.";
                case PERSONA -> "Who " + self + " is: personality, appearance, background and how they talk. Third person. "
                        + brief.length().persona;
                case FIRST_MESSAGE -> "What {{char}} says and does to open the chat. " + ASTERISKS
                        + " Never write {{user}}'s words or actions. " + brief.length().passage;
                case SCENARIO -> "The place and situation the chat starts in. " + brief.length().passage;
                case LOREBOOK -> brief.length().loreEntries + " facts about people, places or things in " + self
                        + "'s life, one per line, written as keyword: what to know about it. "
                        + "Each keyword is an ordinary word or name as it would be said in the chat, with spaces and no underscores.";
            }).append('\n');
        }
        system.append("\nIn every section but Name, write ").append(self).append(" instead of ").append(self)
                .append("'s name and ").append(other).append(" instead of the other one's name, keeping the double braces.");

        StringBuilder request = new StringBuilder();
        Companion companion = brief.companion();
        // Given first and marked as someone else, or small models tend to describe the character over again.
        if (companion != null) {
            request.append("For background only, this is {{char}}, the other person in the chat:");
            if (!companion.name().isBlank()) request.append("\n{{char}}'s name: ").append(companion.name().strip());
            if (!companion.persona().isBlank()) request.append("\n{{char}}'s persona: ").append(companion.persona().strip());
            if (!companion.scenario().isBlank()) request.append("\nThe scenario: ").append(companion.scenario().strip());
            request.append("\n{{user}} is a different person with their own name, who fits into that world. ")
                    .append("Don't describe {{char}} or reuse their name.\n\nDescription of {{user}}: ");
        } else {
            request.append("Description: ");
        }
        request.append(brief.description().strip());
        if (!brief.replyFormat().isBlank() && brief.parts().contains(Part.FIRST_MESSAGE)) {
            request.append("\n\nThe first message follows this example's format: ").append(brief.replyFormat().strip());
        }
        boolean revising = !brief.change().isBlank() && brief.parts().stream().anyMatch(brief.written()::containsKey);
        Map<Part, String> background = new EnumMap<>(Part.class);
        background.putAll(brief.written());
        if (revising) background.keySet().removeAll(brief.parts());
        if (!background.isEmpty()) {
            request.append("\n\nAlready written:\n").append(sections(brief.kind(), background));
            if (!revising && brief.parts().stream().anyMatch(background::containsKey)) {
                request.append("\n\nWrite new, clearly different versions of the sections asked for.");
            }
            request.append("\nStay consistent with everything else already written.");
        }
        request.append("\n\nWrite these sections: ")
                .append(String.join(", ", brief.parts().stream().map(part -> part.label(brief.kind())).toList())).append('.');

        JSONArray messages = new JSONArray()
                .put(message("system", system.toString()))
                .put(message("user", request.toString()));
        if (revising) {
            Map<Part, String> earlier = new EnumMap<>(Part.class);
            earlier.putAll(brief.written());
            earlier.keySet().retainAll(brief.parts());
            messages.put(message("assistant", sections(brief.kind(), earlier)))
                    .put(message("user", "Write those sections again with this change: " + brief.change().strip()
                            + "\nWork the change into every section it affects. Whatever it doesn't touch stays as it was, "
                            + "the name included. Use the same headings and reply with nothing else."));
        }
        return messages;
    }

    private static JSONObject message(String role, String content) {
        return new JSONObject().put("role", role).put("content", content);
    }

    private static String sections(Kind kind, Map<Part, String> text) {
        StringBuilder sections = new StringBuilder();
        text.forEach((part, body) -> {
            if (!sections.isEmpty()) sections.append("\n\n");
            sections.append("### ").append(part.label(kind)).append('\n').append(body);
        });
        return sections.toString();
    }

    // Room for the chat template's own tokens and the estimate being off.
    private static final int OVERHEAD_TOKENS = 128;

    // How long the reply may be without overflowing a context this size. Can be zero or less if the prompt fills it.
    public static int maxTokens(Brief brief, JSONArray messages, int contextSize) {
        int prompt = 0;
        for (int i = 0; i < messages.length(); i++) {
            prompt += (messages.getJSONObject(i).getString("content").length() + 2) / 3;
        }
        return Math.min(brief.length().tokens(), contextSize - prompt - OVERHEAD_TOKENS);
    }

    // GBNF holding the local model to the headings, in order. A body line can't start with # so the next one is never
    // mistaken for text.
    public static String grammar(Brief brief) {
        StringBuilder root = new StringBuilder("root ::= ");
        List<Part> parts = brief.parts();
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            if (i > 0) root.append(" gap ");
            root.append("\"### ").append(part.label(brief.kind())).append("\\n\" ");
            root.append(switch (part) {
                case NAME -> "line";
                case LOREBOOK -> "lore";
                default -> "body";
            });
        }
        return root.append(" \"\\n\"?\n")
                .append("gap ::= \"\\n\" \"\\n\"?\n")
                .append("line ::= [^#\\n] [^\\n]*\n")
                .append("body ::= line (gap line)*\n")
                .append("entry ::= [^#:\\n] [^:\\n]* \": \" [^\\n]+\n")
                .append("lore ::= entry (gap entry)*\n")
                .toString();
    }

    // Ideas to start a description from

    public static final int IDEAS = 3;
    private static final int MIN_IDEA = 8;
    private static final int MAX_IDEA = 120;

    // A model asked the same thing keeps giving the same answers, so each request draws different things to write about.
    private static final List<String> THEMES = List.of("high fantasy", "dark fantasy", "space opera", "cyberpunk",
            "a post-apocalypse", "a pirate voyage", "the old west", "a noir city", "a small-town mystery", "cosmic horror",
            "a ghost story", "school or university life", "an ordinary workplace", "a slow romance", "a royal court",
            "a heist", "steampunk", "ancient myth", "superheroes", "a survival expedition", "a cosy village",
            "life at sea", "a war far from the front", "sports rivalry", "the music scene", "time travel");

    // The same for a user written to go with a character, who has to belong in that character's world.
    private static final List<String> TIES = List.of("an old friend", "a rival", "a stranger in trouble", "a hired hand",
            "a relative", "someone who owes them money", "a new apprentice", "a former partner", "a suspicious official",
            "a neighbour", "a stowaway", "an admirer", "a debt collector", "a witness to something", "a replacement");

    /**
     * Asks for a few one-line descriptions to pick from.
     *
     * @param companion null unless the ideas are for a user who has to fit a character
     * @param seen      ideas already offered, so the new ones differ
     */
    public static JSONArray ideaMessages(Kind kind, Companion companion, List<String> seen) {
        String what = kind == Kind.USER ? "role the person could play" : "character to chat with";
        String system = "You suggest ideas for a roleplay chat app. Reply with " + IDEAS + " lines and nothing else, "
                + "no introduction, numbering or quotes. Each line is one " + what + ": a single phrase of at most ten "
                + "plain words that starts with A or An, saying who they are and one interesting thing about them. "
                + "Give no names, and don't speak to the reader.";

        StringBuilder request = new StringBuilder();
        // A character with nothing written about them yet has no world to fit.
        if (companion != null && !(companion.persona().isBlank() && companion.scenario().isBlank())) {
            request.append("The roles are for a chat with this character, and each is someone else who belongs in their world.");
            if (!companion.persona().isBlank()) request.append("\nTheir persona: ").append(companion.persona().strip());
            if (!companion.scenario().isBlank()) request.append("\nThe scenario: ").append(companion.scenario().strip());
            request.append("\n\nOne line for each of these, in this order: ").append(draw(TIES)).append('.');
        } else {
            request.append("One line for each of these settings, in this order: ").append(draw(THEMES)).append('.');
        }
        if (!seen.isEmpty()) request.append("\nMake them nothing like these: ").append(String.join("; ", seen)).append('.');

        return new JSONArray()
                .put(message("system", system))
                .put(message("user", request.toString()));
    }

    private static String draw(List<String> from) {
        List<String> shuffled = new ArrayList<>(from);
        Collections.shuffle(shuffled);
        return String.join(", ", shuffled.subList(0, IDEAS));
    }

    public static String ideaGrammar() {
        return "root ::= idea" + " \"\\n\" idea".repeat(IDEAS - 1) + " \"\\n\"?\n"
                + "idea ::= (\"A \" | \"An \") [^\\n]+\n";
    }

    private static final Pattern IDEA_BULLET = Pattern.compile("^(?:[-•]|\\*(?=\\s)|\\d+[.)])\\s*");
    // "Space opera: A pilot who..."
    private static final Pattern IDEA_LABEL = Pattern.compile("^[^:]{1,40}:\\s*(?=An? )");

    // The usable lines of a reply to ideaMessages. Introductions, rambling lines and repeats are dropped.
    public static List<String> ideas(String reply) {
        List<String> ideas = new ArrayList<>();
        for (String raw : reply.split("\n")) {
            String line = IDEA_BULLET.matcher(raw.strip()).replaceFirst("").replace("**", "");
            line = IDEA_LABEL.matcher(line).replaceFirst("");
            line = line.replaceAll("^[\\s\"'*_]+|[\\s\"'*_.;,]+$", "");
            if (line.length() < MIN_IDEA || line.length() > MAX_IDEA || line.endsWith(":") || line.startsWith("#")) continue;
            if (ideas.stream().noneMatch(line::equalsIgnoreCase)) ideas.add(line);
            if (ideas.size() == IDEAS) break;
        }
        return ideas;
    }

    // Reading a reply

    private static final String LABELS = "(name|persona|personality|first message|scenario|lorebook)";
    // "### Persona", "### Name: Aria"
    private static final Pattern HASH_HEADING = Pattern.compile("^\\s*#{1,6}\\s*\\**\\s*" + LABELS + "\\s*\\**\\s*(?::\\**\\s*(.*?))?\\s*$",
            Pattern.CASE_INSENSITIVE);
    // "**Persona**", "**Name:** Aria"
    private static final Pattern BOLD_HEADING = Pattern.compile("^\\s*\\*\\*\\s*" + LABELS + "\\s*(?::\\s*\\*\\*|\\*\\*\\s*:?)\\s*(.*?)\\s*$",
            Pattern.CASE_INSENSITIVE);
    // "Persona:", only trusted when the reply has neither of the above.
    private static final Pattern PLAIN_HEADING = Pattern.compile("^\\s*" + LABELS + "\\s*:\\s*(.*?)\\s*$", Pattern.CASE_INSENSITIVE);

    /**
     * Splits a reply into the parts asked for, in the order they appear. Anything before the first heading and any
     * section that wasn't asked for is dropped. When only one part was asked for a reply with no heading is all of it.
     * Empty if the reply doesn't follow the layout at all.
     *
     * @param streaming true while it's still coming in, so half of the next heading doesn't show as text
     */
    public static LinkedHashMap<Part, String> parse(String reply, List<Part> asked, boolean streaming) {
        List<String> lines = new ArrayList<>(List.of(reply.replace("\r", "").split("\n", -1)));
        if (streaming && !lines.isEmpty()) {
            String last = lines.getLast().strip();
            if (last.startsWith("#")) lines.removeLast();
        }
        boolean marked = lines.stream().anyMatch(line -> HASH_HEADING.matcher(line).matches() || BOLD_HEADING.matcher(line).matches());

        Map<Part, StringBuilder> sections = new LinkedHashMap<>();
        StringBuilder current = null;
        boolean headed = false;
        for (String line : lines) {
            Matcher heading = heading(line, marked);
            if (heading != null) {
                headed = true;
                Part part = partFor(heading.group(1));
                // A repeated heading is dropped, the first one stands.
                current = asked.contains(part) && !sections.containsKey(part) ? new StringBuilder() : null;
                if (current != null) {
                    sections.put(part, current);
                    String rest = heading.group(2);
                    if (rest != null && !rest.isBlank()) current.append(rest).append('\n');
                }
            } else if (current != null && !line.strip().startsWith("```")) {
                current.append(line).append('\n');
            }
        }

        LinkedHashMap<Part, String> parsed = new LinkedHashMap<>();
        if (!headed && asked.size() == 1 && !reply.isBlank()) {
            sections.put(asked.getFirst(), new StringBuilder(reply));
        }
        sections.forEach((part, text) -> {
            String cleaned = clean(part, text.toString());
            if (!cleaned.isEmpty()) parsed.put(part, cleaned);
        });
        return parsed;
    }

    private static Matcher heading(String line, boolean marked) {
        if (marked) {
            Matcher hash = HASH_HEADING.matcher(line);
            if (hash.matches()) return hash;
            Matcher bold = BOLD_HEADING.matcher(line);
            return bold.matches() ? bold : null;
        }
        Matcher plain = PLAIN_HEADING.matcher(line);
        return plain.matches() ? plain : null;
    }

    private static Part partFor(String label) {
        return switch (label.toLowerCase(Locale.ROOT)) {
            case "name" -> Part.NAME;
            case "persona", "personality" -> Part.PERSONA;
            case "first message" -> Part.FIRST_MESSAGE;
            case "scenario" -> Part.SCENARIO;
            default -> Part.LOREBOOK;
        };
    }

    private static final int MAX_NAME = 80;

    // {{user} or {char}}, a placeholder with a brace gone missing.
    private static final Pattern LOPSIDED = Pattern.compile("\\{\\{(char|user)}(?!})|(?<!\\{)\\{(char|user)}}");

    private static String clean(Part part, String text) {
        String braced = LOPSIDED.matcher(text)
                .replaceAll(match -> "{{" + (match.group(1) != null ? match.group(1) : match.group(2)) + "}}");
        // A rule some models put between sections.
        String cleaned = braced.strip().replaceAll("(?m)\\n+^\\s*(-{3,}|\\*{3,})\\s*$", "").strip();
        if (part != Part.NAME) return cleaned;
        // The first line only, without any quoting or emphasis around it.
        String name = cleaned.lines().findFirst().orElse("").replaceAll("^[\\s\"'*_\\[]+|[\\s\"'*_\\].,]+$", "");
        return name.length() > MAX_NAME ? name.substring(0, MAX_NAME).strip() : name;
    }

    private static final Pattern BULLET = Pattern.compile("^(?:[-•]|\\*(?=\\s)|\\d+[.)])\\s*");
    private static final int MAX_KEYWORD = 60;

    // The lorebook section as keyword, entry pairs. A line without a keyword carries on the entry above it.
    public static LinkedHashMap<String, String> lore(String text) {
        LinkedHashMap<String, String> entries = new LinkedHashMap<>();
        String last = null;
        for (String raw : text.split("\n")) {
            String line = BULLET.matcher(raw.strip()).replaceFirst("");
            if (line.isEmpty()) continue;
            int colon = line.indexOf(':');
            // An underscore would keep the keyword from ever matching what's said.
            String keyword = colon <= 0 ? "" : line.substring(0, colon).replaceAll("^[\\s*_\\[\"]+|[\\s*_\\]\"]+$", "").replace('_', ' ');
            if (!keyword.isEmpty() && keyword.length() <= MAX_KEYWORD) {
                String entry = line.substring(colon + 1).replaceFirst("^\\*\\*", "").strip();
                entries.merge(keyword, entry, (old, added) -> (old + " " + added).strip());
                last = keyword;
            } else if (last != null) {
                entries.merge(last, line, (old, added) -> (old + " " + added).strip());
            }
        }
        entries.values().removeIf(String::isEmpty);
        return entries;
    }

    // Lorebook entries written out the way the model writes them.
    public static String loreText(Map<String, String> entries) {
        StringBuilder text = new StringBuilder();
        entries.forEach((keyword, entry) -> {
            if (!text.isEmpty()) text.append('\n');
            text.append(keyword).append(": ").append(entry.replaceAll("\\s*\\n\\s*", " "));
        });
        return text.toString();
    }
}
