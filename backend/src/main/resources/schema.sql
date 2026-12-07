CREATE TABLE IF NOT EXISTS llm_calls(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER, purpose TEXT NOT NULL, model TEXT,
  prompt_tokens INTEGER, completion_tokens INTEGER, duration_ms INTEGER,
  status TEXT NOT NULL,            -- OK | INVALID_RETRY | INVALID | ERROR | BUDGET_EXCEEDED
  error TEXT, prompt_excerpt TEXT, -- 2000 premiers caractères, secrets masqués
  created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS ai_results(   -- toute sortie IA validée, au format JSON
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER, kind TEXT NOT NULL, -- ex. REPO_PROFILE, ARCHITECTURE_SUMMARY, IMPORTANT_CLASSES, SEQUENCE, SECURITY_SUMMARY
  item_key TEXT NOT NULL DEFAULT '', json TEXT NOT NULL, created_at TEXT NOT NULL,
  UNIQUE(analysis_id, kind, item_key));
CREATE TABLE IF NOT EXISTS findings(     -- constats sécurité ET qualité
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  category TEXT NOT NULL,          -- SECURITY | QUALITY
  rule TEXT NOT NULL,              -- ex. SECRET_HARDCODED, SQL_INJECTION, GOD_CLASS, CYCLE
  title TEXT NOT NULL, severity TEXT NOT NULL, -- CRITICAL | HIGH | MEDIUM | LOW
  file_path TEXT, start_line INTEGER, end_line INTEGER,
  evidence TEXT,                   -- extrait de code, secrets TOUJOURS masqués
  principle TEXT,                  -- qualité : principe concerné (SRP, DIP, ...), sécurité : CWE
  ai_verdict TEXT,                 -- TRUE_POSITIVE | FALSE_POSITIVE | TO_CHECK | NULL (non qualifié)
  ai_explanation TEXT, ai_exploit TEXT, ai_fix TEXT, ai_effort TEXT, -- S | M | L
  ai_refactoring TEXT,             -- JSON : étapes ordonnées
  ai_diff TEXT,                    -- diff proposé, jamais appliqué
  status TEXT NOT NULL DEFAULT 'TODO', -- TODO | CONFIRMED | FALSE_POSITIVE | FIXED
  status_comment TEXT, extra TEXT, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS vulnerabilities(  -- rempli par la sécurité (E6-02)
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, dependency_id INTEGER,
  ecosystem TEXT, name TEXT, version TEXT, vuln_id TEXT, aliases TEXT, summary TEXT,
  severity TEXT, cvss_score REAL, fixed_version TEXT, source_url TEXT, checked_at TEXT);
