import { TestBed } from '@angular/core/testing';
import { App } from './app';
import { signal, computed } from '@angular/core';
import { ResourceService } from './services/resource.service';
import { AuthService } from './services/auth.service';
import { AuthStatus } from './models/auth.model';
import { of, throwError } from 'rxjs';
import { provideHttpClient, HttpErrorResponse } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { StackitResource, ProjectAccessMatrixRow } from './models/resource.model';
import { vi } from 'vitest';

describe('App', () => {
  let mockResourceService: any;
  let mockAuthStatusSignal: ReturnType<typeof signal<AuthStatus | null>>;
  let mockSessionExpiredSignal: ReturnType<typeof signal<boolean>>;
  let mockAuthService: any;
  const mockResources: StackitResource[] = [
    {
      id: '11111111-1111-1111-1111-111111111111',
      resourceId: 'vm-1',
      name: 'prod-vm-1',
      type: 'compute',
      status: 'active',
      region: 'eu-central-1',
      projectId: 'proj-1',
      tags: { env: 'prod' },
      data: {}
    },
    {
      id: '22222222-2222-2222-2222-222222222222',
      resourceId: 'invoice-1',
      name: 'invoice-2026-08',
      type: 'billing',
      status: 'paid',
      region: 'eu-central-1',
      projectId: 'proj-1',
      data: { amount: 150.50, currency: 'EUR' }
    }
  ];

  const mockSearchResult = {
    resources: mockResources,
    totalCount: 2,
    typeAggregations: [
      { key: 'VMs', count: 1 },
      { key: 'Invoices', count: 1 }
    ],
    regionAggregations: [
      { key: 'eu-central-1', count: 2 }
    ],
    statusAggregations: [
      { key: 'ACTIVE', count: 1 },
      { key: 'PAID', count: 1 }
    ],
    projectAggregations: [
      { key: 'Production Project', count: 2 }
    ],
    aggregations: [
      { key: 'VMs', count: 1 },
      { key: 'Invoices', count: 1 }
    ]
  };

  beforeEach(async () => {
    mockResourceService = {
      getResources: vi.fn().mockReturnValue(of(mockSearchResult)),
      getBillingSummary: vi.fn().mockReturnValue(of([
        { id: 'proj-abc', name: 'proj-abc-name', type: 'Project', amount: 200.0, currency: 'EUR' },
        { id: 'org-123', name: 'Organization', type: 'Organization', amount: 1000.0, currency: 'EUR' }
      ])),
      getAccessIssues: vi.fn().mockReturnValue(of({
        totalIssues: 0,
        totalProjectsChecked: 1,
        affectedProjectsCount: 0,
        matrix: [
          {
            projectId: 'proj-1',
            projectName: 'Production Project',
            statuses: { compute: 'ACCESSIBLE', storage: 'ACCESSIBLE' },
            hasAccessIssues: false
          }
        ],
        issues: []
      }))
    };

    if (typeof window !== 'undefined' && window.history) {
      window.history.replaceState(null, '', '/');
    }

    mockAuthStatusSignal = signal<AuthStatus | null>({
      authEnabled: false,
      authenticated: false,
      providerName: null,
      user: null,
    });
    mockSessionExpiredSignal = signal<boolean>(false);
    mockAuthService = {
      authStatus: mockAuthStatusSignal,
      sessionExpired: mockSessionExpiredSignal,
      isAuthEnabled: computed(() => mockAuthStatusSignal()?.authEnabled === true),
      isAuthenticated: computed(() => mockAuthStatusSignal()?.authenticated === true),
      requiresLogin: computed(() => {
        const status = mockAuthStatusSignal();
        return !!status && status.authEnabled && !status.authenticated;
      }),
      currentUser: computed(() => mockAuthStatusSignal()?.user ?? null),
      providerName: computed(() => mockAuthStatusSignal()?.providerName || 'Single Sign-On'),
      loadAuthStatus: vi.fn().mockImplementation(() => of(mockAuthStatusSignal())),
      login: vi.fn(),
      logout: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [App, NoopAnimationsModule],
      providers: [
        { provide: ResourceService, useValue: mockResourceService },
        { provide: AuthService, useValue: mockAuthService },
        provideHttpClient(),
        provideHttpClientTesting()
      ]
    }).compileComponents();
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  it('should load resources from service on init', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    expect(mockResourceService.getResources).toHaveBeenCalled();
    expect(fixture.componentInstance.resources().length).toBe(2);
  });

  it('should render the header banner', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const header = compiled.querySelector('.header-title');
    expect(header?.textContent).toContain('StackIT Resource Explorer');
  });

  it('should render "by landvoigt-it.com" link right before the cloud icon in the header', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const link = compiled.querySelector('.header-by-link') as HTMLAnchorElement;
    expect(link).toBeTruthy();
    expect(link.textContent?.trim()).toBe('by landvoigt-it.com');
    expect(link.getAttribute('href')).toBe('https://www.landvoigt-it.com');
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toContain('noopener');

    const header = compiled.querySelector('.header');
    const headerChildren = Array.from(header?.children || []);
    const linkIndex = headerChildren.indexOf(link);
    const cloudIcon = header?.querySelector('mat-icon');
    const cloudIconIndex = headerChildren.indexOf(cloudIcon!);
    expect(linkIndex).toBeGreaterThan(-1);
    expect(cloudIconIndex).toBe(linkIndex + 1);
  });

  it('should render search input and button', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const searchInput = compiled.querySelector('.search-input');
    const searchButton = compiled.querySelector('.search-button');
    expect(searchInput).toBeTruthy();
    expect(searchButton).toBeTruthy();
  });

  it('should render the two-column dashboard layout', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const leftColumn = compiled.querySelector('.left-column');
    const rightColumn = compiled.querySelector('.right-column');
    expect(leftColumn).toBeTruthy();
    expect(rightColumn).toBeTruthy();
  });

  it('should render resource detailed properties in the right column list', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const resourceCards = compiled.querySelectorAll('.resource-card');
    expect(resourceCards.length).toBe(2);

    const firstCardText = resourceCards[0].textContent;
    expect(firstCardText).toContain('prod-vm-1');
    expect(firstCardText).toContain('eu01 (Germany)');
    expect(firstCardText).toContain('proj-1');
  });

  it('should render billing details for billing resource types', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const billingHighlight = compiled.querySelector('.billing-highlight');
    expect(billingHighlight).toBeTruthy();
    expect(billingHighlight?.textContent).toContain('150.5 EUR');
  });

  it('should display stacked summary aggregations grouped by type, region, and state', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const app = fixture.componentInstance;
    
    expect(app.typeAggregations().length).toBe(2);
    expect(app.typeAggregations()).toContainEqual({ key: 'VMs', count: 1 });
    expect(app.typeAggregations()).toContainEqual({ key: 'Invoices', count: 1 });

    expect(app.regionAggregations().length).toBe(1);
    expect(app.regionAggregations()).toContainEqual({ key: 'eu-central-1', count: 2 });

    expect(app.statusAggregations().length).toBe(2);
    expect(app.statusAggregations()).toContainEqual({ key: 'ACTIVE', count: 1 });
    expect(app.statusAggregations()).toContainEqual({ key: 'PAID', count: 1 });

    expect(app.projectAggregations().length).toBe(1);
    expect(app.projectAggregations()).toContainEqual({ key: 'Production Project', count: 2 });

    const compiled = fixture.nativeElement as HTMLElement;
    const sectionTitles = compiled.querySelectorAll('.agg-section-title');
    expect(sectionTitles.length).toBe(4);
    expect(sectionTitles[0].textContent).toContain('By Resource Type');
    expect(sectionTitles[1].textContent).toContain('By Project');
    expect(sectionTitles[2].textContent).toContain('By Region');
    expect(sectionTitles[3].textContent).toContain('By State');

    const aggContent = compiled.querySelector('.left-column .agg-content');
    expect(aggContent).toBeTruthy();

    const aggItems = compiled.querySelectorAll('.agg-item');
    expect(aggItems.length).toBe(6);
  });

  it('should display "No projects found." when projectAggregations is empty', () => {
    mockResourceService.getResources.mockReturnValue(of({
      resources: [],
      totalCount: 0,
      typeAggregations: [],
      regionAggregations: [],
      statusAggregations: [],
      projectAggregations: []
    }));

    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;

    const noDataElements = compiled.querySelectorAll('.no-data');
    const noDataTexts = Array.from(noDataElements).map(el => el.textContent?.trim());
    expect(noDataTexts).toContain('No projects found.');
  });

  it('should query backend resources when Search is executed', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const app = fixture.componentInstance;

    mockResourceService.getResources.mockClear();
    app.searchString.set('invoice');
    app.onSearch();
    fixture.detectChanges();
    expect(mockResourceService.getResources).toHaveBeenCalledWith('invoice');
  });

  it('should reload all resources when search input is cleared after a search', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const app = fixture.componentInstance;

    app.activeSearchQuery.set('previous');
    mockResourceService.getResources.mockClear();
    app.onSearchStringChange('');
    fixture.detectChanges();
    expect(mockResourceService.getResources).toHaveBeenCalledWith(undefined);
  });

  it('should render mat-tab-group with three tabs', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const tabGroup = compiled.querySelector('mat-tab-group');
    expect(tabGroup).toBeTruthy();

    const tabs = compiled.querySelectorAll('.mdc-tab');
    expect(tabs.length).toBe(3);
    expect(tabs[0].textContent).toContain('Resource Explorer');
    expect(tabs[1].textContent).toContain('Billing Summary');
    expect(tabs[2].textContent).toContain('Access Issues');
  });

  it('should render the billing summary table with aggregated data', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const app = fixture.componentInstance;
    
    // Check initialized call
    expect(mockResourceService.getBillingSummary).toHaveBeenCalled();

    // Verify billing summary is set in the component signal/property
    expect(app.billingSummary().length).toBe(2);

    // Switch active tab to 1 (Billing Summary) to trigger lazy rendering of tab content
    app.selectedIndex.set(1);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const table = compiled.querySelector('.billing-table');
    expect(table).toBeTruthy();

    const rows = compiled.querySelectorAll('.billing-table-row');
    expect(rows.length).toBe(2);
    // Row 0 must be Organization
    expect(rows[0].textContent).toContain('Organization');
    expect(rows[0].textContent).toContain('1,000.00 EUR');
    expect(rows[0].classList).toContain('org-row');
    // Row 1 must be Project
    expect(rows[1].textContent).toContain('proj-abc-name');
    expect(rows[1].textContent).toContain('Project');
    expect(rows[1].textContent).toContain('200.00 EUR');
  });

  it('should sort Organization in first row and projects ordered by costs descending', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;

    mockResourceService.getBillingSummary.mockReturnValue(of([
      { id: 'proj-low', name: 'low-cost-proj', type: 'Project', amount: 50.0, currency: 'EUR' },
      { id: 'proj-high', name: 'high-cost-proj', type: 'Project', amount: 800.0, currency: 'EUR' },
      { id: 'org-1', name: 'Organization', type: 'Organization', amount: 1250.0, currency: 'EUR' },
      { id: 'proj-mid', name: 'mid-cost-proj', type: 'Project', amount: 350.0, currency: 'EUR' }
    ]));

    app.loadBillingSummary();
    app.selectedIndex.set(1);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const rows = compiled.querySelectorAll('.billing-table-row');
    expect(rows.length).toBe(4);

    // Row 0: Organization
    expect(rows[0].textContent).toContain('Organization');
    expect(rows[0].textContent).toContain('1,250.00 EUR');
    expect(rows[0].classList).toContain('org-row');

    // Row 1: Highest cost project (800 EUR)
    expect(rows[1].textContent).toContain('high-cost-proj');
    expect(rows[1].textContent).toContain('800.00 EUR');

    // Row 2: Medium cost project (350 EUR)
    expect(rows[2].textContent).toContain('mid-cost-proj');
    expect(rows[2].textContent).toContain('350.00 EUR');

    // Row 3: Lowest cost project (50 EUR)
    expect(rows[3].textContent).toContain('low-cost-proj');
    expect(rows[3].textContent).toContain('50.00 EUR');
  });

  describe('Header Error Message Display', () => {
    it('should not display error banner when no errors occur', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;
      const errorBanner = compiled.querySelector('.header-error-banner');
      expect(errorBanner).toBeNull();
    });

    it('should display error banner below the "StackIT Resource Explorer" header when backend is not reachable (status 0)', () => {
      mockResourceService.getResources.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' }))
      );

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const header = compiled.querySelector('.header');
      expect(header).toBeTruthy();

      const errorBanner = compiled.querySelector('.header-error-banner');
      expect(errorBanner).toBeTruthy();
      expect(errorBanner?.textContent).toContain('Backend service is not reachable');

      // Verify it is positioned below the "StackIT Resource Explorer" header in the DOM
      const appContainer = compiled.querySelector('.app-container');
      const containerChildren = Array.from(appContainer?.children || []);
      const headerIndex = containerChildren.findIndex((el) => el.classList.contains('header'));
      const bannerIndex = containerChildren.findIndex((el) => el.classList.contains('header-error-banner'));
      expect(headerIndex).toBeGreaterThanOrEqual(0);
      expect(bannerIndex).toBeGreaterThan(headerIndex);
    });

    it('should display error message returned from backend (e.g. status 400 Bad Request)', () => {
      mockResourceService.getResources.mockReturnValue(
        throwError(() => new HttpErrorResponse({
          status: 400,
          statusText: 'Bad Request',
          error: { error: 'Invalid search query syntax' }
        }))
      );

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const errorText = compiled.querySelector('.header-error-text');
      expect(errorText?.textContent).toContain('Invalid search query syntax');
    });

    it('should display error banner when loadBillingSummary fails', () => {
      mockResourceService.getBillingSummary.mockReturnValue(
        throwError(() => new HttpErrorResponse({
          status: 500,
          statusText: 'Internal Server Error',
          error: { message: 'Database connection failed' }
        }))
      );

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const errorBanner = compiled.querySelector('.header-error-banner');
      expect(errorBanner).toBeTruthy();
      expect(errorBanner?.textContent).toContain('Database connection failed');
    });

    it('should dismiss error banner when close button is clicked', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.errorMessage.set('Temporary backend error');
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      let errorBanner = compiled.querySelector('.header-error-banner');
      expect(errorBanner).toBeTruthy();

      const closeButton = compiled.querySelector('.header-error-close') as HTMLButtonElement;
      expect(closeButton).toBeTruthy();
      closeButton.click();
      fixture.detectChanges();

      errorBanner = compiled.querySelector('.header-error-banner');
      expect(errorBanner).toBeNull();
      expect(app.errorMessage()).toBeNull();
    });

    it('should dismiss error banner when clearError method is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.errorMessage.set('Something went wrong');
      fixture.detectChanges();

      app.clearError();
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.header-error-banner')).toBeNull();
      expect(app.errorMessage()).toBeNull();
    });

    it('should clear error banner when a subsequent search succeeds', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      // First trigger an error during search
      mockResourceService.getResources.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 0 }))
      );
      app.searchString.set('faulty');
      app.onSearch();
      fixture.detectChanges();

      expect(app.errorMessage()).toContain('Backend service is not reachable');
      let compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.header-error-banner')).toBeTruthy();

      // Now recover: search succeeds
      mockResourceService.getResources.mockReturnValue(of(mockSearchResult));
      app.searchString.set('valid');
      app.onSearch();
      fixture.detectChanges();

      expect(app.errorMessage()).toBeNull();
      compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.header-error-banner')).toBeNull();
    });
  });

  describe('formatTypeLabel', () => {
    it('should format resource types with clean human-readable labels', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      expect(app.formatTypeLabel('compute')).toBe('VMs');
      expect(app.formatTypeLabel('vm')).toBe('VMs');
      expect(app.formatTypeLabel('storage')).toBe('Buckets');
      expect(app.formatTypeLabel('vmdisks')).toBe('VM Disks');
      expect(app.formatTypeLabel('disk')).toBe('VM Disks');
      expect(app.formatTypeLabel('volume')).toBe('VM Disks');
      expect(app.formatTypeLabel('network-vpc')).toBe('VPCs');
      expect(app.formatTypeLabel('network')).toBe('Load Balancers');
      expect(app.formatTypeLabel('billing')).toBe('Invoices');
      expect(app.formatTypeLabel('billing-org')).toBe('Invoices');
      expect(app.formatTypeLabel('iam')).toBe('IAM Policies');
      expect(app.formatTypeLabel('')).toBe('Unknown');
      expect(app.formatTypeLabel('database')).toBe('Databases');
      expect(app.formatTypeLabel('dns-zone')).toBe('DNS Zones');
      expect(app.formatTypeLabel('dns')).toBe('DNS Zones');
      expect(app.formatTypeLabel('dnszone')).toBe('DNS Zones');
      expect(app.formatTypeLabel('dnszones')).toBe('DNS Zones');
      expect(app.formatTypeLabel('dns-record-set')).toBe('DNS Record Sets');
      expect(app.formatTypeLabel('dns-record')).toBe('DNS Record Sets');
      expect(app.formatTypeLabel('dnsrecordset')).toBe('DNS Record Sets');
    });
  });

  describe('Token Flow (Deprecated) support', () => {
    it('should correctly identify deprecated token flow resources via isTokenFlowDeprecated', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      const deprecatedResource: StackitResource = {
        id: 'sa-1',
        resourceId: 'sa-1',
        name: 'legacy-sa@sa.stackit.cloud',
        type: 'iam',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          authScheme: 'Token Flow (Deprecated)',
          deprecated: true,
          legacyModel: 'The legacy model where a long-lived, static API secret acted directly as a bearer token.'
        }
      };

      const modernResource: StackitResource = {
        id: 'sa-2',
        resourceId: 'sa-2',
        name: 'modern-sa@sa.stackit.cloud',
        type: 'iam',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          authScheme: 'Key Flow (RSA_2048)',
          deprecated: false
        }
      };

      const oidcUser: StackitResource = {
        id: 'u-1',
        resourceId: 'u-1',
        name: 'user@stackit.de',
        type: 'iam',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          authScheme: 'OIDC / Enterprise SSO'
        }
      };

      expect(app.isTokenFlowDeprecated(deprecatedResource)).toBe(true);
      expect(app.isTokenFlowDeprecated(modernResource)).toBe(false);
      expect(app.isTokenFlowDeprecated(oidcUser)).toBe(false);
    });

    it('should toggle search query when filterTokenFlow is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterTokenFlow();
      expect(app.searchString()).toBe('Token Flow');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('Token Flow');

      // Toggle off
      app.filterTokenFlow();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should render the Token Flow (red) and Key Flow (orange) filter buttons in order in the UI', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;
      const buttons = compiled.querySelectorAll('.filter-chip-btn');
      expect(buttons.length).toBe(5);

      // First button is Token Flow in red
      expect(buttons[0].classList).toContain('tokenflow-filter-btn');
      expect(buttons[0].textContent).toContain('Token Flow');

      // Second button is Key Flow in orange
      expect(buttons[1].classList).toContain('keyflow-filter-btn');
      expect(buttons[1].textContent).toContain('Key Flow');

      // Third button is Public Buckets in red/alert
      expect(buttons[2].classList).toContain('public-filter-btn');
      expect(buttons[2].textContent).toContain('Public Buckets');

      // Fourth button is Unattached Disks in amber/warning
      expect(buttons[3].classList).toContain('unattached-filter-btn');
      expect(buttons[3].textContent).toContain('Unattached Disks');

      // Fifth button is Unattached IPs in amber/warning
      expect(buttons[4].classList).toContain('unattached-ip-filter-btn');
      expect(buttons[4].textContent).toContain('Unattached IPs');
    });

    it('should render deprecated warning chip on resources using Token Flow (Deprecated)', () => {
      const deprecatedSa: StackitResource = {
        id: 'sa-111',
        resourceId: 'legacy-sa@sa.stackit.cloud',
        name: 'legacy-sa@sa.stackit.cloud',
        type: 'iam',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          authScheme: 'Token Flow (Deprecated)',
          deprecated: true,
          legacyModel: 'The legacy model where a long-lived, static API secret acted directly as a bearer token.'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [deprecatedSa],
        totalCount: 1,
        typeAggregations: [{ key: 'IAM Policies', count: 1 }],
        regionAggregations: [{ key: 'global', count: 1 }],
        statusAggregations: [{ key: 'ACTIVE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const chip = compiled.querySelector('.deprecated-chip');
      expect(chip).toBeTruthy();
      expect(chip?.textContent).toContain('Token Flow (Deprecated)');
    });

    it('should toggle search query when filterKeyFlow is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterKeyFlow();
      expect(app.searchString()).toBe('Key Flow');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('Key Flow');

      // Toggle off
      app.filterKeyFlow();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should render the Key Flow filter button in the UI', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;
      const keyFlowBtn = compiled.querySelector('.keyflow-filter-btn');
      expect(keyFlowBtn).toBeTruthy();
      expect(keyFlowBtn?.textContent).toContain('Key Flow');
    });

    it('should toggle search query when filterS3Keys is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterS3Keys();
      expect(app.searchString()).toBe('S3 Access Key');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('S3 Access Key');

      // Toggle off
      app.filterS3Keys();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should toggle search query when filterDnsZones is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterDnsZones();
      expect(app.searchString()).toBe('dns-zone');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('dns-zone');

      // Toggle off
      app.filterDnsZones();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should toggle search query when filterDatabases is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterDatabases();
      expect(app.searchString()).toBe('database');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('database');

      // Toggle off
      app.filterDatabases();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });
  });

  describe('S3 Storage Badges, Quick Filter and Policy Viewer', () => {
    it('should render Public badge (red) and Private badge (green) for storage buckets', () => {
      const publicBucket: StackitResource = {
        id: 'bucket-pub',
        resourceId: 'public-data',
        name: 'public-data',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          isPublic: true,
          publicAccessType: 'PUBLIC_READ'
        }
      };

      const privateBucket: StackitResource = {
        id: 'bucket-priv',
        resourceId: 'private-data',
        name: 'private-data',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          isPublic: false,
          publicAccessType: 'NOT_PUBLIC'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [publicBucket, privateBucket],
        totalCount: 2,
        typeAggregations: [{ key: 'Buckets', count: 2 }],
        regionAggregations: [{ key: 'eu01', count: 2 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 2 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const publicBadge = compiled.querySelector('.public-badge');
      expect(publicBadge).toBeTruthy();
      expect(publicBadge?.textContent).toContain('Public');

      const privateBadge = compiled.querySelector('.private-badge');
      expect(privateBadge).toBeTruthy();
      expect(privateBadge?.textContent).toContain('Private');
    });

    it('should render UNKNOWN orange badge when isPublic is null or publicAccessType is UNKNOWN', () => {
      const unknownBucket: StackitResource = {
        id: 'bucket-unk',
        resourceId: 'unknown-access-data',
        name: 'unknown-access-data',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          isPublic: null,
          publicAccessType: 'UNKNOWN',
          securityFindings: ['ACL_NOT_ACCESSIBLE']
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [unknownBucket],
        totalCount: 1,
        typeAggregations: [{ key: 'Buckets', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const unknownBadge = compiled.querySelector('.unknown-badge');
      expect(unknownBadge).toBeTruthy();
      expect(unknownBadge?.textContent).toContain('UNKNOWN');

      const unknownIcon = unknownBadge?.querySelector('.chip-unknown-icon');
      expect(unknownIcon).toBeTruthy();
      expect(unknownIcon?.textContent).toContain('help_outline');
    });

    it('should display unreadable ACL notice when policy details are expanded and acl is null', () => {
      const bucketWithoutAcl: StackitResource = {
        id: 'bucket-no-acl',
        resourceId: 'no-acl-bucket',
        name: 'no-acl-bucket',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          isPublic: null,
          publicAccessType: 'UNKNOWN',
          securityFindings: ['ACL_NOT_ACCESSIBLE']
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [bucketWithoutAcl],
        totalCount: 1,
        typeAggregations: [{ key: 'Buckets', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;
      const compiled = fixture.nativeElement as HTMLElement;

      app.togglePolicyDetails('bucket-no-acl');
      fixture.detectChanges();

      const policyDetails = compiled.querySelector('.bucket-policy-details');
      expect(policyDetails).toBeTruthy();
      expect(policyDetails?.textContent).toContain('ACL data could not be read');
      expect(policyDetails?.textContent).toContain('ACL_NOT_ACCESSIBLE');
    });

    it('should render Compliance Lock badge if retention mode is set', () => {
      const lockedBucket: StackitResource = {
        id: 'bucket-lock',
        resourceId: 'locked-data',
        name: 'locked-data',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          retention: {
            mode: 'COMPLIANCE',
            retentionDays: 90,
            defaultRetentionSet: true
          }
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [lockedBucket],
        totalCount: 1,
        typeAggregations: [{ key: 'Buckets', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const retentionBadge = compiled.querySelector('.retention-badge');
      expect(retentionBadge).toBeTruthy();
      expect(retentionBadge?.textContent).toContain('COMPLIANCE');
    });

    it('should render Public Buckets filter button and toggle filter', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;
      const compiled = fixture.nativeElement as HTMLElement;

      const publicBtn = compiled.querySelector('.public-filter-btn') as HTMLButtonElement;
      expect(publicBtn).toBeTruthy();
      expect(publicBtn.textContent).toContain('Public Buckets');

      // Click to filter
      app.filterPublicBuckets();
      expect(app.searchString()).toBe('is-public: true');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('is-public: true');

      // Click again to toggle off
      app.filterPublicBuckets();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should expand and collapse policy & ACL details when toggle button is clicked', () => {
      const bucketWithPolicy: StackitResource = {
        id: 'bucket-policy-1',
        resourceId: 'policy-bucket',
        name: 'policy-bucket',
        type: 'storage',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          isPublic: true,
          bucketPolicy: '{"Version":"2012-10-17","Statement":[]}',
          acl: {
            owner: 'test-owner',
            grants: [
              { grantee: 'http://acs.amazonaws.com/groups/global/AllUsers', permission: 'READ' }
            ]
          },
          securityFindings: ['PUBLIC_READ_VIA_POLICY', 'MISSING_TLS_ENFORCEMENT']
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [bucketWithPolicy],
        totalCount: 1,
        typeAggregations: [{ key: 'Buckets', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;
      const compiled = fixture.nativeElement as HTMLElement;

      // Initially details are collapsed
      let policyDetails = compiled.querySelector('.bucket-policy-details');
      expect(policyDetails).toBeNull();

      // Toggle open
      app.togglePolicyDetails('bucket-policy-1');
      fixture.detectChanges();

      policyDetails = compiled.querySelector('.bucket-policy-details');
      expect(policyDetails).toBeTruthy();
      expect(policyDetails?.textContent).toContain('test-owner');
      expect(policyDetails?.textContent).toContain('AllUsers');
      expect(policyDetails?.textContent).toContain('PUBLIC_READ_VIA_POLICY');
      expect(policyDetails?.textContent).toContain('Version');

      // Toggle close
      app.togglePolicyDetails('bucket-policy-1');
      fixture.detectChanges();
      policyDetails = compiled.querySelector('.bucket-policy-details');
      expect(policyDetails).toBeNull();
    });
  });

  describe('VM Disks Attachment Badges and Quick Filter', () => {
    it('should correctly detect unattached and attached disks via isDiskAttached and isDiskUnattached', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      const unattachedDisk: StackitResource = {
        id: 'vol-1',
        resourceId: 'vol-1',
        name: 'orphan-disk',
        type: 'vmdisks',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          attached: false,
          attachmentStatus: 'UNATTACHED',
          sizeGb: 50
        }
      };

      const attachedDisk: StackitResource = {
        id: 'vol-2',
        resourceId: 'vol-2',
        name: 'boot-disk-vm1',
        type: 'vmdisks',
        status: 'IN_USE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          attached: true,
          attachmentStatus: 'ATTACHED',
          serverId: 'srv-1',
          serverName: 'web-server-prod',
          bootVolume: true,
          sizeGb: 100
        }
      };

      const computeVm: StackitResource = {
        id: 'vm-1',
        resourceId: 'vm-1',
        name: 'web-server-prod',
        type: 'compute',
        status: 'ACTIVE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {}
      };

      expect(app.isDiskUnattached(unattachedDisk)).toBe(true);
      expect(app.isDiskAttached(unattachedDisk)).toBe(false);

      expect(app.isDiskAttached(attachedDisk)).toBe(true);
      expect(app.isDiskUnattached(attachedDisk)).toBe(false);

      // Non-disk resource should return false for both
      expect(app.isDiskAttached(computeVm)).toBe(false);
      expect(app.isDiskUnattached(computeVm)).toBe(false);
    });

    it('should toggle search query when filterUnattachedDisks is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterUnattachedDisks();
      expect(app.searchString()).toBe('unattached vmdisks');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('unattached vmdisks');

      // Toggle off
      app.filterUnattachedDisks();
      expect(app.searchString()).toBe('');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('');
    });

    it('should render Unattached badge on unattached disk resources in UI', () => {
      const unattachedDisk: StackitResource = {
        id: 'vol-idle',
        resourceId: 'vol-idle',
        name: 'idle-data-volume',
        type: 'vmdisks',
        status: 'AVAILABLE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          attached: false,
          attachmentStatus: 'UNATTACHED',
          sizeGb: 200
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [unattachedDisk],
        totalCount: 1,
        typeAggregations: [{ key: 'VM Disks', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const unattachedBadge = compiled.querySelector('.unattached-badge');
      expect(unattachedBadge).toBeTruthy();
      expect(unattachedBadge?.textContent).toContain('Unattached');
      expect(compiled.querySelector('.attached-badge')).toBeNull();
    });

    it('should render Attached badge with server name on attached disk resources in UI', () => {
      const attachedDisk: StackitResource = {
        id: 'vol-attached',
        resourceId: 'vol-attached',
        name: 'attached-data-volume',
        type: 'vmdisks',
        status: 'IN_USE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          attached: true,
          attachmentStatus: 'ATTACHED',
          serverId: 'srv-99',
          serverName: 'database-server-1',
          bootVolume: false,
          sizeGb: 500
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [attachedDisk],
        totalCount: 1,
        typeAggregations: [{ key: 'VM Disks', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'IN_USE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const attachedBadge = compiled.querySelector('.attached-badge');
      expect(attachedBadge).toBeTruthy();
      expect(attachedBadge?.textContent).toContain('Attached: database-server-1');
      expect(compiled.querySelector('.unattached-badge')).toBeNull();
    });

    it('should render Boot Disk badge when bootVolume is true', () => {
      const bootDisk: StackitResource = {
        id: 'vol-boot',
        resourceId: 'vol-boot',
        name: 'boot-volume-srv1',
        type: 'vmdisks',
        status: 'IN_USE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          attached: true,
          attachmentStatus: 'ATTACHED',
          serverId: 'srv-1',
          serverName: 'app-server',
          bootVolume: true,
          sizeGb: 64
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [bootDisk],
        totalCount: 1,
        typeAggregations: [{ key: 'VM Disks', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'IN_USE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const bootBadge = compiled.querySelector('.boot-badge');
      expect(bootBadge).toBeTruthy();
      expect(bootBadge?.textContent).toContain('Boot Disk');
    });
  });

  describe('S3 Access Key Badges and Expiration', () => {
    it('should correctly identify active and expired S3 access key resources', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      const activeKey: StackitResource = {
        id: 's3-key-1',
        resourceId: 'SGKH123',
        name: 'backup-agent-s3-key',
        type: 'iam',
        status: 'ACTIVE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          identityType: 'S3 Access Key',
          authScheme: 'S3 HMAC Key',
          credentialsGroupName: 'backup-credentials',
          expired: false
        }
      };

      const expiredKey: StackitResource = {
        id: 's3-key-2',
        resourceId: 'SGKH456',
        name: 'legacy-backup-key',
        type: 'iam',
        status: 'EXPIRED',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          identityType: 'S3 Access Key',
          authScheme: 'S3 HMAC Key',
          credentialsGroupName: 'legacy-credentials',
          expired: true
        }
      };

      const regularIam: StackitResource = {
        id: 'user-1',
        resourceId: 'user-1',
        name: 'alice@landvoigt-it.com',
        type: 'iam',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          identityType: 'User'
        }
      };

      expect(app.isS3AccessKey(activeKey)).toBe(true);
      expect(app.isS3AccessKeyExpired(activeKey)).toBe(false);

      expect(app.isS3AccessKey(expiredKey)).toBe(true);
      expect(app.isS3AccessKeyExpired(expiredKey)).toBe(true);

      expect(app.isS3AccessKey(regularIam)).toBe(false);
      expect(app.isS3AccessKeyExpired(regularIam)).toBe(false);
    });

    it('should render S3 Key badge with credentials group name on active S3 key card', () => {
      const activeKey: StackitResource = {
        id: 's3-key-1',
        resourceId: 'SGKH123',
        name: 'backup-pipeline-s3',
        type: 'iam',
        status: 'ACTIVE',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          identityType: 'S3 Access Key',
          authScheme: 'S3 HMAC Key',
          credentialsGroupName: 'backup-credentials',
          expired: false
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [activeKey],
        totalCount: 1,
        typeAggregations: [{ key: 'IAM Policies', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'ACTIVE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const s3Badge = compiled.querySelector('.s3key-badge');
      expect(s3Badge).toBeTruthy();
      expect(s3Badge?.textContent).toContain('S3 Key: backup-credentials');
      expect(compiled.querySelector('.expired-badge')).toBeNull();
    });

    it('should render both S3 Key badge and EXPIRED badge on expired S3 key card', () => {
      const expiredKey: StackitResource = {
        id: 's3-key-2',
        resourceId: 'SGKH456',
        name: 'old-backup-s3',
        type: 'iam',
        status: 'EXPIRED',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          identityType: 'S3 Access Key',
          authScheme: 'S3 HMAC Key',
          credentialsGroupName: 'archived-group',
          expired: true
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [expiredKey],
        totalCount: 1,
        typeAggregations: [{ key: 'IAM Policies', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'EXPIRED', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const s3Badge = compiled.querySelector('.s3key-badge');
      expect(s3Badge).toBeTruthy();
      expect(s3Badge?.textContent).toContain('S3 Key: archived-group');

      const expiredBadge = compiled.querySelector('.expired-badge');
      expect(expiredBadge).toBeTruthy();
      expect(expiredBadge?.textContent).toContain('EXPIRED');
    });
  });

  describe('Access Issues View and Status Matrix', () => {
    const mockAccessSummary = {
      totalIssues: 2,
      totalProjectsChecked: 3,
      affectedProjectsCount: 1,
      matrix: [
        {
          projectId: 'proj-1',
          projectName: 'Production Alpha',
          statuses: {
            compute: 'ACCESSIBLE',
            storage: 'ACCESS_DENIED',
            vmdisks: 'ACCESSIBLE',
            network: 'ACCESSIBLE',
            'network-vpc': 'ACCESSIBLE',
            iam: 'ACCESS_DENIED',
            'dns-zone': 'ACCESSIBLE',
            database: 'ACCESSIBLE',
            ske: 'ACCESSIBLE',
            billing: 'NOT_CHECKED'
          },
          hasAccessIssues: true
        },
        {
          projectId: 'proj-2',
          projectName: 'Staging Beta',
          statuses: {
            compute: 'ACCESSIBLE',
            storage: 'ACCESSIBLE',
            vmdisks: 'ACCESSIBLE',
            network: 'ACCESSIBLE',
            'network-vpc': 'ACCESSIBLE',
            iam: 'ACCESSIBLE',
            'dns-zone': 'ACCESSIBLE',
            database: 'ACCESSIBLE',
            ske: 'SERVICE_NOT_ENABLED',
            billing: 'ACCESSIBLE'
          },
          regionStatuses: {
            ske: { eu01: 'SERVICE_NOT_ENABLED', eu02: 'SERVICE_NOT_ENABLED' }
          },
          hasAccessIssues: false
        }
      ],
      issues: [
        {
          projectId: 'proj-1',
          projectName: 'Production Alpha',
          resourceType: 'storage',
          region: 'eu01',
          status: 'ACCESS_DENIED' as const,
          statusCode: 403,
          errorMessage: 'Forbidden bucket list access',
          lastChecked: '2026-09-23T12:00:00Z'
        },
        {
          projectId: 'proj-1',
          projectName: 'Production Alpha',
          resourceType: 'iam',
          region: 'eu02',
          status: 'ACCESS_DENIED' as const,
          statusCode: 401,
          errorMessage: 'Unauthorized IAM credentials inspection',
          lastChecked: '2026-09-23T12:05:00Z'
        }
      ]
    };

    beforeEach(() => {
      mockResourceService.getAccessIssues.mockReturnValue(of(mockAccessSummary));
    });

    it('should load access issues from service on init', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      expect(mockResourceService.getAccessIssues).toHaveBeenCalled();
      expect(app.accessSummary()).toEqual(mockAccessSummary);
    });

    it('should render live counter badge on Access Issues tab when totalIssues > 0', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      const tabs = compiled.querySelectorAll('.mdc-tab');
      expect(tabs.length).toBe(3);
      const accessTab = tabs[2];
      expect(accessTab.textContent).toContain('Access Issues');

      const badge = accessTab.querySelector('.access-badge-warn');
      expect(badge).toBeTruthy();
      expect(badge?.textContent?.trim()).toBe('2');
    });

    it('should not render live counter badge on Access Issues tab when totalIssues is 0', () => {
      mockResourceService.getAccessIssues.mockReturnValue(of({
        totalIssues: 0,
        totalProjectsChecked: 2,
        affectedProjectsCount: 0,
        matrix: [],
        issues: []
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      const tabs = compiled.querySelectorAll('.mdc-tab');
      const accessTab = tabs[2];
      const badge = accessTab.querySelector('.access-badge-warn');
      expect(badge).toBeNull();
    });

    it('should render access KPI summary stats cards', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const statValues = compiled.querySelectorAll('.access-stats-grid .stat-value');
      expect(statValues.length).toBe(3);
      expect(statValues[0].textContent?.trim()).toBe('3'); // Total Projects Checked
      expect(statValues[1].textContent?.trim()).toBe('1'); // Affected Projects
      expect(statValues[2].textContent?.trim()).toBe('2'); // Total Access Issues
    });

    it('should render Project Access Matrix with ACCESSIBLE, DENIED, and NOT_CHECKED badges', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const matrixTable = compiled.querySelector('.access-matrix-table');
      expect(matrixTable).toBeTruthy();

      const rows = compiled.querySelectorAll('.matrix-row');
      expect(rows.length).toBe(2);

      // Verify row 1 has access denied styling
      expect(rows[0].classList.contains('matrix-row-denied')).toBe(true);
      expect(rows[0].textContent).toContain('Production Alpha');

      // Verify row 2 is clean
      expect(rows[1].classList.contains('matrix-row-denied')).toBe(false);
      expect(rows[1].textContent).toContain('Staging Beta');

      // Badges
      const deniedBadges = rows[0].querySelectorAll('.status-access-denied');
      expect(deniedBadges.length).toBe(2); // storage and iam
      expect(deniedBadges[0].textContent?.trim()).toBe('DENIED');

      const accessibleBadges = rows[0].querySelectorAll('.status-accessible');
      expect(accessibleBadges.length).toBe(7); // compute, vmdisks, network, network-vpc, dns-zone, database, ske
      expect(accessibleBadges[0].textContent?.trim()).toBe('OK');

      const notCheckedBadges = rows[0].querySelectorAll('.status-not-checked');
      expect(notCheckedBadges.length).toBe(1); // billing
      expect(notCheckedBadges[0].textContent?.trim()).toBe('N/A');

      // Row 2 shows the distinct amber SERVICE_NOT_ENABLED badge for ske (not OK)
      const disabledBadges = rows[1].querySelectorAll('.status-service-not-enabled');
      expect(disabledBadges.length).toBe(1); // ske
      expect(disabledBadges[0].textContent?.trim()).toBe('DISABLED');
      expect(rows[1].querySelectorAll('.status-accessible').length).toBe(9);

      // Row 2 shows the per-region breakdown chips for the disabled ske cell
      const regionChips = rows[1].querySelectorAll('.matrix-region-chip');
      expect(regionChips.length).toBe(2);
      expect(regionChips[0].textContent?.trim()).toBe('eu01: DISABLED');
      expect(regionChips[1].textContent?.trim()).toBe('eu02: DISABLED');
      expect(disabledBadges[0].getAttribute('title')).toContain('eu01: SERVICE_NOT_ENABLED');
      expect(disabledBadges[0].getAttribute('title')).toContain('eu02: SERVICE_NOT_ENABLED');
    });

    it('should distinguish project/region: accessible cell with a region disabled shows OK badge plus region chip', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      const row: ProjectAccessMatrixRow = {
        projectId: 'proj-x',
        projectName: 'Mixed Project',
        statuses: { ske: 'ACCESSIBLE' },
        regionStatuses: { ske: { eu01: 'ACCESSIBLE', eu02: 'SERVICE_NOT_ENABLED' } },
        hasAccessIssues: false
      };

      expect(app.getMatrixStatus(row, 'ske')).toBe('ACCESSIBLE');
      expect(app.matrixRegionDetails(row, 'ske')).toEqual(['eu02: DISABLED']);
      expect(app.matrixStatusTitle(row, { key: 'ske', label: 'SKE (K8s)' }))
        .toBe('Mixed Project SKE (K8s): ACCESSIBLE (eu01: ACCESSIBLE, eu02: SERVICE_NOT_ENABLED)');

      const okRow: ProjectAccessMatrixRow = {
        projectId: 'proj-y',
        projectName: 'OK Project',
        statuses: { ske: 'ACCESSIBLE' },
        regionStatuses: { ske: { eu01: 'ACCESSIBLE', eu02: 'ACCESSIBLE' } },
        hasAccessIssues: false
      };
      expect(app.matrixRegionDetails(okRow, 'ske')).toEqual([]);
    });

    it('should map matrix access statuses to badge labels', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      expect(app.matrixStatusLabel('ACCESSIBLE')).toBe('OK');
      expect(app.matrixStatusLabel('ACCESS_DENIED')).toBe('DENIED');
      expect(app.matrixStatusLabel('SERVICE_NOT_ENABLED')).toBe('DISABLED');
      expect(app.matrixStatusLabel('NOT_CHECKED')).toBe('N/A');
    });

    it('should toggle matrix filter to show only projects with access issues', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      expect(app.filteredMatrixRows().length).toBe(2);

      app.toggleAccessFilterMode();
      fixture.detectChanges();

      expect(app.accessFilterMode()).toBe('ISSUES_ONLY');
      expect(app.filteredMatrixRows().length).toBe(1);
      expect(app.filteredMatrixRows()[0].projectName).toBe('Production Alpha');

      // Toggle back to ALL
      app.toggleAccessFilterMode();
      fixture.detectChanges();

      expect(app.accessFilterMode()).toBe('ALL');
      expect(app.filteredMatrixRows().length).toBe(2);
    });

    it('should filter matrix rows and active issues by search query', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      app.onAccessSearchChange('Staging');
      fixture.detectChanges();

      expect(app.filteredMatrixRows().length).toBe(1);
      expect(app.filteredMatrixRows()[0].projectName).toBe('Staging Beta');
      expect(app.filteredAccessIssues().length).toBe(0); // Staging Beta has no issues

      app.onAccessSearchChange('Production');
      fixture.detectChanges();

      expect(app.filteredMatrixRows().length).toBe(1);
      expect(app.filteredMatrixRows()[0].projectName).toBe('Production Alpha');
      expect(app.filteredAccessIssues().length).toBe(2);

      // Search by error message substring
      app.onAccessSearchChange('bucket');
      fixture.detectChanges();

      expect(app.filteredAccessIssues().length).toBe(1);
      expect(app.filteredAccessIssues()[0].resourceType).toBe('storage');
    });

    it('should render active access issues table rows with details', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const issueRows = compiled.querySelectorAll('.access-issues-table .issue-row');
      expect(issueRows.length).toBe(2);

      expect(issueRows[0].textContent).toContain('Production Alpha');
      expect(issueRows[0].textContent).toContain('Storage');
      expect(issueRows[0].textContent).toContain('eu01');
      expect(issueRows[0].textContent).toContain('403');
      expect(issueRows[0].textContent).toContain('Forbidden bucket list access');

      expect(issueRows[1].textContent).toContain('IAM');
      expect(issueRows[1].textContent).toContain('eu02');
      expect(issueRows[1].textContent).toContain('401');
      expect(issueRows[1].textContent).toContain('Unauthorized IAM credentials inspection');
    });

    it('should render all-clear message when there are no access issues', () => {
      mockResourceService.getAccessIssues.mockReturnValue(of({
        totalIssues: 0,
        totalProjectsChecked: 2,
        affectedProjectsCount: 0,
        matrix: [
          {
            projectId: 'proj-1',
            projectName: 'Clean Project',
            statuses: { compute: 'ACCESSIBLE' },
            hasAccessIssues: false
          }
        ],
        issues: []
      }));

      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const allClearBox = compiled.querySelector('.all-clear-box');
      expect(allClearBox).toBeTruthy();
      expect(allClearBox?.textContent).toContain('No active access issues found');
    });

    it('should display error banner when loadAccessIssues fails', () => {
      mockResourceService.getAccessIssues.mockReturnValue(
        throwError(() => new HttpErrorResponse({
          status: 503,
          statusText: 'Service Unavailable',
          error: { message: 'Access registry service unreachable' }
        }))
      );

      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      app.loadAccessIssues();
      fixture.detectChanges();

      expect(app.errorMessage()).toContain('Access registry service unreachable');
    });

    it('should display DELETED status badge and timestamp for soft-deleted resources', () => {
      const deletedResource: StackitResource = {
        id: 'del-uuid-1',
        resourceId: 'del-res-1',
        name: 'decommissioned-vm',
        type: 'compute',
        status: 'STOPPED',
        region: 'eu01',
        projectId: 'p-1',
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-02T00:00:00Z',
        deletedAt: '2026-01-03T12:00:00Z'
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [deletedResource],
        totalCount: 1,
        typeAggregations: [{ key: 'VMs', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'DELETED', count: 1 }],
        projectAggregations: [{ key: 'p-1', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const card = compiled.querySelector('.resource-card');
      expect(card?.classList.contains('deleted-card')).toBe(true);

      const statusChip = card?.querySelector('.status-chip');
      expect(statusChip?.textContent).toContain('DELETED');
      expect(statusChip?.classList.contains('deleted-status')).toBe(true);
      expect(card?.textContent).toContain('Deleted At:');
    });

    it('should reload access issues when refresh is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      mockResourceService.getAccessIssues.mockClear();

      app.loadAccessIssues();
      expect(mockResourceService.getAccessIssues).toHaveBeenCalled();
    });
  });

  describe('VM Public IP History Display', () => {
    it('should render public IP history section with active and historical badges and exclude from generic metadata grid', () => {
      const vmWithIpHistory: StackitResource = {
        id: '33333333-3333-3333-3333-333333333333',
        resourceId: 'vm-history-1',
        name: 'vm-with-ip-history',
        type: 'compute',
        status: 'RUNNING',
        region: 'eu01-1',
        projectId: 'p-1',
        data: {
          machineType: 'g1a.2',
          ipAddresses: ['192.168.1.10', '193.148.160.5'],
          publicIps: ['193.148.160.5'],
          publicIpHistory: [
            {
              ip: '193.148.160.5',
              firstSeen: '2026-03-01T10:00:00Z',
              lastSeen: '2026-09-24T12:00:00Z',
              active: true
            },
            {
              ip: '193.148.160.12',
              firstSeen: '2026-01-10T08:00:00Z',
              lastSeen: '2026-03-01T09:59:59Z',
              active: false
            }
          ]
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [vmWithIpHistory],
        totalCount: 1,
        typeAggregations: [{ key: 'VMs', count: 1 }],
        regionAggregations: [{ key: 'eu01-1', count: 1 }],
        statusAggregations: [{ key: 'RUNNING', count: 1 }],
        projectAggregations: [{ key: 'p-1', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const historySection = compiled.querySelector('.ip-history-section');
      expect(historySection).toBeTruthy();

      const rows = historySection?.querySelectorAll('.ip-history-row');
      expect(rows?.length).toBe(2);

      const activeBadge = historySection?.querySelector('.active-ip-badge');
      expect(activeBadge).toBeTruthy();
      expect(activeBadge?.textContent).toContain('Active (since');

      const inactiveBadge = historySection?.querySelector('.inactive-ip-badge');
      expect(inactiveBadge).toBeTruthy();
      expect(inactiveBadge?.textContent).toContain('Historical (');

      // Verify that publicIpHistory and publicIps are NOT rendered inside .metadata-grid
      const metaKeys = Array.from(compiled.querySelectorAll('.metadata-grid .meta-key')).map(el => el.textContent?.trim());
      expect(metaKeys).not.toContain('publicIpHistory:');
      expect(metaKeys).not.toContain('publicIps:');
      expect(metaKeys).toContain('machineType:');
    });

    it('should not render public IP history section when resource has no public IP history', () => {
      const vmWithoutHistory: StackitResource = {
        id: '44444444-4444-4444-4444-444444444444',
        resourceId: 'vm-no-history',
        name: 'vm-no-history',
        type: 'compute',
        status: 'RUNNING',
        region: 'eu01-1',
        projectId: 'p-1',
        data: {
          machineType: 'g1a.2'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [vmWithoutHistory],
        totalCount: 1,
        typeAggregations: [{ key: 'VMs', count: 1 }],
        regionAggregations: [{ key: 'eu01-1', count: 1 }],
        statusAggregations: [{ key: 'RUNNING', count: 1 }],
        projectAggregations: [{ key: 'p-1', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.ip-history-section')).toBeNull();
    });

    it('should format IP dates correctly', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.formatIpDate(null)).toBe('');
      expect(app.formatIpDate('2026-03-01T10:00:00Z')).toBe('2026-03-01 10:00 UTC');
      expect(app.formatIpDate('invalid-date')).toBe('invalid-date');
    });
  });

  describe('Public IP Support', () => {
    it('should toggle search query when filterUnattachedIps is called', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('');
      app.filterUnattachedIps();
      expect(app.searchString()).toBe('unattached public-ip');

      app.filterUnattachedIps();
      expect(app.searchString()).toBe('');
    });

    it('should correctly identify and check public IP attachment status', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      const attachedIp: StackitResource = {
        id: '1',
        resourceId: 'ip-1',
        name: '193.148.160.10',
        type: 'public-ip',
        status: 'ATTACHED',
        region: 'eu01',
        projectId: 'p-1',
        data: {
          ip: '193.148.160.10',
          attached: true,
          serverId: 'srv-1',
          serverName: 'gateway-vm'
        }
      };

      const unattachedIp: StackitResource = {
        id: '2',
        resourceId: 'ip-2',
        name: '193.148.160.20',
        type: 'public-ip',
        status: 'UNATTACHED',
        region: 'eu01',
        projectId: 'p-1',
        data: {
          ip: '193.148.160.20',
          attached: false
        }
      };

      expect(app.isPublicIp(attachedIp)).toBe(true);
      expect(app.isPublicIpAttached(attachedIp)).toBe(true);
      expect(app.isPublicIpUnattached(attachedIp)).toBe(false);

      expect(app.isPublicIp(unattachedIp)).toBe(true);
      expect(app.isPublicIpAttached(unattachedIp)).toBe(false);
      expect(app.isPublicIpUnattached(unattachedIp)).toBe(true);

      expect(app.formatTypeLabel('public-ip')).toBe('Public IPs');
      expect(app.formatTypeLabel('publicip')).toBe('Public IPs');
    });
  });

  describe('DNS Zones & Record Sets Support', () => {
    it('should correctly identify DNS zone resources', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      expect(app.isDnsZone({ type: 'dns-zone' } as StackitResource)).toBe(true);
      expect(app.isDnsZone({ type: 'compute' } as StackitResource)).toBe(false);
    });

    it('should extract DNS zone data and record sets', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      const dnsRes: StackitResource = {
        id: 'z-1',
        resourceId: 'zone-123',
        name: 'example.com',
        type: 'dns-zone',
        status: 'active',
        region: 'global',
        projectId: 'proj-1',
        data: {
          zoneType: 'primary',
          dnsName: 'example.com.',
          visibility: 'public',
          recordSets: [
            { id: 'rs-1', name: 'www', type: 'A', ttl: 300, records: ['1.2.3.4'] }
          ]
        }
      };
      expect(app.getDnsZoneData(dnsRes)?.zoneType).toBe('primary');
      expect(app.hasDnsRecordSets(dnsRes)).toBe(true);
      expect(app.getDnsRecordSets(dnsRes).length).toBe(1);
      expect(app.formatRecordTargets(app.getDnsRecordSets(dnsRes)[0])).toBe('1.2.3.4');
    });

    it('should toggle expanded DNS zone record sets', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      expect(app.isDnsZoneExpanded('z-1')).toBe(false);
      app.toggleDnsRecordSets('z-1');
      expect(app.isDnsZoneExpanded('z-1')).toBe(true);
      app.toggleDnsRecordSets('z-1');
      expect(app.isDnsZoneExpanded('z-1')).toBe(false);
    });

    it('should format record targets gracefully', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      expect(app.formatRecordTargets({ records: ['1.1.1.1', '1.0.0.1'] } as any)).toBe('1.1.1.1, 1.0.0.1');
      expect(app.formatRecordTargets({ records: [] } as any)).toBe('-');
      expect(app.formatRecordTargets({} as any)).toBe('-');
    });

    it('should render DNS zone card, chips, expandable records table, and infrastructure match badges', () => {
      const dnsZone: StackitResource = {
        id: 'dns-z1',
        resourceId: 'dns-z1-res',
        name: 'prod.example.com',
        type: 'dns-zone',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          zoneType: 'primary',
          dnsName: 'prod.example.com.',
          visibility: 'public',
          recordSets: [
            {
              id: 'rs-vm',
              name: 'api.prod.example.com.',
              type: 'A',
              ttl: 3600,
              records: ['193.148.160.10'],
              matchedServerId: 'srv-1',
              matchedServerName: 'api-server-1',
              matchedPublicIpId: 'ip-1'
            },
            {
              id: 'rs-ip',
              name: 'vpn.prod.example.com.',
              type: 'A',
              ttl: 300,
              records: ['193.148.160.20'],
              matchedPublicIpId: 'ip-2'
            },
            {
              id: 'rs-ext',
              name: 'mail.prod.example.com.',
              type: 'MX',
              ttl: 7200,
              records: ['10 mail.example.com.']
            }
          ]
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [dnsZone],
        totalCount: 1,
        typeAggregations: [{ key: 'DNS Zones', count: 1 }],
        regionAggregations: [{ key: 'global', count: 1 }],
        statusAggregations: [{ key: 'ACTIVE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      // Check DNS icon
      expect(compiled.querySelector('.dns-icon')).toBeTruthy();

      // Check badges
      const typeBadge = compiled.querySelector('.dns-type-badge');
      expect(typeBadge?.textContent).toContain('PRIMARY');

      const recordsBadge = compiled.querySelector('.dns-records-badge');
      expect(recordsBadge?.textContent).toContain('3 Records');

      const visibilityBadge = compiled.querySelector('.dns-visibility-badge');
      expect(visibilityBadge?.textContent).toContain('Public');

      // Table should not be visible before toggle
      expect(compiled.querySelector('.dns-records-details')).toBeNull();

      // Click toggle button
      const toggleBtn = compiled.querySelector('.toggle-records-btn') as HTMLButtonElement;
      expect(toggleBtn).toBeTruthy();
      expect(toggleBtn.textContent).toContain('View Record Sets (3)');
      toggleBtn.click();
      fixture.detectChanges();

      // Table should now be visible
      expect(compiled.querySelector('.dns-records-details')).toBeTruthy();
      expect(toggleBtn.textContent).toContain('Hide Record Sets');

      const rows = compiled.querySelectorAll('.records-table tbody tr');
      expect(rows.length).toBe(3);

      // Row 1: VM Match
      expect(rows[0].querySelector('.rs-name')?.textContent).toContain('api.prod.example.com.');
      expect(rows[0].querySelector('.vm-match')?.textContent).toContain('VM: api-server-1');

      // Row 2: Public IP Match
      expect(rows[1].querySelector('.rs-name')?.textContent).toContain('vpn.prod.example.com.');
      expect(rows[1].querySelector('.ip-match')?.textContent).toContain('Public IP');

      // Row 3: Unmatched
      expect(rows[2].querySelector('.rs-name')?.textContent).toContain('mail.prod.example.com.');
      expect(rows[2].querySelector('.rs-unmatched')?.textContent?.trim()).toBe('-');
    });

    it('should correctly identify DNS record set resources and extract data', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      const recordSetRes: StackitResource = {
        id: 'rs-1',
        resourceId: 'rs-1',
        name: 'api.example.com.',
        type: 'dns-record-set',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          recordSetId: 'rs-1',
          zoneId: 'z-1',
          zoneName: 'example.com.',
          recordType: 'A',
          ttl: 300,
          records: ['198.51.100.1']
        }
      };
      expect(app.isDnsRecordSet(recordSetRes)).toBe(true);
      expect(app.isDnsRecordSet({ type: 'compute' } as StackitResource)).toBe(false);
      expect(app.getDnsRecordSetData(recordSetRes)?.recordType).toBe('A');
      expect(app.getDnsRecordSetData(recordSetRes)?.zoneName).toBe('example.com.');
    });

    it('should render standalone DNS record set card with chips, target info, and match badge', () => {
      const recordSet: StackitResource = {
        id: 'rs-uuid-1',
        resourceId: 'rs-1',
        name: 'api.example.com.',
        type: 'dns-record-set',
        status: 'ACTIVE',
        region: 'global',
        projectId: 'proj-1',
        data: {
          recordSetId: 'rs-1',
          zoneId: 'z-1',
          zoneName: 'example.com.',
          recordType: 'A',
          ttl: 300,
          records: ['193.148.160.10'],
          matchedServerName: 'api-server-prod',
          matchedPublicIpId: 'ip-1'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [recordSet],
        totalCount: 1,
        typeAggregations: [{ key: 'DNS Record Sets', count: 1 }],
        regionAggregations: [{ key: 'global', count: 1 }],
        statusAggregations: [{ key: 'ACTIVE', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      // Icon
      expect(compiled.querySelector('.dns-record-icon')).toBeTruthy();

      // Badges
      const typeBadge = compiled.querySelector('.dns-record-type-badge');
      expect(typeBadge?.textContent).toContain('A');

      const zoneBadge = compiled.querySelector('.dns-zone-link-badge');
      expect(zoneBadge?.textContent).toContain('Zone: example.com.');

      const ttlBadge = compiled.querySelector('.dns-ttl-badge');
      expect(ttlBadge?.textContent).toContain('300s');

      const vmBadge = compiled.querySelector('.vm-match');
      expect(vmBadge?.textContent).toContain('VM: api-server-prod');

      // Target row
      const targetsRow = compiled.querySelector('.dns-record-targets');
      expect(targetsRow?.textContent).toContain('193.148.160.10');
    });

    it('should render soft-deleted status and timestamp when a DNS record set has been deleted', () => {
      const deletedRecord: StackitResource = {
        id: 'rs-uuid-stale',
        resourceId: 'rs-stale-01',
        name: 'old.example.com.',
        type: 'dns-record-set',
        status: 'DELETED',
        region: 'global',
        projectId: 'proj-1',
        deletedAt: '2026-10-02T16:00:00Z',
        data: {
          recordSetId: 'rs-stale-01',
          zoneId: 'z-1',
          zoneName: 'example.com.',
          recordType: 'CNAME',
          ttl: 600,
          records: ['legacy.example.com.']
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [deletedRecord],
        totalCount: 1,
        typeAggregations: [{ key: 'DNS Record Sets', count: 1 }],
        regionAggregations: [{ key: 'global', count: 1 }],
        statusAggregations: [{ key: 'DELETED', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      // Card has deleted-card class
      const card = compiled.querySelector('.resource-card');
      expect(card?.classList.contains('deleted-card')).toBe(true);

      // Status chip shows DELETED
      const statusChip = compiled.querySelector('.status-chip.deleted-status');
      expect(statusChip).toBeTruthy();
      expect(statusChip?.textContent).toContain('DELETED');

      // Deleted At detail row is shown
      expect(compiled.textContent).toContain('Deleted At:');
      expect(compiled.textContent).toContain('2026-10-02T16:00:00Z');
    });
  });

  describe('Managed Database Cards, Badges and Formatting', () => {
    it('should identify database resources and extract database data correctly', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;
      const dbRes: StackitResource = {
        id: 'db-1',
        resourceId: 'inst-1',
        name: 'prod-postgres',
        type: 'database',
        status: 'Ready',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          engine: 'postgresql',
          version: '16',
          flavor: 'c1.2',
          flavorDescription: '2 vCPU, 4GB RAM',
          storage: 50,
          replicas: 3
        }
      };

      expect(app.isDatabase(dbRes)).toBe(true);
      expect(app.isDatabase({ type: 'compute' } as StackitResource)).toBe(false);
      expect(app.formatDatabaseEngine('postgresql')).toBe('PostgreSQL');
      expect(app.formatDatabaseEngine('mongodb')).toBe('MongoDB');
      expect(app.formatDatabaseEngine('redis')).toBe('Redis');
      expect(app.formatDatabaseEngine('valkey')).toBe('Key-Value Store (Valkey)');
      expect(app.formatDatabaseEngine('opensearch')).toBe('OpenSearch');
      expect(app.formatDatabaseEngine('mariadb')).toBe('MariaDB');
      expect(app.formatDatabaseEngine('sqlserver')).toBe('SQL Server');

      const data = app.getDatabaseData(dbRes);
      expect(data?.engine).toBe('postgresql');
      expect(data?.storage).toBe(50);
      expect(data?.replicas).toBe(3);
      expect(app.getDatabaseEngineIcon('postgresql')).toBe('dataset');
      expect(app.getDatabaseEngineIcon('redis')).toBe('bolt');
      expect(app.getDatabaseEngineIcon('valkey')).toBe('bolt');
    });

    it('should render database engine, flavor, storage, and replicas chips in UI', () => {
      const dbRes: StackitResource = {
        id: 'db-test-01',
        resourceId: 'db-test-01-res',
        name: 'analytics-pg',
        type: 'database',
        status: 'Ready',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          engine: 'postgresql',
          version: '16',
          flavor: 'c1.2',
          flavorDescription: '2 vCPU, 4GB RAM',
          storage: 100,
          replicas: 3
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [dbRes],
        totalCount: 1,
        typeAggregations: [{ key: 'Databases', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'Ready', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      const engineBadge = compiled.querySelector('.database-engine-badge');
      expect(engineBadge).toBeTruthy();
      expect(engineBadge?.textContent).toContain('PostgreSQL 16');

      const flavorBadge = compiled.querySelector('.database-flavor-badge');
      expect(flavorBadge).toBeTruthy();
      expect(flavorBadge?.textContent).toContain('c1.2');

      const storageBadge = compiled.querySelector('.database-storage-badge');
      expect(storageBadge).toBeTruthy();
      expect(storageBadge?.textContent).toContain('100 GB');

      const replicasBadge = compiled.querySelector('.database-replicas-badge');
      expect(replicasBadge).toBeTruthy();
      expect(replicasBadge?.textContent).toContain('3 Nodes');
    });

    it('should render database network settings (host, port, acls) and custom labels in UI', () => {
      const dbRes: StackitResource = {
        id: 'e81e1e10-27b2-47df-9654-dc1388461787',
        resourceId: 'e81e1e10-27b2-47df-9654-dc1388461787',
        name: 'postgres-dvqco116br3j',
        type: 'database',
        status: 'Ready',
        region: 'eu02',
        projectId: 'c2cc46ae-e432-4e4a-b4df-42a4066c344b',
        tags: {
          engine: 'postgresql',
          version: '17',
          flavor: '2.4',
          'storage-gb': '5',
          host: 'e81e1e10-27b2-47df-9654-dc1388461787.postgresql.eu02.onstackit.cloud',
          port: '5432',
          cost_center: '4711',
          owner: 'harald.landvoigt'
        },
        data: {
          instanceId: 'e81e1e10-27b2-47df-9654-dc1388461787',
          name: 'postgres-dvqco116br3j',
          engine: 'postgresql',
          version: '17',
          flavor: '2.4',
          storage: 5,
          storageClass: 'premium-perf2-stackit',
          host: 'e81e1e10-27b2-47df-9654-dc1388461787.postgresql.eu02.onstackit.cloud',
          port: 5432,
          accessScope: 'PUBLIC',
          acls: ['193.148.160.0/19', '45.129.40.0/21'],
          labels: {
            cost_center: '4711',
            owner: 'harald.landvoigt'
          }
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [dbRes],
        totalCount: 1,
        typeAggregations: [{ key: 'Databases', count: 1 }],
        regionAggregations: [{ key: 'eu02', count: 1 }],
        statusAggregations: [{ key: 'Ready', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      expect(compiled.textContent).toContain('e81e1e10-27b2-47df-9654-dc1388461787.postgresql.eu02.onstackit.cloud');
      expect(compiled.textContent).toContain('5432');
      expect(compiled.textContent).toContain('193.148.160.0/19, 45.129.40.0/21');
      expect(compiled.textContent).toContain('cost_center: 4711');
      expect(compiled.textContent).toContain('owner: harald.landvoigt');
      expect(compiled.textContent).toContain('cost_center=4711, owner=harald.landvoigt');
    });

    it('should filter resources when clicking on aggregation facet chips', () => {
      const res1: StackitResource = {
        id: '11111111-1111-1111-1111-111111111111',
        resourceId: 'vol-1',
        name: 'vol-unattached-test',
        type: 'vmdisks',
        status: 'available',
        region: 'eu01-1',
        projectId: 'f58b4f27-68d7-4bd6-b0f3-2e36a783ad1a',
        projectName: 'sandbox-1'
      };
      const res2: StackitResource = {
        id: '22222222-2222-2222-2222-222222222222',
        resourceId: 'vm-1',
        name: 'test-vm',
        type: 'compute',
        status: 'RUNNING',
        region: 'eu01-2',
        projectId: 'other-proj-id',
        projectName: 'production-crm'
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [res1, res2],
        totalCount: 2,
        typeAggregations: [{ key: 'VM Disks', count: 1 }, { key: 'VMs', count: 1 }],
        projectAggregations: [{ key: 'sandbox-1', count: 1 }, { key: 'production-crm', count: 1 }],
        regionAggregations: [{ key: 'eu01-1', count: 1 }, { key: 'eu01-2', count: 1 }],
        statusAggregations: [{ key: 'AVAILABLE', count: 1 }, { key: 'RUNNING', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      expect(app.filteredResources().length).toBe(2);

      // Filter by project "sandbox-1"
      app.toggleProjectFilter('sandbox-1');
      fixture.detectChanges();
      expect(app.selectedProjectFilter()).toBe('sandbox-1');
      expect(app.filteredResources().length).toBe(1);
      expect(app.filteredResources()[0].name).toBe('vol-unattached-test');

      // Clear filter by toggling again
      app.toggleProjectFilter('sandbox-1');
      fixture.detectChanges();
      expect(app.selectedProjectFilter()).toBeNull();
      expect(app.filteredResources().length).toBe(2);

      // Filter by type "VMs"
      app.toggleTypeFilter('VMs');
      fixture.detectChanges();
      expect(app.filteredResources().length).toBe(1);
      expect(app.filteredResources()[0].name).toBe('test-vm');

      // Clear all filters
      app.clearAllFacetFilters();
      fixture.detectChanges();
      expect(app.hasActiveFacetFilters()).toBe(false);
      expect(app.filteredResources().length).toBe(2);
    });

    it('should render deleted status in metadata for deleted resources even if raw data.status was active', () => {
      const deletedDb: StackitResource = {
        id: 'db-del-uuid-1',
        resourceId: '5991024f-66ad-42d7-affd-2178abe95978',
        name: 'mariadb-uqtx53pmtvhq',
        type: 'database',
        status: 'DELETED',
        region: 'eu02',
        projectId: 'c2cc46ae-e432-4e4a-b4df-42a4066c344b',
        projectName: 'sandbox-2',
        deletedAt: '2026-11-03T13:35:22.222335Z',
        data: {
          status: 'active',
          engine: 'mariadb',
          flavor: 'stackit-mariadb-1.4.10-single'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [deletedDb],
        totalCount: 1,
        typeAggregations: [{ key: 'Databases', count: 1 }],
        projectAggregations: [{ key: 'sandbox-2', count: 1 }],
        regionAggregations: [{ key: 'eu02', count: 1 }],
        statusAggregations: [{ key: 'DELETED', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const metaItems = compiled.querySelectorAll('.metadata-grid .meta-item');
      let statusFound = false;
      metaItems.forEach((item) => {
        const key = item.querySelector('.meta-key')?.textContent?.trim();
        const val = item.querySelector('.meta-val')?.textContent?.trim();
        if (key === 'status:') {
          statusFound = true;
          expect(val).toBe('deleted');
        }
      });
      expect(statusFound).toBe(true);
    });

    it('should format region labels with canonical country names and normalize region codes', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.formatRegionLabel('eu01')).toBe('eu01 (Germany)');
      expect(app.formatRegionLabel('eu01-1')).toBe('eu01 (Germany)');
      expect(app.formatRegionLabel('eu01-3')).toBe('eu01 (Germany)');
      expect(app.formatRegionLabel('eu-central-1')).toBe('eu01 (Germany)');
      expect(app.formatRegionLabel('eu02')).toBe('eu02 (Austria)');
      expect(app.formatRegionLabel('eu02-1')).toBe('eu02 (Austria)');
      expect(app.formatRegionLabel('global')).toBe('global');
      expect(app.formatRegionLabel(undefined)).toBe('global');

      expect(app.normalizeRegionCode('eu01')).toBe('eu01');
      expect(app.normalizeRegionCode('eu01 (Germany)')).toBe('eu01');
      expect(app.normalizeRegionCode('eu01-1')).toBe('eu01');
      expect(app.normalizeRegionCode('eu02 (Austria)')).toBe('eu02');
      expect(app.normalizeRegionCode('global')).toBe('global');
    });
  });

  describe('Search & Filter Deep-Linking', () => {
    it('should parse deep-link search parameters on init and load filtered resources', () => {
      window.history.replaceState(null, '', '/?q=database&type=Databases&project=proj-1&region=eu01&status=ACTIVE');
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      expect(app.searchString()).toBe('database');
      expect(app.activeSearchQuery()).toBe('database');
      expect(app.selectedTypeFilter()).toBe('Databases');
      expect(app.selectedProjectFilter()).toBe('proj-1');
      expect(app.selectedRegionFilter()).toBe('eu01');
      expect(app.selectedStatusFilter()).toBe('ACTIVE');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('database');
    });

    it('should parse tab deep-link parameter for billing and access tabs', () => {
      window.history.replaceState(null, '', '/?tab=billing');
      const fixtureBilling = TestBed.createComponent(App);
      fixtureBilling.detectChanges();
      expect(fixtureBilling.componentInstance.selectedIndex()).toBe(1);

      window.history.replaceState(null, '', '/?tab=access&aq=403&amode=ISSUES_ONLY');
      const fixtureAccess = TestBed.createComponent(App);
      fixtureAccess.detectChanges();
      const appAccess = fixtureAccess.componentInstance;
      expect(appAccess.selectedIndex()).toBe(2);
      expect(appAccess.accessSearchString()).toBe('403');
      expect(appAccess.accessFilterMode()).toBe('ISSUES_ONLY');
    });

    it('should synchronize URL query parameters on search submit', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      app.searchString.set('unattached public-ip');
      app.onSearch();

      expect(window.location.search).toContain('q=unattached+public-ip');
    });

    it('should synchronize URL query parameters when toggling facet filters', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      app.toggleTypeFilter('VMs');
      expect(window.location.search).toContain('type=VMs');

      app.toggleRegionFilter('eu01');
      expect(window.location.search).toContain('region=eu01');

      app.toggleStatusFilter('DELETED');
      expect(window.location.search).toContain('status=DELETED');

      app.clearAllFacetFilters();
      expect(window.location.search).not.toContain('type=');
      expect(window.location.search).not.toContain('region=');
      expect(window.location.search).not.toContain('status=');
    });

    it('should synchronize URL query parameter when changing tabs', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      app.onTabChange(1);
      expect(window.location.search).toContain('tab=billing');

      app.onTabChange(2);
      expect(window.location.search).toContain('tab=access');

      app.onTabChange(0);
      expect(window.location.search).not.toContain('tab=');
    });

    it('should synchronize URL on access tab search and mode changes', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      app.onTabChange(2);
      app.onAccessSearchChange('storage');
      app.toggleAccessFilterMode();

      expect(window.location.search).toContain('tab=access');
      expect(window.location.search).toContain('aq=storage');
      expect(window.location.search).toContain('amode=ISSUES_ONLY');
    });

    it('should handle browser popstate event and restore filters', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      window.history.replaceState(null, '', '/?q=valkey&type=Databases');
      window.dispatchEvent(new PopStateEvent('popstate'));

      expect(app.activeSearchQuery()).toBe('valkey');
      expect(app.searchString()).toBe('valkey');
      expect(app.selectedTypeFilter()).toBe('Databases');
      expect(mockResourceService.getResources).toHaveBeenCalledWith('valkey');
    });

    it('should copy share link to clipboard and show visual confirmation feedback', async () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;

      app.searchString.set('Key Flow');
      app.onSearch();

      let copiedText = '';
      if (!navigator.clipboard) {
        (navigator as any).clipboard = {
          writeText: vi.fn().mockImplementation((text: string) => {
            copiedText = text;
            return Promise.resolve();
          })
        };
      } else {
        vi.spyOn(navigator.clipboard, 'writeText').mockImplementation((text: string) => {
          copiedText = text;
          return Promise.resolve();
        });
      }

      app.copyShareLink();
      expect(app.linkCopied()).toBe(true);
      expect(copiedText).toContain('q=Key+Flow');
    });

    it('should render Share button in both Resource Explorer and Access Issues toolbars', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      const explorerShareBtn = compiled.querySelector('.search-container .share-link-button');
      expect(explorerShareBtn).toBeTruthy();

      const app = fixture.componentInstance;
      app.selectedIndex.set(2);
      fixture.detectChanges();

      const accessShareBtn = compiled.querySelector('.access-controls-bar .access-share-button');
      expect(accessShareBtn).toBeTruthy();
    });
  });

  describe('SKE Kubernetes Clusters Support', () => {
    it('should format SKE resource type labels and identify SKE clusters', () => {
      const fixture = TestBed.createComponent(App);
      const app = fixture.componentInstance;

      expect(app.formatTypeLabel('ske')).toBe('Kubernetes Clusters');
      expect(app.formatTypeLabel('kubernetes')).toBe('Kubernetes Clusters');
      expect(app.formatTypeLabel('k8s')).toBe('Kubernetes Clusters');
      expect(app.formatTypeLabel('cluster')).toBe('Kubernetes Clusters');
      expect(app.formatTypeLabel('clusters')).toBe('Kubernetes Clusters');

      expect(app.isSkeCluster({ type: 'ske' } as StackitResource)).toBe(true);
      expect(app.isSkeCluster({ type: 'compute' } as StackitResource)).toBe(false);
      expect(app.matrixResourceTypes.some((rt) => rt.key === 'ske' && rt.label === 'SKE (K8s)')).toBe(true);
      expect(app.formatAccessResourceType('ske')).toBe('SKE (K8s)');
    });

    it('should render SKE badges, status chip, and expandable node pools & security findings inspector', () => {
      const skeCluster: StackitResource = {
        id: 'ske-uuid-1',
        resourceId: 'eu01/prod-k8s',
        name: 'prod-k8s',
        type: 'ske',
        status: 'HEALTHY',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          kubernetesVersion: '1.30.2',
          nodepoolCount: 2,
          minNodesTotal: 3,
          maxNodesTotal: 10,
          hibernated: false,
          aclEnabled: false,
          controlPlaneAccessScope: 'PUBLIC',
          networkId: 'vpc-123',
          matchedVpcName: 'prod-vpc',
          maintenanceStart: '01:00:00Z',
          maintenanceEnd: '03:00:00Z',
          autoUpdateKubernetes: true,
          autoUpdateMachineImage: false,
          egressAddressRanges: ['193.148.160.10/32'],
          podAddressRanges: ['10.244.0.0/16'],
          observabilityEnabled: true,
          securityFindings: ['PUBLIC_API_NO_ACL', 'OS_AUTO_UPDATE_DISABLED'],
          hibernationSchedules: [{ start: '0 20 * * 1-5', end: '0 6 * * 1-5', timezone: 'Europe/Berlin' }],
          nodepools: [
            {
              name: 'np-system',
              machineType: 'g3i.4',
              osName: 'flatcar',
              osVersion: '3975.2.0',
              minimum: 2,
              maximum: 4,
              volumeType: 'storage_premium_perf2',
              volumeSize: 50,
              availabilityZones: ['eu01-1', 'eu01-2'],
              cri: 'containerd'
            }
          ]
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [skeCluster],
        totalCount: 1,
        typeAggregations: [{ key: 'Kubernetes Clusters', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'HEALTHY', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;
      const compiled = fixture.nativeElement as HTMLElement;

      expect(compiled.querySelector('.ske-version-badge')?.textContent).toContain('K8s 1.30.2');
      expect(compiled.querySelector('.ske-nodes-badge')?.textContent).toContain('2 Pools (3-10 Nodes)');
      expect(compiled.querySelector('.public-badge')?.textContent).toContain('Public API (No ACL)');
      expect(compiled.querySelector('.dns-zone-link-badge')?.textContent).toContain('VPC: prod-vpc');
      expect(compiled.querySelector('.status-chip.active-status')?.textContent).toContain('HEALTHY');

      // Complex nested arrays should not appear in generic metadata grid
      const metaKeys = Array.from(compiled.querySelectorAll('.metadata-grid .meta-key')).map((el) => el.textContent?.trim());
      expect(metaKeys).not.toContain('nodepools:');
      expect(metaKeys).not.toContain('hibernationSchedules:');
      expect(metaKeys).not.toContain('securityFindings:');

      // Collapsed initially
      expect(compiled.querySelector('.ske-nodepools-table')).toBeNull();

      // Expand details
      app.toggleSkeDetails('ske-uuid-1');
      fixture.detectChanges();

      const table = compiled.querySelector('.ske-nodepools-table');
      expect(table).toBeTruthy();
      expect(table?.textContent).toContain('np-system');
      expect(table?.textContent).toContain('g3i.4');
      expect(table?.textContent).toContain('flatcar 3975.2.0');
      expect(table?.textContent).toContain('2-4');
      expect(table?.textContent).toContain('50 GB (storage_premium_perf2)');
      expect(compiled.querySelector('.findings-list')?.textContent).toContain('PUBLIC_API_NO_ACL');
      expect(compiled.textContent).toContain('193.148.160.10/32');
    });

    it('should render Hibernated and Private SNA badges appropriately', () => {
      const hibernatedSnaCluster: StackitResource = {
        id: 'ske-uuid-2',
        resourceId: 'eu02/dev-k8s',
        name: 'dev-k8s',
        type: 'ske',
        status: 'HIBERNATED',
        region: 'eu02',
        projectId: 'proj-1',
        data: {
          kubernetesVersion: '1.30.1',
          nodepoolCount: 1,
          minNodesTotal: 1,
          maxNodesTotal: 2,
          hibernated: true,
          aclEnabled: false,
          controlPlaneAccessScope: 'SNA'
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [hibernatedSnaCluster],
        totalCount: 1,
        typeAggregations: [{ key: 'Kubernetes Clusters', count: 1 }],
        regionAggregations: [{ key: 'eu02', count: 1 }],
        statusAggregations: [{ key: 'HIBERNATED', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      expect(compiled.querySelector('.ske-hibernated-badge')?.textContent).toContain('Hibernated');
      expect(compiled.querySelector('.private-badge')?.textContent).toContain('Private (SNA)');
      expect(compiled.querySelector('.public-badge')).toBeNull();
      expect(compiled.querySelector('.status-chip.hibernated-status')?.textContent).toContain('HIBERNATED');
      expect(compiled.querySelector('.ske-nodes-badge')?.textContent).toContain('1 Pool (1-2 Nodes)');
    });

    it('should show ACL Allow-All warning badge instead of ACL Restricted when ACL contains 0.0.0.0/0', () => {
      const openAclCluster: StackitResource = {
        id: 'ske-uuid-3',
        resourceId: 'eu01/open-acl-k8s',
        name: 'open-acl-k8s',
        type: 'ske',
        status: 'HEALTHY',
        region: 'eu01',
        projectId: 'proj-1',
        data: {
          kubernetesVersion: '1.30.2',
          aclEnabled: true,
          allowedCidrs: ['0.0.0.0/0'],
          controlPlaneAccessScope: 'PUBLIC',
          securityFindings: ['ACL_ALLOW_ALL_CIDR']
        }
      };

      mockResourceService.getResources.mockReturnValue(of({
        resources: [openAclCluster],
        totalCount: 1,
        typeAggregations: [{ key: 'Kubernetes Clusters', count: 1 }],
        regionAggregations: [{ key: 'eu01', count: 1 }],
        statusAggregations: [{ key: 'HEALTHY', count: 1 }]
      }));

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const app = fixture.componentInstance;
      const compiled = fixture.nativeElement as HTMLElement;

      expect(app.isSkeAclAllowAll(openAclCluster)).toBe(true);
      expect(app.isSkeAclRestricted(openAclCluster)).toBe(false);
      expect(compiled.querySelector('.private-badge')).toBeNull();
      expect(compiled.querySelector('.public-badge')?.textContent).toContain('ACL Allow-All');
    });
  });

  describe('OIDC Authentication Gate & Toolbar', () => {
    it('should render login gate and skip resource loading when auth is enabled and user is unauthenticated', () => {
      mockAuthStatusSignal.set({
        authEnabled: true,
        authenticated: false,
        providerName: 'Microsoft Entra ID',
        user: null,
      });

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      expect(mockResourceService.getResources).not.toHaveBeenCalled();
      expect(mockResourceService.getBillingSummary).not.toHaveBeenCalled();
      expect(mockResourceService.getAccessIssues).not.toHaveBeenCalled();
      expect(compiled.querySelector('app-login')).not.toBeNull();
      expect(compiled.querySelector('mat-tab-group')).toBeNull();
      expect(compiled.querySelector('.login-btn')?.textContent).toContain('Sign in with Microsoft Entra ID');

      (compiled.querySelector('.login-btn') as HTMLButtonElement).click();
      expect(mockAuthService.login).toHaveBeenCalledTimes(1);
    });

    it('should render toolbar user pill and sign out button when authenticated', () => {
      mockAuthStatusSignal.set({
        authEnabled: true,
        authenticated: true,
        providerName: 'Keycloak',
        user: { subject: 'sub-1', displayName: 'Alice Cloud', email: 'alice@example.com' },
      });

      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      const compiled = fixture.nativeElement as HTMLElement;

      expect(mockResourceService.getResources).toHaveBeenCalledTimes(1);
      expect(compiled.querySelector('app-login')).toBeNull();
      expect(compiled.querySelector('.auth-user-pill')?.textContent).toContain('Alice Cloud');

      const logoutBtn = compiled.querySelector('.auth-logout-btn') as HTMLButtonElement;
      expect(logoutBtn).not.toBeNull();
      logoutBtn.click();
      expect(mockAuthService.logout).toHaveBeenCalledTimes(1);
    });
  });
});

