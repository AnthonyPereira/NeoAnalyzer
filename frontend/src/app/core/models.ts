// Interfaces TS reprenant les formes JSON du contrat d'API (docs/architecture.md).
export interface Health { status: string; llmConfigured: boolean; model?: string | null; contextTokens?: number }
export interface Settings {
  githubUser: string; githubTokenSet: boolean; gitlabUrl: string; gitlabTokenSet: boolean;
  llmBaseUrl: string; llmApiKeySet: boolean; llmModel: string; llmContextTokens: number; llmOutputReserve: number;
  llmJsonMode: boolean; llmTimeoutSeconds: number; embeddingsModel: string;
}
export interface SettingsSave {
  githubUser: string; githubToken: string; gitlabUrl: string; gitlabToken: string;
  llmBaseUrl: string; llmApiKey: string; llmModel: string; llmContextTokens: number; llmOutputReserve: number;
  llmJsonMode: boolean; llmTimeoutSeconds: number; embeddingsModel: string;
  clearGithubToken: boolean; clearGitlabToken: boolean; clearLlmApiKey: boolean; startAnalyses: boolean;
}
export interface SettingsSaveResult { settings: Settings; analysesStarted: number; warnings: string[] }
export interface SyncStatus { lastSyncAt: string | null; errors: string[] }
export interface AnalysisRef { id: number; status: string; commitSha?: string | null; finishedAt?: string | null }
export interface Repo {
  id: number; fullName: string; name: string; private: boolean; defaultBranch?: string; mainLanguage?: string | null;
  languages?: Record<string, number> | string[]; sizeKb?: number; pushedAt?: string | null; htmlUrl?: string;
  description?: string | null; source?: 'GITHUB' | 'GITLAB' | 'LOCAL'; latestAnalysis: AnalysisRef | null;
}
export interface AnalysisStep { step: string; order: number; status: string; message?: string | null; startedAt?: string | null; finishedAt?: string | null }
export interface AnalysisDetail {
  id: number; repoId: number; repoName: string; commitSha?: string | null; branch?: string | null; status: string;
  currentStep?: string | null; startedAt?: string | null; finishedAt?: string | null; error?: string | null; steps: AnalysisStep[];
}
export interface StartResult { analysis: AnalysisRef & Partial<AnalysisDetail>; reused: boolean }
export interface FileEntry { path: string; language?: string | null; sizeBytes?: number; lines?: number }
export interface FileContent { path: string; language?: string | null; content: string }
export interface LlmCall {
  id: number; purpose: string; model: string; promptTokens: number; completionTokens: number; durationMs: number;
  status: string; error?: string | null; createdAt: string;
}
export interface LlmTotals { count: number; promptTokens: number; completionTokens: number; durationMs: number }
export interface LlmCalls { calls: LlmCall[]; totals: LlmTotals }
export interface StackItem { kind: string; name: string; version?: string | null; sourceFile?: string | null; sourceLine?: number | null }
export interface DependencyItem { ecosystem: string; name: string; version?: string | null; scope?: string | null; direct: boolean; sourceFile?: string | null; sourceLine?: number | null }
export interface EolItem { product: string; version?: string | null; eolDate?: string | null; status?: string | null; sourceUrl?: string | null; checkedAt?: string | null }
export interface Profile {
  summary: string; detailedSummary?: string | null; undetermined?: boolean; domain: string; keyFeatures: string[]; confidence?: string | number | null;
  evidence?: unknown; aiGenerated: boolean; note?: string; commitSha?: string | null; hasArchitectureSummary?: boolean;
}
export interface Inventory { stack: StackItem[]; dependencies: DependencyItem[]; cicd: StackItem[]; profile: Profile | null; eol: EolItem[] }
export interface CatalogRow {
  repoId: number; analysisId: number | null; name: string; private: boolean; domain: string | null; summary?: string | null;
  stack: { kind: string; name: string; version?: string | null }[] | null; fileCount: number | null; pushedAt?: string | null; riskScore: number | null;
}
export interface MapNode { id: string; type: 'APP' | 'TECH'; label: string; domain: string | null; analysisId: number | null }
export interface MapData { nodes: MapNode[]; edges: { from: string; to: string }[] }
export interface Dashboard {
  repoCount: number; analyzedCount: number; languages: Record<string, number>; frameworks: Record<string, number>;
  vulnerableDependencies: number; criticalFindings: number; byDomain: Record<string, number>; byStack: Record<string, number>;
  topRisks: { analysisId: number; repoName: string; riskScore: number; critical: number; high: number }[];
}
export interface UmlNode { mermaidId: string; fqn: string; filePath: string | null; line: number | null }
export interface ClassUml { mermaid: string; nodes: UmlNode[]; truncated: boolean }
export interface PackageUml { mermaid: string; nodes: UmlNode[]; cycles: string[][] }
export interface SequenceUml { mermaid: string; uncertain: unknown[]; aiFormatted: boolean }
export interface JavaPackage { name: string; typeCount: number; loc: number }
export interface JavaEndpoint { id: number; method: string; path: string; controller: string; handler: string; file: string; line: number }
export interface JavaType { fqn: string; name: string; kind: string; filePath: string; startLine: number; loc?: number | null; complexity?: number | null; fanIn?: number | null; fanOut?: number | null; layer?: string | null }
export interface Source { filePath: string; line: number }
export interface Architecture {
  style: string; overview: string; modules: { name: string; responsibility: string; sources?: Source[]; unsourced?: boolean }[];
  flows: { name: string; description: string; sources?: Source[]; unsourced?: boolean }[]; technologies: string[];
  attentionPoints: { text: string; sources?: Source[]; unsourced?: boolean }[]; aiGenerated: boolean;
}
// Constats (sécurité : forme réelle de SecurityReportService ; qualité : même forme supposée).
export type FindingStatus = 'TODO' | 'CONFIRMED' | 'FALSE_POSITIVE' | 'FIXED';
export type AiVerdict = 'TRUE_POSITIVE' | 'FALSE_POSITIVE' | 'TO_CHECK';
export interface AiStep { order: number; action: string; detail?: string | null }
export interface Finding {
  id: number; rule: string; title: string; severity: string; cwe?: string | null; principle?: string | null;
  filePath?: string | null; startLine?: number | null; endLine?: number | null; evidence?: string | null;
  aiVerdict?: AiVerdict | null; aiExplanation?: string | null; aiExploit?: string | null; aiFix?: string | null;
  aiRefactoring?: AiStep[] | null; aiEffort?: string | null;
  status: FindingStatus; statusComment?: string | null; source?: string; aiQualified?: boolean; extra?: unknown;
}
export interface Quality { findings: Finding[]; topComplex: JavaType[] }
export interface Refactoring { steps: unknown[]; effort?: string; diff: string; notes: string }
export interface Vulnerability {
  id: number; ecosystem: string; name: string; version?: string | null; vulnId: string; aliases: string[]; summary?: string | null;
  severity: string; cvssScore?: number | null; fixedVersion?: string | null; sourceUrl?: string | null; checkedAt?: string | null;
}
export interface SecurityReport {
  disclaimer: string; analysisId: number; summary: { text: string; priorities?: string[] | null; aiGenerated: boolean };
  counts: Record<string, number>; findings: Finding[]; vulnerabilities: Vulnerability[]; vulnerabilityCounts: Record<string, number>;
  vulnerabilityCheck: { checked: boolean; checkedAt?: string | null; error?: string | null; uncheckedDependencies?: number; rangeVersions?: number };
}
export type ChatSourceCategory = 'QUALITY' | 'SECURITY';
export interface ChatSource { type: 'CODE' | 'FICHE' | 'FINDING'; label: string; analysisId: number | null; filePath?: string | null; line?: number | null; category?: ChatSourceCategory | null; excerptNumber?: number | null }
export interface ChatAnswer { answer: string; kind: 'FACT' | 'DEDUCTION' | 'NOT_FOUND'; sources: ChatSource[]; durationMs: number; recorded: boolean }
