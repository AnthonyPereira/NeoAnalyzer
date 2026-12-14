import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { ApiService } from '../core/api.service';
import { MapData } from '../core/models';
import { DiagramNode, MermaidDiagramComponent } from '../diagram/mermaid-diagram';

const esc = (s: string) => s.replace(/["\\]/g, "'");

@Component({
  selector: 'app-map',
  imports: [MermaidDiagramComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <h1>Carte du patrimoine</h1>
      <p class="muted">Applications regroupées par domaine (déduit par l'IA) et technologies utilisées. Cliquer sur une application ouvre sa fiche.</p>
      @if (diagram(); as g) {
        <app-mermaid-diagram [definition]="g.def" [nodes]="g.nodes" [navigateToCode]="false" name="carte-patrimoine" (nodeClick)="open($event)" />
      } @else if (error()) { <div class="alert" role="alert">Carte indisponible.</div> } @else { <p class="muted">Chargement…</p> }
    </div>
  `,
})
export class MapPage {
  private router = inject(Router);
  readonly data = signal<MapData | null>(null);
  readonly error = signal(false);
  readonly loaded = signal(false);
  readonly diagram = computed(() => {
    const d = this.data();
    if (!d) return null;
    const ids = new Map<string, string>();
    d.nodes.forEach((n, i) => ids.set(n.id, `${n.type === 'APP' ? 'a' : 't'}${i}`));
    const lines = ['flowchart LR'];
    const nodes: DiagramNode[] = [];
    const domains = [...new Set(d.nodes.filter((n) => n.type === 'APP').map((n) => n.domain ?? 'Non classé'))];
    domains.forEach((dom, k) => {
      lines.push(`  subgraph d${k}["${esc(dom)}"]`);
      for (const n of d.nodes.filter((x) => x.type === 'APP' && (x.domain ?? 'Non classé') === dom)) {
        lines.push(`    ${ids.get(n.id)}["${esc(n.label)}"]`);
        if (n.analysisId != null) nodes.push({ mermaidId: ids.get(n.id)!, fqn: String(n.analysisId), filePath: 'fiche', line: null });
      }
      lines.push('  end');
    });
    for (const n of d.nodes.filter((x) => x.type === 'TECH')) lines.push(`  ${ids.get(n.id)}(["${esc(n.label)}"])`);
    for (const e of d.edges) if (ids.has(e.from) && ids.has(e.to)) lines.push(`  ${ids.get(e.from)} --> ${ids.get(e.to)}`);
    lines.push('  classDef tech fill:#e3f2fd,stroke:#0b3d91;');
    const tech = d.nodes.filter((x) => x.type === 'TECH').map((n) => ids.get(n.id));
    if (tech.length) lines.push(`  class ${tech.join(',')} tech;`);
    return { def: lines.join('\n'), nodes };
  });
  constructor() {
    inject(ApiService).map().subscribe({
      next: (m) => { this.data.set(m); this.error.set(false); this.loaded.set(true); },
      error: () => { this.data.set(null); this.error.set(true); },
    });
  }
  open(n: DiagramNode) { void this.router.navigate(['/analyses', n.fqn]); }
}
