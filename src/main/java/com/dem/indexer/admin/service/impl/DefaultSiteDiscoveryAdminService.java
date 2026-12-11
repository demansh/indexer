package com.dem.indexer.admin.service.impl;

import com.dem.indexer.admin.model.RobotsMetadata;
import com.dem.indexer.admin.model.SiteDiscoveryDetails;
import com.dem.indexer.admin.model.SiteNotFoundException;
import com.dem.indexer.admin.service.interfaces.SiteDiscoveryAdminService;
import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.SiteRobotsRepository;
import com.dem.indexer.db.repo.SiteSitemapRepository;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.role.ConditionalOnApiRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnApiRole
public class DefaultSiteDiscoveryAdminService implements SiteDiscoveryAdminService {

    private final IndexPlanRepository indexPlanRepository;
    private final SiteRobotsRepository robotsRepository;
    private final SiteSitemapRepository sitemapRepository;

    public DefaultSiteDiscoveryAdminService(
            IndexPlanRepository indexPlanRepository,
            SiteRobotsRepository robotsRepository,
            SiteSitemapRepository sitemapRepository) {
        this.indexPlanRepository = indexPlanRepository;
        this.robotsRepository = robotsRepository;
        this.sitemapRepository = sitemapRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public SiteDiscoveryDetails fetch(long id) {
        IndexPlanEntry site = indexPlanRepository.fetchById(id).orElseThrow(() -> new SiteNotFoundException(id));
        RobotsMetadata robots =
                robotsRepository.fetchBySite(id).map(RobotsMetadata::of).orElse(null);
        return new SiteDiscoveryDetails(site, robots, sitemapRepository.fetchBySite(id));
    }
}
