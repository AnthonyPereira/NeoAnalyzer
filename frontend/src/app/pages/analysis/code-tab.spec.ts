import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CodeTab } from './code-tab';

describe('CodeTab.html', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CodeTab],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(CodeTab);
    fixture.componentRef.setInput('analysisId', 1);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/analyses/1/files')).flush([]);
    return fixture.componentInstance;
  }

  it('langage non reconnu : tout le contenu est échappé, sans coupe à 20000 (I34)', () => {
    const comp = create();
    const tail = 'fin-du-fichier-'.repeat(3) + '<fin>';
    const content = 'x'.repeat(20050) + tail;
    comp.file.set({ path: 'donnees.inconnu', language: null, content });
    const html = comp.html();
    expect(html).toContain('&lt;fin&gt;');
    expect(html).toContain('fin-du-fichier-fin-du-fichier-fin-du-fichier');
    expect(html.length).toBeGreaterThanOrEqual(content.length);
  });

  it('langage reconnu : le contenu est coloré', () => {
    const comp = create();
    comp.file.set({ path: 'A.java', language: 'java', content: 'class A {}' });
    expect(comp.html()).toContain('class');
  });

  it('les dossiers sont des boutons avec aria-expanded (S13)', () => {
    const fixture = TestBed.createComponent(CodeTab);
    fixture.componentRef.setInput('analysisId', 1);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/analyses/1/files')).flush([{ path: 'src/main/Foo.java' }]);
    fixture.detectChanges();
    const btn = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button.dir');
    expect(btn).not.toBeNull();
    expect(btn!.getAttribute('aria-expanded')).toBe('false');
  });
});
