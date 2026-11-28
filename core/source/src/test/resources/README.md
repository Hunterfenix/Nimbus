# Fixture dei test

| File | Origine |
|---|---|
| `geocoding_guidonia.json` | **Reale**: risposta di geocoding-api.open-meteo.com del 2026-11-28 (`name=Guidonia`, `language=it`). |
| `geocoding_empty.json` | **Reale**: risposta senza risultati (la chiave `results` manca del tutto). |
| `error_rate_limited.json` | **Reale**: corpo del 429 ricevuto da api.open-meteo.com il 2026-11-28. |
| `forecast_guidonia_synthetic.json` | **Sintetica**: generata con la struttura documentata su open-meteo.com/en/docs (timeformat=unixtime, timezone=auto) perché quel giorno l'API rispondeva 429 all'IP condiviso. Contiene di proposito: null a fine orizzonte (`uv_index` da h 40), un codice WMO sconosciuto (99999), alba/tramonto a 0, `snowfall` tutto a zero. Da affiancare a una cattura reale appena possibile. |
