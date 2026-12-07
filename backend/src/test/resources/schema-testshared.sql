-- Tables créées par d'autres modules (inventaire, analyse Java), recopiées du contrat pour les tests du module sécurité.
CREATE TABLE IF NOT EXISTS dependencies(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  ecosystem TEXT NOT NULL,
  name TEXT NOT NULL,
  version TEXT, scope TEXT, direct INTEGER NOT NULL DEFAULT 1, source_file TEXT, source_line INTEGER);
CREATE TABLE IF NOT EXISTS endpoints(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, http_method TEXT NOT NULL, path TEXT NOT NULL,
  controller_fqn TEXT NOT NULL, method_name TEXT NOT NULL, file_path TEXT NOT NULL, line INTEGER);
