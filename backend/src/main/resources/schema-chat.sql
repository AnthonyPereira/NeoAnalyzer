CREATE TABLE IF NOT EXISTS chat_chunks(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, kind TEXT NOT NULL, -- CODE | FICHE | FINDING
  label TEXT, file_path TEXT, start_line INTEGER, end_line INTEGER, content TEXT NOT NULL);
CREATE VIRTUAL TABLE IF NOT EXISTS chat_fts USING fts5(content, label, chunk_id UNINDEXED, analysis_id UNINDEXED, tokenize='unicode61 remove_diacritics 2');
CREATE TABLE IF NOT EXISTS chat_embeddings(chunk_id INTEGER PRIMARY KEY, vector BLOB);
CREATE INDEX IF NOT EXISTS idx_chat_chunks_an ON chat_chunks(analysis_id);
