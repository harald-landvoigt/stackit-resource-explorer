package com.landvoigtit.stackit.resourceexplorer.ske;

import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Mapper utility converting raw STACKIT SKE v2 cluster payloads to {@link SkeClusterResourceDto}
 * and {@link StackitEntity} models, including security posture evaluation and FTS tag extraction.
 */
public final class SkeResourceMapper {

    public static final String FINDING_PUBLIC_API_NO_ACL = "PUBLIC_API_NO_ACL";
    public static final String FINDING_ACL_ALLOW_ALL_CIDR = "ACL_ALLOW_ALL_CIDR";
    public static final String FINDING_PRIVILEGED_CONTAINERS_ENABLED = "PRIVILEGED_CONTAINERS_ENABLED";
    public static final String FINDING_K8S_AUTO_UPDATE_DISABLED = "K8S_AUTO_UPDATE_DISABLED";
    public static final String FINDING_OS_AUTO_UPDATE_DISABLED = "OS_AUTO_UPDATE_DISABLED";

    private SkeResourceMapper() {
        // Utility class
    }

    public static SkeClusterResourceDto mapToDto(final Map<String, Object> json) {
        if (json == null) {
            return null;
        }
        final SkeClusterResourceDto dto = new SkeClusterResourceDto();
        final String name = asString(json.get("name"));
        final String rawId = asString(json.get("id") != null ? json.get("id") : json.get("clusterId"));
        dto.setName(name != null ? name : rawId);
        dto.setClusterId(rawId != null ? rawId : dto.getName());

        extractKubernetesSection(json, dto);
        extractStatusSection(json, dto);
        extractNodepoolsSection(json, dto);
        extractMaintenanceSection(json, dto);
        extractHibernationSection(json, dto);
        extractExtensionsSection(json, dto);
        extractNetworkSection(json, dto);
        dto.setLabels(extractStringMap(json.get("labels")));
        dto.setSecurityFindings(evaluateSecurityFindings(dto));

        return dto;
    }

    public static StackitEntity mapToEntity(final Map<String, Object> json,
                                            final String projectId,
                                            final String region) {
        if (json == null) {
            return null;
        }
        return mapToEntity(mapToDto(json), projectId, region);
    }

