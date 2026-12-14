import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { CatalogRow } from '../core/models';

type SortKey = 'name' | 'domain' | 'fileCount' | 'pushedAt' | 'riskScore';

@Component({
  selector: 'app-catalog',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <h1>Catalogue des applications</h1>
      <div class="row-flex">
        <input type="search" placeholder="Filtrer (texte)…" aria-label="Filtre texte" [ngModel]="text()" (ngModelChange)="text.set($event)" />
        <select aria-label="Domaine" [ngModel]="domain()" (ngModelChange)="domain.set($event)"><option value="">Tous les domaines</option>@for (d of domains(); track d) { <option>{{ d }}</option> }</select>
        <select aria-label="Stack" [ngModel]="stack()" (ngModelChange)="stack.set($event)"><option value="">Toutes les stacks</option>@for (s of stacks(); track s) { <option>{{ s }}</option> }</select>
        <span class="muted">{{ rows().length }} résultat(s)</span>
      </div>
      <div class="table-wrap"><table>
        <thead><tr>
          <th class="sortable" [attr.aria-sort]="getAriaSort('name')"><button type="button" (click)="sortBy('name')">Application {{ arrow('name') }}</button></th>
          <th class="sortable" [attr.aria-sort]="getAriaSort('domain')"><button type="button" (click)="sortBy('domain')">Domaine {{ arrow('domain') }}</button></th><th>Stack</th>
          <th class="sortable" [attr.aria-sort]="getAriaSort('fileCount')"><button type="button" (click)="sortBy('fileCount')">Fichiers {{ arrow('fileCount') }}</button></th>
          <th class="sortable" [attr.aria-sort]="getAriaSort('pushedAt')"><button type="button" (click)="sortBy('pushedAt')">Mis à jour {{ arrow('pushedAt') }}</button></th>
          <th class="sortable" [attr.aria-sort]="getAriaSort('riskScore')"><button type="button" (click)="sortBy('riskScore')">Risque {{ arrow('riskScore') }}</button></th></tr></thead>
        <tbody>
          @for (r of rows(); track r.repoId) {
            <tr>
              <td>@if (r.analysisId) { <a [routerLink]="['/analyses', r.analysisId]">{{ r.name }}</a> } @else { {{ r.name }} <span class="muted">(non analysé)</span> } @if (r.private) { <span class="badge">privé</span> }
                @if (r.summary) { <div class="preview muted" [title]="r.summary"><span class="badge ai">IA</span> {{ r.summary }}</div> }</td>
              <td>{{ r.domain ?? '—' }}</td>
              <td>@for (s of r.stack ?? []; track $index) { <span class="badge">{{ s.name }}@if (s.version) { {{ s.version }} }</span> }</td>
              <td>{{ r.fileCount ?? '—' }}</td><td>{{ r.pushedAt ? (r.pushedAt.slice(0, 10)) : '—' }}</td>
              <td>@if (r.riskScore != null) { <span [class]="getRiskClass(r.riskScore)">{{ r.riskScore }}</span> } @else { — }</td>
            </tr>
          } @empty { <tr><td colspan="6" class="muted">@if (loaded()) { Aucune application. }</td></tr> }
        </tbody>
      </table></div>
      @if (error()) { <div class="alert" role="alert">Catalogue indisponible.</div> }
    </div>
  `,
  styles: [`.preview { font-size: .85rem; max-width: 42rem; margin-top: .2rem; }`, `.sortable button { background: none; border: 0; font: inherit; color: inherit; cursor: pointer; padding: 0; }`],
})
export class CatalogPage {
  readonly all = signal<CatalogRow[]>([]);
  readonly error = signal(false);
  readonly loaded = signal(false);
  readonly text = signal('');
  readonly domain = signal('');
  readonly stack = signal('');
  readonly sort = signal<{ key: SortKey; dir: 1 | -1 }>({ key: 'riskScore', dir: -1 });
  readonly domains = computed(() => [...new Set(this.all().map((r) => r.domain).filter((d): d is string => !!d))].sort());
  readonly stacks = computed(() => [...new Set(this.all().flatMap((r) => (r.stack ?? []).map((s) => s.name)))].sort());
  readonly rows = computed(() => {
    const t = this.text().toLowerCase(); const { key, dir } = this.sort();
    return this.all()
      .filter((r) => (!this.domain() || r.domain === this.domain()) && (!this.stack() || (r.stack ?? []).some((s) => s.name === this.stack()))
        && (!t || (r.name + ' ' + (r.domain ?? '') + ' ' + (r.summary ?? '') + ' ' + (r.stack ?? []).map((s) => s.name).join(' ')).toLowerCase().includes(t)))
      .sort((a, b) => {
        const x = a[key] ?? (typeof b[key] === 'number' ? -1 : ''); const y = b[key] ?? (typeof a[key] === 'number' ? -1 : '');
        return (x < y ? -1 : x > y ? 1 : 0) * dir;
      });
  });
  constructor() {
    inject(ApiService).catalog().subscribe({
      next: (c) => { this.all.set(c); this.error.set(false); this.loaded.set(true); },
      error: () => { this.all.set([]); this.error.set(true); },
    });
  }
  sortBy(key: SortKey) { this.sort.update((s) => ({ key, dir: s.key === key ? (-s.dir as 1 | -1) : 1 })); }
  arrow(k: SortKey) { const s = this.sort(); return s.key === k ? (s.dir === 1 ? '▲' : '▼') : ''; }
  getAriaSort(k: SortKey) { const s = this.sort(); return s.key !== k ? 'none' : s.dir === 1 ? 'ascending' : 'descending'; }
  getRiskClass(n: number) { return 'sev ' + (n >= 50 ? 'sev-critical' : n >= 20 ? 'sev-high' : n > 0 ? 'sev-medium' : 'sev-low'); }
}
