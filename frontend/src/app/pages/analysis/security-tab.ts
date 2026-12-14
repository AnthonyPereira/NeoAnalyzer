import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../core/api.service';
import { Finding, FindingStatus, SecurityReport } from '../../core/models';
import { SEVERITIES, sevClass, sevRank, until } from '../../core/util';
import { SrcLinkComponent } from '../../source/src-link';
import { STATUSES } from './quality-tab';

@Component({
  selector: 'app-security-tab',
  imports: [FormsModule, SrcLinkComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="disclaimer" role="note">{{ r()?.disclaimer ?? 'Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel.' }}</div>
    @if (r(); as r) {
      <div class="row-flex">
        <h2>Synthèse</h2> @if (r.summary.aiGenerated) { <span class="badge ai">Généré par l'IA</span> }
        <span class="spacer"></span>
        <a class="btn secondary small" [href]="mdUrl()" download="rapport-securite.md">Télécharger le rapport (Markdown)</a>
      </div>
      <div class="card">{{ r.summary.text }}@if (r.summary.priorities?.length) { <p><strong>Priorités :</strong></p><ol>@for (p of r.summary.priorities; track $index) { <li>{{ p }}</li> }</ol> }</div>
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
            <td><strong>{{ f.rule }}</strong><br />{{ f.title }}</td>
            <td><app-src-link [analysisId]="analysisId()" [path]="f.filePath" [line]="f.startLine" /></td>
            <td><span class="badge fact">Détection déterministe</span>
              @if (verdict(f); as v) { <br /><span class="badge ai">{{ v }}</span> }</td>
            <td>{{ statusLabel(f.status) }}</td>
          </tr>
          @if (open().has(f.id)) {
            <tr><td></td><td colspan="5">
              @if (f.evidence) { <p><strong>Preuve (secrets masqués) :</strong></p><pre>{{ f.evidence }}</pre> }
              @if (f.aiExplanation) { <p><span class="badge ai">IA</span> <strong>Explication :</strong> {{ f.aiExplanation }}</p> }
              @if (f.aiExploit) { <p><span class="badge ai">IA</span> <strong>Scénario d'exploitation :</strong> {{ f.aiExploit }}</p> }
              @if (f.aiFix) { <p><span class="badge ai">IA</span> <strong>Correction :</strong> {{ f.aiFix }}</p> }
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
      @if (r.vulnerabilityCheck && (!r.vulnerabilityCheck.checked || (r.vulnerabilityCheck.uncheckedDependencies ?? 0) > 0 || r.vulnerabilityCheck.error)) {
        <div class="notice" role="alert">
          @if (!r.vulnerabilityCheck.checked) {
            Vérification OSV non effectuée@if (r.vulnerabilityCheck.error) { : {{ r.vulnerabilityCheck.error }} }
          } @else {
            Vérification OSV partielle@if (r.vulnerabilityCheck.error) { : {{ r.vulnerabilityCheck.error }} } @if ((r.vulnerabilityCheck.uncheckedDependencies ?? 0) > 0) { — {{ r.vulnerabilityCheck.uncheckedDependencies }} dépendance(s) non vérifiée(s) (version manquante ou plage non exploitable). }
          }
        </div>
      } @else if (r.vulnerabilityCheck.checkedAt) { <p class="muted">Vérifié via OSV.dev le {{ r.vulnerabilityCheck?.checkedAt }}</p> }
      <div class="table-wrap"><table>
        <thead><tr><th>Dépendance</th><th>CVE</th><th>Sévérité</th><th>Version corrigée</th><th>Source</th><th>Vérifié le</th></tr></thead>
        <tbody>
          @for (v of r.vulnerabilities; track $index) {
            <tr><td>{{ v.name }} {{ v.version }}</td><td>{{ v.vulnId }} @if (v.aliases.length) { <span class="muted">({{ v.aliases.join(', ') }})</span> }</td><td><span [class]="sev(v.severity)">{{ v.severity }}</span></td>
              <td>{{ v.fixedVersion ?? '—' }}</td>
              <td>@if (v.sourceUrl; as u) { <a [href]="u" target="_blank" rel="noopener">OSV</a> }</td><td>{{ v.checkedAt ?? '—' }}</td></tr>
          } @empty { <tr><td colspan="6" class="muted">@if (r.vulnerabilityCheck?.checked && !r.vulnerabilityCheck?.uncheckedDependencies && !r.vulnerabilityCheck?.error) { Aucune dépendance vulnérable connue. } @else { Résultat incomplet ou inconnu : vérification OSV non effectuée ou partielle. }</td></tr> }
        </tbody>
    </table></div>
    } @else if (error()) { <div class="alert" role="alert">Rapport de sécurité indisponible.</div> } @else { <p class="muted">Chargement du rapport…</p> }
  `,
  styles: `.spacer { flex: 1; }`,
})
export class SecurityTab {
  readonly analysisId = input.required<number>();
  private api = inject(ApiService);
  readonly r = signal<SecurityReport | null>(null);
  readonly error = signal(false);
  readonly open = signal(new Set<number>());
  readonly saved = signal(new Set<number>());
  private drafts = signal<Record<number, { status: FindingStatus; comment: string }>>({});
  readonly sevs = SEVERITIES;
  readonly statuses = STATUSES;
  sev = sevClass;

  constructor() {
    // Changement d'analyse : on réinitialise tous les signaux (I31).
    effect(() => {
      this.analysisId();
      this.r.set(null); this.open.set(new Set()); this.saved.set(new Set()); this.drafts.set({}); this.error.set(false);
    });
    effect((oc) => this.api.security(this.analysisId()).pipe(until(oc)).subscribe({
      next: (r) => {
        this.r.set({ ...r, findings: [...r.findings].sort((a, b) => sevRank(a.severity) - sevRank(b.severity)) });
        this.error.set(false);
      },
      error: () => { this.r.set(null); this.error.set(true); },
    }));
  }
  mdUrl() { return this.api.securityMdUrl(this.analysisId()); }
  toggle(id: number) { this.open.update((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; }); }
  statusLabel(s: FindingStatus) { return STATUSES.find((x) => x[0] === s)?.[1] ?? s; }
  verdict(f: Finding): string | null {
    return f.aiVerdict === 'TRUE_POSITIVE' ? 'Vrai positif probable' : f.aiVerdict === 'FALSE_POSITIVE' ? 'Faux positif probable' : f.aiVerdict === 'TO_CHECK' ? 'À vérifier' : null;
  }
  endpoints(f: Finding): string[] {
    let x: unknown = f.extra;
    if (typeof x === 'string') { try { x = JSON.parse(x); } catch { return [x as string]; } }
    if (x == null) return [];
    const list = Array.isArray(x) ? x : (x as { endpoints?: unknown[] }).endpoints ?? [];
    return list.map((e) => (typeof e === 'string' ? e : JSON.stringify(e)));
  }
  draft(f: Finding) { return this.drafts()[f.id] ?? { status: f.status, comment: f.statusComment ?? '' }; }
  setDraft(f: Finding, p: Partial<{ status: FindingStatus; comment: string }>) { this.drafts.update((d) => ({ ...d, [f.id]: { ...this.draft(f), ...p } })); }
  save(f: Finding) {
    const d = this.draft(f);
    this.api.patchFinding(f.id, d.status, d.comment).subscribe((res) => {
      this.r.update((r) => r && { ...r, findings: r.findings.map((x) => (x.id === f.id ? { ...x, status: res.status as FindingStatus, statusComment: res.statusComment } : x)) });
      this.saved.update((s) => new Set(s).add(f.id));
      setTimeout(() => this.saved.update((s) => { const n = new Set(s); n.delete(f.id); return n; }), 2000);
    });
  }
}
