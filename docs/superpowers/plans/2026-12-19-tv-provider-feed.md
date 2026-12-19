# TV provider feed priority implementation plan

Existing WorkManager job checks every six hours when Android and network permit it. Do not add a competing job.

1. Test the TV priority rule independently: a verified entry from the configured feed wins; if the feed is unavailable, the last adopted address remains; if the feed supplied an entry but verification failed, use the preserved reserves. The Mobile priority stays unchanged.
2. Save TV feed priority separately from the manual and previously selected addresses; do not overwrite either. Only apply on a successful provider catalog check, not a homepage response. Do not change access controls or playback engines.
3. Run focused tests, the full Scudo360 check and TV build. Leave LAB204 and the stable TV delivery unchanged. Verify the app on TV before claiming live playback works.
