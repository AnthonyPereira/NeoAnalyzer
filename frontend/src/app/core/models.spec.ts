import { describe, expect, it } from 'vitest';
import { ChatAnswer, ChatSource, Refactoring } from './models';

describe('models (contrats backend)', () => {
  it('ChatAnswer porte le drapeau recorded (I21)', () => {
    const a: ChatAnswer = { answer: 'ok', kind: 'FACT', sources: [], durationMs: 1, recorded: true };
    expect(a.recorded).toBe(true);
  });
  it('ChatSource accepte une category optionnelle QUALITY|SECURITY (I32)', () => {
    const s: ChatSource = { type: 'FINDING', label: 'X', analysisId: 1, category: 'QUALITY' };
    expect(s.category).toBe('QUALITY');
    expect({ type: 'CODE', label: 'Y', analysisId: null } satisfies ChatSource).toBeTruthy();
  });
  it('Refactoring porte les notes de l’IA (I33)', () => {
    const r: Refactoring = { steps: [], diff: '-a\n+b', notes: 'Pourquoi ce changement.' };
    expect(r.notes).toContain('changement');
  });
});
