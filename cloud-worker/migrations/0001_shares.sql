CREATE TABLE IF NOT EXISTS shares (
 token_hash TEXT PRIMARY KEY CHECK(length(token_hash)=64),
 owner_id TEXT NOT NULL,
 channel_id TEXT NOT NULL,
 message_id TEXT NOT NULL,
 filename TEXT NOT NULL,
 size_bytes INTEGER NOT NULL CHECK(size_bytes>=0),
 mime_type TEXT NOT NULL DEFAULT 'application/octet-stream',
 created_at INTEGER NOT NULL,
 expires_at INTEGER,
 revoked_at INTEGER,
 max_downloads INTEGER CHECK(max_downloads IS NULL OR max_downloads>0),
 download_count INTEGER NOT NULL DEFAULT 0 CHECK(download_count>=0),
 CHECK(expires_at IS NULL OR expires_at>created_at)
);
CREATE INDEX IF NOT EXISTS shares_owner ON shares(owner_id,created_at);
CREATE TABLE IF NOT EXISTS schema_version (version INTEGER PRIMARY KEY, applied_at INTEGER NOT NULL);
INSERT OR IGNORE INTO schema_version(version,applied_at) VALUES(1,unixepoch());
