package com.landvoigtit.stackit.resourceexplorer.access;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AccessIssueRegistryTest {

    private AccessIssueRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new AccessIssueRegistry();
    }

    @Test
    void testRecordSuccessAndFailure() {
        registry.recordSuccess("p-1", "Project Alpha", "compute", "eu01");
        registry.recordFailure("p-1", "Project Alpha", "storage", "eu01", 403, "Forbidden bucket access");

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertNotNull(summary);
        assertEquals(1, summary.getTotalIssues());
        assertEquals(1, summary.getAffectedProjectsCount());
        assertEquals(1, summary.getTotalProjectsChecked());

        assertEquals(1, summary.getMatrix().size());
        final ProjectAccessMatrixRowDto row = summary.getMatrix().getFirst();
        assertEquals("p-1", row.getProjectId());
        assertEquals("Project Alpha", row.getProjectName());
        assertTrue(row.isHasAccessIssues());
        assertEquals(AccessStatus.ACCESSIBLE, row.getStatuses().get("compute"));
        assertEquals(AccessStatus.ACCESS_DENIED, row.getStatuses().get("storage"));
        assertEquals(AccessStatus.NOT_CHECKED, row.getStatuses().get("iam"));

        assertEquals(1, summary.getIssues().size());
        final AccessIssueRecordDto issue = summary.getIssues().getFirst();
        assertEquals("p-1", issue.getProjectId());
        assertEquals("storage", issue.getResourceType());
        assertEquals(403, issue.getStatusCode());
        assertEquals("Forbidden bucket access", issue.getErrorMessage());
    }

    @Test
    void testRecordServiceNotEnabledIsNotAnAccessIssue() {
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu02");

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertNotNull(summary);
        assertEquals(1, summary.getTotalProjectsChecked());
        assertEquals(0, summary.getTotalIssues(), "Service not enabled must not count as an access issue");
        assertEquals(0, summary.getAffectedProjectsCount());
        assertTrue(summary.getIssues().isEmpty());

        final ProjectAccessMatrixRowDto row = summary.getMatrix().getFirst();
        assertFalse(row.isHasAccessIssues());
        assertEquals(AccessStatus.SERVICE_NOT_ENABLED, row.getStatuses().get("ske"));
        assertEquals(AccessStatus.NOT_CHECKED, row.getStatuses().get("compute"));
    }

    @Test
    void testServiceNotEnabledTransitions() {
        // disabled -> recovered to accessible clears the distinct status
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "dns-zone", null);
        registry.recordSuccess("p-1", "Project Alpha", "dns-zone", null);
        assertEquals(AccessStatus.ACCESSIBLE, registry.getSummary().getMatrix().getFirst().getStatuses().get("dns-zone"));

        // disabled -> permission denied becomes a real access issue
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "compute", "eu01");
        registry.recordFailure("p-1", "Project Alpha", "compute", "eu01", 403, "Forbidden");
        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertEquals(AccessStatus.ACCESS_DENIED, summary.getMatrix().getFirst().getStatuses().get("compute"));
        assertTrue(summary.getMatrix().getFirst().isHasAccessIssues());
        assertEquals(1, summary.getTotalIssues());

        // permission denied -> service not enabled clears the active issue
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "compute", "eu01");
        final AccessIssuesSummaryDto cleared = registry.getSummary();
        assertEquals(AccessStatus.SERVICE_NOT_ENABLED, cleared.getMatrix().getFirst().getStatuses().get("compute"));
        assertEquals(0, cleared.getTotalIssues());
        assertFalse(cleared.getMatrix().getFirst().isHasAccessIssues());
    }

    @Test
    void testRecoveryOverwritesFailure() {
        registry.recordFailure("p-1", "Project Alpha", "network", "eu01", 401, "Unauthorized");
        assertEquals(1, registry.getSummary().getTotalIssues());

        // Now subsequent successful scrape recovers access
        registry.recordSuccess("p-1", "Project Alpha", "network", "eu01");
        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertEquals(0, summary.getTotalIssues());
        assertEquals(0, summary.getAffectedProjectsCount());
        assertFalse(summary.getMatrix().getFirst().isHasAccessIssues());
        assertEquals(AccessStatus.ACCESSIBLE, summary.getMatrix().getFirst().getStatuses().get("network"));
        assertTrue(summary.getIssues().isEmpty());
    }

    @Test
    void testMultipleProjectsAndResourceTypes() {
        registry.recordSuccess("p-1", "Project 1", "compute", "eu01");
        registry.recordSuccess("p-1", "Project 1", "storage", "eu01");
        registry.recordFailure("p-2", "Project 2", "iam", "global", 403, "Service accounts forbidden");
        registry.recordSuccess("p-3", "Project 3", "billing", "global");

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertEquals(3, summary.getTotalProjectsChecked());
        assertEquals(1, summary.getAffectedProjectsCount());
        assertEquals(1, summary.getTotalIssues());
    }

    @Test
    void testConcurrentWrites() throws InterruptedException {
        final int threads = 10;
        final int iterations = 100;
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        final CountDownLatch latch = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            final int threadId = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < iterations; j++) {
                        final String projectId = "p-" + (threadId % 3);
                        if (j % 2 == 0) {
                            registry.recordSuccess(projectId, "Project " + projectId, "compute", "eu01");
                        } else {
                            registry.recordFailure(projectId, "Project " + projectId, "storage", "eu01", 403, "Access denied");
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertNotNull(summary);
        assertTrue(summary.getTotalProjectsChecked() <= 3);
    }

    @Test
    void testRegionLevelStatusesAreAggregatedPerProjectCell() {
        // SKE enabled in eu01 but disabled only in eu02 -> cell stays ACCESSIBLE, per-region detail kept
        registry.recordSuccess("p-1", "Project Alpha", "ske", "eu01");
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu02");

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertEquals(0, summary.getTotalIssues());
        final ProjectAccessMatrixRowDto row = summary.getMatrix().getFirst();
        assertFalse(row.isHasAccessIssues());
        assertEquals(AccessStatus.ACCESSIBLE, row.getStatuses().get("ske"));
        assertEquals(AccessStatus.ACCESSIBLE, row.getRegionStatuses().get("ske").get("eu01"));
        assertEquals(AccessStatus.SERVICE_NOT_ENABLED, row.getRegionStatuses().get("ske").get("eu02"));
    }

    @Test
    void testServiceNotEnabledOnlyWhenDisabledInAllRecordedRegions() {
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu01");
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu02");

        final ProjectAccessMatrixRowDto row = registry.getSummary().getMatrix().getFirst();
        assertEquals(AccessStatus.SERVICE_NOT_ENABLED, row.getStatuses().get("ske"));
        assertEquals(2, row.getRegionStatuses().get("ske").size());
    }

    @Test
    void testAccessDeniedInAnyRegionWinsCellAggregation() {
        registry.recordSuccess("p-1", "Project Alpha", "ske", "eu01");
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu02");
        registry.recordFailure("p-1", "Project Alpha", "ske", "eu03", 403, "Forbidden");

        final AccessIssuesSummaryDto summary = registry.getSummary();
        final ProjectAccessMatrixRowDto row = summary.getMatrix().getFirst();
        assertEquals(AccessStatus.ACCESS_DENIED, row.getStatuses().get("ske"));
        assertTrue(row.isHasAccessIssues());
        assertEquals(1, summary.getTotalIssues());
        assertEquals("eu03", summary.getIssues().getFirst().getRegion());
    }

    @Test
    void testRegionStatusRecoveredByLaterSuccessfulScrape() {
        registry.recordServiceNotEnabled("p-1", "Project Alpha", "ske", "eu02");
        registry.recordSuccess("p-1", "Project Alpha", "ske", "eu02");

        final ProjectAccessMatrixRowDto row = registry.getSummary().getMatrix().getFirst();
        assertEquals(AccessStatus.ACCESSIBLE, row.getStatuses().get("ske"));
        assertEquals(AccessStatus.ACCESSIBLE, row.getRegionStatuses().get("ske").get("eu02"));
    }

    @Test
    void testRecordFailureSanitizesAndTruncatesErrorMessage() {
        final String verboseLongError = "Bearer eyJhbGciOi_token_12345 " + "X".repeat(700);
        registry.recordFailure("p-leak", "Project Leak", "compute", "eu01", 500, verboseLongError);

        final AccessIssuesSummaryDto summary = registry.getSummary();
        assertEquals(1, summary.getIssues().size());
        final AccessIssueRecordDto issue = summary.getIssues().getFirst();

        assertTrue(issue.getErrorMessage().startsWith("Bearer [REDACTED]"));
        assertFalse(issue.getErrorMessage().contains("eyJhbGciOi"));
        assertEquals(500, issue.getErrorMessage().length());
        assertTrue(issue.getErrorMessage().endsWith("..."));
    }
}
