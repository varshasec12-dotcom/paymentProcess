package com.bank.payments.assistant.help;

import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Simple keyword matching: a word in a section heading counts 3, a word in its text counts 1
@Component
public class HelpSearch {

    private static final Set<String> IGNORED = Set.of("how", "what", "when", "why", "where", "who", "which",
            "can", "could", "does", "did", "the", "and", "for", "you", "your", "with", "are", "was", "get", "has",
            "have", "about", "this", "that", "there", "from", "into", "will", "would", "should", "much", "many");

    private final HelpDocument document;

    public HelpSearch(HelpDocument document) {
        this.document = document;
    }

    public List<HelpSection> search(String topic, int max) {
        List<String> words = words(topic);
        if (words.isEmpty()) {
            return List.of();
        }
        return document.sections().stream()
                .map(section -> new Scored(section, score(section, words)))
                .filter(scored -> scored.score() > 0)
                .sorted(Comparator.comparingInt(Scored::score).reversed())
                .limit(max)
                .map(Scored::section)
                .toList();
    }

    private static List<String> words(String topic) {
        return Arrays.stream(topic.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(word -> word.length() >= 3 && !IGNORED.contains(word))
                .map(HelpSearch::stem)
                .distinct()
                .toList();
    }

    // "transfers", "transferring" and "transferred" all match "transfer"
    private static String stem(String word) {
        for (String ending : List.of("ing", "ed", "es", "s")) {
            if (word.endsWith(ending) && word.length() - ending.length() >= 4) {
                return word.substring(0, word.length() - ending.length());
            }
        }
        return word;
    }

    private static int score(HelpSection section, List<String> words) {
        String title = section.title().toLowerCase(Locale.ROOT);
        String text = section.text().toLowerCase(Locale.ROOT);
        return words.stream()
                .mapToInt(word -> (title.contains(word) ? 3 : 0) + (text.contains(word) ? 1 : 0))
                .sum();
    }

    private record Scored(HelpSection section, int score) {
    }
}
