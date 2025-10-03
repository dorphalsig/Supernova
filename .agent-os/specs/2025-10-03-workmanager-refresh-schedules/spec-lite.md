# Spec Summary (Lite)

WorkManager schedules EPG (20h/2h flex), TMDB (7d/12h flex), and catalog incremental (7d) jobs, plus manual/foreground triggers that enqueue unique incremental syncs when stale.
