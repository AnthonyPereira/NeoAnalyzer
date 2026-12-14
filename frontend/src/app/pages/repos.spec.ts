import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ReposPage } from './repos';
import { Repo } from '../core/models';

const REPO: Repo = { id: 1, fullName: 'demo', name: 'demo', private: false, latestAnalysis: null };

describe('ReposPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ReposPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(ReposPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/repos')).flush([REPO]);
    http.expectOne((r) => r.url.includes('/api/repos/sync-status')).flush({ lastSyncAt: null, errors: [] });
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  it('POST en erreur : le dépôt est retiré de starting, le bouton est réactivé (I31)', () => {
    const c = create();
    c.analyze(REPO);
    expect(c.starting().has(1)).toBe(true);
    http.expectOne((r) => r.url.includes('/api/repos/1/analyses')).flush('KO', { status: 500, statusText: 'Erreur' });
    expect(c.starting().has(1)).toBe(false);
    expect(c.isSelectionBusy()).toBe(false);
  });

  it('POST réussi : starting est vidé via finalize et le suivi démarre (I31)', () => {
    const c = create();
    c.analyze(REPO);
    http.expectOne((r) => r.url.includes('/api/repos/1/analyses')).flush({ analysis: { id: 9, status: 'RUNNING' }, reused: false });
    expect(c.starting().has(1)).toBe(false);
    http.expectOne((r) => r.url.includes('/api/analyses/9')).flush({ id: 9, repoId: 1, repoName: 'demo', status: 'RUNNING', steps: [] });
    expect(c.progress()[1]).toBeDefined();
  });

  it('erreur de polling : l’entrée progress du dépôt est supprimée (I31)', () => {
    const c = create();
    c.analyze(REPO);
    http.expectOne((r) => r.url.includes('/api/repos/1/analyses')).flush({ analysis: { id: 9, status: 'RUNNING' }, reused: false });
    const poll = http.expectOne((r) => r.url.includes('/api/analyses/9'));
    poll.flush('KO', { status: 500, statusText: 'Erreur' });
    expect(c.progress()[1]).toBeUndefined();
  });
});
