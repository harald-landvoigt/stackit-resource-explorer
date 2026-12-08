package com.landvoigtit.stackit.resourceexplorer.ske;

import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Data Transfer Object representing a STACKIT Kubernetes Engine (SKE) worker node pool.
 */
@Getter
@Setter
public class SkeNodepoolDto {

    private String name;
    private String machineType;
    private String osName;
    private String osVersion;
    private Integer minimum;
    private Integer maximum;
    private Integer maxSurge;
    private Integer maxUnavailable;
    private String volumeType;
    private Integer volumeSize;
    private List<String> availabilityZones;
    private String cri;
    private Boolean allowSystemComponents;
    private Map<String, String> labels;
    private List<Map<String, Object>> taints;
}
