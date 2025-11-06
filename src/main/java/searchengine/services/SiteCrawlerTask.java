package searchengine.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RecursiveTask;

@Slf4j
@RequiredArgsConstructor
public class SiteCrawlerTask extends RecursiveTask<Void> {

    private final String url;
    private final SiteEntity siteEntity;
    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final PageIndexingService pageIndexingService;
    private final Set<String> visitedUrls;
    private final String userAgent;
    private final String referrer;
    private final String baseUrl;
    
    private static volatile boolean isStopped = false;

    public static void stop() {
        isStopped = true;
    }

    public static void reset() {
        isStopped = false;
    }

    @Override
    protected Void compute() {
        if (isStopped) {
            return null;
        }

        String path = getPath(url);
        
        // Check if already visited
        synchronized (visitedUrls) {
            if (visitedUrls.contains(path)) {
                return null;
            }
            visitedUrls.add(path);
        }

        try {
            // Add delay to avoid overwhelming the server
            Thread.sleep(150);

            // Fetch the page
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(userAgent)
                    .referrer(referrer)
                    .ignoreHttpErrors(true)
                    .ignoreContentType(true)
                    .execute();

            int statusCode = response.statusCode();
            Document doc = response.parse();
            String content = doc.outerHtml();

            // Save page to database
            savePage(path, statusCode, content);

            // Update site status time
            updateSiteStatusTime();

            // Extract and process links
            if (statusCode == 200 && !isStopped) {
                List<SiteCrawlerTask> tasks = new ArrayList<>();
                Elements links = doc.select("a[href]");
                
                for (Element link : links) {
                    if (isStopped) {
                        break;
                    }
                    
                    String href = link.absUrl("href");
                    
                    // Only process links from the same domain
                    if (href.startsWith(baseUrl) && !href.equals(baseUrl) && !href.endsWith("#")) {
                        // Remove anchors and query parameters for checking
                        String cleanUrl = href.split("#")[0];
                        String linkPath = getPath(cleanUrl);
                        
                        synchronized (visitedUrls) {
                            if (!visitedUrls.contains(linkPath)) {
                                SiteCrawlerTask task = new SiteCrawlerTask(
                                        cleanUrl,
                                        siteEntity,
                                        siteRepository,
                                        pageRepository,
                                        pageIndexingService,
                                        visitedUrls,
                                        userAgent,
                                        referrer,
                                        baseUrl
                                );
                                task.fork();
                                tasks.add(task);
                            }
                        }
                    }
                }

                // Wait for all subtasks to complete
                for (SiteCrawlerTask task : tasks) {
                    task.join();
                }
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Crawling interrupted for URL: {}", url, e);
        } catch (Exception e) {
            log.error("Error crawling URL: {}", url, e);
            try {
                savePage(path, 500, "");
            } catch (Exception ex) {
                log.error("Error saving error page: {}", path, ex);
            }
        }

        return null;
    }

    private void savePage(String path, int code, String content) {
        synchronized (pageRepository) {
            if (pageRepository.findBySiteAndPath(siteEntity, path).isEmpty()) {
                PageEntity page = new PageEntity();
                page.setSite(siteEntity);
                page.setPath(path);
                page.setCode(code);
                page.setContent(content);
                page = pageRepository.save(page);
                
                // Index page content if status is successful (2xx or 3xx)
                if (code >= 200 && code < 400 && !content.isEmpty()) {
                    try {
                        pageIndexingService.indexPageContent(page, content);
                    } catch (Exception e) {
                        log.error("Error indexing page content: {}", path, e);
                    }
                }
            }
        }
    }

    private void updateSiteStatusTime() {
        synchronized (siteRepository) {
            siteEntity.setStatusTime(LocalDateTime.now());
            siteRepository.save(siteEntity);
        }
    }

    private String getPath(String url) {
        if (url.equals(baseUrl)) {
            return "/";
        }
        String path = url.substring(baseUrl.length());
        if (path.isEmpty()) {
            return "/";
        }
        return path;
    }
}
