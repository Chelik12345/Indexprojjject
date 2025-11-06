package searchengine.services;

import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.morphology.LuceneMorphology;
import org.apache.lucene.morphology.russian.RussianLuceneMorphology;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
public class LemmaService {

    private static final Pattern WORD_PATTERN = Pattern.compile("[^а-яёa-z]+");
    private static final String[] SERVICE_PARTS_OF_SPEECH = {"МЕЖД", "ПРЕДЛ", "СОЮЗ", "ЧАСТ"};
    
    private final LuceneMorphology luceneMorphology;

    public LemmaService() {
        try {
            this.luceneMorphology = new RussianLuceneMorphology();
        } catch (IOException e) {
            log.error("Failed to initialize LuceneMorphology", e);
            throw new RuntimeException("Failed to initialize LuceneMorphology", e);
        }
    }

    /**
     * Extracts lemmas from text and counts their occurrences
     * @param text Input text
     * @return Map of lemmas to their counts
     */
    public Map<String, Integer> getLemmas(String text) {
        Map<String, Integer> lemmas = new HashMap<>();
        
        if (text == null || text.isEmpty()) {
            return lemmas;
        }

        String cleanText = text.toLowerCase(Locale.ROOT);
        String[] words = WORD_PATTERN.split(cleanText);

        for (String word : words) {
            if (word.isEmpty() || !isValidWord(word)) {
                continue;
            }

            try {
                List<String> wordBaseForms = luceneMorphology.getNormalForms(word);
                if (wordBaseForms.isEmpty() || isServiceWord(word)) {
                    continue;
                }

                String lemma = wordBaseForms.get(0);
                lemmas.put(lemma, lemmas.getOrDefault(lemma, 0) + 1);
                
            } catch (Exception e) {
                // Skip words that cause errors (e.g., English words for Russian morphology)
                log.debug("Error processing word: {}", word);
            }
        }

        return lemmas;
    }

    /**
     * Removes HTML tags from page content
     * @param html HTML content
     * @return Plain text without HTML tags
     */
    public String cleanHtml(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        
        // Remove all HTML tags but keep text content
        return Jsoup.clean(html, Safelist.none());
    }

    /**
     * Checks if word is a service word (conjunction, preposition, particle, interjection)
     * @param word Word to check
     * @return true if service word
     */
    private boolean isServiceWord(String word) {
        try {
            List<String> morphInfo = luceneMorphology.getMorphInfo(word);
            
            for (String info : morphInfo) {
                for (String servicePos : SERVICE_PARTS_OF_SPEECH) {
                    if (info.toUpperCase().contains(servicePos)) {
                        return true;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Error getting morph info for word: {}", word);
        }
        
        return false;
    }

    /**
     * Checks if word contains only Russian letters
     * @param word Word to check
     * @return true if valid Russian word
     */
    private boolean isValidWord(String word) {
        return word.matches("[а-яё]+");
    }
}
