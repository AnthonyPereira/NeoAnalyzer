import { NgTemplateOutlet } from '@angular/common';
import { until } from '../../core/util';
import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import hljs from 'highlight.js/lib/common';
import { ApiService } from '../../core/api.service';
import { FileContent, FileEntry } from '../../core/models';

interface TreeNode { name: string; path: string; dir: boolean; children: TreeNode[] }
const LANG: Record<string, string> = { java: 'java', ts: 'typescript', js: 'javascript', json: 'json', xml: 'xml', html: 'xml', yml: 'yaml', yaml: 'yaml', properties: 'properties', md: 'markdown', py: 'python', sh: 'bash', css: 'css', scss: 'scss', cs: 'csharp', c: 'c', cpp: 'cpp', h: 'cpp', php: 'php', sql: 'sql', gradle: 'groovy' };
const LINE_H = 22;

@Component({
  selector: 'app-code-tab',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="code-layout">
      <nav class="tree" aria-label="Arborescence des fichiers">
        <ng-template #node let-n>
          @if (n.dir) {
            <div class="dir" (click)="toggle(n.path)" (keyup.enter)="toggle(n.path)" tabindex="0" role="button">{{ isOpen(n.path) ? '▾' : '▸' }} {{ n.name }}</div>
            @if (isOpen(n.path)) { <div class="kids">@for (c of n.children; track c.path) { <ng-container [ngTemplateOutlet]="node" [ngTemplateOutletContext]="{ $implicit: c }" /> }</div> }
          } @else {
            <a class="file" [routerLink]="[]" [queryParams]="{ tab: 'code', path: n.path }" [class.sel]="n.path === path()">{{ n.name }}</a>
          }
        </ng-template>
        @for (c of tree().children; track c.path) { <ng-container [ngTemplateOutlet]="node" [ngTemplateOutletContext]="{ $implicit: c }" /> }
        @if (!files().length) { <p class="muted">Aucun fichier.</p> }
      </nav>
      <section class="viewer">
        @if (!path()) { <p class="muted">Sélectionnez un fichier dans l'arborescence.</p> }
        @else if (file(); as f) {
          <div class="fname"><code>{{ f.path }}</code> @if (line()) { <span class="badge">ligne {{ line() }}</span> }</div>
          <div class="scroll" #scroll>
            <div class="code-box" [style.--lh.px]="lh">
              <pre class="gutter" aria-hidden="true">{{ gutter() }}</pre>
              <div class="body">
                @if (line()) { <div class="hl" [style.top.px]="(line()! - 1) * lh + 8"></div> }
                <pre class="hljs"><code [innerHTML]="html()"></code></pre>
              </div>
            </div>
          </div>
        } @else if (loading()) { <p class="muted">Chargement…</p> }
      </section>
    </div>
  `,
  styles: `
    .code-layout { display: grid; grid-template-columns: 300px 1fr; gap: 1rem; align-items: start; }
    .tree { border: 1px solid var(--border); max-height: 75vh; overflow: auto; padding: .4rem; font-size: .8rem; }
    .dir { cursor: pointer; font-weight: 600; padding: 1px 0; } .kids { margin-left: .9rem; }
    .file { display: block; text-decoration: none; padding: 1px 4px; border-radius: 3px; } .file.sel { background: var(--primary); color: #fff; }
    .viewer { min-width: 0; }
    .scroll { border: 1px solid var(--border); max-height: 75vh; overflow: auto; background: #fff; }
    .code-box { display: flex; width: max-content; min-width: 100%; font-family: ui-monospace, Consolas, monospace; font-size: 14px; }
    pre { margin: 0; border: 0; background: transparent; font: inherit; line-height: var(--lh); padding: 8px 0; overflow: visible; }
    .gutter { text-align: right; padding: 8px .6rem; color: #5a6270; background: #eef1f6; border-right: 1px solid var(--border); position: sticky; left: 0; user-select: none; }
    .body { position: relative; flex: 1; } .body pre { padding: 8px .8rem; white-space: pre; }
    .hl { position: absolute; left: 0; right: 0; height: 22px; background: rgba(249, 168, 37, .35); border-left: 4px solid #e65100; pointer-events: none; }
    .fname { margin-bottom: .3rem; }
  `,
  imports: [RouterLink, NgTemplateOutlet],
})
export class CodeTab {
  readonly analysisId = input.required<number>();
  readonly path = input<string | null>(null);
  readonly line = input<number | null>(null);
  private api = inject(ApiService);
  private scroll = viewChild<ElementRef<HTMLDivElement>>('scroll');
  readonly lh = LINE_H;
  readonly files = signal<FileEntry[]>([]);
  readonly file = signal<FileContent | null>(null);
  readonly loading = signal(false);
  private open = signal(new Set<string>());
  readonly tree = computed(() => {
    const root: TreeNode = { name: '', path: '', dir: true, children: [] };
    for (const f of this.files()) {
      let cur = root; let acc = '';
      const parts = f.path.split('/');
      parts.forEach((p, i) => {
        acc = acc ? acc + '/' + p : p;
        let n = cur.children.find((c) => c.name === p && c.dir === (i < parts.length - 1));
        if (!n) { n = { name: p, path: acc, dir: i < parts.length - 1, children: [] }; cur.children.push(n); }
        cur = n;
      });
    }
    const sort = (n: TreeNode) => { n.children.sort((a, b) => (a.dir === b.dir ? a.name.localeCompare(b.name) : a.dir ? -1 : 1)); n.children.forEach(sort); };
    sort(root);
    return root;
  });
  readonly html = computed(() => {
    const f = this.file();
    if (!f) return '';
    const ext = f.path.split('.').pop()?.toLowerCase() ?? '';
    const lang = LANG[ext] ?? f.language?.toLowerCase();
    try {
      return lang && hljs.getLanguage(lang) ? hljs.highlight(f.content, { language: lang, ignoreIllegals: true }).value : hljs.highlightAuto(f.content.slice(0, 20000)).value;
    } catch { return f.content.replace(/&/g, '&amp;').replace(/</g, '&lt;'); }
  });
  readonly gutter = computed(() => { const n = (this.file()?.content ?? '').split('\n').length; return Array.from({ length: n }, (_, i) => i + 1).join('\n'); });

  constructor() {
    effect((oc) => this.api.files(this.analysisId()).pipe(until(oc)).subscribe({ next: (f) => this.files.set(f), error: () => undefined }));
    effect((oc) => {
      const p = this.path();
      if (!p) { this.file.set(null); return; }
      const parts = p.split('/');
      this.open.update((s) => { const n = new Set(s); parts.slice(0, -1).reduce((acc, x) => { const k = acc ? acc + '/' + x : x; n.add(k); return k; }, ''); return n; });
      this.loading.set(true);
      this.api.file(this.analysisId(), p).pipe(until(oc)).subscribe({ next: (f) => { this.file.set(f); this.loading.set(false); setTimeout(() => this.jump()); }, error: () => { this.file.set(null); this.loading.set(false); } });
    });
    effect((oc) => { this.line(); setTimeout(() => this.jump()); });
  }

  isOpen(p: string) { return this.open().has(p); }
  toggle(p: string) { this.open.update((s) => { const n = new Set(s); n.has(p) ? n.delete(p) : n.add(p); return n; }); }
  private jump() {
    const l = this.line(); const el = this.scroll()?.nativeElement;
    if (l && el) el.scrollTop = Math.max(0, (l - 1) * LINE_H - el.clientHeight / 3);
    if (l && el) el.scrollIntoView({ block: 'nearest' });
  }
}
