-- Tables of the first version. Room creates them from entities with these exact names.
-- Times are UTC seconds, except where a name ends in _ms. Yes/no columns hold 0 or 1.
-- Enum columns hold the numbers from database.md, "Fixed numbers".

CREATE TABLE account (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  name TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  status INTEGER NOT NULL DEFAULT 0,
  expires_at INTEGER,
  max_connections INTEGER NOT NULL DEFAULT 1,
  allows_ts INTEGER NOT NULL DEFAULT 1,
  allows_hls INTEGER NOT NULL DEFAULT 1,
  catalog_counts INTEGER NOT NULL DEFAULT 0,
  checked_at INTEGER,
  channels_changed INTEGER NOT NULL DEFAULT 1,
  rules_version INTEGER NOT NULL DEFAULT 0,
  reference_version INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE state (
  code TEXT PRIMARY KEY NOT NULL,
  name TEXT NOT NULL
);

CREATE TABLE server (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  address TEXT NOT NULL,
  last_worked INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX index_server_account_id_position ON server(account_id, position);

CREATE TABLE profile (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  type INTEGER NOT NULL,
  name TEXT NOT NULL,
  avatar_seed INTEGER NOT NULL,
  pin_locked INTEGER NOT NULL DEFAULT 0,
  age_limit INTEGER,
  last_scope TEXT,
  evening_minutes INTEGER,
  audio_language TEXT,
  subtitle_language TEXT,
  movie_language TEXT
);

CREATE TABLE profile_scope (
  profile_id INTEGER NOT NULL REFERENCES profile(id) ON DELETE CASCADE,
  scope TEXT NOT NULL,
  position INTEGER NOT NULL,
  PRIMARY KEY (profile_id, scope)
);

CREATE TABLE setting (
  name TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
);

CREATE TABLE job (
  account_id INTEGER NOT NULL,
  step INTEGER NOT NULL,
  part TEXT NOT NULL DEFAULT '',
  last_try INTEGER,
  last_success INTEGER,
  failed_rounds INTEGER NOT NULL DEFAULT 0,
  last_problem INTEGER,
  PRIMARY KEY (account_id, step, part)
);

CREATE TABLE list_state (
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  type INTEGER NOT NULL,
  by_category_since INTEGER,
  failures_in_a_row INTEGER NOT NULL DEFAULT 0,
  first_read_checked INTEGER NOT NULL DEFAULT 0,
  last_complete INTEGER,
  empty_since INTEGER,
  PRIMARY KEY (account_id, type)
);

CREATE TABLE id_range (
  account_id INTEGER NOT NULL,
  type INTEGER NOT NULL,
  next INTEGER NOT NULL,
  PRIMARY KEY (account_id, type)
);

CREATE TABLE category (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  type INTEGER NOT NULL,
  provider_id TEXT NOT NULL,
  name TEXT NOT NULL,
  position INTEGER NOT NULL,
  adult INTEGER NOT NULL DEFAULT 0,
  last_delivered INTEGER
);
CREATE UNIQUE INDEX index_category_account_id_type_provider_id ON category(account_id, type, provider_id);

CREATE TABLE title (
  id INTEGER PRIMARY KEY NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  type INTEGER NOT NULL,
  name TEXT NOT NULL,
  sort_key TEXT NOT NULL,
  year INTEGER,
  country TEXT,
  area TEXT,
  iptv_org_channel TEXT,
  feed TEXT NOT NULL DEFAULT '',
  number INTEGER,
  topic INTEGER,
  theme TEXT,
  always_on_topic INTEGER,
  states TEXT,
  qualities INTEGER NOT NULL DEFAULT 0,
  adult INTEGER NOT NULL DEFAULT 0,
  kids INTEGER NOT NULL DEFAULT 0,
  logo TEXT,
  fallback_logo TEXT
);
CREATE INDEX index_title_account_id_type_sort_key ON title(account_id, type, sort_key);
CREATE INDEX index_title_account_id_type_number ON title(account_id, type, number);
CREATE INDEX index_title_account_id_iptv_org_channel ON title(account_id, iptv_org_channel);

CREATE TABLE listing (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  type INTEGER NOT NULL,
  provider_id INTEGER NOT NULL,
  fingerprint INTEGER NOT NULL,
  title_id INTEGER REFERENCES title(id) ON DELETE SET NULL,
  raw_name TEXT NOT NULL,
  name TEXT NOT NULL,
  sort_key TEXT NOT NULL,
  number INTEGER,
  picture TEXT,
  added INTEGER,
  quality INTEGER NOT NULL DEFAULT 0,
  provider_adult INTEGER NOT NULL DEFAULT 0,
  country TEXT,
  area TEXT,
  feed TEXT NOT NULL DEFAULT '',
  guide_id TEXT,
  iptv_org_channel TEXT,
  is_radio INTEGER NOT NULL DEFAULT 0,
  catch_up_days INTEGER NOT NULL DEFAULT 0,
  slot INTEGER NOT NULL DEFAULT 0,
  event_start INTEGER,
  year INTEGER,
  tmdb_id INTEGER,
  rating REAL,
  genre TEXT,
  extension TEXT,
  language TEXT NOT NULL DEFAULT '',
  genres INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX index_listing_account_id_type_provider_id ON listing(account_id, type, provider_id);
CREATE INDEX index_listing_title_id ON listing(title_id);
CREATE INDEX index_listing_account_id_type_added_id ON listing(account_id, type, added, id);
CREATE INDEX index_listing_account_id_type_language_added_id ON listing(account_id, type, language, added, id);
CREATE TABLE movie_genre (
  listing_id INTEGER NOT NULL REFERENCES listing(id) ON DELETE CASCADE,
  genre INTEGER NOT NULL,
  account_id INTEGER NOT NULL,
  language TEXT NOT NULL,
  added INTEGER NOT NULL,
  PRIMARY KEY (listing_id, genre)
);
CREATE INDEX index_movie_genre_account_id_genre_added_listing_id ON movie_genre(account_id, genre, added, listing_id);
CREATE INDEX index_movie_genre_account_id_genre_language_added_listing_id ON movie_genre(account_id, genre, language, added, listing_id);

CREATE TABLE movie_details (
  listing_id INTEGER PRIMARY KEY NOT NULL REFERENCES listing(id) ON DELETE CASCADE,
  asked_at INTEGER NOT NULL,
  plot TEXT,
  cast_names TEXT,
  genre TEXT,
  year INTEGER,
  rating REAL,
  seconds INTEGER,
  picture TEXT,
  backdrop TEXT,
  extension TEXT
);

CREATE TABLE listing_category (
  listing_id INTEGER NOT NULL REFERENCES listing(id) ON DELETE CASCADE,
  category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
  missing_since INTEGER,
  PRIMARY KEY (listing_id, category_id)
);
CREATE INDEX index_listing_category_category_id ON listing_category(category_id);

CREATE TABLE live (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  title_id INTEGER NOT NULL REFERENCES title(id) ON DELETE CASCADE,
  scope TEXT NOT NULL,
  topic INTEGER NOT NULL,
  place INTEGER NOT NULL,
  is_main INTEGER NOT NULL,
  adult INTEGER NOT NULL,
  chip TEXT,
  event_start INTEGER,
  guide_channel_id INTEGER,
  guide_until INTEGER NOT NULL DEFAULT 0,
  fill_guide_channel_id INTEGER,
  fill_from INTEGER
);
CREATE UNIQUE INDEX index_live_account_id_scope_topic_place_title_id ON live(account_id, scope, topic, place, title_id);
CREATE INDEX index_live_account_id_scope_is_main_topic_place_title_id ON live(account_id, scope, is_main, topic, place, title_id);
CREATE INDEX index_live_account_id_scope_topic_guide_until ON live(account_id, scope, topic, guide_until);
CREATE INDEX index_live_title_id ON live(title_id);

CREATE TABLE guide_file (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  key TEXT NOT NULL,
  account_id INTEGER REFERENCES account(id) ON DELETE CASCADE,
  refresh INTEGER NOT NULL DEFAULT 0,
  read_at INTEGER
);
CREATE UNIQUE INDEX index_guide_file_key ON guide_file(key);
CREATE INDEX index_guide_file_account_id ON guide_file(account_id);

CREATE TABLE guide_channel (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  guide_file_id INTEGER NOT NULL REFERENCES guide_file(id) ON DELETE CASCADE,
  xmltv_id TEXT NOT NULL,
  names TEXT NOT NULL,
  shift_minutes INTEGER,
  had_overlaps INTEGER NOT NULL DEFAULT 0,
  last_refresh INTEGER NOT NULL
);
CREATE UNIQUE INDEX index_guide_channel_guide_file_id_xmltv_id ON guide_channel(guide_file_id, xmltv_id);

CREATE TABLE program_title (
  id INTEGER PRIMARY KEY NOT NULL,
  name TEXT NOT NULL
);

CREATE TABLE program_description (
  id INTEGER PRIMARY KEY NOT NULL,
  text TEXT NOT NULL
);

CREATE TABLE program (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  guide_channel_id INTEGER NOT NULL REFERENCES guide_channel(id) ON DELETE CASCADE,
  start INTEGER NOT NULL,
  stop INTEGER NOT NULL,
  title_id INTEGER NOT NULL,
  description_id INTEGER,
  refresh INTEGER NOT NULL,
  type INTEGER NOT NULL DEFAULT 0,
  is_match INTEGER NOT NULL DEFAULT 0,
  genre TEXT,
  age INTEGER,
  adult INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX index_program_guide_channel_id_start ON program(guide_channel_id, start);
CREATE INDEX index_program_guide_channel_id_stop ON program(guide_channel_id, stop);

CREATE TABLE sport_program (
  program_id INTEGER PRIMARY KEY NOT NULL REFERENCES program(id) ON DELETE CASCADE,
  guide_channel_id INTEGER NOT NULL,
  start INTEGER NOT NULL,
  stop INTEGER NOT NULL,
  sport INTEGER NOT NULL DEFAULT 0,
  is_match INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX index_sport_program_guide_channel_id_stop ON sport_program(guide_channel_id, stop);

CREATE TABLE guide_candidate (
  title_id INTEGER NOT NULL REFERENCES title(id) ON DELETE CASCADE,
  guide_channel_id INTEGER NOT NULL REFERENCES guide_channel(id) ON DELETE CASCADE,
  by_name_only INTEGER NOT NULL DEFAULT 0,
  times_checked INTEGER NOT NULL DEFAULT 1,
  PRIMARY KEY (title_id, guide_channel_id)
);
CREATE INDEX index_guide_candidate_guide_channel_id ON guide_candidate(guide_channel_id);

CREATE TABLE channel_guide (
  title_id INTEGER PRIMARY KEY NOT NULL REFERENCES title(id) ON DELETE CASCADE,
  guide_channel_id INTEGER REFERENCES guide_channel(id) ON DELETE SET NULL,
  pending_guide_channel_id INTEGER REFERENCES guide_channel(id) ON DELETE SET NULL,
  fill_guide_channel_id INTEGER REFERENCES guide_channel(id) ON DELETE SET NULL,
  fill_from INTEGER,
  times_checked INTEGER NOT NULL DEFAULT 1,
  compared_at INTEGER NOT NULL
);
CREATE INDEX index_channel_guide_guide_channel_id ON channel_guide(guide_channel_id);
CREATE INDEX index_channel_guide_pending_guide_channel_id ON channel_guide(pending_guide_channel_id);
CREATE INDEX index_channel_guide_fill_guide_channel_id ON channel_guide(fill_guide_channel_id);

CREATE TABLE saved_entry (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  account_id INTEGER NOT NULL REFERENCES account(id) ON DELETE CASCADE,
  type INTEGER NOT NULL,
  provider_id INTEGER NOT NULL,
  raw_name TEXT NOT NULL,
  name TEXT NOT NULL,
  year INTEGER,
  country TEXT,
  feed TEXT NOT NULL DEFAULT '',
  guide_id TEXT,
  iptv_org_channel TEXT,
  tmdb_id INTEGER,
  added INTEGER,
  picture TEXT,
  stand_in_id INTEGER REFERENCES saved_entry(id) ON DELETE SET NULL,
  title_id INTEGER REFERENCES title(id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX index_saved_entry_account_id_type_provider_id ON saved_entry(account_id, type, provider_id);
CREATE INDEX index_saved_entry_title_id ON saved_entry(title_id);
CREATE INDEX index_saved_entry_stand_in_id ON saved_entry(stand_in_id);

CREATE TABLE favorite (
  profile_id INTEGER NOT NULL REFERENCES profile(id) ON DELETE CASCADE,
  saved_entry_id INTEGER NOT NULL REFERENCES saved_entry(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  PRIMARY KEY (profile_id, saved_entry_id)
);
CREATE INDEX index_favorite_saved_entry_id ON favorite(saved_entry_id);

CREATE TABLE history (
  profile_id INTEGER NOT NULL REFERENCES profile(id) ON DELETE CASCADE,
  saved_entry_id INTEGER NOT NULL REFERENCES saved_entry(id) ON DELETE CASCADE,
  season INTEGER NOT NULL DEFAULT 0,
  episode INTEGER NOT NULL DEFAULT 0,
  position_ms INTEGER NOT NULL DEFAULT 0,
  duration_ms INTEGER NOT NULL DEFAULT 0,
  watched_at INTEGER NOT NULL,
  PRIMARY KEY (profile_id, saved_entry_id, season, episode)
);
CREATE INDEX index_history_saved_entry_id ON history(saved_entry_id);
CREATE INDEX index_history_profile_id_watched_at ON history(profile_id, watched_at);

CREATE TABLE host (
  name TEXT NOT NULL,
  purpose INTEGER NOT NULL,
  account_id INTEGER NOT NULL DEFAULT 0,
  first_seen INTEGER NOT NULL,
  PRIMARY KEY (name, purpose, account_id)
);

CREATE TABLE picture (
  address TEXT PRIMARY KEY NOT NULL,
  failed_at INTEGER,
  dark_plate INTEGER
);
