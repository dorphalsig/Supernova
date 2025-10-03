# Spec Summary (Lite)

Stream-parse XC catalog (live, VOD, series, series info) and XMLTV EPG, persisting in Room with batched transactions and shadow table swaps, then refresh FTS, recompute popularity, and rebuild rails to keep local data fresh and UI deterministic.

