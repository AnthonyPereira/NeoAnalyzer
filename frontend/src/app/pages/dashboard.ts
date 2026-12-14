import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { Dashboard } from '../core/models';
import { objEntries } from '../core/util';

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <h1>Tableau de bord du patrimoine</h1>
      @if (d(); as d) {
        <div class="tiles">
          <div class="tile"><div class="n">{{ d.repoCount }}</div>Dépôts</div>
          <div class="tile"><div class="n">{{ d.analyzedCount }}</div>Dépôts analysés</div>
          <div class="tile"><div class="n">{{ keys(d.languages) }}</div>Langages</div>
          <div class="tile"><div class="n">{{ keys(d.frameworks) }}</div>Frameworks</div>
          <div class="tile" [class.danger]="d.vulnerableDependencies > 0"><div class="n">{{ d.vulnerableDependencies }}</div>Dépendances vulnérables</div>
          <div class="tile" [class.danger]="d.criticalFindings > 0"><div class="n">{{ d.criticalFindings }}</div>Constats critiques</div>
        </div>
        <div class="grid2">
          <section class="card"><h2>Répartition par stack</h2>@for (e of entries(d.byStack); track e[0]) { <div class="bars"><div class="row"><span>{{ e[0] }}</span><div class="bar" [style.width.%]="pct(e[1], d.byStack)"></div><b>{{ e[1] }}</b></div></div> } @empty { <p class="muted">Aucune donnée.</p> }</section>
          <section class="card"><h2>Répartition par domaine <span class="badge ai">Déduit par l'IA</span></h2>@for (e of entries(d.byDomain); track e[0]) { <div class="bars"><div class="row"><span>{{ e[0] }}</span><div class="bar" [style.width.%]="pct(e[1], d.byDomain)"></div><b>{{ e[1] }}</b></div></div> } @empty { <p class="muted">Aucune donnée.</p> }</section>
          <section class="card"><h2>Langages</h2>@for (e of entries(d.languages); track e[0]) { <div class="bars"><div class="row"><span>{{ e[0] }}</span><div class="bar" [style.width.%]="pct(e[1], d.languages)"></div><b>{{ e[1] }}</b></div></div> } @empty { <p class="muted">Aucune donnée.</p> }</section>
          <section class="card"><h2>Top risques</h2>
            <div class="table-wrap"><table><thead><tr><th>Application</th><th>Score</th><th>Critiques</th><th>Élevés</th></tr></thead><tbody>
            @for (r of d.topRisks; track r.analysisId) { <tr><td><a [routerLink]="['/analyses', r.analysisId]" [queryParams]="{ tab: 'security' }">{{ r.repoName }}</a></td><td><b>{{ r.riskScore }}</b></td><td><span class="sev sev-critical">{{ r.critical }}</span></td><td><span class="sev sev-high">{{ r.high }}</span></td></tr> }
            @empty { <tr><td colspan="4" class="muted">Aucun risque détecté.</td></tr> }
            </tbody></table></div>
          </section>
        </div>
      } @else if (error()) { <div class="alert" role="alert">Tableau de bord indisponible.</div> } @else { <p class="muted">Chargement…</p> }
    </div>
  `,
})
export class DashboardPage {
  readonly d = signal<Dashboard | null>(null);
  readonly error = signal(false);
  readonly loaded = signal(false);
  constructor() {
    inject(ApiService).dashboard().subscribe({
      next: (d) => { this.d.set(d); this.error.set(false); this.loaded.set(true); },
      error: () => { this.d.set(null); this.error.set(true); },
    });
  }
  entries = objEntries;
  keys(o: Record<string, number>) { return Object.keys(o ?? {}).length; }
  pct(v: number, o: Record<string, number>) { const max = Math.max(1, ...Object.values(o)); return (v / max) * 100; }
}
