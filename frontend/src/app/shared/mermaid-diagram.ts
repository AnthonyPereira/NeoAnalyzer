import { ChangeDetectionStrategy, Component, ElementRef, OnDestroy, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { Router } from '@angular/router';
import svgPanZoom from 'svg-pan-zoom';
import { download } from '../core/util';

export interface DiagramNode { mermaidId: string; fqn: string; filePath: string | null; line: number | null }

let initialized = false;
let counter = 0;
type MermaidApi = typeof import('mermaid').default;
async function loadMermaid(): Promise<MermaidApi> {
  const m = (await import('mermaid')).default;
  if (!initialized) {
    m.initialize({ startOnLoad: false, securityLevel: 'strict', theme: 'neutral', maxTextSize: 200000 });
    initialized = true;
  }
  return m;
}

/** Mermaid n'accepte pas deux rendus simultanés : on les enchaîne. */
let queue: Promise<unknown> = Promise.resolve();
function renderSerialized(id: string, def: string): Promise<{ svg: string }> {
  const job = queue.then(async () => {
    try {
      return await (await loadMermaid()).render(id, def);
    } finally {
      document.getElementById(id)?.remove();
      document.getElementById(`d${id}`)?.remove();
    }
  });
  queue = job.catch(() => undefined);
  return job;
}

/** Rendu Mermaid + zoom/déplacement + clic vers le code (E4-04) + export (E4-06). */
@Component({
  selector: 'app-mermaid-diagram',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="toolbar">
      <button type="button" (click)="zoom(1)" title="Zoom avant" aria-label="Zoom avant">+</button>
      <button type="button" (click)="zoom(-1)" title="Zoom arrière" aria-label="Zoom arrière">−</button>
      <button type="button" (click)="fit()">Ajuster</button>
      <span class="spacer"></span>
      <span class="muted">Exporter :</span>
      <button type="button" (click)="exportSvg()" [disabled]="!ready()">SVG</button>
      <button type="button" (click)="exportPng()" [disabled]="!ready()">PNG</button>
      <button type="button" (click)="download()">Source Mermaid</button>
      <button type="button" (click)="copy()">{{ copied() ? 'Copié' : 'Copier' }}</button>
    </div>
    @if (loading()) { <p class="muted">Rendu du diagramme…</p> }
    @if (error()) {
      <div class="alert" role="alert"><strong>Le diagramme n'a pas pu être rendu :</strong> {{ error() }}
        <details open><summary>Source Mermaid</summary><pre>{{ definition() }}</pre></details>
      </div>
    }
    <div #host class="host" [class.hidden]="error()"></div>
    @if (nodes().length && ready()) { <p class="muted small">Astuce : cliquer sur un élément ouvre son code source.</p> }
  `,
  styles: `
    .toolbar { display: flex; gap: .4rem; align-items: center; margin-bottom: .4rem; flex-wrap: wrap; }
    .spacer { flex: 1; }
    .host { border: 1px solid var(--border); background: #fff; height: 560px; overflow: hidden; }
    .host.hidden { display: none; }
    :host ::ng-deep .host svg { width: 100%; height: 100%; max-width: none !important; }
    :host ::ng-deep .host g.clickable { cursor: pointer; }
    :host ::ng-deep .host g.clickable:hover rect, :host ::ng-deep .host g.clickable:hover polygon { stroke: var(--primary); stroke-width: 3px; }
    .small { font-size: .8rem; margin: .2rem 0 0; }
  `,
})
export class MermaidDiagramComponent implements OnDestroy {
  readonly definition = input.required<string>();
  readonly nodes = input<DiagramNode[]>([]);
  readonly analysisId = input<number | null>(null);
  /** Nom de fichier de base pour les exports. */
  readonly name = input('diagramme');
  /** false : au lieu d'ouvrir le code, émet `nodeClick` (ex. carte → fiche). */
  readonly navigateToCode = input(true);
  readonly nodeClick = output<DiagramNode>();

  private router = inject(Router);
  private host = viewChild.required<ElementRef<HTMLDivElement>>('host');
  readonly loading = signal(false);
  readonly error = signal('');
  readonly ready = signal(false);
  readonly copied = signal(false);
  private pz: SvgPanZoom.Instance | null = null;
  private seq = 0;

  constructor() {
    effect(() => {
      const def = this.definition();
      const nodes = this.nodes();
      void this.render(def, nodes);
    });
  }

  ngOnDestroy() { this.seq++; this.pz?.destroy(); }

  private async render(def: string, nodes: DiagramNode[]) {
    const run = ++this.seq;
    this.loading.set(true);
    this.error.set('');
    this.ready.set(false);
    try {
      const { svg } = await renderSerialized(`mmd-${++counter}`, def);
      if (run !== this.seq) return;
      this.pz?.destroy();
      this.pz = null;
      const el = this.host().nativeElement;
      el.innerHTML = svg;
      const svgEl = el.querySelector('svg');
      if (!svgEl) throw new Error('SVG vide');
      svgEl.removeAttribute('style');
      svgEl.setAttribute('width', '100%');
      svgEl.setAttribute('height', '100%');
      this.makeClickable(svgEl, nodes);
      this.pz = svgPanZoom(svgEl, { zoomEnabled: true, controlIconsEnabled: false, fit: true, center: true, minZoom: 0.1, maxZoom: 30 });
      this.ready.set(true);
    } catch (e) {
      if (run !== this.seq) return;
      this.host().nativeElement.innerHTML = '';
      this.error.set(e instanceof Error ? e.message : String(e));
    } finally {
      if (run === this.seq) this.loading.set(false);
    }
  }

  private makeClickable(svg: SVGSVGElement, nodes: DiagramNode[]) {
    if (!nodes.length) return;
    const ids = nodes.filter((n) => n.filePath || !this.navigateToCode());
    svg.querySelectorAll<SVGGElement>('g[id]').forEach((g) => {
      let best: DiagramNode | null = null;
      for (const n of ids) {
        const id = g.id;
        const hit = id.includes(`-${n.mermaidId}-`) || id.endsWith(`-${n.mermaidId}`) || id === n.mermaidId;
        if (hit && (!best || n.mermaidId.length > best.mermaidId.length)) best = n;
      }
      if (!best || !(g.classList.contains('node') || g.classList.contains('classGroup') || /^(classId|flowchart)-/.test(g.id))) return;
      const target = best;
      g.classList.add('clickable');
      g.addEventListener('click', () => this.open(target));
    });
  }

  private open(n: DiagramNode) {
    if (!this.navigateToCode()) { this.nodeClick.emit(n); return; }
    const id = this.analysisId();
    if (id == null || !n.filePath) return;
    void this.router.navigate(['/analyses', id], { queryParams: { tab: 'code', path: n.filePath, line: n.line ?? undefined } });
  }

  zoom(dir: number) { if (dir > 0) this.pz?.zoomIn(); else this.pz?.zoomOut(); }
  fit() { this.pz?.resetZoom(); this.pz?.fit(); this.pz?.center(); }

  private serialize(): string {
    const svg = this.host().nativeElement.querySelector('svg') as SVGSVGElement;
    const clone = svg.cloneNode(true) as SVGSVGElement;
    // retire la transformation de zoom pour exporter le diagramme entier
    clone.querySelector('.svg-pan-zoom_viewport')?.removeAttribute('transform');
    clone.querySelector('.svg-pan-zoom_viewport')?.removeAttribute('style');
    const vb = svg.viewBox.baseVal;
    const box = (svg.querySelector('.svg-pan-zoom_viewport') as SVGGraphicsElement | null)?.getBBox();
    if (box) clone.setAttribute('viewBox', `${box.x - 10} ${box.y - 10} ${box.width + 20} ${box.height + 20}`);
    const w = box ? box.width + 20 : vb.width || 800;
    const h = box ? box.height + 20 : vb.height || 600;
    clone.setAttribute('width', String(w));
    clone.setAttribute('height', String(h));
    clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
    return new XMLSerializer().serializeToString(clone);
  }

  exportSvg() { download(`${this.name()}.svg`, this.serialize(), 'image/svg+xml'); }

  exportPng() {
    const xml = this.serialize();
    const m = /viewBox="[^"]*?([\d.]+) ([\d.]+)"/.exec(xml);
    const w = Number(/width="([\d.]+)"/.exec(xml)?.[1] ?? m?.[1] ?? 800);
    const h = Number(/height="([\d.]+)"/.exec(xml)?.[1] ?? m?.[2] ?? 600);
    const img = new Image();
    img.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = w * 2;
      canvas.height = h * 2;
      const ctx = canvas.getContext('2d')!;
      ctx.fillStyle = '#fff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      canvas.toBlob((b) => b && download(`${this.name()}.png`, b, 'image/png'), 'image/png');
    };
    img.onerror = () => this.error.set("Export PNG impossible (le SVG n'a pas pu être dessiné).");
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml);
  }

  download() { download(`${this.name()}.mmd`, this.definition()); }
  async copy() {
    try { await navigator.clipboard.writeText(this.definition()); this.copied.set(true); setTimeout(() => this.copied.set(false), 1500); } catch { /* ignoré */ }
  }
}
