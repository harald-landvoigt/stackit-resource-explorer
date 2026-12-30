package com.landvoigtit.stackit.resourceexplorer;

import cloud.stackit.sdk.core.config.CoreConfiguration;
import okhttp3.OkHttpClient;
import okhttp3.Interceptor;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.MediaType;
import okhttp3.Protocol;
import cloud.stackit.sdk.iaas.v2api.api.IaasApi;
import cloud.stackit.sdk.iaas.v2api.model.Network;
import cloud.stackit.sdk.iaas.v2api.model.NetworkIPv4;
import cloud.stackit.sdk.iaas.v2api.model.NetworkListResponse;
import cloud.stackit.sdk.iaas.v2api.model.PublicIp;
import cloud.stackit.sdk.iaas.v2api.model.PublicIpListResponse;
import cloud.stackit.sdk.iaas.v2api.model.Server;
import cloud.stackit.sdk.iaas.v2api.model.ServerListResponse;
import cloud.stackit.sdk.iaas.v2api.model.Volume;
import cloud.stackit.sdk.iaas.v2api.model.VolumeListResponse;
import cloud.stackit.sdk.alb.v2api.api.AlbApi;
import cloud.stackit.sdk.alb.v2api.model.LoadBalancer;
import cloud.stackit.sdk.alb.v2api.model.ListLoadBalancersResponse;
import cloud.stackit.sdk.objectstorage.v2api.api.ObjectStorageApi;
import cloud.stackit.sdk.objectstorage.v2api.model.AccessKey;
import cloud.stackit.sdk.objectstorage.v2api.model.Bucket;
import cloud.stackit.sdk.objectstorage.v2api.model.ComplianceLockResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.CreateAccessKeyPayload;
import cloud.stackit.sdk.objectstorage.v2api.model.CreateAccessKeyResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.CreateCredentialsGroupPayload;
import cloud.stackit.sdk.objectstorage.v2api.model.CreateCredentialsGroupResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.CredentialsGroup;
import cloud.stackit.sdk.objectstorage.v2api.model.DefaultRetentionResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.DeleteAccessKeyResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.ListAccessKeysResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.ListBucketsResponse;
import cloud.stackit.sdk.objectstorage.v2api.model.ListCredentialsGroupsResponse;
import cloud.stackit.sdk.resourcemanager.v0api.api.ResourceManagerApi;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import cloud.stackit.sdk.resourcemanager.v0api.model.ListProjectsResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.ListFoldersResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.GetProjectResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Parent;
import cloud.stackit.sdk.resourcemanager.v0api.model.ParentListInner;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import io.quarkus.test.Mock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import com.landvoigtit.stackit.resourceexplorer.billing.BillingApiClient;
import com.landvoigtit.stackit.resourceexplorer.dns.DnsApiClient;
import com.landvoigtit.stackit.resourceexplorer.ske.SkeApiClient;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;

@Mock
@ApplicationScoped
public class StackitSdkMockProducer {

    private static final String credentialsPath = createDummyCredentialsJson();
    private static final CoreConfiguration mockConfig = new CoreConfiguration().serviceAccountKeyPath(credentialsPath);
    public static final UUID MOCK_PROJECT_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    public static String getCredentialsPath() {
        return credentialsPath;
    }

    private static String createDummyCredentialsJson() {
        try {
            final KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            final KeyPair kp = kpg.generateKeyPair();
            final byte[] priv = kp.getPrivate().getEncoded();

            final String base64 = Base64.getEncoder().encodeToString(priv);
            final String escapedPem = "-----BEGIN PRIVATE KEY-----\\n" + base64 + "\\n-----END PRIVATE KEY-----";

            final String json = "{\n" +
                    "  \"projectId\": \"8a784558-b50d-4553-b4e7-19e843d2e279\",\n" +
                    "  \"id\": \"00000000-0000-0000-0000-000000000000\",\n" +
                    "  \"active\": true,\n" +
                    "  \"credentials\": {\n" +
                    "    \"kid\": \"mock-key-id\",\n" +
                    "    \"iss\": \"mock-sa@sa.stackit.cloud\",\n" +
                    "    \"sub\": \"00000000-0000-0000-0000-000000000000\",\n" +
                    "    \"aud\": \"https://iaas.eu01.stackit.cloud\",\n" +
                    "    \"privateKey\": \"" + escapedPem + "\"\n" +
                    "  }\n" +
                    "}";

            final Path tempFile = Files.createTempFile("stackit-mock-creds", ".json");
            Files.writeString(tempFile, json);
            tempFile.toFile().deleteOnExit();

            return tempFile.toAbsolutePath().toString();
        } catch (final Exception e) {
            throw new RuntimeException("Failed to generate dummy credentials JSON", e);
        }
    }

