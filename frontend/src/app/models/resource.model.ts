export interface StackitResource {
  id: string;
  resourceId: string;
  name: string;
  type: string;
  status: string;
  region: string;
  projectId: string;
  projectName?: string;
  createdAt?: string;
  updatedAt?: string;
  deletedAt?: string;
  tags?: Record<string, string>;
  data?: Record<string, any>;
}

export interface BillingSummary {
  id: string;
  name: string;
  type: string;
  amount: number;
  currency: string;
}

export interface AggregationItem {
  key: string;
  count: number;
  type?: string;
  rawKey?: string;
}

export type TypeAggregation = AggregationItem;

export interface ResourceSearchResult {
  resources: StackitResource[];
  totalCount: number;
  typeAggregations: AggregationItem[];
  regionAggregations: AggregationItem[];
  statusAggregations: AggregationItem[];
  projectAggregations?: AggregationItem[];
  aggregations?: AggregationItem[];
}
export interface StorageGrant {
  grantee?: string;
  granteeType?: string;
  permission?: string;
}

export interface StorageAcl {
  owner?: string;
  ownerId?: string;
  grants?: StorageGrant[];
}

export interface StorageRetention {
  mode?: string;
  retentionDays?: number;
  defaultRetentionSet?: boolean;
  projectMaxRetentionDays?: number;
}

export interface StorageResourceData {
  storageClass?: string;
  objectLockEnabled?: boolean;
  urlPathStyle?: string;
  urlVirtualHostedStyle?: string;
  isPublic?: boolean | null;
  publicAccessType?: string;
  bucketPolicy?: string;
  acl?: StorageAcl;
  retention?: StorageRetention;
  securityFindings?: string[];
  [key: string]: any;
}

export interface VmDiskResourceData {
  sizeGb?: number;
  performanceClass?: string;
  availabilityZone?: string;
  bootable?: boolean;
  encrypted?: boolean;
  sourceType?: string;
  sourceId?: string;
  attached?: boolean;
  attachmentStatus?: string;
  serverId?: string;
  serverName?: string;
  bootVolume?: boolean;
  [key: string]: any;
}

export interface S3AccessKeyResourceData {
  identityType?: string;
  authScheme?: string;
  authFlow?: string;
  keyId?: string;
  displayName?: string;
  credentialsGroupId?: string;
  credentialsGroupName?: string;
  credentialsGroupUrn?: string;
  region?: string;
  expires?: string;
  expired?: boolean;
  [key: string]: any;
}

export interface PublicIpHistoryRecord {
  ip: string;
  firstSeen: string;
  lastSeen: string;
  active: boolean;
}

export interface PublicIpResourceData {
  ip?: string;
  attached?: boolean;
  networkInterfaceId?: string;
  serverId?: string;
  serverName?: string;
  [key: string]: any;
}

export interface ComputeResourceData {
  machineType?: string;
  powerStatus?: string;
  availabilityZone?: string;
  bootVolumeId?: string;
  bootVolumeDeleteOnTermination?: boolean;
  attachedVolumes?: string[];
  imageId?: string;
  keypairName?: string;
  securityGroups?: string[];
  ipAddresses?: string[];
  publicIps?: string[];
  publicIpHistory?: PublicIpHistoryRecord[];
  launchedAt?: string;
  [key: string]: any;
}

export interface DnsRecordSet {
  id?: string;
  name?: string;
  type?: string;
  ttl?: number;
  records?: string[];
  comment?: string;
  active?: boolean;
  state?: string;
  matchedPublicIpId?: string;
  matchedServerId?: string;
  matchedServerName?: string;
  [key: string]: any;
}

export interface DnsZoneResourceData {
  zoneId?: string;
  name?: string;
  dnsName?: string;
  zoneType?: string;
  visibility?: string;
  isReverseZone?: boolean;
  active?: boolean;
  primaryNameServer?: string;
  contactEmail?: string;
  defaultTTL?: number;
  recordCount?: number;
  acl?: string;
  description?: string;
  recordSetsSummary?: Record<string, number>;
  recordSets?: DnsRecordSet[];
  [key: string]: any;
}

