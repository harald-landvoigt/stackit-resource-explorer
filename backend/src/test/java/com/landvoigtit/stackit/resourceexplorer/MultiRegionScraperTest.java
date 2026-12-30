package com.landvoigtit.stackit.resourceexplorer;

import com.landvoigtit.stackit.resourceexplorer.compute.ComputeResourceScraper;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.database.DatabaseResourceScraper;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkResourceScraper;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkVpcResourceScraper;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import com.landvoigtit.stackit.resourceexplorer.storage.StorageResourceScraper;
import com.landvoigtit.stackit.resourceexplorer.storage.VmDiskResourceScraper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
public class MultiRegionScraperTest {

    @Inject
    StorageResourceScraper storageScraper;

    @Inject
    NetworkResourceScraper albScraper;

    @Inject
    ComputeResourceScraper computeScraper;

    @Inject
    VmDiskResourceScraper diskScraper;

    @Inject
    NetworkVpcResourceScraper vpcScraper;

    @Inject
    DatabaseResourceScraper databaseScraper;

    @Inject
    StackitResourceRepository repository;

    @Inject
    StackitSdkConfig sdkConfig;

    private static final String MOCK_PROJECT_ID = StackitSdkMockProducer.MOCK_PROJECT_ID.toString();

    @BeforeEach
    @Transactional
    public void cleanUp() {
        repository.deleteAll();
    }

    @Test
    public void testConfiguredRegions() {
        final List<String> regions = sdkConfig.getRegions();
        assertNotNull(regions);
        assertTrue(regions.contains(StackitConstants.REGION_EU01));
        assertTrue(regions.contains(StackitConstants.REGION_EU02));
    }

