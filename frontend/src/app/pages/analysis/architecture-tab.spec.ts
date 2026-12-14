import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ArchitectureTab } from './architecture-tab';

const ENDPOINT = { id: 5, method: 'GET', path: '/x', controller: 'C', handler: 'h', file: 'A.java', line: 1 };

describe('ArchitectureTab', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ArchitectureTab],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function flushTab(id: number, endpoints: unknown[], endpointsError = false) {
    http.expectOne((r) => r.url.includes(`/api/analyses/${id}/java/packages`)).flush([]);
    http.expectOne((r) => r.url.includes(`/api/analyses/${id}/uml/package`)).flush({ mermaid: '', nodes: [], cycles: [] });
    const req = http.expectOne((r) => r.url.includes(`/api/analyses/${id}/java/endpoints`));
    endpointsError ? req.flush('KO', { status: 500, statusText: 'Erreur' }) : req.flush(endpoints);
    http.expectOne((r) => r.url.includes(`/api/analyses/${id}/java/metrics/top`)).flush([]);
    http.expectOne((r) => r.url.includes(`/api/analyses/${id}/architecture`)).flush({});
    http.expectOne((r) => r.url.includes(`/api/analyses/${id}/uml/class`)).flush({ mermaid: '', nodes: [], truncated: false });
  }

  function create(id: number, endpoints: unknown[], endpointsError = false) {
    const fixture = TestBed.createComponent(ArchitectureTab);
    fixture.componentRef.setInput('analysisId', id);
    fixture.detectChanges();
    flushTab(id, endpoints, endpointsError);
    fixture.detectChanges();
    return { fixture, comp: fixture.componentInstance };
  }

  it('n’affiche pas « Aucun endpoint détecté » quand la liste en contient (I31)', () => {
    const { fixture } = create(1, [ENDPOINT]);
    expect(fixture.nativeElement.textContent).not.toContain('Aucun endpoint détecté');
  });

  it('affiche « Aucun endpoint détecté » seulement quand la liste est vide (I31)', () => {
    const { fixture } = create(1, []);
    expect(fixture.nativeElement.textContent).toContain('Aucun endpoint détecté');
  });

  it('erreur endpoints : message d’erreur dédié, pas le message vide (I31)', () => {
    const { fixture } = create(1, [], true);
    expect(fixture.nativeElement.textContent).toContain('Endpoints indisponibles');
    expect(fixture.nativeElement.textContent).not.toContain('Aucun endpoint détecté');
  });

  it('erreur du diagramme de packages : message d’erreur dédié (I31)', () => {
    const fixture = TestBed.createComponent(ArchitectureTab);
    fixture.componentRef.setInput('analysisId', 1);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/java/packages')).flush([]);
    http.expectOne((r) => r.url.includes('/uml/package')).flush('KO', { status: 500, statusText: 'Erreur' });
    http.expectOne((r) => r.url.includes('/java/endpoints')).flush([]);
    http.expectOne((r) => r.url.includes('/java/metrics/top')).flush([]);
    http.expectOne((r) => r.url.includes('/architecture')).flush({});
    http.expectOne((r) => r.url.includes('/uml/class')).flush({ mermaid: '', nodes: [], truncated: false });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Diagramme de packages indisponible');
    expect(fixture.nativeElement.textContent).toContain('Aucun endpoint détecté');
  });

  it('changement d’analyse : ep et pkg sont réinitialisés (I31)', () => {
    const { fixture, comp } = create(1, [ENDPOINT]);
    comp.pkg.set('com.a');
    comp.ep.set(5);
    fixture.componentRef.setInput('analysisId', 2);
    fixture.detectChanges();
    flushTab(2, []);
    expect(comp.ep()).toBeNull();
    expect(comp.pkg()).toBe('');
  });
});
