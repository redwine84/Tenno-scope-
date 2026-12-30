# Tenno Scope

Native Android companion for Warframe relic and Prime inventory tracking.

Implementation work is developed on `feat/warframe-companion`.

## Warframe data

The app bundles a compact offline Prime item/relic catalog derived from WFCD's
[warframe-items](https://github.com/WFCD/warframe-items) data. The Farm screen can
manually sync Prime component names, Ducat values, vaulted availability and relic
reward chances from
[warframe-drop-data](https://github.com/WFCD/warframe-drop-data). Sync is user
initiated; there is no background polling. The bundled snapshot remains available
offline. Third-party MIT notices are in
`app/src/main/assets/THIRD_PARTY_NOTICES.txt`.

Market data is fetched from public Warframe Market v2 read endpoints and cached
locally with a short TTL. Whisper text is only copied to the clipboard; the app
does not inject text into game chat.
