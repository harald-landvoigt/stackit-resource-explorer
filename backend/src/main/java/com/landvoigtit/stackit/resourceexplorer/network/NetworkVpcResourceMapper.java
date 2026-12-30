package com.landvoigtit.stackit.resourceexplorer.network;

import cloud.stackit.sdk.iaas.v2api.model.Network;
import cloud.stackit.sdk.iaas.v2api.model.NetworkIPv4;
import cloud.stackit.sdk.iaas.v2api.model.NetworkIPv6;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class NetworkVpcResourceMapper {

    private NetworkVpcResourceMapper() {
        // Utility class; prevent instantiation
    }

    public static NetworkVpcResourceDto mapToDto(final Network network) {
        if (network == null) {
            return null;
        }
        final NetworkVpcResourceDto dto = new NetworkVpcResourceDto();
        if (network.getId() != null) {
            dto.setNetworkId(network.getId().toString());
        }
        dto.setName(resolveName(network));
        dto.setStatus(network.getStatus() != null ? network.getStatus() : StackitConstants.STATUS_ACTIVE);

        final NetworkIPv4 ipv4 = network.getIpv4();
        final NetworkIPv6 ipv6 = network.getIpv6();
        dto.setPrefixes(extractPrefixes(ipv4, ipv6));
        dto.setGateway(extractGateway(ipv4, ipv6));
        dto.setPublicIp(extractPublicIp(ipv4));
        dto.setRouted(network.getRouted());
        dto.setNameservers(extractNameservers(ipv4, ipv6));
        dto.setLabels(extractLabels(network.getLabels()));

        return dto;
    }

    public static StackitEntity mapToEntity(final NetworkVpcResourceDto dto) {
        if (dto == null) {
            return null;
        }
        final StackitEntity entity = new StackitEntity();
        if (dto.getNetworkId() != null) {
            try {
                entity.setId(UUID.fromString(dto.getNetworkId()));
            } catch (final IllegalArgumentException e) {
                entity.setId(UUID.nameUUIDFromBytes(dto.getNetworkId().getBytes()));
            }
            entity.setResourceId(dto.getNetworkId());
        }
        entity.setName(dto.getName());
        entity.setType(StackitConstants.RESOURCE_TYPE_NETWORK_VPC);
        entity.setStatus(dto.getStatus());
        entity.setRegion(StackitConstants.normalizeRegion(dto.getRegion()));
        entity.setProjectId(StackitConstants.UNKNOWN_PROJECT_ID); // Set by scraper
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());

        if (dto.getLabels() != null && !dto.getLabels().isEmpty()) {
            entity.setTags(dto.getLabels());
        }

        final Map<String, Object> data = new HashMap<>();
        if (dto.getPrefixes() != null) {
            data.put("prefixes", dto.getPrefixes());
        }
        if (dto.getGateway() != null) {
            data.put("gateway", dto.getGateway());
        }
        if (dto.getPublicIp() != null) {
            data.put("publicIp", dto.getPublicIp());
        }
        if (dto.getRouted() != null) {
            data.put("routed", dto.getRouted());
        }
        if (dto.getNameservers() != null) {
            data.put("nameservers", dto.getNameservers());
        }
        entity.setData(data);
        return entity;
    }

    private static String resolveName(final Network network) {
        if (network.getName() != null) {
            return network.getName();
        }
        if (network.getId() != null) {
            return network.getId().toString();
        }
        return "unnamed-network";
    }

    private static List<String> extractPrefixes(final NetworkIPv4 ipv4, final NetworkIPv6 ipv6) {
        final List<String> combined = new ArrayList<>();
        if (ipv4 != null && ipv4.getPrefixes() != null) {
            combined.addAll(ipv4.getPrefixes());
        }
        if (ipv6 != null && ipv6.getPrefixes() != null) {
            combined.addAll(ipv6.getPrefixes());
        }
        return combined.isEmpty() ? null : combined;
    }

    private static List<String> extractNameservers(final NetworkIPv4 ipv4, final NetworkIPv6 ipv6) {
        final List<String> combined = new ArrayList<>();
        if (ipv4 != null && ipv4.getNameservers() != null) {
            combined.addAll(ipv4.getNameservers());
        }
        if (ipv6 != null && ipv6.getNameservers() != null) {
            combined.addAll(ipv6.getNameservers());
        }
        return combined.isEmpty() ? null : combined;
    }

    private static String extractGateway(final NetworkIPv4 ipv4, final NetworkIPv6 ipv6) {
        if (ipv4 != null && ipv4.getGateway() != null && !ipv4.getGateway().isBlank()) {
            return ipv4.getGateway();
        }
        if (ipv6 != null && ipv6.getGateway() != null && !ipv6.getGateway().isBlank()) {
            return ipv6.getGateway();
        }
        return null;
    }

    private static String extractPublicIp(final NetworkIPv4 ipv4) {
        return ipv4 != null ? ipv4.getPublicIp() : null;
    }

    private static Map<String, String> extractLabels(final Object rawLabels) {
        if (!(rawLabels instanceof Map<?, ?> rawMap)) {
            return null;
        }
        final Map<String, String> labelsMap = new HashMap<>();
        rawMap.forEach((k, v) -> {
            if (k != null && v != null) {
                labelsMap.put(k.toString(), v.toString());
            }
        });
        return labelsMap;
    }
}
