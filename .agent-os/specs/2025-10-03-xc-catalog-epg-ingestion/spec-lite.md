# Spec Summary (Lite)

Implement streaming XC catalog and XMLTV ingestion that batches writes into Room, maintains SyncState cursors, and runs post-ingest FTS, popularity, and rail refresh hooks without violating provider rate limits.
