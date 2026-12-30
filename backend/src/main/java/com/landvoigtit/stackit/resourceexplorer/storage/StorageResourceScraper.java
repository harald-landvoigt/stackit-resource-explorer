package com.landvoigtit.stackit.resourceexplorer.storage;

import cloud.stackit.sdk.objectstorage.v2api.api.ObjectStorageApi;
import cloud.stackit.sdk.objectstorage.v2api.model.Bucket;
import cloud.stackit.sdk.objectstorage.v2api.model.ComplianceLockResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.DefaultRetentionResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.ListBucketsResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetBucketAclRequest;
import software.amazon.awssdk.services.s3.model.GetBucketAclResponse;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyResponse;
import software.amazon.awssdk.services.s3.model.GetPublicAccessBlockRequest;
import software.amazon.awssdk.services.s3.model.GetPublicAccessBlockResponse;
import software.amazon.awssdk.services.s3.model.Grant;
import software.amazon.awssdk.services.s3.model.PublicAccessBlockConfiguration;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

@ApplicationScoped
@Slf4j
public class StorageResourceScraper {

    @Inject
    ObjectStorageApi objectStorageApi;

    @Inject
    StackitProjectDiscoveryService projectDiscoveryService;

    @Inject
    StackitResourceRepository repository;

    @Inject
    Validator validator;

    @Inject
    StackitSdkConfig sdkConfig;

    @Inject
    S3JitKeyManager s3JitKeyManager;

    @Inject
    com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry accessIssueRegistry;

    private final AtomicBoolean isScraping = new AtomicBoolean(false);

    @Scheduled(every = "${stackit.storage.schedule:1h}", delayed = "${stackit.storage.delay:2m30s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void scrape() {
        if (!isScraping.compareAndSet(false, true)) {
            log.warn("Storage scrape is already running, skipping overlapping execution.");
            return;
        }
        log.info("Starting Storage resource scrape...");
        try {
            final List<Project> projects = projectDiscoveryService.discoverProjects();
            if (projects == null || projects.isEmpty()) {
                log.warn("Storage resource scrape skipped: No accessible projects found.");
                return;
            }

            for (final Project project : projects) {
                if (project.getProjectId() == null) {
                    continue;
                }
                final String projectIdStr = project.getProjectId().toString();
                final List<String> currentResourceIds = new ArrayList<>();
                final boolean success = scrapeProjectStorage(project, currentResourceIds);

                if (success) {
                    repository.softDeleteMissing(StackitConstants.RESOURCE_TYPE_STORAGE, projectIdStr, currentResourceIds);
                }
            }
            log.info("Storage resource scrape completed successfully.");
        } catch (final Exception e) {
            log.error("Failed to scrape Storage resources", e);
        } finally {
            isScraping.set(false);
        }
    }

