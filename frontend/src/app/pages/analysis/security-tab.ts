import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../core/api.service';
import { Finding, SecurityReport } from '../../core/models';
import { SEVERITIES, sevClass, sevRank } from '../../core/util';
import { SrcLinkComponent } from '../../shared/src-link';
import { STATUSES } from './quality-tab';

@Component({
  selector: 'app-security-tab',
  imports: [FormsModule, SrcLinkComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="disclaimer" role="note">{{ r()?.disclaimer ?? 'Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel.' }}</div>
    @if (r(); as r) {
      <div class="row-flex">
        <h2>Synthèse</h2> @if (r.aiGenerated) { <span class="badge ai">Généré par l'IA</span> }
        <span class="spacer"></span>
        <a class="btn secondary small" [href]="mdUrl()" download="rapport-securite.md">Télécharger le rapport (Markdown)</a>
      </div>
      @if (r.summary) { <div class="card">{{ r.summary }}</div> } @else { <p class="muted">Pas de synthèse IA.</p> }
      <div class="row-flex">
        @for (s of sevs; track s) { <span [class]="sev(s)" style="font-size: 1rem; padding: .2rem .8rem">{{ s }} : {{ r.counts[s] ?? 0 }}</span> }
      </div>

      <h2>Constats ({{ r.findings.length }})</h2>
      <div class="table-wrap"><table>
        <thead><tr><th></th><th>Sévérité</th><th>Constat</th><th>Source</th><th>Détection / verdict</th><th>Statut</th></tr></thead>
        <tbody>
        @for (f of r.findings; track f.id) {
          <tr>
            <td><button type="button" class="small secondary" (click)="toggle(f.id)" [attr.aria-expanded]="open().has(f.id)" aria-label="Détails">{{ open().has(f.id) ? '▾' : '▸' }}</button></td>
            <td><span [class]="sev(f.severity)">{{ f.severity }}</span></td>
            <td><strong>{{ f.rule ?? f.ruleId ?? f.category }}</strong><br />{{ f.title ?? f.message }}</td>
            <td><app-src-link [analysisId]="analysisId()" [path]="f.filePath ?? f.file" [line]="f.line" /></td>
            <td><span class="badge fact">Détection déterministe</span>
              @if (verdict(f); as v) { <br /><span class="badge ai">{{ v }}</span> }</td>
            <td>{{ statusLabel(f.status) }}</td>
          </tr>
          @if (open().has(f.id)) {
            <tr><td></td><td colspan="5">
              @if (f.evidence) { <p><strong>Preuve (secrets masqués) :</strong></p><pre>{{ f.evidence }}</pre> }
              @if (f.explanation) { <p><span class="badge ai">IA</span> <strong>Explication :</strong> {{ f.explanation }}</p> }
              @if (f.exploitScenario ?? f.scenario) { <p><span class="badge ai">IA</span> <strong>Scénario d'exploitation :</strong> {{ f.exploitScenario ?? f.scenario }}</p> }
              @if (f.fix ?? f.remediation) { <p><span class="badge ai">IA</span> <strong>Correction :</strong> {{ f.fix ?? f.remediation }}</p> }
              @if (endpoints(f).length) { <p><strong>Endpoints exposés :</strong></p><ul>@for (e of endpoints(f); track $index) { <li><code>{{ e }}</code></li> }</ul> }
              <div class="row-flex">
                <label>Statut <select [ngModel]="draft(f).status" (ngModelChange)="setDraft(f, { status: $event })">@for (s of statuses; track s[0]) { <option [value]="s[0]">{{ s[1] }}</option> }</select></label>
                <label>Commentaire <input type="text" size="40" [ngModel]="draft(f).comment" (ngModelChange)="setDraft(f, { comment: $event })" /></label>
                <button type="button" class="small" (click)="save(f)">Enregistrer</button>
                @if (saved().has(f.id)) { <span class="badge ok">Enregistré</span> }
              </div>
            </td></tr>
          }
        } @empty { <tr><td colspan="6" class="muted">Aucun constat.</td></tr> }
        </tbody>
      </table></div>

      <h2>Dépendances vulnérables ({{ r.vulnerabilities.length }})</h2>
      @if (r.vulnerabilityCheck && !r.vulnerabilityCheck.checked) {
        <div class="notice" role="alert">Vérification OSV non effectuée@if (r.vulnerabilityCheck.error) { : {{ r.vulnerabilityCheck.error }} }</div>
      } @else if (r.vulnerabilityCheck?.checkedAt) { <p class="muted">Vérifié via OSV.dev le {{ r.vulnerabilityCheck?.checkedAt }}</p> }
      <div class="table-wrap"><table>
        <thead><tr><th>Dépendance</th><th>CVE</th><th>Sévérité</th><th>Version corrigée</th><th>Source</th><th>Date</th></tr></thead>
        <tbody>
          @for (v of r.vulnerabilities; track $index) {
            <tr><td>{{ v.name }} {{ v.version }}</td><td>{{ v.cve ?? v.id }}</td><td><span [class]="sev(v.severity)">{{ v.severity ?? '?' }}</span></td>
              <td>{{ v.fixedVersion ?? v.fixed ?? '—' }}</td>
              <td>@if (v.url ?? v.sourceUrl; as u) { <a [href]="u" target="_blank" rel="noopener">OSV</a> }</td><td>{{ v.publishedAt ?? '—' }}</td></tr>
          } @empty { <tr><td colspan="6" class="muted">Aucune dépendance vulnérable connue.</td></tr> }
        </tbody>
      </table></div>
    } @else { <p class="muted">Chargement du rapport…</p> }
  `,
  styles: `.spacer { flex: 1; }`,
})
export class SecurityTab {
  readonly analysisId = input.required<number>();
  private api = inject(ApiService);
  readonly r = signal<SecurityReport | null>(null);
  readonly open = signal(new Set<number>());
  readonly saved = signal(new Set<number>());
  private drafts = signal<Record<number, { status: string; comment: string }>>({});
  readonly sevs = SEVERITIES;
  readonly statuses = STATUSES;
  sev = sevClass;

  constructor() {
    effect(() => this.api.security(this.analysisId()).subscribe({
      next: (r) => this.r.set({ ...r, findings: [...r.findings].sort((a, b) => sevRank(a.severity) - sevRank(b.severity)) }),
      error: () => undefined,
    }));
  }
  mdUrl() { return this.api.securityMdUrl(this.analysisId()); }
  toggle(id: number) { this.open.update((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; }); }
  statusLabel(s?: string | null) { return STATUSES.find((x) => x[0] === (s ?? 'OPEN'))?.[1] ?? s ?? 'Ouvert'; }
  verdict(f: Finding): string | null {
    const v = String(f.aiVerdict ?? f.verdict ?? '').toUpperCase();
    if (!v && !f.aiQualified) return null;
    if (v.includes('FALSE')) return 'Faux positif probable';
    if (v.includes('TRUE')) return 'Vrai positif probable';
    if (v) return 'À vérifier';
    return f.aiQualified ? 'À vérifier' : null;
  }
  endpoints(f: Finding): string[] {
    let x: unknown = f.extra;
    if (typeof x === 'string') { try { x = JSON.parse(x); } catch { return [x as string]; } }
    if (x == null) return [];
    const list = Array.isArray(x) ? x : (x as { endpoints?: unknown[] }).endpoints ?? [];
    return list.map((e) => (typeof e === 'string' ? e : JSON.stringify(e)));
  }
  draft(f: Finding) { return this.drafts()[f.id] ?? { status: f.status ?? 'OPEN', comment: f.statusComment ?? '' }; }
  setDraft(f: Finding, p: Partial<{ status: string; comment: string }>) { this.drafts.update((d) => ({ ...d, [f.id]: { ...this.draft(f), ...p } })); }
  save(f: Finding) {
    const d = this.draft(f);
    this.api.patchFinding(f.id, d.status, d.comment).subscribe((res) => {
      f.status = res.status; f.statusComment = res.statusComment;
      this.saved.update((s) => new Set(s).add(f.id));
      setTimeout(() => this.saved.update((s) => { const n = new Set(s); n.delete(f.id); return n; }), 2000);
    });
  }
}
