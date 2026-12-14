import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ApiService } from './api.service';

describe('ApiService.classUml', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('vue summary : le paramètre package n’est pas envoyé (I30)', () => {
    TestBed.inject(ApiService).classUml(1, 'summary', 'com.demo', true).subscribe();
    const req = http.expectOne((r) => r.url.includes('/uml/class'));
    expect(req.request.params.get('package')).toBeNull();
    req.flush({ mermaid: '', nodes: [], truncated: false });
  });

  it('vue package : le paramètre package est envoyé (I30)', () => {
    TestBed.inject(ApiService).classUml(1, 'package', 'com.demo', true).subscribe();
    const req = http.expectOne((r) => r.url.includes('/uml/class'));
    expect(req.request.params.get('package')).toBe('com.demo');
    req.flush({ mermaid: '', nodes: [], cycles: [] });
  });
});
