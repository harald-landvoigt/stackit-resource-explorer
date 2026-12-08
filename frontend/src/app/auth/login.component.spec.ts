import { TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { vi } from 'vitest';
import { LoginComponent } from './login.component';

describe('LoginComponent', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [LoginComponent, NoopAnimationsModule],
    }).compileComponents();
  });

  it('should render provider label and emit loginClick on click', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.componentInstance.providerName = 'AWS Cognito';
    fixture.componentInstance.sessionExpired = false;
    const emitSpy = vi.spyOn(fixture.componentInstance.loginClick, 'emit');

    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.login-btn')?.textContent).toContain('Sign in with AWS Cognito');
    expect(el.querySelector('.session-expired-notice')).toBeNull();

    (el.querySelector('.login-btn') as HTMLButtonElement).click();
    expect(emitSpy).toHaveBeenCalledTimes(1);
  });

  it('should display session-expired notice when sessionExpired is true', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.componentInstance.providerName = 'Keycloak';
    fixture.componentInstance.sessionExpired = true;

    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.session-expired-notice')?.textContent).toContain('session has expired');
  });
});
