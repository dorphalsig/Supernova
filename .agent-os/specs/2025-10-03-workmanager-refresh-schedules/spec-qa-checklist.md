# Spec QA Checklist

- [x] Manual refresh user story states that pressing Refresh enqueues a unique one-shot incremental sync with no staleness guard.
- [x] Spec scope explicitly requires the manual Refresh action to enqueue a unique one-shot incremental sync.
- [x] Foreground trigger keeps the ≥24h guard exclusively under the Home entry rule.
- [x] Periodic EPG (20h + 2h flex), TMDB (7d + 12h flex), and catalog (7d) cadences align with Architecture Doc §8.4.
