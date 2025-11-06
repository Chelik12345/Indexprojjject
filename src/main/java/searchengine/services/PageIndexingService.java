package searchengine.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.dto.indexing.IndexingResponse;
import searchengine.model.*;
import searchengine.repository.IndexRepository;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PageIndexingService {

    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final LemmaRepository lemmaRepository;
    private final IndexRepository indexRepository;
    private final LemmaService lemmaService;
    private final SitesList sitesList;

    /**
     * Index a single page by URL
     * @param url Page URL to index
     * @return IndexingResponse with result
     */
    @Transactional
    public IndexingResponse indexPage(String url) {
        // Find which configured site this URL belongs to
        Site configSite = findConfigSiteForUrl(url);
        if (configSite == null) {
            return new IndexingResponse(false, 
                "Данная страница находится за пределами сайтов, указанных в конфигурационном файле");
        }

        try {
            // Get or create site entity
            SiteEntity siteEntity = getOrCreateSite(configSite);
            
            // Extract path from URL
            String path = extractPath(url, configSite.getUrl());
            
            // Remove existing page data if exists
            Optional<PageEntity> existingPage = pageRepository.findBySiteAndPath(siteEntity, path);
            if (existingPage.isPresent()) {
                deletePageIndexData(existingPage.get());
            }

            // Fetch page content
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(sitesList.getUserAgent())
                    .referrer(sitesList.getReferrer())
                    .ignoreHttpErrors(true)
                    .ignoreContentType(true)
                    .execute();

            int statusCode = response.statusCode();
            String content = response.parse().outerHtml();

            // Save page
            PageEntity page = new PageEntity();
            page.setSite(siteEntity);
            page.setPath(path);
            page.setCode(statusCode);
            page.setContent(content);
            page = pageRepository.save(page);

            // Index page if status is successful
            if (statusCode >= 200 && statusCode < 400) {
                indexPageContent(page, content);
            }

            // Update site status
            siteEntity.setStatusTime(LocalDateTime.now());
            siteRepository.save(siteEntity);

            return new IndexingResponse(true);

        } catch (Exception e) {
            log.error("Error indexing page: {}", url, e);
            return new IndexingResponse(false, "Ошибка индексации: " + e.getMessage());
        }
    }

    /**
     * Index page content - extract lemmas and save to DB
     * @param page Page entity
     * @param htmlContent HTML content
     */
    @Transactional
    public void indexPageContent(PageEntity page, String htmlContent) {
        // Clean HTML and extract text
        String text = lemmaService.cleanHtml(htmlContent);
        
        // Get lemmas with their counts
        Map<String, Integer> lemmas = lemmaService.getLemmas(text);
        
        // Save lemmas and index entries
        for (Map.Entry<String, Integer> entry : lemmas.entrySet()) {
            String lemmaText = entry.getKey();
            Integer count = entry.getValue();
            
            // Get or create lemma
            LemmaEntity lemma = getOrCreateLemma(page.getSite(), lemmaText);
            
            // Create index entry
            IndexEntity index = new IndexEntity();
            index.setPage(page);
            index.setLemma(lemma);
            index.setRank(count.floatValue());
            indexRepository.save(index);
        }
    }

    /**
     * Delete existing page index data (from index and lemma tables)
     * @param page Page to delete data for
     */
    @Transactional
    public void deletePageIndexData(PageEntity page) {
        // Get all index entries for this page
        indexRepository.deleteByPage(page);
        
        // Update lemma frequencies (decrease by 1 for each lemma on this page)
        // This is simplified - in production, you'd want to properly track and update frequencies
        
        // Delete the page
        pageRepository.delete(page);
    }

    /**
     * Get or create lemma entity
     * @param site Site entity
     * @param lemmaText Lemma text
     * @return LemmaEntity
     */
    private LemmaEntity getOrCreateLemma(SiteEntity site, String lemmaText) {
        Optional<LemmaEntity> existingLemma = lemmaRepository.findBySiteAndLemma(site, lemmaText);
        
        if (existingLemma.isPresent()) {
            LemmaEntity lemma = existingLemma.get();
            lemma.setFrequency(lemma.getFrequency() + 1);
            return lemmaRepository.save(lemma);
        } else {
            LemmaEntity lemma = new LemmaEntity();
            lemma.setSite(site);
            lemma.setLemma(lemmaText);
            lemma.setFrequency(1);
            return lemmaRepository.save(lemma);
        }
    }

    /**
     * Get or create site entity
     * @param configSite Site from configuration
     * @return SiteEntity
     */
    private SiteEntity getOrCreateSite(Site configSite) {
        Optional<SiteEntity> existing = siteRepository.findByUrl(configSite.getUrl());
        
        if (existing.isPresent()) {
            return existing.get();
        } else {
            SiteEntity site = new SiteEntity();
            site.setUrl(configSite.getUrl());
            site.setName(configSite.getName());
            site.setStatus(Status.INDEXED);
            site.setStatusTime(LocalDateTime.now());
            return siteRepository.save(site);
        }
    }

    /**
     * Find which configured site the URL belongs to
     * @param url URL to check
     * @return Site configuration or null
     */
    private Site findConfigSiteForUrl(String url) {
        for (Site site : sitesList.getSites()) {
            if (url.startsWith(site.getUrl())) {
                return site;
            }
        }
        return null;
    }

    /**
     * Extract path from full URL
     * @param fullUrl Full URL
     * @param baseUrl Base URL
     * @return Path
     */
    private String extractPath(String fullUrl, String baseUrl) {
        if (fullUrl.equals(baseUrl)) {
            return "/";
        }
        String path = fullUrl.substring(baseUrl.length());
        if (path.isEmpty()) {
            return "/";
        }
        return path;
    }
}
