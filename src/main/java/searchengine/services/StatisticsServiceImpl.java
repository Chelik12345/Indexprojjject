package searchengine.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.dto.statistics.DetailedStatisticsItem;
import searchengine.dto.statistics.StatisticsData;
import searchengine.dto.statistics.StatisticsResponse;
import searchengine.dto.statistics.TotalStatistics;
import searchengine.model.SiteEntity;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements StatisticsService {

    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final LemmaRepository lemmaRepository;
    private final SitesList sites;
    private final IndexingService indexingService;

    @Override
    public StatisticsResponse getStatistics() {
        TotalStatistics total = new TotalStatistics();
        total.setSites(sites.getSites().size());
        total.setIndexing(indexingService.isIndexing());

        List<DetailedStatisticsItem> detailed = new ArrayList<>();
        List<SiteEntity> siteEntities = siteRepository.findAll();

        for (SiteEntity siteEntity : siteEntities) {
            DetailedStatisticsItem item = new DetailedStatisticsItem();
            item.setName(siteEntity.getName());
            item.setUrl(siteEntity.getUrl());
            
            long pages = pageRepository.countBySite(siteEntity);
            long lemmas = lemmaRepository.countBySite(siteEntity);
            
            item.setPages((int) pages);
            item.setLemmas((int) lemmas);
            
            item.setStatus(siteEntity.getStatus().toString());
            item.setError(siteEntity.getLastError() != null ? siteEntity.getLastError() : "");
            item.setStatusTime(siteEntity.getStatusTime()
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli());
            
            total.setPages(total.getPages() + (int) pages);
            total.setLemmas(total.getLemmas() + (int) lemmas);
            detailed.add(item);
        }

        // If no sites in DB yet, show config sites
        if (siteEntities.isEmpty()) {
            for (Site site : sites.getSites()) {
                DetailedStatisticsItem item = new DetailedStatisticsItem();
                item.setName(site.getName());
                item.setUrl(site.getUrl());
                item.setPages(0);
                item.setLemmas(0);
                item.setStatus("NOT_INDEXED");
                item.setError("");
                item.setStatusTime(System.currentTimeMillis());
                detailed.add(item);
            }
        }

        StatisticsResponse response = new StatisticsResponse();
        StatisticsData data = new StatisticsData();
        data.setTotal(total);
        data.setDetailed(detailed);
        response.setStatistics(data);
        response.setResult(true);
        return response;
    }
}
