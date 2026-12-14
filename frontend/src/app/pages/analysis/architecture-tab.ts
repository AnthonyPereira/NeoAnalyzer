import { NgTemplateOutlet } from '@angular/common';
import { until } from '../../core/util';
import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/errors';
import { Architecture, ClassUml, JavaEndpoint, JavaPackage, JavaType, PackageUml, SequenceUml, Source } from '../../core/models';
import { MermaidDiagramComponent } from '../../diagram/mermaid-diagram';
import { SrcLinkComponent } from '../../source/src-link';

@Component({
  selector: 'app-architecture-tab',
  imports: [FormsModule, NgTemplateOutlet, MermaidDiagramComponent, SrcLinkComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2>Diagramme de classes <span class="badge fact">Déterministe</span></h2>
    <div class="row-flex">
      <label>Vue
        <select [ngModel]="view()" (ngModelChange)="view.set($event)"><option value="summary">Synthèse</option><option value="package">Par package</option></select></label>
      @if (view() === 'package') {
        <label>Package <select [ngModel]="pkg()" (ngModelChange)="pkg.set($event)">
          <option value="">— choisir —</option>@for (p of packages(); track p.name) { <option [value]="p.name">{{ p.name }} ({{ p.typeCount }})</option> }</select></label>
      }
      <label><input type="checkbox" [ngModel]="hide()" (ngModelChange)="hide.set($event)" /> Masquer getters/setters</label>
    </div>
    @if (cls(); as c) {
      @if (c.truncated) { <div class="notice">Diagramme tronqué (trop d'éléments) : choisissez la vue par package pour le détail.</div> }
      <app-mermaid-diagram [definition]="c.mermaid" [nodes]="c.nodes" [analysisId]="analysisId()" name="diagramme-classes" />
    } @else if (view() === 'package' && !pkg()) { <p class="muted">Choisissez un package.</p> } @else { <p class="muted">{{ clsMsg() || 'Chargement…' }}</p> }

    <h2>Diagramme de packages <span class="badge fact">Déterministe</span></h2>
    @if (pk(); as p) {
      @if (p.cycles.length) {
        <div class="alert" role="alert"><strong>{{ p.cycles.length }} cycle(s) de dépendances entre packages</strong> (en rouge dans le diagramme) :
          <ul>@for (c of p.cycles; track $index) { <li>{{ c.join(' → ') }}</li> }</ul></div>
      } @else { <p><span class="badge ok">Aucun cycle de packages</span></p> }
      <app-mermaid-diagram [definition]="p.mermaid" [nodes]="p.nodes" [analysisId]="analysisId()" name="diagramme-packages" />
    } @else if (pkErr()) { <div class="alert" role="alert">Diagramme de packages indisponible.</div> } @else { <p class="muted">Chargement…</p> }

    <h2>Diagramme de séquence</h2>
    <div class="row-flex">
      <label>Endpoint <select [ngModel]="ep()" (ngModelChange)="ep.set($event)">
        <option [ngValue]="null">— choisir —</option>@for (e of endpoints(); track e.id) { <option [ngValue]="e.id">{{ e.method }} {{ e.path }}</option> }</select></label>
      <label><input type="checkbox" [ngModel]="ai()" (ngModelChange)="ai.set($event)" /> Mise en forme IA</label>
      <a class="btn secondary small" [href]="buildCsvUrl()" download="endpoints.csv">Exporter les endpoints (CSV)</a>
    </div>
    @if (seqErr()) { <div class="alert" role="alert">{{ seqErr() }}</div> }
    @if (seq(); as s) {
      @if (s.aiFormatted) { <span class="badge ai">Mise en forme par l'IA</span> }
      <app-mermaid-diagram [definition]="s.mermaid" [analysisId]="analysisId()" name="diagramme-sequence" />
      @if (s.uncertain.length) { <h3>Appels incertains (non résolus)</h3><ul>@for (u of s.uncertain; track $index) { <li>{{ text(u) }}</li> }</ul> }
    } @else if (epErr()) { <div class="alert" role="alert">Endpoints indisponibles.</div> } @else if (!epLoaded()) { <p class="muted">Chargement…</p> } @else if (!endpoints().length) { <p class="muted">Aucun endpoint détecté.</p> }

    <h2>Top 10 complexité</h2>
    <div class="table-wrap"><table><thead><tr><th>Type</th><th>Complexité</th><th>LOC</th><th>Fan-in / out</th><th>Source</th></tr></thead><tbody>
      @for (t of top(); track t.fqn) { <tr><td>{{ t.fqn }}</td><td>{{ t.complexity }}</td><td>{{ t.loc }}</td><td>{{ t.fanIn }} / {{ t.fanOut }}</td><td><app-src-link [analysisId]="analysisId()" [path]="t.filePath" [line]="t.startLine" /></td></tr> }
      @empty { <tr><td colspan="5" class="muted">@if (topErr()) { Métriques indisponibles. } @else { Pas de métriques. }</td></tr> }
    </tbody></table></div>

    <h2>Résumé d'architecture <span class="badge ai">Généré par l'IA</span></h2>
    @if (archErr()) { <div class="notice">{{ archErr() }}</div> }
    @if (arch(); as a) {
      <div class="card"><p><strong>Style :</strong> {{ a.style }}</p><p>{{ a.overview }}</p></div>
      <h3>Modules</h3><ul>@for (m of a.modules; track $index) { <li><strong>{{ m.name }}</strong> — {{ m.responsibility }} <ng-container [ngTemplateOutlet]="srcs" [ngTemplateOutletContext]="{ $implicit: m }" /></li> }</ul>
      <h3>Flux</h3><ul>@for (f of a.flows; track $index) { <li><strong>{{ f.name }}</strong> — {{ f.description }} <ng-container [ngTemplateOutlet]="srcs" [ngTemplateOutletContext]="{ $implicit: f }" /></li> }</ul>
      <h3>Technologies</h3><p>@for (t of a.technologies; track $index) { <span class="badge">{{ t }}</span> }</p>
      <h3>Points d'attention</h3><ul>@for (p of a.attentionPoints; track $index) { <li>{{ p.text }} <ng-container [ngTemplateOutlet]="srcs" [ngTemplateOutletContext]="{ $implicit: p }" /></li> }</ul>
    }
    <ng-template #srcs let-it>
      @for (s of it.sources ?? []; track $index) { <app-src-link [analysisId]="analysisId()" [path]="s.filePath" [line]="s.line" /> }
      @if (it.unsourced || !(it.sources?.length)) { <span class="badge warn">non sourcé</span> }
    </ng-template>
  `,
})
export class ArchitectureTab {
  readonly analysisId = input.required<number>();
  private api = inject(ApiService);
  readonly view = signal('summary');
  readonly pkg = signal('');
  readonly hide = signal(true);
  readonly packages = signal<JavaPackage[]>([]);
  readonly cls = signal<ClassUml | null>(null);
  readonly clsMsg = signal('');
  readonly pk = signal<PackageUml | null>(null);
  readonly endpoints = signal<JavaEndpoint[]>([]);
  readonly ep = signal<number | null>(null);
  readonly ai = signal(false);
  readonly seq = signal<SequenceUml | null>(null);
  readonly seqErr = signal('');
  readonly top = signal<JavaType[]>([]);
  readonly arch = signal<Architecture | null>(null);
  readonly archErr = signal('');
  readonly pkErr = signal(false);
  readonly epErr = signal(false);
  readonly topErr = signal(false);
  readonly epLoaded = signal(false);

  constructor() {
    effect((oc) => {
      const id = this.analysisId();
      // Changement d'analyse : on réinitialise tous les signaux (I31).
      this.packages.set([]); this.pk.set(null); this.endpoints.set([]); this.top.set([]);
      this.arch.set(null); this.archErr.set(''); this.cls.set(null); this.clsMsg.set('');
      this.seq.set(null); this.seqErr.set('');
      this.ep.set(null); this.pkg.set('');
      this.pkErr.set(false); this.epErr.set(false); this.topErr.set(false); this.epLoaded.set(false);
      this.api.packages(id).pipe(until(oc)).subscribe({ next: (p) => this.packages.set(p), error: () => undefined });
      this.api.packageUml(id).pipe(until(oc)).subscribe({ next: (p) => this.pk.set(p), error: () => this.pkErr.set(true) });
      this.api.endpoints(id).pipe(until(oc)).subscribe({ next: (e) => { this.endpoints.set(e); this.epLoaded.set(true); }, error: () => this.epErr.set(true) });
      this.api.topMetrics(id).pipe(until(oc)).subscribe({ next: (t) => this.top.set(t), error: () => this.topErr.set(true) });
      this.api.architecture(id).pipe(until(oc)).subscribe({ next: (a) => this.arch.set(a), error: (e) => this.archErr.set(errorMessage(e) || "Résumé d'architecture indisponible (IA non configurée).") });
    });
    effect((oc) => {
      const id = this.analysisId(); const view = this.view(); const hide = this.hide();
      const pkg = view === 'package' ? this.pkg() : '';
      if (view === 'package' && !pkg) { this.cls.set(null); return; }
      this.clsMsg.set('');
      this.api.classUml(id, view, pkg, hide).pipe(until(oc)).subscribe({ next: (c) => this.cls.set(c), error: (e) => { this.cls.set(null); this.clsMsg.set(errorMessage(e)); } });
    });
    effect((oc) => {
      const id = this.analysisId(); const ep = this.ep(); const ai = this.ai();
      this.seqErr.set('');
      if (ep == null) { this.seq.set(null); return; }
      this.api.sequenceUml(id, ep, ai).pipe(until(oc)).subscribe({ next: (s) => this.seq.set(s), error: (e) => { this.seq.set(null); this.seqErr.set(errorMessage(e)); } });
    });
  }
  buildCsvUrl() { return this.api.endpointsCsvUrl(this.analysisId()); }
  text(u: unknown) { return typeof u === 'string' ? u : JSON.stringify(u); }
}