    @Test
    public void testStorageScraperMultiRegion() {
        storageScraper.scrape();

        final List<StackitEntity> buckets = repository.find("type = ?1 and projectId = ?2",
                StackitConstants.RESOURCE_TYPE_STORAGE, MOCK_PROJECT_ID).list();

        assertFalse(buckets.isEmpty(), "Buckets should be scraped");
        assertEquals(2, buckets.size(), "Should have scraped buckets across 2 regions");

        final StackitEntity eu01Bucket = buckets.stream()
                .filter(b -> StackitConstants.REGION_EU01.equalsIgnoreCase(b.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Bucket = buckets.stream()
                .filter(b -> StackitConstants.REGION_EU02.equalsIgnoreCase(b.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Bucket, "Bucket in eu01 should exist");
        assertNotNull(eu02Bucket, "Bucket in eu02 should exist");
        assertNotEquals(eu01Bucket.getId(), eu02Bucket.getId(), "Entity UUIDs must be distinct across regions");
        assertNull(eu01Bucket.getDeletedAt(), "eu01 bucket should not be soft-deleted");
        assertNull(eu02Bucket.getDeletedAt(), "eu02 bucket should not be soft-deleted");
    }

    @Test
    public void testAlbScraperMultiRegion() {
        albScraper.scrape();

        final List<StackitEntity> lbs = repository.find("type = ?1 and projectId = ?2",
                StackitConstants.RESOURCE_TYPE_NETWORK, MOCK_PROJECT_ID).list();

        assertFalse(lbs.isEmpty(), "Load balancers should be scraped");
        assertEquals(2, lbs.size(), "Should have scraped load balancers across 2 regions");

        final StackitEntity eu01Lb = lbs.stream()
                .filter(l -> StackitConstants.REGION_EU01.equalsIgnoreCase(l.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Lb = lbs.stream()
                .filter(l -> StackitConstants.REGION_EU02.equalsIgnoreCase(l.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Lb, "LB in eu01 should exist");
        assertNotNull(eu02Lb, "LB in eu02 should exist");
        assertNotEquals(eu01Lb.getId(), eu02Lb.getId(), "Entity UUIDs must be distinct across regions");
    }

    @Test
    public void testComputeScraperMultiRegion() {
        final StackitEntity staleVm = persistStaleResource(StackitConstants.RESOURCE_TYPE_COMPUTE, "stale-old-vm", StackitConstants.REGION_EU01);

        computeScraper.scrape();

        final List<StackitEntity> vms = repository.find("type = ?1 and projectId = ?2 and deletedAt is null",
                StackitConstants.RESOURCE_TYPE_COMPUTE, MOCK_PROJECT_ID).list();

        assertEquals(2, vms.size(), "Should have scraped VMs across 2 regions");

        final StackitEntity eu01Vm = vms.stream()
                .filter(v -> StackitConstants.REGION_EU01.equalsIgnoreCase(v.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Vm = vms.stream()
                .filter(v -> StackitConstants.REGION_EU02.equalsIgnoreCase(v.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Vm, "VM in eu01 should exist");
        assertNotNull(eu02Vm, "VM in eu02 should exist");
        assertNotEquals(eu01Vm.getId(), eu02Vm.getId(), "Entity UUIDs must be distinct across regions");
        assertNull(eu01Vm.getDeletedAt(), "eu01 VM should not be soft-deleted");
        assertNull(eu02Vm.getDeletedAt(), "eu02 VM should not be soft-deleted");

        final StackitEntity updatedStale = repository.findById(staleVm.getId());
        assertNotNull(updatedStale);
        assertNotNull(updatedStale.getDeletedAt(), "Stale VM should be soft-deleted when both regions succeed");
    }

    @Test
    public void testVmDiskScraperMultiRegion() {
        final StackitEntity staleDisk = persistStaleResource(StackitConstants.RESOURCE_TYPE_VMDISKS, "stale-old-disk", StackitConstants.REGION_EU01);

        diskScraper.scrape();

        final List<StackitEntity> disks = repository.find("type = ?1 and projectId = ?2 and deletedAt is null",
                StackitConstants.RESOURCE_TYPE_VMDISKS, MOCK_PROJECT_ID).list();

        assertEquals(2, disks.size(), "Should have scraped disks across 2 regions");
        final StackitEntity eu01Disk = disks.stream()
                .filter(d -> StackitConstants.REGION_EU01.equalsIgnoreCase(d.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Disk = disks.stream()
                .filter(d -> StackitConstants.REGION_EU02.equalsIgnoreCase(d.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Disk, "Disk in eu01 should exist");
        assertNotNull(eu02Disk, "Disk in eu02 should exist");
        assertNotEquals(eu01Disk.getId(), eu02Disk.getId(), "Entity UUIDs must be distinct across regions");

        for (final StackitEntity disk : disks) {
            assertNull(disk.getDeletedAt(), "Disk should not be soft-deleted");
            assertNotNull(disk.getData(), "Disk data should not be null");
            assertEquals(Boolean.FALSE, disk.getData().get("attached"), "Disk without server should be unattached");
            assertEquals("UNATTACHED", disk.getData().get("attachmentStatus"), "Disk should have UNATTACHED status");
        }

        final StackitEntity updatedStale = repository.findById(staleDisk.getId());
        assertNotNull(updatedStale);
        assertNotNull(updatedStale.getDeletedAt(), "Stale disk should be soft-deleted when both regions succeed");

        // Now simulate a server in the project that claims the eu01 volume as its boot disk
        final StackitEntity scrapedDisk = eu01Disk;
        final String volResourceId = scrapedDisk.getResourceId();

        final StackitEntity server = new StackitEntity();
        server.setId(UUID.randomUUID());
        server.setResourceId("server-xyz-123");
        server.setName("app-server-1");
        server.setType(StackitConstants.RESOURCE_TYPE_COMPUTE);
        server.setStatus("ACTIVE");
        server.setRegion("eu01");
        server.setProjectId(MOCK_PROJECT_ID);
        server.setCreatedAt(java.time.Instant.now());
        server.setUpdatedAt(java.time.Instant.now());
        server.setData(java.util.Map.of("bootVolumeId", volResourceId));
        repository.persistOrUpdate(server);

        // Re-scrape to test cross-referencing
        diskScraper.scrape();
        repository.getEntityManager().clear();

        final StackitEntity updatedDisk = repository.findById(scrapedDisk.getId());
        assertNotNull(updatedDisk);
        assertEquals(Boolean.TRUE, updatedDisk.getData().get("attached"), "Disk claimed by server should be attached");
        assertEquals("ATTACHED", updatedDisk.getData().get("attachmentStatus"));
        assertEquals("app-server-1", updatedDisk.getData().get("serverName"));
        assertEquals("server-xyz-123", updatedDisk.getData().get("serverId"));
        assertEquals(Boolean.TRUE, updatedDisk.getData().get("bootVolume"));
    }

    @Test
    public void testNetworkVpcScraperMultiRegion() {
        final StackitEntity staleVpc = persistStaleResource(StackitConstants.RESOURCE_TYPE_NETWORK_VPC, "stale-old-vpc", StackitConstants.REGION_EU01);

        vpcScraper.scrape();

        final List<StackitEntity> networks = repository.find("type = ?1 and projectId = ?2 and deletedAt is null",
                StackitConstants.RESOURCE_TYPE_NETWORK_VPC, MOCK_PROJECT_ID).list();

        assertEquals(2, networks.size(), "Should have scraped VPCs across 2 regions");

        final StackitEntity eu01Vpc = networks.stream()
                .filter(n -> StackitConstants.REGION_EU01.equalsIgnoreCase(n.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Vpc = networks.stream()
                .filter(n -> StackitConstants.REGION_EU02.equalsIgnoreCase(n.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Vpc, "VPC in eu01 should exist");
        assertNotNull(eu02Vpc, "VPC in eu02 should exist");
        assertNotEquals(eu01Vpc.getId(), eu02Vpc.getId(), "Entity UUIDs must be distinct across regions");
        assertNull(eu01Vpc.getDeletedAt(), "eu01 VPC should not be soft-deleted");
        assertNull(eu02Vpc.getDeletedAt(), "eu02 VPC should not be soft-deleted");

        final StackitEntity updatedStale = repository.findById(staleVpc.getId());
        assertNotNull(updatedStale);
        assertNotNull(updatedStale.getDeletedAt(), "Stale VPC should be soft-deleted when both regions succeed");
    }

    private StackitEntity persistStaleResource(final String type, final String resourceId, final String region) {
        final StackitEntity stale = new StackitEntity();
        stale.setId(UUID.randomUUID());
        stale.setResourceId(resourceId);
        stale.setName(resourceId);
        stale.setType(type);
        stale.setStatus(StackitConstants.STATUS_ACTIVE);
        stale.setRegion(region);
        stale.setProjectId(MOCK_PROJECT_ID);
        stale.setCreatedAt(java.time.Instant.now());
        stale.setUpdatedAt(java.time.Instant.now());
        repository.persistOrUpdate(stale);
        return stale;
    }

    @Test
    @Transactional
    public void testCrossRegionSafeSoftDelete() {
        // Pre-insert an old bucket that no longer exists remotely
        final StackitEntity staleBucket = new StackitEntity();
        staleBucket.setId(java.util.UUID.randomUUID());
        staleBucket.setResourceId("stale-old-bucket");
        staleBucket.setName("stale-old-bucket");
        staleBucket.setType(StackitConstants.RESOURCE_TYPE_STORAGE);
        staleBucket.setStatus(StackitConstants.STATUS_ACTIVE);
        staleBucket.setRegion(StackitConstants.REGION_EU01);
        staleBucket.setProjectId(MOCK_PROJECT_ID);
        staleBucket.setCreatedAt(java.time.Instant.now());
        staleBucket.setUpdatedAt(java.time.Instant.now());
        repository.persist(staleBucket);

        // Run scraper which discovers mock-bucket-eu01 and mock-bucket-eu02
        storageScraper.scrape();

        final StackitEntity updatedStale = repository.findById(staleBucket.getId());
        assertNotNull(updatedStale);
        assertNotNull(updatedStale.getDeletedAt(), "Stale bucket should be soft-deleted");

        final List<StackitEntity> activeBuckets = repository.find("type = ?1 and projectId = ?2 and deletedAt is null",
                StackitConstants.RESOURCE_TYPE_STORAGE, MOCK_PROJECT_ID).list();
        assertEquals(2, activeBuckets.size(), "Both eu01 and eu02 active buckets must remain active");
    }

    @Test
    public void testDatabaseScraperMultiRegion() {
        databaseScraper.scrape();

        final List<StackitEntity> dbs = repository.find("type = ?1 and projectId = ?2",
                StackitConstants.RESOURCE_TYPE_DATABASE, MOCK_PROJECT_ID).list();

        assertFalse(dbs.isEmpty(), "Databases should be scraped");
        assertEquals(2, dbs.size(), "Should have scraped databases across 2 regions");

        final StackitEntity eu01Db = dbs.stream()
                .filter(d -> StackitConstants.REGION_EU01.equalsIgnoreCase(d.getRegion()))
                .findFirst()
                .orElse(null);
        final StackitEntity eu02Db = dbs.stream()
                .filter(d -> StackitConstants.REGION_EU02.equalsIgnoreCase(d.getRegion()))
                .findFirst()
                .orElse(null);

        assertNotNull(eu01Db, "Database in eu01 should exist");
        assertNotNull(eu02Db, "Database in eu02 should exist");
        assertNotEquals(eu01Db.getId(), eu02Db.getId(), "Entity UUIDs must be distinct across regions");
        assertNull(eu01Db.getDeletedAt(), "eu01 database should not be soft-deleted");
        assertNull(eu02Db.getDeletedAt(), "eu02 database should not be soft-deleted");
    }
}

