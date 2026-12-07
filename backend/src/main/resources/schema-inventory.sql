CREATE TABLE IF NOT EXISTS dependencies(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  ecosystem TEXT NOT NULL,         -- nom OSV : Maven | npm | PyPI | NuGet | Packagist
  name TEXT NOT NULL,              -- Maven : "groupId:artifactId"
  version TEXT, scope TEXT, direct INTEGER NOT NULL DEFAULT 1, source_file TEXT, source_line INTEGER);
CREATE TABLE IF NOT EXISTS repo_stack(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  kind TEXT NOT NULL,              -- LANGUAGE | FRAMEWORK | RUNTIME | BUILD | CICD | DATABASE
  name TEXT NOT NULL, version TEXT, source_file TEXT, source_line INTEGER);
CREATE TABLE IF NOT EXISTS eol_checks(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  product TEXT NOT NULL, version TEXT, eol_date TEXT,
  status TEXT NOT NULL,            -- SUPPORTED | EOL | UNKNOWN
  source_url TEXT, checked_at TEXT);
CREATE INDEX IF NOT EXISTS idx_dependencies_analysis ON dependencies(analysis_id);
CREATE INDEX IF NOT EXISTS idx_repo_stack_analysis ON repo_stack(analysis_id);