    private boolean scrapeProjectStorage(final Project project, final List<String> currentResourceIds) {
        final String projectIdStr = project.getProjectId().toString();
        final String projectName = project.getName();
        final List<String> regions = sdkConfig != null ? sdkConfig.getRegions() : StackitConstants.DEFAULT_REGIONS;
        boolean allRegionsSucceeded = true;
        final Set<String> accessibleRegions = new LinkedHashSet<>();
        final Set<String> disabledRegions = new LinkedHashSet<>();
        final Map<String, String> deniedRegions = new LinkedHashMap<>();

        for (final String region : regions) {
            try {
                accessibleRegions.add(region);
                final ListBucketsResponse bucketsResponse = objectStorageApi.listBuckets(projectIdStr, region);
                if (bucketsResponse == null || bucketsResponse.getBuckets() == null || bucketsResponse.getBuckets().isEmpty()) {
                    continue;
                }

                // Query project-level compliance lock
                Integer projectMaxRetentionDays = null;
                boolean complianceLockActive = false;
                try {
                    final ComplianceLockResponse lockResponse = objectStorageApi.getComplianceLock(projectIdStr, region);
                    if (lockResponse != null && lockResponse.getMaxRetentionDays() != null) {
                        projectMaxRetentionDays = lockResponse.getMaxRetentionDays();
                        complianceLockActive = true;
                    }
                } catch (final Exception e) {
                    final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
                    if (cleanedMsg.contains("404") || cleanedMsg.contains("409") || cleanedMsg.contains("compliance_lock.required")) {
                        log.debug("Compliance lock inactive or not configured for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    } else {
                        log.debug("Compliance lock not accessible for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    }
                }

                // Prepare initial bucket DTOs and query control-plane retention
                final List<StorageResourceDto> dtos = new ArrayList<>();
                for (final Bucket bucket : bucketsResponse.getBuckets()) {
                    final StorageResourceDto dto = StorageResourceMapper.mapToDto(bucket);
                    if (complianceLockActive) {
                        enrichRetention(projectIdStr, region, bucket.getName(), projectMaxRetentionDays, dto);
                    }
                    dtos.add(dto);
                }

                // S3 data plane enrichment using dynamic JIT credentials
                try {
                    s3JitKeyManager.withEphemeralClient(projectIdStr, region, s3Client -> {
                        try (final ExecutorService enrichExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
                            for (final StorageResourceDto dto : dtos) {
                                enrichExecutor.submit(() -> enrichWithS3(s3Client, dto));
                            }
                        }
                        return null;
                    });
                } catch (final Exception e) {
                    log.warn("Ephemeral S3 access not permitted or failed for project {} in region {}: {}. Falling back to control-plane metadata.",
                            projectIdStr, region, StackitConstants.cleanErrorMessage(e));
                    for (final StorageResourceDto dto : dtos) {
                        if (dto.getIsPublic() == null) {
                            StorageSecurityEvaluator.evaluateAndEnrich(dto, null);
                        }
                    }
                }

                // Validate and persist enriched entities
                for (final StorageResourceDto dto : dtos) {
                    if (validator.validate(dto).isEmpty()) {
                        final StackitEntity entity = StorageResourceMapper.mapToEntity(dto);
                        entity.setProjectId(projectIdStr);
                        repository.persistOrUpdate(entity);
                        currentResourceIds.add(entity.getResourceId());
                    } else {
                        log.warn("Invalid Storage DTO: {}", dto.getBucketName());
                    }
                }
            } catch (final Exception e) {
                if (!handleRegionError(projectIdStr, region, e, accessibleRegions, disabledRegions, deniedRegions)) {
                    allRegionsSucceeded = false;
                }
            }
        }

        if (accessIssueRegistry != null) {
            for (final String region : accessibleRegions) {
                accessIssueRegistry.recordSuccess(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_STORAGE, region);
            }
            for (final String region : disabledRegions) {
                accessIssueRegistry.recordServiceNotEnabled(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_STORAGE, region);
            }
            deniedRegions.forEach((region, msg) -> accessIssueRegistry.recordFailure(
                    projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_STORAGE, region, 403, msg));
        }

        return allRegionsSucceeded;
    }

    private boolean handleRegionError(
            final String projectIdStr,
            final String region,
            final Exception e,
            final Set<String> accessibleRegions,
            final Set<String> disabledRegions,
            final Map<String, String> deniedRegions) {
        final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
        accessibleRegions.remove(region);
        if (StackitConstants.isServiceDisabled(e)) {
            log.debug("Storage not enabled for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
            disabledRegions.add(region);
            return true;
        }
        if (StackitConstants.isPermissionIssue(e)) {
            log.warn("Permission denied accessing Storage resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
            deniedRegions.put(region, cleanedMsg);
            return false;
        }
        log.warn("Failed to scrape Storage resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
        return false;
    }

    private void enrichRetention(
            final String projectId,
            final String region,
            final String bucketName,
            final Integer projectMaxRetentionDays,
            final StorageResourceDto dto) {
        try {
            final DefaultRetentionResponse retentionResponse = objectStorageApi.getDefaultRetention(projectId, region, bucketName);
            if (retentionResponse != null) {
                final StorageResourceDto.StorageRetentionDto retentionDto = new StorageResourceDto.StorageRetentionDto();
                if (retentionResponse.getDays() != null) {
                    retentionDto.setRetentionDays(retentionResponse.getDays());
                    retentionDto.setDefaultRetentionSet(true);
                }
                if (retentionResponse.getMode() != null) {
                    retentionDto.setMode(retentionResponse.getMode().getValue());
                }
                if (projectMaxRetentionDays != null) {
                    retentionDto.setProjectMaxRetentionDays(projectMaxRetentionDays);
                }
                dto.setRetention(retentionDto);
            }
        } catch (final Exception e) {
            final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
            if (cleanedMsg.contains("404") || cleanedMsg.contains("409") || cleanedMsg.contains("compliance_lock.required")) {
                log.debug("Default retention not found or not configured for bucket {} in project {}: {}", bucketName, projectId, cleanedMsg);
            } else {
                log.warn("Default retention error for bucket {} in project {}: {}", bucketName, projectId, cleanedMsg);
            }
        }
    }

    private void enrichWithS3(final S3Client s3Client, final StorageResourceDto dto) {
        final String bucketName = dto.getBucketName();

        // 1. Bucket ACL
        try {
            final GetBucketAclResponse aclResponse = s3Client.getBucketAcl(GetBucketAclRequest.builder().bucket(bucketName).build());
            final StorageResourceDto.StorageAclDto aclDto = new StorageResourceDto.StorageAclDto();
            if (aclResponse.owner() != null) {
                aclDto.setOwner(aclResponse.owner().displayName());
                aclDto.setOwnerId(aclResponse.owner().id());
            }
            if (aclResponse.grants() != null) {
                final List<StorageResourceDto.StorageGrantDto> grants = new ArrayList<>();
                for (final Grant grant : aclResponse.grants()) {
                    final StorageResourceDto.StorageGrantDto grantDto = new StorageResourceDto.StorageGrantDto();
                    if (grant.grantee() != null) {
                        grantDto.setGrantee(grant.grantee().uri() != null ? grant.grantee().uri() : grant.grantee().id());
                        grantDto.setGranteeType(grant.grantee().typeAsString());
                    }
                    grantDto.setPermission(grant.permissionAsString());
                    grants.add(grantDto);
                }
                aclDto.setGrants(grants);
            }
            dto.setAcl(aclDto);
        } catch (final Exception e) {
            log.warn("Could not fetch ACL for bucket {}: {}", bucketName, StackitConstants.cleanErrorMessage(e));
        }

        // 2. Bucket Policy
        try {
            final GetBucketPolicyResponse policyResponse = s3Client.getBucketPolicy(GetBucketPolicyRequest.builder().bucket(bucketName).build());
            if (policyResponse != null && policyResponse.policy() != null) {
                dto.setBucketPolicy(policyResponse.policy());
            }
        } catch (final S3Exception e) {
            final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
            if (e.statusCode() == 404 || (e.awsErrorDetails() != null && "NoSuchBucketPolicy".equals(e.awsErrorDetails().errorCode()))) {
                log.debug("No bucket policy found for bucket {}", bucketName);
            } else if (e.statusCode() == 403 || StackitConstants.isPermissionIssue(e)) {
                log.warn("Permission denied fetching policy for bucket {}: {}", bucketName, cleanedMsg);
            } else {
                log.warn("Could not fetch policy for bucket {}: {}", bucketName, cleanedMsg);
            }
        } catch (final Exception e) {
            final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
            if (cleanedMsg.contains("404") || cleanedMsg.contains("NoSuchBucketPolicy")) {
                log.debug("No bucket policy found for bucket {}", bucketName);
            } else if (StackitConstants.isPermissionIssue(e)) {
                log.warn("Permission denied fetching policy for bucket {}: {}", bucketName, cleanedMsg);
            } else {
                log.warn("Could not fetch policy for bucket {}: {}", bucketName, cleanedMsg);
            }
        }

        // 3. Public Access Block
        Boolean publicAccessBlockEnabled = null;
        try {
            final GetPublicAccessBlockResponse pabResponse = s3Client.getPublicAccessBlock(GetPublicAccessBlockRequest.builder().bucket(bucketName).build());
            if (pabResponse != null && pabResponse.publicAccessBlockConfiguration() != null) {
                final PublicAccessBlockConfiguration pab = pabResponse.publicAccessBlockConfiguration();
                publicAccessBlockEnabled = Boolean.TRUE.equals(pab.blockPublicAcls())
                        || Boolean.TRUE.equals(pab.blockPublicPolicy())
                        || Boolean.TRUE.equals(pab.ignorePublicAcls())
                        || Boolean.TRUE.equals(pab.restrictPublicBuckets());
            }
        } catch (final S3Exception e) {
            final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
            final String errorCode = e.awsErrorDetails() != null ? e.awsErrorDetails().errorCode() : "";
            if (e.statusCode() == 501 || "NotImplemented".equalsIgnoreCase(errorCode) || e.statusCode() == 404 || "NoSuchPublicAccessBlockConfiguration".equalsIgnoreCase(errorCode)) {
                log.debug("PublicAccessBlock not supported or not configured for bucket {}: {}", bucketName, cleanedMsg);
            } else if (e.statusCode() == 403 || StackitConstants.isPermissionIssue(e)) {
                log.warn("Permission denied fetching PublicAccessBlock for bucket {}: {}", bucketName, cleanedMsg);
            } else {
                log.warn("Could not fetch PublicAccessBlock for bucket {}: {}", bucketName, cleanedMsg);
            }
        } catch (final Exception e) {
            final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
            if (cleanedMsg.contains("501") || cleanedMsg.toLowerCase().contains("notimplemented") || cleanedMsg.toLowerCase().contains("not implemented") || cleanedMsg.contains("404")) {
                log.debug("PublicAccessBlock not supported or not found for bucket {}: {}", bucketName, cleanedMsg);
            } else if (StackitConstants.isPermissionIssue(e)) {
                log.warn("Permission denied fetching PublicAccessBlock for bucket {}: {}", bucketName, cleanedMsg);
            } else {
                log.warn("PublicAccessBlock not supported or not found for bucket {}: {}", bucketName, cleanedMsg);
            }
        }

        // 4. Security Risk Evaluation
        StorageSecurityEvaluator.evaluateAndEnrich(dto, publicAccessBlockEnabled);
    }
}
