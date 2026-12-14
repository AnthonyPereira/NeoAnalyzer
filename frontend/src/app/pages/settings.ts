import { ChangeDetectionStrategy, ChangeDetectorRef, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { Settings, SettingsSave } from '../core/models';

@Component({
  selector: 'app-settings',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <h1>Paramètres</h1>
      <p class="muted">Laisser un champ de jeton ou de clé vide le laisse inchangé.</p>

      <form (ngSubmit)="save()" #f="ngForm">
        <section class="card">
          <h2>GitHub</h2>
          <label>Utilisateur <input type="text" name="githubUser" [(ngModel)]="form.githubUser" required /></label>
          <label>
            Jeton
            <input type="password" name="githubToken" [(ngModel)]="githubToken" autocomplete="new-password" placeholder="••••••••" />
            <span class="badge" [class.ok]="githubTokenSet()">{{ githubTokenSet() ? 'configuré' : 'non configuré' }}</span>
          </label>
          <label class="check"><input type="checkbox" name="clearGithubToken" [(ngModel)]="githubTokenClear" /> Supprimer le jeton</label>
        </section>

        <section class="card">
          <h2>GitLab</h2>
          <label>URL <input type="text" name="gitlabUrl" [(ngModel)]="form.gitlabUrl" placeholder="https://gitlab.com" /></label>
          <label>
            Jeton
            <input type="password" name="gitlabToken" [(ngModel)]="gitlabToken" autocomplete="new-password" placeholder="••••••••" />
            <span class="badge" [class.ok]="gitlabTokenSet()">{{ gitlabTokenSet() ? 'configuré' : 'non configuré' }}</span>
          </label>
          <label class="check"><input type="checkbox" name="clearGitlabToken" [(ngModel)]="gitlabTokenClear" /> Supprimer le jeton</label>
          <p class="muted">Si l'URL de GitLab change, ressaisir le jeton.</p>
        </section>

        <section class="card">
          <h2>Modèle IA</h2>
          <label>URL <input type="text" name="llmBaseUrl" [(ngModel)]="form.llmBaseUrl" required /></label>
          <label>
            Clé API
            <input type="password" name="llmApiKey" [(ngModel)]="llmApiKey" autocomplete="new-password" placeholder="••••••••" />
            <span class="badge" [class.ok]="llmApiKeySet()">{{ llmApiKeySet() ? 'configuré' : 'non configuré' }}</span>
          </label>
          <label class="check"><input type="checkbox" name="clearLlmApiKey" [(ngModel)]="llmApiKeyClear" /> Supprimer la clé</label>
          <p class="muted">Si l'URL du modèle change, ressaisir la clé API.</p>
          <label>Modèle <input type="text" name="llmModel" [(ngModel)]="form.llmModel" required /></label>
          <label>Tokens de contexte <input type="number" name="llmContextTokens" [(ngModel)]="form.llmContextTokens" min="1" required /></label>
          <label>Réserve de sortie (tokens) <input type="number" name="llmOutputReserve" [(ngModel)]="form.llmOutputReserve" min="0" required /></label>
          <label class="check"><input type="checkbox" name="llmJsonMode" [(ngModel)]="form.llmJsonMode" /> Mode JSON</label>
          <label>Timeout (secondes) <input type="number" name="llmTimeoutSeconds" [(ngModel)]="form.llmTimeoutSeconds" min="1" required /></label>
          <label>Modèle d'embeddings <input type="text" name="embeddingsModel" [(ngModel)]="form.embeddingsModel" /></label>
        </section>

        <section class="card">
          <label class="check">
            <input type="checkbox" name="startAnalyses" [(ngModel)]="form.startAnalyses" />
            Lancer les analyses après enregistrement
          </label>
          <p class="muted">Un changement du modèle relance toutes les analyses : cela consomme du quota.</p>
        </section>

        <div class="row-flex">
          <button type="submit" [disabled]="f.invalid || saving()">Enregistrer</button>
          @if (saving()) { <span class="muted" role="status">Enregistrement…</span> }
        </div>
      </form>

      @if (saved(); as r) {
        <div class="notice" role="status">
          <p>Paramètres enregistrés. @if (r.analysesStarted > 0) { {{ r.analysesStarted }} analyse(s) lancée(s). } @else { Aucune analyse lancée. }</p>
          @for (w of r.warnings; track $index) { <p class="muted">{{ w }}</p> }
          <p><a routerLink="/repos">Voir les dépôts</a></p>
        </div>
      }
    </div>
  `,
  styles: `
    section h2 { margin-top: 0; }
    section label { display: block; margin: .5rem 0; }
    section input:not([type='checkbox']) { display: block; width: 100%; max-width: 32rem; }
    .check { display: flex; align-items: center; gap: .4rem; }
    .badge.ok { color: var(--ok, #1b5e20); }
  `,
})
export class SettingsPage {
  private api = inject(ApiService);
  // Sans zone.js, la mutation de `form` dans apply() ne déclenche pas la détection : on force la vérification (S9).
  private cdr = inject(ChangeDetectorRef);
  readonly saving = signal(false);
  readonly saved = signal<{ analysesStarted: number; warnings: string[] } | null>(null);
  readonly githubTokenSet = signal(false);
  readonly gitlabTokenSet = signal(false);
  readonly llmApiKeySet = signal(false);
  githubToken = '';
  gitlabToken = '';
  llmApiKey = '';
  githubTokenClear = false;
  gitlabTokenClear = false;
  llmApiKeyClear = false;
  form = {
    githubUser: '', gitlabUrl: '', llmBaseUrl: '', llmModel: '',
    llmContextTokens: 0, llmOutputReserve: 0, llmJsonMode: false,
    llmTimeoutSeconds: 60, embeddingsModel: '', startAnalyses: true,
  };

  constructor() {
    this.api.getSettings().subscribe({ next: (s) => this.apply(s), error: () => undefined });
  }

  private apply(s: Settings) {
    this.githubTokenSet.set(s.githubTokenSet);
    this.gitlabTokenSet.set(s.gitlabTokenSet);
    this.llmApiKeySet.set(s.llmApiKeySet);
    this.form = {
      githubUser: s.githubUser, gitlabUrl: s.gitlabUrl, llmBaseUrl: s.llmBaseUrl, llmModel: s.llmModel,
      llmContextTokens: s.llmContextTokens, llmOutputReserve: s.llmOutputReserve, llmJsonMode: s.llmJsonMode,
      llmTimeoutSeconds: s.llmTimeoutSeconds, embeddingsModel: s.embeddingsModel, startAnalyses: true,
    };
    this.cdr.markForCheck();
  }

  save() {
    if (this.saving()) return;
    this.saved.set(null);
    this.saving.set(true);
    const body: SettingsSave = {
      ...this.form,
      githubToken: this.githubToken, gitlabToken: this.gitlabToken, llmApiKey: this.llmApiKey,
      clearGithubToken: this.githubTokenClear, clearGitlabToken: this.gitlabTokenClear,
      clearLlmApiKey: this.llmApiKeyClear,
    };
    this.api.saveSettings(body).subscribe({
      next: (r) => {
        this.saving.set(false);
        this.saved.set({ analysesStarted: r.analysesStarted, warnings: r.warnings });
        // Les secrets ne sont jamais conservés côté client : on vide les champs.
        this.githubToken = this.gitlabToken = this.llmApiKey = '';
        this.githubTokenClear = this.gitlabTokenClear = this.llmApiKeyClear = false;
        this.apply(r.settings);
      },
      error: () => this.saving.set(false),
    });
  }
}
