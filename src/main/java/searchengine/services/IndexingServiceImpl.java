package searchengine.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.dto.indexing.IndexingResponse;
import searchengine.model.SiteEntity;
import searchengine.model.Status;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndexingServiceImpl implements IndexingService {

    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final SitesList sitesList;
    private final PageIndexingService pageIndexingService;
    
    private final Map<String, ForkJoinPool> activePools = new ConcurrentHashMap<>();
    private final Map<String, Thread> activeThreads = new ConcurrentHashMap<>();
    private volatile boolean isIndexing = false;

    @Override
    public IndexingResponse startIndexing() {
        if (isIndexing) {
            return new IndexingResponse(false, "Индексация уже запущена");
        }

        isIndexing = true;
        SiteCrawlerTask.reset();

        List<Site> sites = sitesList.getSites();
        String userAgent = sitesList.getUserAgent();
        String referrer = sitesList.getReferrer();

        for (Site site : sites) {
            Thread thread = new Thread(() -> {
                try {
                    indexSite(site, userAgent, referrer);
                } catch (Exception e) {
                    log.error("Error indexing site: {}", site.getUrl(), e);
                }
            });
            
            activeThreads.put(site.getUrl(), thread);
            thread.start();
        }

        return new IndexingResponse(true);
    }

    @Transactional
    protected void indexSite(Site site, String userAgent, String referrer) {
        String url = site.getUrl();
        String name = site.getName();

        try {
            // Delete existing data for this site
            Optional<SiteEntity> existingSite = siteRepository.findByUrl(url);
            if (existingSite.isPresent()) {
                pageRepository.deleteBySite(existingSite.get());
                siteRepository.delete(existingSite.get());
            }

            // Create new site entry with INDEXING status
            SiteEntity siteEntity = new SiteEntity();
            siteEntity.setUrl(url);
            siteEntity.setName(name);
            siteEntity.setStatus(Status.INDEXING);
            siteEntity.setStatusTime(LocalDateTime.now());
            siteEntity = siteRepository.save(siteEntity);

            // Start crawling with ForkJoinPool
            ForkJoinPool pool = new ForkJoinPool();
            activePools.put(url, pool);

            Set<String> visitedUrls = ConcurrentHashMap.newKeySet();
            
            SiteCrawlerTask mainTask = new SiteCrawlerTask(
                    url,
                    siteEntity,
                    siteRepository,
                    pageRepository,
                    pageIndexingService,
                    visitedUrls,
                    userAgent,
                    referrer,
                    url
            );

            pool.invoke(mainTask);
            pool.shutdown();
            activePools.remove(url);

            // Update status to INDEXED if completed successfully
            siteEntity.setStatus(Status.INDEXED);
            siteEntity.setStatusTime(LocalDateTime.now());
            siteRepository.save(siteEntity);

        } catch (Exception e) {
            log.error("Error during site indexing: {}", url, e);
            
            // Update status to FAILED
            Optional<SiteEntity> siteOpt = siteRepository.findByUrl(url);
            if (siteOpt.isPresent()) {
                SiteEntity siteEntity = siteOpt.get();
                siteEntity.setStatus(Status.FAILED);
                siteEntity.setLastError(e.getMessage());
                siteEntity.setStatusTime(LocalDateTime.now());
                siteRepository.save(siteEntity);
            }
        } finally {
            activeThreads.remove(url);
            if (activeThreads.isEmpty()) {
                isIndexing = false;
            }
        }
    }

    @Override
    public IndexingResponse stopIndexing() {
        if (!isIndexing) {
            return new IndexingResponse(false, "Индексация не запущена");
        }

        // Stop all crawling tasks
        SiteCrawlerTask.stop();

        // Shutdown all pools
        for (Map.Entry<String, ForkJoinPool> entry : activePools.entrySet()) {
            entry.getValue().shutdownNow();
        }
        activePools.clear();

        // Interrupt all threads
        for (Thread thread : activeThreads.values()) {
            thread.interrupt();
        }

        // Update all INDEXING sites to FAILED
        List<SiteEntity> indexingSites = siteRepository.findAll().stream()
                .filter(s -> s.getStatus() == Status.INDEXING)
                .toList();

        for (SiteEntity site : indexingSites) {
            site.setStatus(Status.FAILED);
            site.setLastError("Индексация остановлена пользователем");
            site.setStatusTime(LocalDateTime.now());
            siteRepository.save(site);
        }

        activeThreads.clear();
        isIndexing = false;

        return new IndexingResponse(true);
    }

    @Override
    public boolean isIndexing() {
        return isIndexing;
    }
}
