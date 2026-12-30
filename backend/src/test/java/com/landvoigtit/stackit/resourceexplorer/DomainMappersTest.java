package com.landvoigtit.stackit.resourceexplorer;

import cloud.stackit.sdk.iaas.v2api.model.BootVolume;
import cloud.stackit.sdk.iaas.v2api.model.Network;
import cloud.stackit.sdk.iaas.v2api.model.NetworkIPv4;
import cloud.stackit.sdk.iaas.v2api.model.NetworkIPv6;
import cloud.stackit.sdk.iaas.v2api.model.Server;
import cloud.stackit.sdk.iaas.v2api.model.Volume;
import cloud.stackit.sdk.objectstorage.v2api.model.Bucket;
import cloud.stackit.sdk.alb.v2api.model.LoadBalancer;
import cloud.stackit.sdk.resourcemanager.v0api.model.Member;
import com.landvoigtit.stackit.resourceexplorer.compute.ComputeResourceDto;
import com.landvoigtit.stackit.resourceexplorer.compute.ComputeResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.iam.IamResourceDto;
import com.landvoigtit.stackit.resourceexplorer.iam.IamResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkResourceDto;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkVpcResourceDto;
import com.landvoigtit.stackit.resourceexplorer.network.NetworkVpcResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.storage.StorageResourceDto;
import com.landvoigtit.stackit.resourceexplorer.storage.StorageResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.storage.VmDiskResourceDto;
import com.landvoigtit.stackit.resourceexplorer.storage.VmDiskResourceMapper;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

public class DomainMappersTest {

    @Test
    public final void testComputeMapping() {
        final UUID srvId = UUID.randomUUID();
        final UUID bootVolId = UUID.randomUUID();
        final BootVolume bootVol = new BootVolume(bootVolId);
        bootVol.setDeleteOnTermination(true);

        final Server server = new Server(
            java.time.OffsetDateTime.now(),
            null,
            srvId,
            null,
            null,
            null,
            "RUNNING",
            "ACTIVE",
            java.time.OffsetDateTime.now()
        );
        server.setName("sbx-1-vm-1");
        server.setMachineType("g1r.1d");
        server.setAvailabilityZone("eu01-3");
        server.setBootVolume(bootVol);
        server.setVolumes(List.of(bootVolId));
        server.setLabels(java.util.Map.of("cost-center", "4711", "owner", "harald.landvoigt"));

        final ComputeResourceDto dto = ComputeResourceMapper.mapToDto(server);
        assertNotNull(dto);
        assertEquals(srvId.toString(), dto.getServerId());
        assertEquals("sbx-1-vm-1", dto.getName());
        assertEquals("ACTIVE", dto.getStatus());
        assertEquals("RUNNING", dto.getPowerStatus());
        assertEquals("g1r.1d", dto.getMachineType());
        assertEquals("eu01-3", dto.getAvailabilityZone());
        assertEquals(bootVolId.toString(), dto.getBootVolumeId());
        assertTrue(dto.getBootVolumeDeleteOnTermination());
        assertEquals(List.of(bootVolId.toString()), dto.getAttachedVolumes());
        assertEquals("4711", dto.getLabels().get("cost-center"));

        final StackitEntity entity = ComputeResourceMapper.mapToEntity(dto);
        assertNotNull(entity);
        assertEquals(srvId, entity.getId());
        assertEquals(srvId.toString(), entity.getResourceId());
        assertEquals("eu01", entity.getRegion());
        assertEquals("4711", entity.getTags().get("cost-center"));
        assertEquals("harald.landvoigt", entity.getTags().get("owner"));
        assertEquals("g1r.1d", entity.getData().get("machineType"));
        assertEquals("RUNNING", entity.getData().get("powerStatus"));
        assertEquals(bootVolId.toString(), entity.getData().get("bootVolumeId"));
        assertNull(entity.getData().get("image"));
    }

