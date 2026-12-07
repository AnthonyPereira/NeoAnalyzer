CREATE TABLE IF NOT EXISTS java_types(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, fqn TEXT NOT NULL, package TEXT, name TEXT NOT NULL,
  kind TEXT NOT NULL,
  file_path TEXT NOT NULL, start_line INTEGER, end_line INTEGER, annotations TEXT,
  extends_fqn TEXT, implements TEXT,
  layer TEXT,
  loc INTEGER, method_count INTEGER, complexity INTEGER, fan_in INTEGER, fan_out INTEGER,
  UNIQUE(analysis_id, fqn));
CREATE TABLE IF NOT EXISTS java_members(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, type_id INTEGER NOT NULL,
  kind TEXT NOT NULL,
  name TEXT NOT NULL, signature TEXT, type_name TEXT, visibility TEXT, is_static INTEGER, annotations TEXT,
  start_line INTEGER, end_line INTEGER, complexity INTEGER);
CREATE TABLE IF NOT EXISTS java_deps(
  analysis_id INTEGER NOT NULL, from_fqn TEXT NOT NULL, to_fqn TEXT NOT NULL,
  kind TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS endpoints(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, http_method TEXT NOT NULL, path TEXT NOT NULL,
  controller_fqn TEXT NOT NULL, method_name TEXT NOT NULL, file_path TEXT NOT NULL, line INTEGER);
CREATE TABLE IF NOT EXISTS java_calls(
  analysis_id INTEGER NOT NULL, caller_fqn TEXT NOT NULL, caller_method TEXT NOT NULL,
  callee_fqn TEXT, callee_method TEXT NOT NULL, file_path TEXT, line INTEGER, resolved INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS java_package_deps(
  analysis_id INTEGER NOT NULL, from_pkg TEXT NOT NULL, to_pkg TEXT NOT NULL, weight INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS java_cycles(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, level TEXT NOT NULL, path TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS duplicates(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, file_a TEXT NOT NULL, start_a INTEGER, end_a INTEGER,
  file_b TEXT NOT NULL, start_b INTEGER, end_b INTEGER, lines INTEGER);
CREATE TABLE IF NOT EXISTS parse_errors(
  analysis_id INTEGER NOT NULL, file_path TEXT NOT NULL, message TEXT);
CREATE INDEX IF NOT EXISTS idx_java_types_an ON java_types(analysis_id);
CREATE INDEX IF NOT EXISTS idx_java_members_type ON java_members(type_id);
CREATE INDEX IF NOT EXISTS idx_java_deps_an ON java_deps(analysis_id);
CREATE INDEX IF NOT EXISTS idx_java_calls_an ON java_calls(analysis_id);
CREATE INDEX IF NOT EXISTS idx_endpoints_an ON endpoints(analysis_id);
CREATE INDEX IF NOT EXISTS idx_java_members_an ON java_members(analysis_id);
CREATE INDEX IF NOT EXISTS idx_java_calls_caller ON java_calls(analysis_id, caller_fqn, caller_method);
