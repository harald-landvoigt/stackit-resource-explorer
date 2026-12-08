package com.landvoigtit.stackit.resourceexplorer.ske;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Data Transfer Object representing a STACKIT Kubernetes Engine (SKE) cluster,
 * including node pool topologies, maintenance/hibernation schedules, network extensions,
 * and security posture findings.
 */
@Getter
@Setter
public class SkeClusterResourceDto {

    private String clusterId;

    @NotBlank
    private String name;

    private String status;
    private String rawAggregatedStatus;
    private Boolean hibernated;
    private String kubernetesVersion;
    private Boolean allowPrivilegedContainers;
    private Integer nodepoolCount;
    private Integer minNodesTotal;
    private Integer maxNodesTotal;
    private List<String> availabilityZones;
    private List<SkeNodepoolDto> nodepools;
    private Boolean autoUpdateKubernetes;
    private Boolean autoUpdateMachineImage;
    private String maintenanceStart;
    private String maintenanceEnd;
    private List<Map<String, Object>> hibernationSchedules;
    private Boolean aclEnabled;
    private List<String> allowedCidrs;
    private Boolean observabilityEnabled;
    private String observabilityInstanceId;
    private Boolean dnsEnabled;
    private List<String> dnsZones;
    private String networkId;
    private String matchedVpcName;
    private String controlPlaneAccessScope;
    private List<String> egressAddressRanges;
    private List<String> podAddressRanges;
    private String creationTime;
    private String statusError;
    private Map<String, String> labels;
    private List<String> securityFindings;
}
