import { HttpClient, HttpContext, HttpContextToken, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import * as M from './models';

/** Les appels marqués « silencieux » gèrent eux-mêmes leur erreur (pas de bannière globale). */
export const SILENT = new HttpContextToken<boolean>(() => false);
const silent = () => ({ context: new HttpContext().set(SILENT, true) });

@Injectable({ providedIn: 'root' })
export class ApiService {
  private http = inject(HttpClient);
  private a = (id: number) => `/api/analyses/${id}`;

  health() { return this.http.get<M.Health>('/api/health', silent()); }
  getSettings() { return this.http.get<M.Settings>('/api/settings'); }
  saveSettings(body: M.SettingsSave) { return this.http.put<M.SettingsSaveResult>('/api/settings', body); }
  getSyncStatus() { return this.http.get<M.SyncStatus>('/api/repos/sync-status', silent()); }
  repos(refresh = false, quiet = false) { return this.http.get<M.Repo[]>('/api/repos', { params: new HttpParams().set('refresh', refresh), ...(quiet ? silent() : {}) }); }
  startAnalysis(repoId: number, force: boolean) {
    return this.http.post<M.StartResult>(`/api/repos/${repoId}/analyses`, null, { params: new HttpParams().set('force', force) });
  }
  batch(repoIds: number[]) { return this.http.post<M.StartResult[]>('/api/analyses/batch', { repoIds }); }
  addLocal(body: { name: string; path: string; branch: string }) { return this.http.post<M.Repo>('/api/repos/local', body); }
  analysis(id: number, quiet = false) { return this.http.get<M.AnalysisDetail>(this.a(id), quiet ? silent() : {}); }
  files(id: number) { return this.http.get<M.FileEntry[]>(`${this.a(id)}/files`); }
  file(id: number, path: string) { return this.http.get<M.FileContent>(`${this.a(id)}/file`, { params: { path } }); }
  llmCalls(id: number) { return this.http.get<M.LlmCalls>(`${this.a(id)}/llm-calls`); }
  inventory(id: number) { return this.http.get<M.Inventory>(`${this.a(id)}/inventory`); }
  catalog() { return this.http.get<M.CatalogRow[]>('/api/inventory/catalog'); }
  map() { return this.http.get<M.MapData>('/api/inventory/map'); }
  dashboard() { return this.http.get<M.Dashboard>('/api/dashboard'); }

  packages(id: number) { return this.http.get<M.JavaPackage[]>(`${this.a(id)}/java/packages`); }
  endpoints(id: number) { return this.http.get<M.JavaEndpoint[]>(`${this.a(id)}/java/endpoints`); }
  endpointsCsvUrl(id: number) { return `${this.a(id)}/java/endpoints?format=csv`; }
  topMetrics(id: number) { return this.http.get<M.JavaType[]>(`${this.a(id)}/java/metrics/top`, { params: { limit: 10 } }); }
  classUml(id: number, view: string, pkg: string, hideAccessors: boolean) {
    let p = new HttpParams().set('view', view).set('hideAccessors', hideAccessors);
    if (view === 'package' && pkg) p = p.set('package', pkg);
    return this.http.get<M.ClassUml>(`${this.a(id)}/uml/class`, { params: p });
  }
  packageUml(id: number) { return this.http.get<M.PackageUml>(`${this.a(id)}/uml/package`); }
  sequenceUml(id: number, endpointId: number, ai: boolean) {
    return this.http.get<M.SequenceUml>(`${this.a(id)}/uml/sequence/${endpointId}`, { params: { ai }, ...silent() });
  }
  architecture(id: number) { return this.http.get<M.Architecture>(`${this.a(id)}/architecture`, silent()); }
  quality(id: number) { return this.http.get<M.Quality>(`${this.a(id)}/quality`); }
  refactoring(findingId: number): Observable<M.Refactoring> { return this.http.post<M.Refactoring>(`/api/findings/${findingId}/refactoring`, null, silent()); }
  patchFinding(findingId: number, status: M.FindingStatus, comment: string) {
    return this.http.patch<{ id: number; status: string; statusComment: string | null }>(`/api/findings/${findingId}`, { status, comment });
  }
  security(id: number) { return this.http.get<M.SecurityReport>(`${this.a(id)}/security/report`); }
  securityMdUrl(id: number) { return `${this.a(id)}/security/report.md`; }
  chat(question: string, analysisId: number | null) { return this.http.post<M.ChatAnswer>('/api/chat', { question, analysisId }); }
  suggestions(analysisId: number | null) {
    const params: Record<string, number> = analysisId == null ? {} : { analysisId };
    return this.http.get<string[]>('/api/chat/suggestions', { params, ...silent() });
  }
}
