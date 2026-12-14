import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ChatPanelComponent } from './chat-panel';
import { ChatSource } from '../core/models';
import { vi } from 'vitest';

describe('ChatPanelComponent.link', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChatPanelComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create(analysisId: number | null) {
    const fixture = TestBed.createComponent(ChatPanelComponent);
    fixture.componentRef.setInput('analysisId', analysisId);
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url.includes('/api/chat/suggestions'));
    req.flush([]);
    if (analysisId != null) http.expectOne((r) => r.url.endsWith(`/api/analyses/${analysisId}`)).flush({ repoName: 'demo' });
    return fixture.componentInstance;
  }

  it('route une source FINDING avec category=QUALITY vers l’onglet qualité (I32)', () => {
    const c = create(5);
    const l = c.link({ type: 'FINDING', label: 'Divulgation d’information', analysisId: 5, category: 'QUALITY' })!;
    expect(l.query['tab']).toBe('quality');
  });

  it('route une source FINDING avec category=SECURITY vers l’onglet sécurité (I32)', () => {
    const c = create(5);
    const l = c.link({ type: 'FINDING', label: 'Titre trompeur pour la qualité', analysisId: 5, category: 'SECURITY' })!;
    expect(l.query['tab']).toBe('security');
  });

  it('sans category, garde le repli sur le libellé (I32)', () => {
    const c = create(5);
    expect(c.link({ type: 'FINDING', label: 'Problème de conception : complexité', analysisId: 5 })!.query['tab']).toBe('quality');
  });

  it('une source sans analysisId ni fichier va vers « / » (S11)', () => {
    const c = create(null);
    const l = c.link({ type: 'FICHE', label: 'Tableau de bord', analysisId: null })!;
    expect(l.route).toEqual(['/']);
  });

  it('fait défiler le journal après le rendu de la réponse (I31)', async () => {
    const fixture = TestBed.createComponent(ChatPanelComponent);
    fixture.componentRef.setInput('analysisId', null);
    const c = fixture.componentInstance;
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/chat/suggestions')).flush([]);
    const el = (fixture.nativeElement as HTMLElement).querySelector('.msgs') as HTMLDivElement;
    el.style.flex = '0 0 40px';
    el.style.height = '40px';
    const spy = vi.spyOn(c, 'scrollToLast');
    c.messages.set(Array.from({ length: 30 }, (_, i) => ({ role: 'bot' as const, text: 'ligne ' + i })));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(spy).toHaveBeenCalled();
  });
});
