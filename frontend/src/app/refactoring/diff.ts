import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

@Component({
  selector: 'app-diff',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="notice"><strong>Proposition — jamais appliquée automatiquement.</strong>
      <button type="button" class="small" (click)="copy()">{{ copied() ? 'Copié' : 'Copier' }}</button></div>
    <div class="diff"><pre>@for (l of lines(); track $index) { <div [class]="l.cls">{{ l.text }}</div> }</pre></div>
  `,
})
export class DiffComponent {
  readonly diff = input.required<string>();
  readonly copied = signal(false);
  readonly lines = computed(() => this.diff().split('\n').map((text) => ({
    text, cls: text.startsWith('+++') || text.startsWith('---') ? 'hunk' : text.startsWith('+') ? 'add' : text.startsWith('-') ? 'del' : text.startsWith('@@') ? 'hunk' : '',
  })));
  async copy() { try { await navigator.clipboard.writeText(this.diff()); this.copied.set(true); setTimeout(() => this.copied.set(false), 1500); } catch { /* ignoré */ } }
}