    @Test
    public final void testStorageMapping() {
        final Bucket bucket = new Bucket();
        bucket.setName("test-bucket");
        bucket.setRegion("eu02");
        bucket.setObjectLockEnabled(true);
        bucket.setUrlPathStyle("https://object.storage.eu02.stackit.cloud/test-bucket");
        bucket.setUrlVirtualHostedStyle("https://test-bucket.object.storage.eu02.stackit.cloud");

        final StorageResourceDto dto = StorageResourceMapper.mapToDto(bucket);
        assertNotNull(dto);
        assertEquals("test-bucket", dto.getBucketName());
        assertEquals("eu02", dto.getRegion());
        assertTrue(dto.getObjectLockEnabled());
        assertEquals("https://object.storage.eu02.stackit.cloud/test-bucket", dto.getUrlPathStyle());

        final StackitEntity entity = StorageResourceMapper.mapToEntity(dto);
        assertNotNull(entity);
        assertEquals("test-bucket", entity.getName());
        assertEquals("eu02", entity.getRegion());
        assertEquals(Boolean.TRUE, entity.getData().get("objectLockEnabled"));
        assertEquals("https://object.storage.eu02.stackit.cloud/test-bucket", entity.getData().get("urlPathStyle"));
    }

    @Test
    public final void testNetworkMapping() {
        final LoadBalancer lb = new LoadBalancer();
        final NetworkResourceDto dto = NetworkResourceMapper.mapToDto(lb);
        assertNotNull(dto);
    }

    @Test
    public final void testNetworkVpcMapping() {
        final NetworkIPv4 ipv4 = new NetworkIPv4("198.51.100.10");
        ipv4.setPrefixes(List.of("192.168.0.0/16"));
        ipv4.setGateway("192.168.0.1");
        ipv4.setNameservers(List.of("1.1.1.1", "8.8.8.8"));

        final Network network = new Network();
        final UUID netId = UUID.randomUUID();
        network.setId(netId);
        network.setName("prod-vpc");
        network.setStatus("ACTIVE");
        network.setIpv4(ipv4);
        network.setRouted(true);

        final NetworkVpcResourceDto dto = NetworkVpcResourceMapper.mapToDto(network);
        assertNotNull(dto);
        assertEquals(netId.toString(), dto.getNetworkId());
        assertEquals("prod-vpc", dto.getName());
        assertEquals("ACTIVE", dto.getStatus());
        assertEquals(List.of("192.168.0.0/16"), dto.getPrefixes());
        assertEquals("192.168.0.1", dto.getGateway());
        assertEquals("198.51.100.10", dto.getPublicIp());
        assertEquals(List.of("1.1.1.1", "8.8.8.8"), dto.getNameservers());
        assertTrue(dto.getRouted());

        final StackitEntity entity = NetworkVpcResourceMapper.mapToEntity(dto);
        assertNotNull(entity);
        assertEquals(netId, entity.getId());
        assertEquals(netId.toString(), entity.getResourceId());
        assertEquals("prod-vpc", entity.getName());
        assertEquals("network-vpc", entity.getType());
        assertEquals("ACTIVE", entity.getStatus());
        assertNotNull(entity.getData());
        assertEquals(List.of("192.168.0.0/16"), entity.getData().get("prefixes"));
        assertEquals("192.168.0.1", entity.getData().get("gateway"));
        assertEquals("198.51.100.10", entity.getData().get("publicIp"));
        assertEquals(List.of("1.1.1.1", "8.8.8.8"), entity.getData().get("nameservers"));
    }

    @Test
    public final void testNetworkVpcDualStackMappingAndFallbackGateway() {
        final NetworkIPv4 ipv4 = new NetworkIPv4();
        ipv4.setPrefixes(List.of("10.0.0.0/24"));
        ipv4.setNameservers(List.of("1.1.1.1"));

        final NetworkIPv6 ipv6 = new NetworkIPv6();
        ipv6.setPrefixes(List.of("2001:db8::/64"));
        ipv6.setGateway("2001:db8::1");
        ipv6.setNameservers(List.of("2606:4700:4700::1111"));

        final Network network = new Network();
        final UUID netId = UUID.randomUUID();
        network.setId(netId);
        network.setName("dual-stack-vpc");
        network.setStatus("ACTIVE");
        network.setIpv4(ipv4);
        network.setIpv6(ipv6);

        final NetworkVpcResourceDto dto = NetworkVpcResourceMapper.mapToDto(network);
        assertNotNull(dto);
        assertEquals(List.of("10.0.0.0/24", "2001:db8::/64"), dto.getPrefixes());
        assertEquals("2001:db8::1", dto.getGateway());
        assertEquals(List.of("1.1.1.1", "2606:4700:4700::1111"), dto.getNameservers());
        assertNull(dto.getPublicIp());
    }

