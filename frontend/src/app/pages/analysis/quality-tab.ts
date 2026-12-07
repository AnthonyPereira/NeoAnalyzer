import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/errors';
import { Finding, FindingStatus, Refactoring } from '../../core/models';
import { sevClass, sevRank, until } from '../../core/util';
import { DiffComponent } from '../../shared/diff';
import { SrcLinkComponent } from '../../shared/src-link';

export const STATUSES: [FindingStatus, string][] = [['TODO', 'À traiter'], ['CONFIRMED', 'Confirmé'], ['FALSE_POSITIVE', 'Faux positif'], ['FIXED', 'Corrigé']];

@Component({
  selector: 'app-quality-tab',
  imports: [FormsModule, SrcLinkComponent, DiffComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2>Problèmes de conception</h2>
    <p class="muted">Détection déterministe ; explications et étapes de refactorisation proposées par l'IA.</p>
    @if (findings(); as list) {
      <div class="table-wrap"><table><thead><tr><th>Sévérité</th><th>Règle</th><th>Source</th><th>Principe</th><th>Effort</th><th>Statut</th></tr></thead><tbody>
        @for (f of list; track f.id) {
          <tr>
            <td><span [class]="sev(f.severity)">{{ f.severity }}</span></td>
            <td><strong>{{ f.rule }}</strong><br />{{ f.title }}</td>
            <td><app-src-link [analysisId]="analysisId()" [path]="f.filePath" [line]="f.startLine" /></td>
            <td>{{ (f.principle ?? f.cwe) ?? '—' }}</td><td>{{ (diffs()[f.id]?.effort ?? f.aiEffort) ?? '—' }}</td>
            <td><select [ngModel]="f.status" (ngModelChange)="setStatus(f, $event)" aria-label="Statut">@for (s of statuses; track s[0]) { <option [value]="s[0]">{{ s[1] }}</option> }</select></td>
          </tr>
          <tr><td colspan="6">
            @if (f.aiExplanation) { <p><span class="badge ai">Explication de l'IA</span> {{ f.aiExplanation }}</p> }
            @if (steps(f).length) { <p><strong>Étapes de refactorisation :</strong></p><ol>@for (s of steps(f); track $index) { <li><strong>{{ s.action }}</strong> @if (s.detail) { — {{ s.detail }} }</li> }</ol> }
            <button type="button" class="small" (click)="propose(f)" [disabled]="busy().has(f.id)">Proposer un diff</button>
            @if (errs()[f.id]) { <div class="alert" role="alert">{{ errs()[f.id] }}</div> }
            @if (diffs()[f.id]; as r) { <app-diff [diff]="r.diff" /> }
          </td></tr>
        } @empty { <tr><td colspan="6" class="muted">Aucun problème de conception relevé.</td></tr> }
      </tbody></table></div>
    } @else { <p class="muted">Chargement…</p> }
  `,
})
export class QualityTab {
  readonly analysisId = input.required<number>();
  private api = inject(ApiService);
  readonly statuses = STATUSES;
  readonly findings = signal<Finding[] | null>(null);
  readonly diffs = signal<Record<number, Refactoring>>({});
  readonly errs = signal<Record<number, string>>({});
  readonly busy = signal(new Set<number>());
  sev = sevClass;

  constructor() {
    effect((oc) => this.api.quality(this.analysisId()).pipe(until(oc)).subscribe({
      next: (q) => this.findings.set([...q.findings].sort((a, b) => sevRank(a.severity) - sevRank(b.severity))),
      error: () => this.findings.set([]),
    }));
  }
  steps(f: Finding): { action: string; detail?: string | null }[] {
    const r = this.diffs()[f.id]?.steps;
    if (r?.length) return r.map((x, i) => (typeof x === 'string' ? { action: x } : (x as { action: string; detail?: string })));
    return f.aiRefactoring ?? [];
  }
  propose(f: Finding) {
    this.busy.update((b) => new Set(b).add(f.id));
    this.api.refactoring(f.id).subscribe({
      next: (r) => { this.diffs.update((d) => ({ ...d, [f.id]: r })); this.busy.update((b) => { const n = new Set(b); n.delete(f.id); return n; }); },
      error: (e) => { this.errs.update((d) => ({ ...d, [f.id]: errorMessage(e) })); this.busy.update((b) => { const n = new Set(b); n.delete(f.id); return n; }); },
    });
  }
  setStatus(f: Finding, status: FindingStatus) { this.api.patchFinding(f.id, status, f.statusComment ?? '').subscribe({
      next: (res) => this.findings.update((l) => l && l.map((x) => (x.id === f.id ? { ...x, status: res.status as FindingStatus, statusComment: res.statusComment } : x))),
      error: () => undefined,
    }); }
}
