import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { until } from '../../core/util';
import { ApiService } from '../../core/api.service';
import { LlmCalls } from '../../core/models';

@Component({
  selector: 'app-calls-tab',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2>Appels au modèle</h2>
    @if (d(); as d) {
      <p>{{ d.totals.count }} appels · {{ d.totals.promptTokens }} tokens en entrée · {{ d.totals.completionTokens }} en sortie · {{ (d.totals.durationMs / 1000).toFixed(1) }} s</p>
      <div class="table-wrap"><table>
        <thead><tr><th>Date</th><th>Usage</th><th>Modèle</th><th>Tokens (entrée / sortie)</th><th>Durée</th><th>Statut</th></tr></thead>
        <tbody>
          @for (c of d.calls; track c.id) {
            <tr><td>{{ c.createdAt }}</td><td>{{ c.purpose }}</td><td>{{ c.model }}</td><td>{{ c.promptTokens }} / {{ c.completionTokens }}</td><td>{{ c.durationMs }} ms</td>
              <td><span class="badge" [class.ok]="c.status === 'OK'" [class.ko]="c.status !== 'OK'">{{ c.status }}</span> {{ c.error }}</td></tr>
          } @empty { <tr><td colspan="6" class="muted">Aucun appel IA pour cette analyse.</td></tr> }
        </tbody>
      </table></div>
    } @else if (err()) { <div class="alert" role="alert">Appels au modèle indisponibles.</div> } @else { <p class="muted">Chargement…</p> }
  `,
})
export class CallsTab {
  readonly analysisId = input.required<number>();
  private api = inject(ApiService);
  readonly d = signal<LlmCalls | null>(null);
  readonly err = signal(false);
  constructor() {
    effect((oc) => {
      // Changement d'analyse : on réinitialise les signaux (I31).
      this.analysisId();
      this.d.set(null); this.err.set(false);
      this.api.llmCalls(this.analysisId()).pipe(until(oc)).subscribe({
        next: (d) => this.d.set(d),
        error: () => this.err.set(true),
      });
    });
  }
}