export interface DnsRecordSetResourceData {
  recordSetId?: string;
  zoneId?: string;
  zoneName?: string;
  recordType?: string;
  ttl?: number;
  records?: string[];
  comment?: string;
  active?: boolean;
  state?: string;
  matchedPublicIpId?: string;
  matchedServerId?: string;
  matchedServerName?: string;
  [key: string]: any;
}

export interface DatabaseResourceData {
  instanceId?: string;
  name?: string;
  engine?: string;
  flavor?: string;
  flavorDescription?: string;
  cpu?: number;
  memory?: number;
  planId?: string;
  version?: string;
  storage?: number;
  storageClass?: string;
  replicas?: number;
  status?: string;
  host?: string;
  port?: number;
  accessScope?: string;
  backupSchedule?: string;
  acls?: string[];
  cfGuid?: string;
  cfSpaceGuid?: string;
  cfOrganizationGuid?: string;
  dashboardUrl?: string;
  created?: string;
  updated?: string;
  labels?: Record<string, string>;
  options?: Record<string, any>;
  [key: string]: any;
}

export interface SkeNodepool {
  name?: string;
  machineType?: string;
  osName?: string;
  osVersion?: string;
  minimum?: number;
  maximum?: number;
  maxSurge?: number;
  maxUnavailable?: number;
  volumeType?: string;
  volumeSize?: number;
  availabilityZones?: string[];
  cri?: string;
  allowSystemComponents?: boolean;
  labels?: Record<string, string>;
  taints?: Record<string, any>[];
  [key: string]: any;
}

export interface SkeHibernationSchedule {
  start?: string;
  end?: string;
  timezone?: string;
  [key: string]: any;
}

export interface SkeClusterResourceData {
  clusterId?: string;
  name?: string;
  kubernetesVersion?: string;
  allowPrivilegedContainers?: boolean;
  status?: string;
  rawAggregatedStatus?: string;
  hibernated?: boolean;
  creationTime?: string;
  statusError?: string;
  nodepoolCount?: number;
  minNodesTotal?: number;
  maxNodesTotal?: number;
  availabilityZones?: string[];
  nodepools?: SkeNodepool[];
  autoUpdateKubernetes?: boolean;
  autoUpdateMachineImage?: boolean;
  maintenanceStart?: string;
  maintenanceEnd?: string;
  hibernationSchedules?: SkeHibernationSchedule[];
  aclEnabled?: boolean;
  allowedCidrs?: string[];
  observabilityEnabled?: boolean;
  observabilityInstanceId?: string;
  dnsEnabled?: boolean;
  dnsZones?: string[];
  networkId?: string;
  matchedVpcName?: string;
  controlPlaneAccessScope?: string;
  egressAddressRanges?: string[];
  podAddressRanges?: string[];
  labels?: Record<string, string>;
  securityFindings?: string[];
  [key: string]: any;
}

export type AccessStatus = 'ACCESSIBLE' | 'ACCESS_DENIED' | 'SERVICE_NOT_ENABLED' | 'NOT_CHECKED';

export interface AccessIssueRecord {
  projectId: string;
  projectName: string;
  resourceType: string;
  region: string;
  status: AccessStatus;
  statusCode?: number;
  errorMessage?: string;
  lastChecked?: string;
}

export interface ProjectAccessMatrixRow {
  projectId: string;
  projectName: string;
  statuses: Record<string, AccessStatus>;
  /** Per-region breakdown per resource type (region → status); distinguishes project/region. */
  regionStatuses?: Record<string, Record<string, AccessStatus>>;
  hasAccessIssues: boolean;
}

export interface AccessIssuesSummary {
  totalIssues: number;
  totalProjectsChecked: number;
  affectedProjectsCount: number;
  matrix: ProjectAccessMatrixRow[];
  issues: AccessIssueRecord[];
}

