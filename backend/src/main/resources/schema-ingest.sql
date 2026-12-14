CREATE TABLE IF NOT EXISTS repos(
  id INTEGER PRIMARY KEY AUTOINCREMENT, full_name TEXT UNIQUE NOT NULL, name TEXT NOT NULL,
  private INTEGER NOT NULL DEFAULT 0, default_branch TEXT, main_language TEXT, languages TEXT, -- JSON {"Java": octets}
  size_kb INTEGER, pushed_at TEXT, html_url TEXT, clone_url TEXT, description TEXT,
  source TEXT NOT NULL DEFAULT 'GITHUB', -- GITHUB | GITLAB | LOCAL
  local_path TEXT, branch TEXT);         -- pour source LOCAL
CREATE TABLE IF NOT EXISTS analyses(
  id INTEGER PRIMARY KEY AUTOINCREMENT, repo_id INTEGER NOT NULL, commit_sha TEXT, branch TEXT,
  status TEXT NOT NULL,            -- PENDING | RUNNING | DONE | FAILED
  current_step TEXT, local_path TEXT, error TEXT, started_at TEXT, finished_at TEXT);
CREATE TABLE IF NOT EXISTS analysis_steps(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, step TEXT NOT NULL, step_order INTEGER NOT NULL,
  status TEXT NOT NULL,            -- PENDING | RUNNING | DONE | FAILED | SKIPPED
  message TEXT, started_at TEXT, finished_at TEXT, UNIQUE(analysis_id, step));
CREATE TABLE IF NOT EXISTS removed_repos(  -- dépôts distants disparus d'une source, archivés avec leur id
  id INTEGER PRIMARY KEY, full_name TEXT UNIQUE NOT NULL, name TEXT NOT NULL,
  private INTEGER NOT NULL DEFAULT 0, default_branch TEXT, main_language TEXT, languages TEXT,
  size_kb INTEGER, pushed_at TEXT, html_url TEXT, clone_url TEXT, description TEXT,
  source TEXT NOT NULL DEFAULT 'GITHUB',
  local_path TEXT, branch TEXT);
CREATE TABLE IF NOT EXISTS files(          -- fichiers retenus après filtrage (E1-04)
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, path TEXT NOT NULL, -- chemin relatif, séparateur '/'
  language TEXT, size_bytes INTEGER, lines INTEGER, UNIQUE(analysis_id, path));
