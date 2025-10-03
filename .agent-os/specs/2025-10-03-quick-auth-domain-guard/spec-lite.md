# Spec Summary (Lite)

Splash must perform a streaming quick-auth ping to `/player_api.php` to decide between Home, Config, or Offline states and enforce the provider domain guard that wipes catalogs whenever the host changes before enqueuing a fresh initial sync.
