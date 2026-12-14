import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { QualityTab } from './quality-tab';
import { Finding } from '../../core/models';

const FINDING: Finding = {
  id: 1, rule: 'GodClass', title: 'Classe divine', severity: 'HIGH', status: 'TODO',
};

describe('QualityTab', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [QualityTab],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(QualityTab);
    fixture.componentRef.setInput('analysisId', 1);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  function flushQuality() {
    http.expectOne((r) => r.url.includes('/api/analyses/1/quality')).flush({ findings: [FINDING], topComplex: [] });
  }

  it('échec du PATCH : le brouillon de statut est retiré, la valeur affichée revient à l’ancienne (S8)', () => {
    const c = create();
    flushQuality();
    c.changeStatus(FINDING, 'CONFIRMED');
    http.expectOne((r) => r.url.includes('/api/findings/1')).flush('KO', { status: 500, statusText: 'Erreur' });
    expect(c.statusDrafts()[1]).toBeUndefined();
    expect(FINDING.status).toBe('TODO');
  });

  it('succès du PATCH : le statut est mis à jour dans la liste (S8)', () => {
    const c = create();
    flushQuality();
    c.changeStatus(FINDING, 'CONFIRMED');
    http.expectOne((r) => r.url.includes('/api/findings/1')).flush({ id: 1, status: 'CONFIRMED', statusComment: '' });
    expect(c.findings()![0].status).toBe('CONFIRMED');
    expect(c.statusDrafts()[1]).toBeUndefined();
  });

  it('les notes du diff sont disponibles pour l’affichage avec badge IA (I33)', () => {
    const c = create();
    flushQuality();
    c.propose(FINDING);
    http.expectOne((r) => r.url.includes('/api/findings/1/refactoring')).flush({ steps: [], diff: '-a\n+b', notes: 'Notes IA.' });
    expect(c.diffs()[1].notes).toBe('Notes IA.');
  });

  it('changement d’analyse : les signaux sont réinitialisés (I31)', () => {
    const fixture = TestBed.createComponent(QualityTab);
    fixture.componentRef.setInput('analysisId', 1);
    const comp = fixture.componentInstance;
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/analyses/1/quality')).flush({ findings: [FINDING], topComplex: [] });
    comp.diffs.set({ 1: { steps: [], diff: '-a', notes: '' } });
    comp.statusDrafts.set({ 1: 'CONFIRMED' });
    fixture.componentRef.setInput('analysisId', 2);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/analyses/2/quality')).flush({ findings: [], topComplex: [] });
    expect(comp.diffs()).toEqual({});
    expect(comp.statusDrafts()).toEqual({});
    expect(comp.error()).toBe(false);
  });
});
