package com.bank.payments.assistant.help;

import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// The help text in assistant/help.md, with the app's real limits filled in. Loaded once at startup;
// a placeholder that has no matching property stops the app from starting.
@Component
public class HelpDocument {

    private static final String SECTION = "## ";

    private final List<HelpSection> sections;

    public HelpDocument(Environment environment) {
        this.sections = parse(environment.resolveRequiredPlaceholders(read()));
    }

    public List<HelpSection> sections() {
        return sections;
    }

    private static String read() {
        try {
            return new ClassPathResource("assistant/help.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read assistant/help.md", e);
        }
    }

    // Text before the first "## " heading is a note for developers and is skipped
    private static List<HelpSection> parse(String document) {
        List<HelpSection> result = new ArrayList<>();
        String title = null;
        StringBuilder text = new StringBuilder();
        for (String line : document.split("\\R")) {
            if (line.startsWith(SECTION)) {
                add(result, title, text);
                title = line.substring(SECTION.length()).trim();
                text.setLength(0);
            } else if (title != null) {
                text.append(line.trim()).append(' ');
            }
        }
        add(result, title, text);
        return List.copyOf(result);
    }

    private static void add(List<HelpSection> result, String title, StringBuilder text) {
        if (title != null) {
            result.add(new HelpSection(title, text.toString().trim()));
        }
    }
}
