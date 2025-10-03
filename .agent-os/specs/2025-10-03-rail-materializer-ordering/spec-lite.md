# Spec Summary (Lite)

Rail materializer writes ordered RailEntry rows per scope, using PopularityCache for the first two screenfuls and stable category ordering afterward, keeping profile scoping optional.