    public static StackitEntity mapToEntity(final SkeClusterResourceDto dto,
                                            final String projectId,
                                            final String region) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank()) {
            return null;
        }

        final String projId = (projectId != null && !projectId.isBlank())
                ? projectId
                : StackitConstants.UNKNOWN_PROJECT_ID;
        final String rawRegion = (region != null && !region.isBlank())
                ? region
                : StackitConstants.DEFAULT_REGION;
        final String effectiveRegion = StackitConstants.normalizeRegion(rawRegion);
        final String clusterName = dto.getName().trim();
        final String resourceId = effectiveRegion + "/" + clusterName;

        final StackitEntity entity = new StackitEntity();
        entity.setId(generateDeterministicId(projId, effectiveRegion, clusterName));
        entity.setResourceId(resourceId);
        entity.setName(clusterName);
        entity.setType(StackitConstants.RESOURCE_TYPE_SKE);
        entity.setStatus(dto.getStatus() != null && !dto.getStatus().isBlank() ? dto.getStatus() : "UNKNOWN");
        entity.setRegion(effectiveRegion);
        entity.setProjectId(projId);
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        entity.setTags(buildTags(dto));
        entity.setData(buildData(dto, resourceId));
        return entity;
    }

    private static UUID generateDeterministicId(final String projectId,
                                                final String region,
                                                final String clusterName) {
        final String combined = projectId + "/" + region + "/" + clusterName;
        return UUID.nameUUIDFromBytes(combined.getBytes(StandardCharsets.UTF_8));
    }

    private static void extractKubernetesSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> k8s = asMap(json.get("kubernetes"));
        dto.setKubernetesVersion(asString(k8s.get("version")));
        dto.setAllowPrivilegedContainers(asBoolean(k8s.get("allowPrivilegedContainers")));
    }

    private static void extractStatusSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> statusMap = asMap(json.get("status"));
        final String rawAggregated = asString(statusMap.get("aggregated"));
        dto.setRawAggregatedStatus(rawAggregated);
        final String normalized = normalizeAggregatedStatus(rawAggregated);
        dto.setStatus(normalized);

        final Boolean hibernated = asBoolean(statusMap.get("hibernated"));
        dto.setHibernated(hibernated != null ? hibernated : "HIBERNATED".equalsIgnoreCase(normalized));
        dto.setCreationTime(asString(statusMap.get("creationTime")));
        dto.setEgressAddressRanges(extractStringList(statusMap.get("egressAddressRanges")));
        dto.setPodAddressRanges(extractStringList(statusMap.get("podAddressRanges")));
        dto.setStatusError(extractStatusError(statusMap.get("error")));
    }

    private static String normalizeAggregatedStatus(final String rawAggregated) {
        if (rawAggregated == null || rawAggregated.isBlank()) {
            return "UNKNOWN";
        }
        final String trimmed = rawAggregated.trim().toUpperCase();
        return trimmed.startsWith("STATE_") ? trimmed.substring("STATE_".length()) : trimmed;
    }

    private static String extractStatusError(final Object errorObj) {
        if (errorObj == null) {
            return null;
        }
        if (errorObj instanceof Map<?, ?> errMap) {
            final String code = asString(errMap.get("code"));
            final String msg = asString(errMap.get("message"));
            if (code != null && msg != null) {
                return code + ": " + msg;
            }
            return msg != null ? msg : code;
        }
        return asString(errorObj);
    }

    private static void extractNodepoolsSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Object rawPools = json.get("nodepools") != null ? json.get("nodepools") : json.get("nodePools");
        if (!(rawPools instanceof List<?> list)) {
            dto.setNodepools(Collections.emptyList());
            dto.setNodepoolCount(0);
            dto.setMinNodesTotal(0);
            dto.setMaxNodesTotal(0);
            dto.setAvailabilityZones(Collections.emptyList());
            return;
        }

        final List<SkeNodepoolDto> pools = new ArrayList<>();
        final Set<String> distinctAzs = new LinkedHashSet<>();
        int minTotal = 0;
        int maxTotal = 0;

        for (final Object item : list) {
            final Map<String, Object> poolMap = asMap(item);
            if (poolMap.isEmpty()) {
                continue;
            }
            final SkeNodepoolDto pool = mapNodepool(poolMap);
            pools.add(pool);
            if (pool.getMinimum() != null) {
                minTotal += pool.getMinimum();
            }
            if (pool.getMaximum() != null) {
                maxTotal += pool.getMaximum();
            }
            if (pool.getAvailabilityZones() != null) {
                distinctAzs.addAll(pool.getAvailabilityZones());
            }
        }

        dto.setNodepools(pools);
        dto.setNodepoolCount(pools.size());
        dto.setMinNodesTotal(minTotal);
        dto.setMaxNodesTotal(maxTotal);
        dto.setAvailabilityZones(new ArrayList<>(distinctAzs));
    }

    private static SkeNodepoolDto mapNodepool(final Map<String, Object> poolMap) {
        final SkeNodepoolDto pool = new SkeNodepoolDto();
        pool.setName(asString(poolMap.get("name")));

        final Map<String, Object> machine = asMap(poolMap.get("machine"));
        pool.setMachineType(asString(machine.get("type") != null ? machine.get("type") : poolMap.get("machineType")));
        final Map<String, Object> image = asMap(machine.get("image"));
        pool.setOsName(asString(image.get("name") != null ? image.get("name") : poolMap.get("osName")));
        pool.setOsVersion(asString(image.get("version") != null ? image.get("version") : poolMap.get("osVersion")));

        pool.setMinimum(asInteger(poolMap.get("minimum")));
        pool.setMaximum(asInteger(poolMap.get("maximum")));
        pool.setMaxSurge(asInteger(poolMap.get("maxSurge")));
        pool.setMaxUnavailable(asInteger(poolMap.get("maxUnavailable")));

        final Map<String, Object> volume = asMap(poolMap.get("volume"));
        pool.setVolumeType(asString(volume.get("type")));
        pool.setVolumeSize(asInteger(volume.get("size")));

        pool.setAvailabilityZones(extractAvailabilityZones(poolMap.get("availabilityZones")));
        pool.setCri(extractCri(poolMap.get("cri")));
        pool.setAllowSystemComponents(asBoolean(poolMap.get("allowSystemComponents")));
        pool.setLabels(extractStringMap(poolMap.get("labels")));
        pool.setTaints(extractMapList(poolMap.get("taints")));
        return pool;
    }

    private static List<String> extractAvailabilityZones(final Object azObj) {
        if (!(azObj instanceof List<?> list)) {
            return Collections.emptyList();
        }
        final List<String> result = new ArrayList<>();
        for (final Object item : list) {
            if (item instanceof Map<?, ?> azMap) {
                final String name = asString(azMap.get("name"));
                if (name != null) {
                    result.add(name);
                }
            } else {
                final String val = asString(item);
                if (val != null) {
                    result.add(val);
                }
            }
        }
        return result;
    }

    private static String extractCri(final Object criObj) {
        if (criObj instanceof Map<?, ?> criMap) {
            return asString(criMap.get("name"));
        }
        return asString(criObj);
    }

    private static void extractMaintenanceSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> maintenance = asMap(json.get("maintenance"));
        final Map<String, Object> autoUpdate = asMap(maintenance.get("autoUpdate"));
        dto.setAutoUpdateKubernetes(asBoolean(autoUpdate.get("kubernetesVersion")));
        dto.setAutoUpdateMachineImage(asBoolean(autoUpdate.get("machineImageVersion")));

        final Map<String, Object> timeWindow = asMap(maintenance.get("timeWindow"));
        dto.setMaintenanceStart(asString(timeWindow.get("start")));
        dto.setMaintenanceEnd(asString(timeWindow.get("end")));
    }

    private static void extractHibernationSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> hibernation = asMap(json.get("hibernation"));
        dto.setHibernationSchedules(extractMapList(hibernation.get("schedules")));
    }

    private static void extractExtensionsSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> extensions = asMap(json.get("extensions"));

        final Map<String, Object> acl = asMap(extensions.get("acl"));
        dto.setAclEnabled(asBoolean(acl.get("enabled")));
        dto.setAllowedCidrs(extractStringList(acl.get("allowedCidrs")));

        final Map<String, Object> obs = asMap(extensions.get("observability"));
        final Map<String, Object> argus = asMap(extensions.get("argus"));
        final Map<String, Object> effectiveObs = !obs.isEmpty() ? obs : argus;
        dto.setObservabilityEnabled(asBoolean(effectiveObs.get("enabled")));
        dto.setObservabilityInstanceId(asString(
                effectiveObs.get("instanceId") != null
                        ? effectiveObs.get("instanceId")
                        : effectiveObs.get("argusInstanceId")));

        final Map<String, Object> dns = asMap(extensions.get("dns"));
        dto.setDnsEnabled(asBoolean(dns.get("enabled")));
        dto.setDnsZones(extractStringList(dns.get("zones")));
    }

    private static void extractNetworkSection(final Map<String, Object> json, final SkeClusterResourceDto dto) {
        final Map<String, Object> network = asMap(json.get("network"));
        dto.setNetworkId(asString(network.get("id")));
        final Map<String, Object> controlPlane = asMap(network.get("controlPlane"));
        dto.setControlPlaneAccessScope(asString(controlPlane.get("accessScope")));
    }

    static List<String> evaluateSecurityFindings(final SkeClusterResourceDto dto) {
        final List<String> findings = new ArrayList<>();
        final boolean isPrivateControlPlane = "SNA".equalsIgnoreCase(dto.getControlPlaneAccessScope());
        final boolean aclActiveWithCidrs = Boolean.TRUE.equals(dto.getAclEnabled())
                && dto.getAllowedCidrs() != null
                && !dto.getAllowedCidrs().isEmpty();

        if (!isPrivateControlPlane && !aclActiveWithCidrs) {
            findings.add(FINDING_PUBLIC_API_NO_ACL);
        }
        if (Boolean.TRUE.equals(dto.getAclEnabled()) && hasAllowAllCidr(dto.getAllowedCidrs())) {
            findings.add(FINDING_ACL_ALLOW_ALL_CIDR);
        }
        if (Boolean.TRUE.equals(dto.getAllowPrivilegedContainers())) {
            findings.add(FINDING_PRIVILEGED_CONTAINERS_ENABLED);
        }
        if (Boolean.FALSE.equals(dto.getAutoUpdateKubernetes())) {
            findings.add(FINDING_K8S_AUTO_UPDATE_DISABLED);
        }
        if (Boolean.FALSE.equals(dto.getAutoUpdateMachineImage())) {
            findings.add(FINDING_OS_AUTO_UPDATE_DISABLED);
        }
        return findings;
    }

    private static boolean hasAllowAllCidr(final List<String> cidrs) {
        if (cidrs == null) {
            return false;
        }
        for (final String cidr : cidrs) {
            if ("0.0.0.0/0".equals(cidr) || "::/0".equals(cidr)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, String> buildTags(final SkeClusterResourceDto dto) {
        final Map<String, String> tags = new HashMap<>();
        if (dto.getLabels() != null) {
            tags.putAll(dto.getLabels());
        }
        tags.put("platform", "kubernetes");
        putTagIfPresent(tags, "k8s-version", dto.getKubernetesVersion());
        putTagIfPresent(tags, "nodepools", dto.getNodepoolCount());
        if (dto.getNodepoolCount() != null && dto.getNodepoolCount() > 0) {
            final int minNodes = Objects.requireNonNullElse(dto.getMinNodesTotal(), 0);
            final int maxNodes = Objects.requireNonNullElse(dto.getMaxNodesTotal(), 0);
            tags.put("nodes-range", minNodes + "-" + maxNodes);
        }
        tags.put("hibernated", String.valueOf(Boolean.TRUE.equals(dto.getHibernated())));
        tags.put("acl-enabled", String.valueOf(Boolean.TRUE.equals(dto.getAclEnabled())));
        putTagIfPresent(tags, "access-scope", dto.getControlPlaneAccessScope());
        putTagIfPresent(tags, "auto-update-k8s", dto.getAutoUpdateKubernetes());
        putTagIfPresent(tags, "auto-update-os", dto.getAutoUpdateMachineImage());
        if (Boolean.TRUE.equals(dto.getObservabilityEnabled())) {
            tags.put("observability", "enabled");
        }
        return tags;
    }

    private static void putTagIfPresent(final Map<String, String> tags, final String key, final Object value) {
        if (value != null) {
            tags.put(key, String.valueOf(value));
        }
    }

    private static Map<String, Object> buildData(final SkeClusterResourceDto dto, final String resourceId) {
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("clusterId", dto.getClusterId() != null ? dto.getClusterId() : resourceId);
        data.put("name", dto.getName());
        putIfNotNull(data, "kubernetesVersion", dto.getKubernetesVersion());
        putIfNotNull(data, "allowPrivilegedContainers", dto.getAllowPrivilegedContainers());
        data.put("status", dto.getStatus() != null ? dto.getStatus() : "UNKNOWN");
        putIfNotNull(data, "rawAggregatedStatus", dto.getRawAggregatedStatus());
        data.put("hibernated", Boolean.TRUE.equals(dto.getHibernated()));
        putIfNotNull(data, "creationTime", dto.getCreationTime());
        putIfNotNull(data, "statusError", dto.getStatusError());

        putNodepoolData(data, dto);
        putMaintenanceAndHibernationData(data, dto);
        putNetworkAndExtensionData(data, dto);

        if (dto.getLabels() != null && !dto.getLabels().isEmpty()) {
            data.put("labels", dto.getLabels());
        }
        if (dto.getSecurityFindings() != null && !dto.getSecurityFindings().isEmpty()) {
            data.put("securityFindings", dto.getSecurityFindings());
        }
        return data;
    }

    private static void putNodepoolData(final Map<String, Object> data, final SkeClusterResourceDto dto) {
        putIfNotNull(data, "nodepoolCount", dto.getNodepoolCount());
        putIfNotNull(data, "minNodesTotal", dto.getMinNodesTotal());
        putIfNotNull(data, "maxNodesTotal", dto.getMaxNodesTotal());
        if (dto.getAvailabilityZones() != null && !dto.getAvailabilityZones().isEmpty()) {
            data.put("availabilityZones", dto.getAvailabilityZones());
        }
        if (dto.getNodepools() != null && !dto.getNodepools().isEmpty()) {
            final List<Map<String, Object>> serializedPools = new ArrayList<>(dto.getNodepools().size());
            for (final SkeNodepoolDto pool : dto.getNodepools()) {
                serializedPools.add(serializeNodepool(pool));
            }
            data.put("nodepools", serializedPools);
        }
    }

    private static Map<String, Object> serializeNodepool(final SkeNodepoolDto pool) {
        final Map<String, Object> map = new LinkedHashMap<>();
        putIfNotNull(map, "name", pool.getName());
        putIfNotNull(map, "machineType", pool.getMachineType());
        putIfNotNull(map, "osName", pool.getOsName());
        putIfNotNull(map, "osVersion", pool.getOsVersion());
        putIfNotNull(map, "minimum", pool.getMinimum());
        putIfNotNull(map, "maximum", pool.getMaximum());
        putIfNotNull(map, "maxSurge", pool.getMaxSurge());
        putIfNotNull(map, "maxUnavailable", pool.getMaxUnavailable());
        putIfNotNull(map, "volumeType", pool.getVolumeType());
        putIfNotNull(map, "volumeSize", pool.getVolumeSize());
        if (pool.getAvailabilityZones() != null && !pool.getAvailabilityZones().isEmpty()) {
            map.put("availabilityZones", pool.getAvailabilityZones());
        }
        putIfNotNull(map, "cri", pool.getCri());
        putIfNotNull(map, "allowSystemComponents", pool.getAllowSystemComponents());
        if (pool.getLabels() != null && !pool.getLabels().isEmpty()) {
            map.put("labels", pool.getLabels());
        }
        if (pool.getTaints() != null && !pool.getTaints().isEmpty()) {
            map.put("taints", pool.getTaints());
        }
        return map;
    }

    private static void putMaintenanceAndHibernationData(final Map<String, Object> data, final SkeClusterResourceDto dto) {
        putIfNotNull(data, "autoUpdateKubernetes", dto.getAutoUpdateKubernetes());
        putIfNotNull(data, "autoUpdateMachineImage", dto.getAutoUpdateMachineImage());
        putIfNotNull(data, "maintenanceStart", dto.getMaintenanceStart());
        putIfNotNull(data, "maintenanceEnd", dto.getMaintenanceEnd());
        if (dto.getHibernationSchedules() != null && !dto.getHibernationSchedules().isEmpty()) {
            data.put("hibernationSchedules", dto.getHibernationSchedules());
        }
    }

    private static void putNetworkAndExtensionData(final Map<String, Object> data, final SkeClusterResourceDto dto) {
        putIfNotNull(data, "aclEnabled", dto.getAclEnabled());
        if (dto.getAllowedCidrs() != null && !dto.getAllowedCidrs().isEmpty()) {
            data.put("allowedCidrs", dto.getAllowedCidrs());
        }
        putIfNotNull(data, "observabilityEnabled", dto.getObservabilityEnabled());
        putIfNotNull(data, "observabilityInstanceId", dto.getObservabilityInstanceId());
        putIfNotNull(data, "dnsEnabled", dto.getDnsEnabled());
        if (dto.getDnsZones() != null && !dto.getDnsZones().isEmpty()) {
            data.put("dnsZones", dto.getDnsZones());
        }
        putIfNotNull(data, "networkId", dto.getNetworkId());
        putIfNotNull(data, "matchedVpcName", dto.getMatchedVpcName());
        putIfNotNull(data, "controlPlaneAccessScope", dto.getControlPlaneAccessScope());
        if (dto.getEgressAddressRanges() != null && !dto.getEgressAddressRanges().isEmpty()) {
            data.put("egressAddressRanges", dto.getEgressAddressRanges());
        }
        if (dto.getPodAddressRanges() != null && !dto.getPodAddressRanges().isEmpty()) {
            data.put("podAddressRanges", dto.getPodAddressRanges());
        }
    }

    private static void putIfNotNull(final Map<String, Object> map, final String key, final Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(final Object obj) {
        if (obj instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Collections.emptyMap();
    }

    private static String asString(final Object obj) {
        if (obj == null) {
            return null;
        }
        final String s = obj.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer asInteger(final Object obj) {
        if (obj instanceof Number num) {
            return num.intValue();
        }
        if (obj != null) {
            try {
                return Integer.parseInt(obj.toString().trim());
            } catch (final NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Boolean asBoolean(final Object obj) {
        if (obj instanceof Boolean b) {
            return b;
        }
        if (obj instanceof String str && !str.isBlank()) {
            if ("true".equalsIgnoreCase(str.trim())) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(str.trim())) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    private static List<String> extractStringList(final Object obj) {
        if (!(obj instanceof List<?> list)) {
            return Collections.emptyList();
        }
        final List<String> result = new ArrayList<>();
        for (final Object item : list) {
            final String s = asString(item);
            if (s != null) {
                result.add(s);
            }
        }
        return result;
    }

    private static Map<String, String> extractStringMap(final Object obj) {
        if (!(obj instanceof Map<?, ?> rawMap)) {
            return Collections.emptyMap();
        }
        final Map<String, String> result = new HashMap<>();
        rawMap.forEach((k, v) -> {
            if (k != null && v != null) {
                result.put(k.toString(), v.toString());
            }
        });
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> extractMapList(final Object obj) {
        if (!(obj instanceof List<?> list)) {
            return Collections.emptyList();
        }
        final List<Map<String, Object>> result = new ArrayList<>();
        for (final Object item : list) {
            if (item instanceof Map<?, ?> map) {
                result.add((Map<String, Object>) map);
            }
        }
        return result;
    }
}
