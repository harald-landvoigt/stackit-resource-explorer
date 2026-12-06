package com.landvoigtit.stackit.resourceexplorer.ske;

import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class SkeResourceMapperTest {

    @Test
    public void testMapFullHealthyClusterWithMultipleNodepools() {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("name", "prod-k8s");
        json.put("kubernetes", Map.of(
                "version", "1.30.2",
                "allowPrivilegedContainers", false
        ));
        json.put("status", Map.of(
                "aggregated", "STATE_HEALTHY",
                "hibernated", false,
                "creationTime", "2026-01-15T10:00:00Z",
                "egressAddressRanges", List.of("193.148.160.10/32", "193.148.160.11/32"),
                "podAddressRanges", List.of("10.244.0.0/16")
        ));
        json.put("nodepools", List.of(
                Map.ofEntries(
                        Map.entry("name", "pool-system"),
                        Map.entry("machine", Map.of(
                                "type", "g3i.4",
                                "image", Map.of("name", "flatcar", "version", "3975.2.0")
                        )),
                        Map.entry("minimum", 2),
                        Map.entry("maximum", 4),
                        Map.entry("maxSurge", 1),
                        Map.entry("maxUnavailable", 0),
                        Map.entry("volume", Map.of("type", "storage_premium_perf2", "size", 50)),
                        Map.entry("availabilityZones", List.of("eu01-1", "eu01-2")),
                        Map.entry("cri", Map.of("name", "containerd")),
                        Map.entry("allowSystemComponents", true)
                ),
                Map.ofEntries(
                        Map.entry("name", "pool-workers"),
                        Map.entry("machine", Map.of(
                                "type", "c3i.8",
                                "image", Map.of("name", "ubuntu", "version", "24.04")
                        )),
                        Map.entry("minimum", 1),
                        Map.entry("maximum", 6),
                        Map.entry("volume", Map.of("type", "storage_premium_perf4", "size", 100)),
                        Map.entry("availabilityZones", List.of("eu01-2", "eu01-3")),
                        Map.entry("cri", "containerd"),
                        Map.entry("allowSystemComponents", false)
                )
        ));
        json.put("maintenance", Map.of(
                "autoUpdate", Map.of("kubernetesVersion", true, "machineImageVersion", true),
                "timeWindow", Map.of("start", "01:00:00Z", "end", "03:00:00Z")
        ));
        json.put("hibernation", Map.of(
                "schedules", List.of(Map.of("start", "0 20 * * 1-5", "end", "0 6 * * 1-5", "timezone", "Europe/Berlin"))
        ));
        json.put("extensions", Map.of(
                "acl", Map.of("enabled", true, "allowedCidrs", List.of("198.51.100.0/24")),
                "observability", Map.of("enabled", true, "instanceId", "obs-123"),
                "dns", Map.of("enabled", true, "zones", List.of("k8s.example.com"))
        ));
        json.put("network", Map.of(
                "id", "vpc-uuid-123",
                "controlPlane", Map.of("accessScope", "PUBLIC")
        ));
        json.put("labels", Map.of("env", "production", "team", "platform"));

        final SkeClusterResourceDto dto = SkeResourceMapper.mapToDto(json);
        assertNotNull(dto);
        assertEquals("prod-k8s", dto.getName());
        assertEquals("HEALTHY", dto.getStatus());
        assertEquals("STATE_HEALTHY", dto.getRawAggregatedStatus());
        assertFalse(dto.getHibernated());
        assertEquals("1.30.2", dto.getKubernetesVersion());
        assertEquals(2, dto.getNodepoolCount());
        assertEquals(3, dto.getMinNodesTotal());
        assertEquals(10, dto.getMaxNodesTotal());
        assertEquals(List.of("eu01-1", "eu01-2", "eu01-3"), dto.getAvailabilityZones());
        assertEquals("g3i.4", dto.getNodepools().get(0).getMachineType());
        assertEquals("flatcar", dto.getNodepools().get(0).getOsName());
        assertEquals("3975.2.0", dto.getNodepools().get(0).getOsVersion());
        assertEquals("storage_premium_perf2", dto.getNodepools().get(0).getVolumeType());
        assertEquals(50, dto.getNodepools().get(0).getVolumeSize());
        assertEquals("containerd", dto.getNodepools().get(0).getCri());
        assertTrue(dto.getAutoUpdateKubernetes());
        assertTrue(dto.getAutoUpdateMachineImage());
        assertEquals("01:00:00Z", dto.getMaintenanceStart());
        assertEquals("03:00:00Z", dto.getMaintenanceEnd());
        assertEquals(1, dto.getHibernationSchedules().size());
        assertTrue(dto.getAclEnabled());
        assertEquals(List.of("198.51.100.0/24"), dto.getAllowedCidrs());
        assertTrue(dto.getObservabilityEnabled());
        assertEquals("obs-123", dto.getObservabilityInstanceId());
        assertTrue(dto.getDnsEnabled());
        assertEquals(List.of("k8s.example.com"), dto.getDnsZones());
        assertEquals("vpc-uuid-123", dto.getNetworkId());
        assertEquals("PUBLIC", dto.getControlPlaneAccessScope());
        assertEquals(List.of("193.148.160.10/32", "193.148.160.11/32"), dto.getEgressAddressRanges());
        assertEquals(List.of("10.244.0.0/16"), dto.getPodAddressRanges());
        assertTrue(dto.getSecurityFindings().isEmpty());

        dto.setMatchedVpcName("prod-vpc");
        final StackitEntity entity = SkeResourceMapper.mapToEntity(dto, "proj-1", "eu01-2");
        assertNotNull(entity);
        assertEquals("eu01/prod-k8s", entity.getResourceId());
        assertEquals("prod-k8s", entity.getName());
        assertEquals(StackitConstants.RESOURCE_TYPE_SKE, entity.getType());
        assertEquals("HEALTHY", entity.getStatus());
        assertEquals("eu01", entity.getRegion());
        assertEquals("proj-1", entity.getProjectId());

        assertEquals("kubernetes", entity.getTags().get("platform"));
        assertEquals("1.30.2", entity.getTags().get("k8s-version"));
        assertEquals("2", entity.getTags().get("nodepools"));
        assertEquals("3-10", entity.getTags().get("nodes-range"));
        assertEquals("false", entity.getTags().get("hibernated"));
        assertEquals("true", entity.getTags().get("acl-enabled"));
        assertEquals("PUBLIC", entity.getTags().get("access-scope"));
        assertEquals("enabled", entity.getTags().get("observability"));
        assertEquals("production", entity.getTags().get("env"));
        assertEquals("prod-vpc", entity.getData().get("matchedVpcName"));
        assertEquals("HEALTHY", entity.getData().get("status"));
    }

    @Test
    public void testHibernatedAndUnhealthyStates() {
        final Map<String, Object> hibernatedJson = Map.of(
                "name", "staging-k8s",
                "status", Map.of("aggregated", "STATE_HIBERNATED")
        );
        final SkeClusterResourceDto hibernatedDto = SkeResourceMapper.mapToDto(hibernatedJson);
        assertEquals("HIBERNATED", hibernatedDto.getStatus());
        assertTrue(hibernatedDto.getHibernated());

        final Map<String, Object> unhealthyJson = Map.of(
                "name", "broken-k8s",
                "status", Map.of(
                        "aggregated", "STATE_UNHEALTHY",
                        "error", Map.of("code", "ERR_NODE", "message", "Node not ready")
                )
        );
        final SkeClusterResourceDto unhealthyDto = SkeResourceMapper.mapToDto(unhealthyJson);
        assertEquals("UNHEALTHY", unhealthyDto.getStatus());
        assertFalse(unhealthyDto.getHibernated());
        assertEquals("ERR_NODE: Node not ready", unhealthyDto.getStatusError());
    }

    @Test
    public void testSecurityFindingsEvaluation() {
        final Map<String, Object> riskyJson = Map.of(
                "name", "risky-cluster",
                "kubernetes", Map.of("version", "1.28.5", "allowPrivilegedContainers", true),
                "maintenance", Map.of("autoUpdate", Map.of("kubernetesVersion", false, "machineImageVersion", false)),
                "extensions", Map.of("acl", Map.of("enabled", false)),
                "network", Map.of("controlPlane", Map.of("accessScope", "PUBLIC"))
        );

        final SkeClusterResourceDto riskyDto = SkeResourceMapper.mapToDto(riskyJson);
        assertTrue(riskyDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_PUBLIC_API_NO_ACL));
        assertTrue(riskyDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_PRIVILEGED_CONTAINERS_ENABLED));
        assertTrue(riskyDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_K8S_AUTO_UPDATE_DISABLED));
        assertTrue(riskyDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_OS_AUTO_UPDATE_DISABLED));
        assertFalse(riskyDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_ACL_ALLOW_ALL_CIDR));

        final Map<String, Object> allowAllAclJson = Map.of(
                "name", "open-acl-cluster",
                "extensions", Map.of("acl", Map.of("enabled", true, "allowedCidrs", List.of("0.0.0.0/0"))),
                "network", Map.of("controlPlane", Map.of("accessScope", "PUBLIC"))
        );
        final SkeClusterResourceDto openAclDto = SkeResourceMapper.mapToDto(allowAllAclJson);
        assertTrue(openAclDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_ACL_ALLOW_ALL_CIDR));
        assertFalse(openAclDto.getSecurityFindings().contains(SkeResourceMapper.FINDING_PUBLIC_API_NO_ACL));

        final Map<String, Object> privateSnaJson = Map.of(
                "name", "private-sna-cluster",
                "kubernetes", Map.of("version", "1.30.2", "allowPrivilegedContainers", false),
                "maintenance", Map.of("autoUpdate", Map.of("kubernetesVersion", true, "machineImageVersion", true)),
                "extensions", Map.of("acl", Map.of("enabled", false)),
                "network", Map.of("controlPlane", Map.of("accessScope", "SNA"))
        );
        final SkeClusterResourceDto privateDto = SkeResourceMapper.mapToDto(privateSnaJson);
        assertTrue(privateDto.getSecurityFindings().isEmpty());
    }

    @Test
    public void testMultiRegionSameNameDeterministicIds() {
        final Map<String, Object> json = Map.of("name", "shared-name", "status", Map.of("aggregated", "STATE_HEALTHY"));

        final StackitEntity eu01 = SkeResourceMapper.mapToEntity(json, "proj-1", "eu01");
        final StackitEntity eu02 = SkeResourceMapper.mapToEntity(json, "proj-1", "eu02");
        final StackitEntity eu01Repeat = SkeResourceMapper.mapToEntity(json, "proj-1", "eu01");

        assertNotNull(eu01);
        assertNotNull(eu02);
        assertEquals("eu01/shared-name", eu01.getResourceId());
        assertEquals("eu02/shared-name", eu02.getResourceId());
        assertNotEquals(eu01.getId(), eu02.getId());
        assertEquals(eu01.getId(), eu01Repeat.getId());
    }

    @Test
    public void testNullAndPartialPayloads() {
        assertNull(SkeResourceMapper.mapToDto(null));
        assertNull(SkeResourceMapper.mapToEntity((Map<String, Object>) null, "proj-1", "eu01"));
        assertNull(SkeResourceMapper.mapToEntity(Map.of(), "proj-1", "eu01"));

        final StackitEntity minimal = SkeResourceMapper.mapToEntity(Map.of("name", "minimal"), null, null);
        assertNotNull(minimal);
        assertEquals("eu01/minimal", minimal.getResourceId());
        assertEquals("UNKNOWN", minimal.getStatus());
        assertEquals(StackitConstants.UNKNOWN_PROJECT_ID, minimal.getProjectId());
        assertEquals("eu01", minimal.getRegion());
    }
}
