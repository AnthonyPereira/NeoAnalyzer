import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CatalogPage } from './catalog';

describe('CatalogPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CatalogPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(CatalogPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/api/inventory/catalog')).flush([]);
    return fixture.componentInstance;
  }

  it('bascule le sens du tri sur un deuxième clic (S13)', () => {
    const c = create();
    c.sortBy('name');
    expect(c.getAriaSort('name')).toBe('ascending');
    c.sortBy('name');
    expect(c.getAriaSort('name')).toBe('descending');
  });

  it('aria-sort vaut none sur les colonnes non triées (S13)', () => {
    const c = create();
    c.sortBy('riskScore');
    expect(c.getAriaSort('name')).toBe('none');
    expect(c.getAriaSort('riskScore')).toBe('ascending');
  });

  it('le message vide n’apparaît qu’après un succès (I12)', () => {
    const c = create();
    expect(c.loaded()).toBe(true);
    expect(c.error()).toBe(false);
  });
});
