import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

/** Lien « source » vers l'onglet Code, à la ligne indiquée. */
@Component({
  selector: 'app-src-link',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `@if (path()) {
    <a class="src" [routerLink]="['/analyses', analysisId()]" [queryParams]="{ tab: 'code', path: path(), line: line() ?? undefined }">{{ path() }}@if (line()) {:{{ line() }}}</a>
  } @else { <span class="muted">—</span> }`,
  styles: `.src { font-family: ui-monospace, Consolas, monospace; font-size: .85em; word-break: break-all; }`,
})
export class SrcLinkComponent {
  readonly analysisId = input.required<number>();
  readonly path = input<string | null | undefined>();
  readonly line = input<number | null | undefined>();
}
