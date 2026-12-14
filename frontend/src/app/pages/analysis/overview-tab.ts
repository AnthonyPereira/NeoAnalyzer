import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { until } from '../../core/util';
import { ApiService } from '../../core/api.service';
import { AnalysisStep, Inventory } from '../../core/models';
import { SrcLinkComponent } from '../../source/src-link';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-overview-tab',
  imports: [SrcLinkComponent, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (inv(); as i) {
      <h2>Profil de l'application @if (i.profile) { <span class="badge ai">Déduit par l'IA</span> }</h2>
      @if (i.profile; as p) {
        <div class="card">
          <p>{{ p.summary }}</p>
          <h3>Résumé détaillé</h3>
          @if (p.undetermined) { <p class="muted">Indéterminé : ni README ni code exploitable.</p> }
          @else if (!p.detailedSummary) { <p class="muted">Non disponible pour cette analyse (antérieure au résumé détaillé) : relancer l'analyse.</p> }
          @else { @for (para of splitParagraphs(p.detailedSummary); track $index) { <p>{{ para }}</p> } }
          @if (p.hasArchitectureSummary) { <p><a [routerLink]="[]" [queryParams]="{ tab: 'architecture' }">Voir le résumé d'architecture Java →</a></p> }
          @if (p.commitSha) { <p class="muted">Commit analysé : <code>{{ p.commitSha.slice(0, 10) }}</code></p> }
          <p><strong>Domaine :</strong> {{ p.domain }} @if (p.confidence != null) { <span class="muted">(confiance : {{ p.confidence }})</span> }</p>
          @if (p.keyFeatures?.length) { <p><strong>Fonctionnalités clés :</strong></p><ul>@for (f of p.keyFeatures; track $index) { <li>{{ f }}</li> }</ul> }
          @if (evidence(p.evidence).length) { <details><summary>Éléments ayant servi à la déduction</summary><ul>@for (e of evidence(p.evidence); track $index) { <li>{{ e }}</li> }</ul></details> }
        </div>
      } @else { <p class="muted">Aucun profil IA (IA non configurée ou étape non exécutée).</p> }

      <h2>Stack technique <span class="badge fact">Fait</span></h2>
      <div class="table-wrap"><table><thead><tr><th>Type</th><th>Nom</th><th>Version</th><th>Source</th></tr></thead><tbody>
        @for (s of i.stack; track $index) { <tr><td>{{ s.kind }}</td><td>{{ s.name }}</td><td>{{ s.version ?? '—' }}</td><td><app-src-link [analysisId]="analysisId()" [path]="s.sourceFile" [line]="s.sourceLine" /></td></tr> }
        @empty { <tr><td colspan="4" class="muted">@if (loaded()) { Rien détecté. }</td></tr> }
      </tbody></table></div>

      <h2>Dépendances ({{ i.dependencies.length }})</h2>
      <div class="table-wrap" style="max-height: 420px; overflow: auto"><table><thead><tr><th>Écosystème</th><th>Nom</th><th>Version</th><th>Portée</th><th>Source</th></tr></thead><tbody>
        @for (d of i.dependencies; track $index) { <tr><td>{{ d.ecosystem }}</td><td>{{ d.name }} @if (!d.direct) { <span class="muted">(transitive)</span> }</td><td>{{ d.version ?? '—' }}</td><td>{{ d.scope ?? '' }}</td><td><app-src-link [analysisId]="analysisId()" [path]="d.sourceFile" [line]="d.sourceLine" /></td></tr> }
        @empty { <tr><td colspan="5" class="muted">@if (loaded()) { Aucune dépendance. }</td></tr> }
      </tbody></table></div>

      <h2>CI/CD</h2>
      <ul>@for (c of i.cicd; track $index) { <li>{{ c.name }} <app-src-link [analysisId]="analysisId()" [path]="c.sourceFile" [line]="c.sourceLine" /></li> } @empty { @if (loaded()) { <li class="muted">Aucune configuration CI/CD détectée.</li> } }</ul>

      <h2>Obsolescence</h2>
      <div class="table-wrap"><table><thead><tr><th>Produit</th><th>Version</th><th>Fin de support</th><th>Statut</th><th>Source</th><th>Vérifié le</th></tr></thead><tbody>
        @for (e of i.eol; track $index) { <tr><td>{{ e.product }}</td><td>{{ e.version }}</td><td>{{ e.eolDate ?? '—' }}</td><td><span class="badge" [class.ko]="e.status === 'EOL'" [class.warn]="e.status === 'NEAR_EOL'">{{ e.status }}</span></td>
          <td>@if (e.sourceUrl) { <a [href]="e.sourceUrl" target="_blank" rel="noopener">{{ e.sourceUrl }}</a> }</td><td>{{ e.checkedAt ?? '—' }}</td></tr> }
        @empty { <tr><td colspan="6" class="muted">@if (loaded()) { Aucune donnée d'obsolescence. }</td></tr> }
      </tbody></table></div>
    } @else if (error()) { <div class="alert" role="alert">Inventaire indisponible.</div> } @else { <p class="muted">Chargement…</p> }

    <h2>Étapes de l'analyse</h2>
    <ul class="steps">@for (s of steps(); track s.step) { <li>{{ icon(s.status) }} <strong>{{ s.step }}</strong> — {{ s.status }} @if (s.message) { <span class="muted">({{ s.message }})</span> }</li> }</ul>
  `,
  styles: `.steps { list-style: none; padding: 0; }`,
})
export class OverviewTab {
  readonly analysisId = input.required<number>();
  readonly steps = input<AnalysisStep[]>([]);
  private api = inject(ApiService);
  readonly inv = signal<Inventory | null>(null);
  readonly error = signal(false);
  readonly loaded = signal(false);
  constructor() {
    // Changement d'analyse : on réinitialise tous les signaux (I31).
    effect(() => { this.analysisId(); this.inv.set(null); this.error.set(false); this.loaded.set(false); });
    effect((oc) => this.api.inventory(this.analysisId()).pipe(until(oc)).subscribe({
      next: (i) => { this.inv.set(i); this.error.set(false); this.loaded.set(true); },
      error: () => { this.inv.set(null); this.error.set(true); },
    }));
  }
  icon(s: string) { return ({ DONE: '✅', FAILED: '❌', ERROR: '❌', SKIPPED: '⏭', RUNNING: '⏳', PENDING: '⏳' } as Record<string, string>)[s] ?? '•'; }
  splitParagraphs(text: string): string[] { return text.split(/\n\s*\n/).map((s) => s.trim()).filter(Boolean); }
  evidence(e: unknown): string[] {
    if (e == null) return [];
    if (Array.isArray(e)) return e.map((x) => (typeof x === 'string' ? x : JSON.stringify(x)));
    return [typeof e === 'string' ? e : JSON.stringify(e)];
  }
}
