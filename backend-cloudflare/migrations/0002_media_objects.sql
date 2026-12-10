CREATE TABLE IF NOT EXISTS media_objects (
  event_id TEXT NOT NULL REFERENCES metadata_events(event_id),
  device_id TEXT NOT NULL REFERENCES devices(device_id),
  media_kind TEXT NOT NULL CHECK (media_kind IN ('video', 'thumbnail')),
  object_key TEXT NOT NULL UNIQUE,
  size_bytes INTEGER NOT NULL,
  uploaded_at INTEGER NOT NULL,
  retain_until INTEGER NOT NULL,
  PRIMARY KEY (event_id, media_kind)
);
CREATE INDEX IF NOT EXISTS idx_media_expiry ON media_objects(retain_until);
CREATE INDEX IF NOT EXISTS idx_media_device ON media_objects(device_id);