    @Test
    public final void testVmDiskMapping() {
        final UUID volId = UUID.randomUUID();
        final UUID srvId = UUID.randomUUID();
        final Volume volume = new Volume(
            java.time.OffsetDateTime.now(),
            true,
            volId,
            null,
            srvId,
            "AVAILABLE",
            java.time.OffsetDateTime.now()
        );
        volume.setName("boot-disk");
        volume.setSize(50L);
        volume.setPerformanceClass("storage_premium_perf1");
        volume.setAvailabilityZone("eu01-1");
        volume.setBootable(true);

        final VmDiskResourceDto dto = VmDiskResourceMapper.mapToDto(volume);
        assertNotNull(dto);
        assertEquals(volId.toString(), dto.getVolumeId());
        assertEquals("boot-disk", dto.getName());
        assertEquals("AVAILABLE", dto.getStatus());
        assertEquals(50L, dto.getSizeGb());
        assertEquals("storage_premium_perf1", dto.getPerformanceClass());
        assertEquals("eu01-1", dto.getAvailabilityZone());
        assertTrue(dto.getBootable());
        assertTrue(dto.getAttached());
        assertEquals(srvId.toString(), dto.getServerId());

        dto.setServerName("mock-server-1");
        dto.setBootVolume(true);

        final StackitEntity entity = VmDiskResourceMapper.mapToEntity(dto);
        assertNotNull(entity);
        assertEquals(volId, entity.getId());
        assertEquals(volId.toString(), entity.getResourceId());
        assertEquals("boot-disk", entity.getName());
        assertEquals("vmdisks", entity.getType());
        assertEquals("AVAILABLE", entity.getStatus());
        assertEquals("eu01", entity.getRegion());
        assertNotNull(entity.getData());
        assertEquals(50L, entity.getData().get("sizeGb"));
        assertEquals("storage_premium_perf1", entity.getData().get("performanceClass"));
        assertEquals(srvId.toString(), entity.getData().get("serverId"));
        assertEquals("mock-server-1", entity.getData().get("serverName"));
        assertEquals(Boolean.TRUE, entity.getData().get("attached"));
        assertEquals("ATTACHED", entity.getData().get("attachmentStatus"));
        assertEquals(Boolean.TRUE, entity.getData().get("bootVolume"));
    }

    @Test
    public final void testVmDiskUnattachedMapping() {
        final UUID volId = UUID.randomUUID();
        final Volume volume = new Volume(
            java.time.OffsetDateTime.now(),
            false,
            volId,
            null,
            null, // serverId null = unattached
            "AVAILABLE",
            java.time.OffsetDateTime.now()
        );
        volume.setName("idle-data-disk");
        volume.setSize(100L);
        volume.setAvailabilityZone("eu01-1");
        volume.setBootable(false);

        final VmDiskResourceDto dto = VmDiskResourceMapper.mapToDto(volume);
        assertNotNull(dto);
        assertFalse(dto.getAttached());
        assertNull(dto.getServerId());
        assertNull(dto.getServerName());

        final StackitEntity entity = VmDiskResourceMapper.mapToEntity(dto);
        assertNotNull(entity);
        assertNotNull(entity.getData());
        assertEquals(Boolean.FALSE, entity.getData().get("attached"));
        assertEquals("UNATTACHED", entity.getData().get("attachmentStatus"));
        assertNull(entity.getData().get("serverId"));
        assertNull(entity.getData().get("serverName"));
    }

    @Test
    public final void testIamMapping() {
        final Member member = new Member();
        final IamResourceDto dto = IamResourceMapper.mapToDto(member);
        assertNotNull(dto);
    }
}
