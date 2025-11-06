package searchengine.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;
import searchengine.dto.search.SearchResponse;
import searchengine.dto.search.SearchResult;
import searchengine.model.IndexEntity;
import searchengine.model.LemmaEntity;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import searchengine.repository.IndexRepository;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    private final LemmaRepository lemmaRepository;
    private final IndexRepository indexRepository;
    private final PageRepository pageRepository;
    private final SiteRepository siteRepository;
    private final LemmaService lemmaService;

    // Threshold for filtering too common lemmas (e.g., 80% of pages)
    private static final float FREQUENCY_THRESHOLD = 0.8f;
    private static final int SNIPPET_LENGTH = 250;

    /**
     * Perform search across all sites or specific site
     * @param query Search query
     * @param siteUrl Site URL to search in (null for all sites)
     * @param offset Offset for pagination
     * @param limit Limit for pagination
     * @return SearchResponse with results
     */
    public SearchResponse search(String query, String siteUrl, int offset, int limit) {
        if (query == null || query.trim().isEmpty()) {
            return new SearchResponse(false, "Задан пустой поисковый запрос");
        }

        try {
            // Get lemmas from search query
            Map<String, Integer> queryLemmas = lemmaService.getLemmas(query);
            if (queryLemmas.isEmpty()) {
                return new SearchResponse(true, 0, new ArrayList<>());
            }

            // Get site entities to search in
            List<SiteEntity> sitesToSearch = getSitesToSearch(siteUrl);
            if (sitesToSearch.isEmpty()) {
                return new SearchResponse(false, "Указанная страница не найдена");
            }

            // Find matching pages across all sites
            List<SearchResult> allResults = new ArrayList<>();
            
            for (SiteEntity site : sitesToSearch) {
                List<SearchResult> siteResults = searchInSite(site, queryLemmas, query);
                allResults.addAll(siteResults);
            }

            // Sort by relevance (descending)
            allResults.sort((a, b) -> Float.compare(b.getRelevance(), a.getRelevance()));

            // Apply pagination
            int total = allResults.size();
            int fromIndex = Math.min(offset, total);
            int toIndex = Math.min(offset + limit, total);
            List<SearchResult> paginatedResults = allResults.subList(fromIndex, toIndex);

            return new SearchResponse(true, total, paginatedResults);

        } catch (Exception e) {
            log.error("Search error for query: {}", query, e);
            return new SearchResponse(false, "Ошибка поиска: " + e.getMessage());
        }
    }

    /**
     * Search within a specific site
     */
    private List<SearchResult> searchInSite(SiteEntity site, Map<String, Integer> queryLemmas, String originalQuery) {
        // Find lemmas in database for this site
        List<String> lemmaTexts = new ArrayList<>(queryLemmas.keySet());
        List<LemmaEntity> foundLemmas = lemmaRepository.findBySiteAndLemmaIn(site, lemmaTexts);

        if (foundLemmas.isEmpty()) {
            return new ArrayList<>();
        }

        // Calculate total pages for this site
        long totalPages = pageRepository.countBySite(site);
        if (totalPages == 0) {
            return new ArrayList<>();
        }

        // Filter out too frequent lemmas
        List<LemmaEntity> filteredLemmas = foundLemmas.stream()
                .filter(lemma -> (float) lemma.getFrequency() / totalPages < FREQUENCY_THRESHOLD)
                .collect(Collectors.toList());

        if (filteredLemmas.isEmpty()) {
            return new ArrayList<>();
        }

        // Sort by frequency (ascending - rarest first)
        filteredLemmas.sort(Comparator.comparingInt(LemmaEntity::getFrequency));

        // Find pages containing all lemmas
        Set<PageEntity> matchingPages = findMatchingPages(filteredLemmas);

        if (matchingPages.isEmpty()) {
            return new ArrayList<>();
        }

        // Calculate relevance and create results
        return calculateRelevanceAndCreateResults(matchingPages, filteredLemmas, originalQuery, site);
    }

    /**
     * Find pages that contain all lemmas
     */
    private Set<PageEntity> findMatchingPages(List<LemmaEntity> lemmas) {
        if (lemmas.isEmpty()) {
            return new HashSet<>();
        }

        // Start with pages containing the rarest lemma
        LemmaEntity rarestLemma = lemmas.get(0);
        List<IndexEntity> indices = indexRepository.findByLemma(rarestLemma);
        Set<PageEntity> pages = indices.stream()
                .map(IndexEntity::getPage)
                .collect(Collectors.toSet());

        // Filter by each subsequent lemma
        for (int i = 1; i < lemmas.size() && !pages.isEmpty(); i++) {
            LemmaEntity lemma = lemmas.get(i);
            List<IndexEntity> lemmaIndices = indexRepository.findByLemma(lemma);
            Set<PageEntity> lemmaPages = lemmaIndices.stream()
                    .map(IndexEntity::getPage)
                    .collect(Collectors.toSet());
            
            // Keep only pages that contain this lemma too
            pages.retainAll(lemmaPages);
        }

        return pages;
    }

    /**
     * Calculate relevance for each page and create search results
     */
    private List<SearchResult> calculateRelevanceAndCreateResults(
            Set<PageEntity> pages, List<LemmaEntity> lemmas, String query, SiteEntity site) {
        
        Map<PageEntity, Float> absoluteRelevance = new HashMap<>();
        
        // Calculate absolute relevance for each page
        for (PageEntity page : pages) {
            List<IndexEntity> pageIndices = indexRepository.findByPageAndLemmaIn(page, lemmas);
            float absRel = pageIndices.stream()
                    .map(IndexEntity::getRank)
                    .reduce(0f, Float::sum);
            absoluteRelevance.put(page, absRel);
        }

        // Find maximum absolute relevance
        float maxRelevance = absoluteRelevance.values().stream()
                .max(Float::compareTo)
                .orElse(1f);

        // Create search results
        List<SearchResult> results = new ArrayList<>();
        
        for (Map.Entry<PageEntity, Float> entry : absoluteRelevance.entrySet()) {
            PageEntity page = entry.getKey();
            float absRel = entry.getValue();
            float relRel = absRel / maxRelevance;

            SearchResult result = new SearchResult();
            result.setSite(site.getUrl());
            result.setSiteName(site.getName());
            result.setUri(page.getPath());
            result.setRelevance(relRel);
            
            // Extract title and generate snippet
            Document doc = Jsoup.parse(page.getContent());
            String title = doc.title();
            result.setTitle(title.isEmpty() ? "Без названия" : title);
            
            String snippet = generateSnippet(page.getContent(), query);
            result.setSnippet(snippet);
            
            results.add(result);
        }

        return results;
    }

    /**
     * Generate snippet with highlighted search terms
     */
    private String generateSnippet(String htmlContent, String query) {
        // Clean HTML and get text
        String text = lemmaService.cleanHtml(htmlContent);
        
        if (text.length() <= SNIPPET_LENGTH) {
            return highlightWords(text, query);
        }

        // Get query lemmas
        Map<String, Integer> queryLemmas = lemmaService.getLemmas(query);
        Set<String> lemmaSet = queryLemmas.keySet();

        // Find best fragment containing most query words
        String[] words = text.split("\\s+");
        int bestStart = 0;
        int maxMatches = 0;

        // Sliding window to find best fragment
        for (int i = 0; i < words.length; i++) {
            int matches = 0;
            int length = 0;
            int wordsCount = 0;

            for (int j = i; j < words.length && length < SNIPPET_LENGTH; j++) {
                String word = words[j].toLowerCase().replaceAll("[^а-яёa-z]", "");
                if (!word.isEmpty()) {
                    Map<String, Integer> wordLemmas = lemmaService.getLemmas(word);
                    for (String lemma : wordLemmas.keySet()) {
                        if (lemmaSet.contains(lemma)) {
                            matches++;
                            break;
                        }
                    }
                }
                length += words[j].length() + 1;
                wordsCount++;
            }

            if (matches > maxMatches) {
                maxMatches = matches;
                bestStart = i;
            }
        }

        // Extract snippet starting from best position
        StringBuilder snippet = new StringBuilder();
        int currentLength = 0;
        
        for (int i = bestStart; i < words.length && currentLength < SNIPPET_LENGTH; i++) {
            snippet.append(words[i]).append(" ");
            currentLength += words[i].length() + 1;
        }

        String snippetText = snippet.toString().trim();
        if (bestStart > 0) {
            snippetText = "..." + snippetText;
        }
        if (currentLength >= SNIPPET_LENGTH && bestStart + snippet.toString().split("\\s+").length < words.length) {
            snippetText = snippetText + "...";
        }

        return highlightWords(snippetText, query);
    }

    /**
     * Highlight query words in text with <b> tags
     */
    private String highlightWords(String text, String query) {
        Map<String, Integer> queryLemmas = lemmaService.getLemmas(query);
        Set<String> lemmaSet = queryLemmas.keySet();

        String[] words = text.split("(?=\\s)|(?<=\\s)");
        StringBuilder highlighted = new StringBuilder();

        for (String word : words) {
            String cleanWord = word.toLowerCase().replaceAll("[^а-яёa-z]", "");
            if (!cleanWord.isEmpty()) {
                Map<String, Integer> wordLemmas = lemmaService.getLemmas(cleanWord);
                boolean shouldHighlight = false;
                
                for (String lemma : wordLemmas.keySet()) {
                    if (lemmaSet.contains(lemma)) {
                        shouldHighlight = true;
                        break;
                    }
                }

                if (shouldHighlight) {
                    highlighted.append("<b>").append(word).append("</b>");
                } else {
                    highlighted.append(word);
                }
            } else {
                highlighted.append(word);
            }
        }

        return highlighted.toString();
    }

    /**
     * Get list of sites to search in
     */
    private List<SiteEntity> getSitesToSearch(String siteUrl) {
        if (siteUrl == null || siteUrl.isEmpty()) {
            return siteRepository.findAll();
        } else {
            Optional<SiteEntity> site = siteRepository.findByUrl(siteUrl);
            return site.map(List::of).orElse(new ArrayList<>());
        }
    }
}