    public static final UUID MOCK_EU01_SERVER_ID = UUID.fromString("22222222-1111-1111-1111-111111111111");
    public static final UUID MOCK_EU02_SERVER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    public static final UUID MOCK_VOLUME_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    public static final UUID MOCK_EU02_VOLUME_ID = UUID.fromString("11111111-2222-3333-4444-666666666666");
    public static final UUID MOCK_EU01_NETWORK_ID = UUID.fromString("33333333-1111-1111-1111-111111111111");
    public static final UUID MOCK_EU02_NETWORK_ID = UUID.fromString("33333333-2222-2222-2222-222222222222");
    public static final UUID MOCK_PUBLIC_IP_ID = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    public static final UUID MOCK_EU02_PUBLIC_IP_ID = UUID.fromString("72bc8888-15d2-4652-a039-7275b7819536");

    public static class MockIaasV2Api extends IaasApi {
        public MockIaasV2Api() throws IOException {
            super(mockConfig);
        }

        @Override
        public ServerListResponse listServers(final UUID projectId, final String region, final Boolean detail, final String labelSelector) {
            final ServerListResponse resp = new ServerListResponse();
            if ("eu01".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockServer(MOCK_EU01_SERVER_ID, "mock-vm-eu01", "eu01-1")));
            } else if ("eu02".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockServer(MOCK_EU02_SERVER_ID, "mock-vm-eu02", "eu02-1")));
            } else {
                resp.setItems(List.of());
            }
            return resp;
        }

        private Server createMockServer(final UUID serverId, final String name, final String availabilityZone) {
            final Server s = new Server(
                    java.time.OffsetDateTime.now(),
                    null,
                    serverId,
                    null,
                    null,
                    null,
                    "RUNNING",
                    "RUNNING",
                    java.time.OffsetDateTime.now()
            );
            s.setName(name);
            s.setMachineType("g1.small");
            s.setAvailabilityZone(availabilityZone);
            s.setImageId(UUID.randomUUID());
            return s;
        }

        @Override
        public NetworkListResponse listNetworks(final UUID projectId, final String region, final String labelSelector) {
            final NetworkListResponse resp = new NetworkListResponse();
            if ("eu01".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockNetwork(MOCK_EU01_NETWORK_ID, "mock-network-eu01", "10.0.0.0/24", "10.0.0.1")));
            } else if ("eu02".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockNetwork(MOCK_EU02_NETWORK_ID, "mock-network-eu02", "10.1.0.0/24", "10.1.0.1")));
            } else {
                resp.setItems(List.of());
            }
            return resp;
        }

        private Network createMockNetwork(final UUID networkId, final String name, final String prefix, final String gateway) {
            final NetworkIPv4 ipv4 = new NetworkIPv4();
            ipv4.setPrefixes(List.of(prefix));
            ipv4.setGateway(gateway);

            final Network n = new Network();
            n.setId(networkId);
            n.setName(name);
            n.setStatus("ACTIVE");
            n.setIpv4(ipv4);
            n.setRouted(true);
            return n;
        }

        @Override
        public VolumeListResponse listVolumes(final UUID projectId, final String region, final String labelSelector) {
            final VolumeListResponse resp = new VolumeListResponse();
            if ("eu01".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockVolume(MOCK_VOLUME_ID, "mock-volume-eu01", "eu01-1")));
            } else if ("eu02".equalsIgnoreCase(region)) {
                resp.setItems(List.of(createMockVolume(MOCK_EU02_VOLUME_ID, "mock-volume-eu02", "eu02-1")));
            } else {
                resp.setItems(List.of());
            }
            return resp;
        }

        private Volume createMockVolume(final UUID volumeId, final String name, final String availabilityZone) {
            final Volume v = new Volume(
                    java.time.OffsetDateTime.now(),
                    false,
                    volumeId,
                    null,
                    null,
                    "AVAILABLE",
                    java.time.OffsetDateTime.now()
            );
            v.setName(name);
            v.setSize(20L);
            v.setPerformanceClass("storage_premium_perf1");
            v.setAvailabilityZone(availabilityZone);
            v.setBootable(false);
            return v;
        }

        @Override
        public PublicIpListResponse listPublicIPs(final UUID projectId, final String region, final String labelSelector) {
            final PublicIpListResponse resp = new PublicIpListResponse();
            if ("eu01".equalsIgnoreCase(region)) {
                final PublicIp ip = new PublicIp(null, MOCK_PUBLIC_IP_ID, "193.148.160.10", null);
                ip.setNetworkInterface(null); // Unattached by default
                resp.setItems(List.of(ip));
            } else if ("eu02".equalsIgnoreCase(region)) {
                final PublicIp ip = new PublicIp(null, MOCK_EU02_PUBLIC_IP_ID, "9.206.3.64", null);
                ip.setNetworkInterface(null); // Unattached by default
                resp.setItems(List.of(ip));
            } else {
                resp.setItems(List.of());
            }
            return resp;
        }
    }

    public static class MockObjectStorageApi extends ObjectStorageApi {
        public MockObjectStorageApi() throws IOException {
            super(mockConfig);
        }
        @Override
        public ListBucketsResponse listBuckets(final String projectId, final String region) {
            final ListBucketsResponse resp = new ListBucketsResponse();
            final Bucket b = new Bucket();
            b.setName("mock-bucket-" + (region != null ? region : "eu01"));
            b.setRegion(region != null ? region : "eu01");
            resp.setBuckets(List.of(b));
            return resp;
        }

        @Override
        public ListCredentialsGroupsResponse listCredentialsGroups(final String projectId, final String region) {
            final ListCredentialsGroupsResponse resp = new ListCredentialsGroupsResponse();
            resp.setCredentialsGroups(List.of());
            return resp;
        }

        @Override
        public ListAccessKeysResponse listAccessKeys(final String projectId, final String region, final String credentialsGroupId) {
            final ListAccessKeysResponse resp = new ListAccessKeysResponse();
            resp.setAccessKeys(List.of());
            return resp;
        }

        @Override
        public CreateCredentialsGroupResponse createCredentialsGroup(final String projectId, final String region, final CreateCredentialsGroupPayload payload) {
            final CreateCredentialsGroupResponse resp = new CreateCredentialsGroupResponse();
            final CredentialsGroup cg = new CredentialsGroup();
            cg.setCredentialsGroupId("mock-cg-id");
            cg.setDisplayName(payload != null ? payload.getDisplayName() : "resource-explorer-audit");
            resp.setCredentialsGroup(cg);
            return resp;
        }

        @Override
        public CreateAccessKeyResponse createAccessKey(final String projectId, final String region, final CreateAccessKeyPayload payload, final String credentialsGroupId) {
            final CreateAccessKeyResponse resp = new CreateAccessKeyResponse();
            resp.setKeyId("mock-key-id");
            resp.setAccessKey("mock-access-key");
            resp.setSecretAccessKey("mock-secret-key");
            return resp;
        }

        @Override
        public DeleteAccessKeyResponse deleteAccessKey(final String projectId, final String region, final String keyId, final String credentialsGroupId) {
            return new DeleteAccessKeyResponse();
        }

        @Override
        public DefaultRetentionResponse getDefaultRetention(final String projectId, final String region, final String bucketName) {
            final DefaultRetentionResponse resp = new DefaultRetentionResponse();
            resp.setBucket(bucketName);
            resp.setDays(30);
            return resp;
        }

        @Override
        public ComplianceLockResponse getComplianceLock(final String projectId, final String region) {
            final ComplianceLockResponse resp = new ComplianceLockResponse();
            resp.setMaxRetentionDays(365);
            return resp;
        }
    }

    public static class MockAlbApi extends AlbApi {
        public MockAlbApi() throws IOException {
            super(mockConfig);
        }
        @Override
        public ListLoadBalancersResponse listLoadBalancers(final String projectId, final String region, final String pageSize, final String pageId) {
            final ListLoadBalancersResponse resp = new ListLoadBalancersResponse();
            final LoadBalancer lb = new LoadBalancer();
            lb.setName("mock-lb-" + (region != null ? region : "eu01"));
            lb.setExternalAddress("192.168.1.1");
            resp.setLoadBalancers(List.of(lb));
            return resp;
        }
    }

    public static class MockResourceManagerApi extends ResourceManagerApi {
        public MockResourceManagerApi() throws IOException {
            super(mockConfig);
        }
        @Override
        public ListProjectsResponse listProjects(final String containerId, final List<String> projectIds, final String query, final java.math.BigDecimal limit, final java.math.BigDecimal offset, final java.time.OffsetDateTime creationTime) {
            final ListProjectsResponse resp = new ListProjectsResponse();
            final Project p = new Project();
            p.setProjectId(MOCK_PROJECT_ID);
            p.setName("mock-project");
            p.setContainerId("container-123");
            resp.setItems(List.of(p));
            return resp;
        }
        @Override
        public ListFoldersResponse listFolders(final String containerId, final List<String> folderIds, final String query, final java.math.BigDecimal limit, final java.math.BigDecimal offset, final java.time.OffsetDateTime creationTime) {
            final ListFoldersResponse resp = new ListFoldersResponse();
            resp.setItems(List.of());
            return resp;
        }
        @Override
        public GetProjectResponse getProject(final String projectId, final Boolean detail) {
            final GetProjectResponse resp = new GetProjectResponse();
            resp.setProjectId(UUID.fromString(projectId));
            resp.setName("mock-project");
            resp.setContainerId("container-123");
            final Parent parent = new Parent();
            parent.setContainerId("org-123");
            parent.setType(Parent.TypeEnum.ORGANIZATION);
            parent.setId(UUID.fromString("869271ad-bde6-4e7b-99a1-0c2dab2b4171"));
            resp.setParent(parent);
            final ParentListInner parentListInner = new ParentListInner();
            parentListInner.setContainerId("org-123");
            parentListInner.setType(ParentListInner.TypeEnum.ORGANIZATION);
            parentListInner.setId(UUID.fromString("869271ad-bde6-4e7b-99a1-0c2dab2b4171"));
            resp.setParents(List.of(parentListInner));
            return resp;
        }
    }

    @Produces
    @Singleton
    public IaasApi iaasV2Api() throws IOException {
        return new MockIaasV2Api();
    }

    @Produces
    @Singleton
    public ObjectStorageApi objectStorageApi() throws IOException {
        return new MockObjectStorageApi();
    }

    @Produces
    @Singleton
    public AlbApi albApi() throws IOException {
        return new MockAlbApi();
    }

    @Produces
    @Singleton
    public ResourceManagerApi resourceManagerApi() throws IOException {
        return new MockResourceManagerApi();
    }

    public static class MockBillingApiClient extends BillingApiClient {
        public MockBillingApiClient() throws IOException {
            super(new okhttp3.OkHttpClient(), "http://localhost");
        }
        @Override
        public String getInvoices(final String projectId, final String cursor) {
            return "{\n" +
                    "  \"invoices\": [\n" +
                    "    {\n" +
                    "      \"id\": \"inv-123\",\n" +
                    "      \"invoiceNumber\": \"INV-2026-001\",\n" +
                    "      \"amount\": 1250.50,\n" +
                    "      \"currency\": \"EUR\",\n" +
                    "      \"status\": \"PAID\",\n" +
                    "      \"billingDate\": \"2026-08-01T00:00:00Z\"\n" +
                    "    }\n" +
                    "  ],\n" +
                    "  \"nextCursor\": null\n" +
                    "}";
        }
        @Override
        public String getOrgInvoices(final String orgId, final String cursor) {
            return "{\n" +
                    "  \"invoices\": [\n" +
                    "    {\n" +
                    "      \"id\": \"org-inv-123\",\n" +
                    "      \"invoiceNumber\": \"ORG-INV-2026-001\",\n" +
                    "      \"amount\": 5000.00,\n" +
                    "      \"currency\": \"EUR\",\n" +
                    "      \"status\": \"PAID\",\n" +
                    "      \"billingDate\": \"2026-08-01T00:00:00Z\"\n" +
                    "    }\n" +
                    "  ],\n" +
                    "  \"nextCursor\": null\n" +
                    "}";
        }

        @Override
        public String getProjectCosts(final String customerAccountId, final String from, final String to) {
            return "[\n" +
                    "  {\n" +
                    "    \"customerAccountId\": \"" + customerAccountId + "\",\n" +
                    "    \"projectId\": \"project-123\",\n" +
                    "    \"projectName\": \"test-project\",\n" +
                    "    \"totalCharge\": 125050.0,\n" +
                    "    \"totalDiscount\": 0.0\n" +
                    "  }\n" +
                    "]";
        }
    }

    @Produces
    @Singleton
    public BillingApiClient billingApiClient() throws IOException {
        return new MockBillingApiClient();
    }

    @Produces
    @Singleton
    public DnsApiClient dnsApiClient() throws IOException {
        return new DnsApiClient(okHttpClient(), "https://dns.mock.local");
    }

    @Produces
    @Singleton
    public SkeApiClient skeApiClient() {
        return new SkeApiClient(okHttpClient(), "https://ske.mock.local");
    }

    @Produces
    @Singleton
    public OkHttpClient okHttpClient() {
        return new OkHttpClient.Builder()
                .addInterceptor(new Interceptor() {
                    @Override
                    public Response intercept(final Chain chain) throws IOException {
                        final String url = chain.request().url().toString();
                        if (url.contains("/members")) {
                            final String json = "{\n" +
                                    "  \"resourceId\": \"00000000-0000-0000-0000-000000000000\",\n" +
                                    "  \"resourceType\": \"project\",\n" +
                                    "  \"members\": [\n" +
                                    "    {\n" +
                                    "      \"subject\": \"sa-1@stackit.de\",\n" +
                                    "      \"role\": \"project.owner\"\n" +
                                    "    },\n" +
                                    "    {\n" +
                                    "      \"subject\": \"sa-2@stackit.de\",\n" +
                                    "      \"role\": \"project.member\"\n" +
                                    "    }\n" +
                                    "  ]\n" +
                                    "}";
                            return new Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                    .build();
                        } else if (url.contains("/tokens")) {
                            if (url.contains("legacy")) {
                                final String json = "{\n" +
                                        "  \"items\": [\n" +
                                        "    {\n" +
                                        "      \"id\": \"tok-legacy-01\",\n" +
                                        "      \"validUntil\": \"2027-12-31T23:59:59Z\",\n" +
                                        "      \"createdAt\": \"2024-01-01T00:00:00Z\"\n" +
                                        "    }\n" +
                                        "  ]\n" +
                                        "}";
                                return new Response.Builder()
                                        .request(chain.request())
                                        .protocol(Protocol.HTTP_1_1)
                                        .code(200)
                                        .message("OK")
                                        .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                        .build();
                            } else {
                                final String json = "{\n" +
                                        "  \"items\": []\n" +
                                        "}";
                                return new Response.Builder()
                                        .request(chain.request())
                                        .protocol(Protocol.HTTP_1_1)
                                        .code(200)
                                        .message("OK")
                                        .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                        .build();
                            }
                        } else if (url.contains("/keys")) {
                            final String json = "{\n" +
                                    "  \"items\": []\n" +
                                    "}";
                            return new Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                    .build();
                        } else if (url.contains("/service-accounts")) {
                            final String json = "{\n" +
                                    "  \"items\": [\n" +
                                    "    {\n" +
                                    "      \"email\": \"scraper-8mdqk4i8@sa.stackit.cloud\",\n" +
                                    "      \"id\": \"910ebfe0-201f-4a9a-9c86-cbf6936a94c2\",\n" +
                                    "      \"internal\": false,\n" +
                                    "      \"projectId\": \"00000000-0000-0000-0000-000000000000\"\n" +
                                    "    },\n" +
                                    "    {\n" +
                                    "      \"email\": \"legacy-sa@sa.stackit.cloud\",\n" +
                                    "      \"id\": \"legacy-sa-id\",\n" +
                                    "      \"internal\": false,\n" +
                                    "      \"projectId\": \"00000000-0000-0000-0000-000000000000\"\n" +
                                    "    }\n" +
                                    "  ]\n" +
                                    "}";
                            return new Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                    .build();
                        } else if (url.contains("/rrsets")) {
                            final String json = "{\n" +
                                    "  \"itemsPerPage\": 100,\n" +
                                    "  \"totalItems\": 1,\n" +
                                    "  \"totalPages\": 1,\n" +
                                    "  \"rrSets\": [\n" +
                                    "    {\n" +
                                    "      \"id\": \"rs-mock-01\",\n" +
                                    "      \"name\": \"app.example.com.\",\n" +
                                    "      \"type\": \"A\",\n" +
                                    "      \"ttl\": 300,\n" +
                                    "      \"active\": true,\n" +
                                    "      \"records\": [{\"content\": \"193.148.160.10\"}]\n" +
                                    "    }\n" +
                                    "  ]\n" +
                                    "}";
                            return new Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                    .build();
                        } else if (url.contains("/zones")) {
                            final String json = "{\n" +
                                    "  \"itemsPerPage\": 100,\n" +
                                    "  \"totalItems\": 1,\n" +
                                    "  \"totalPages\": 1,\n" +
                                    "  \"zones\": [\n" +
                                    "    {\n" +
                                    "      \"id\": \"zone-mock-01\",\n" +
                                    "      \"name\": \"example-zone\",\n" +
                                    "      \"dnsName\": \"example.com.\",\n" +
                                    "      \"type\": \"primary\",\n" +
                                    "      \"state\": \"CREATE_SUCCEEDED\",\n" +
                                    "      \"active\": true,\n" +
                                    "      \"recordCount\": 1\n" +
                                    "    }\n" +
                                    "  ]\n" +
                                    "}";
                            return new Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body(ResponseBody.create(json, MediaType.parse("application/json")))
                                    .build();
                        } else if (url.contains("/instances")) {
                            return mockDatabaseResponse(chain, url);
                        } else if (url.contains("/clusters")) {
                            return mockSkeClustersResponse(chain, url);
                        }
                        return chain.proceed(chain.request());
                    }
                })
                .build();
    }

    private Response mockDatabaseResponse(final Interceptor.Chain chain, final String url) {
        final String json;
        if (url.contains("postgres") && url.contains("eu02")) {
            json = "{\n" +
                    "  \"items\": [\n" +
                    "    {\n" +
                    "      \"id\": \"mock-pg-eu02\",\n" +
                    "      \"name\": \"mock-pg-eu02\",\n" +
                    "      \"status\": \"Ready\",\n" +
                    "      \"flavor\": \"c1.2\",\n" +
                    "      \"storage\": 50\n" +
                    "    }\n" +
                    "  ]\n" +
                    "}";
        } else if (url.contains("postgres")) {
            json = "{\n" +
                    "  \"items\": [\n" +
                    "    {\n" +
                    "      \"id\": \"mock-pg-eu01\",\n" +
                    "      \"name\": \"mock-pg-eu01\",\n" +
                    "      \"status\": \"Ready\",\n" +
                    "      \"flavor\": \"c1.2\",\n" +
                    "      \"storage\": 50\n" +
                    "    }\n" +
                    "  ]\n" +
                    "}";
        } else {
            json = "{\n  \"items\": []\n}";
        }
        return new Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ResponseBody.create(json, MediaType.parse("application/json")))
                .build();
    }

    private Response mockSkeClustersResponse(final Interceptor.Chain chain, final String url) {
        final String json;
        if (url.contains("/regions/eu01/clusters")) {
            json = "{\n" +
                    "  \"items\": [\n" +
                    "    {\n" +
                    "      \"name\": \"prod-k8s-eu01\",\n" +
                    "      \"kubernetes\": {\"version\": \"1.30.2\", \"allowPrivilegedContainers\": false},\n" +
                    "      \"status\": {\"aggregated\": \"STATE_HEALTHY\", \"hibernated\": false},\n" +
                    "      \"nodepools\": [\n" +
                    "        {\n" +
                    "          \"name\": \"np-default\",\n" +
                    "          \"machine\": {\"type\": \"g3i.4\", \"image\": {\"name\": \"flatcar\", \"version\": \"3975.2.0\"}},\n" +
                    "          \"minimum\": 1,\n" +
                    "          \"maximum\": 3,\n" +
                    "          \"availabilityZones\": [\"eu01-1\"]\n" +
                    "        }\n" +
                    "      ],\n" +
                    "      \"extensions\": {\"acl\": {\"enabled\": true, \"allowedCidrs\": [\"198.51.100.0/24\"]}}\n" +
                    "    }\n" +
                    "  ]\n" +
                    "}";
        } else {
            json = "{\n  \"items\": []\n}";
        }
        return new Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ResponseBody.create(json, MediaType.parse("application/json")))
                .build();
    }
}
