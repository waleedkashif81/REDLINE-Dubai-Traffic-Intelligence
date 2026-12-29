# REDLINE — Dubai Traffic Intelligence

**DataVerse competition prototype** · Java 17 · Spring Boot 3.4.1 · CSV · Leaflet · Chart.js

REDLINE turns imported Dubai traffic-incident records into an interactive road-risk dashboard. The interface is inspired by the supplied digital-twin reference: a map takes centre stage, ranked risk panels sit alongside it, analytics appear below, and the workspace navigation slides out when the pointer approaches the left edge.

## Documentation

- [`docs/DATA_IMPORT.md`](docs/DATA_IMPORT.md) — how to download and import the official dataset and what columns REDLINE recognises.
- [`docs/METHODOLOGY.md`](docs/METHODOLOGY.md) — risk-score equation, hotspot rule, map aggregation and limitations.

## Developers

- Waleed
- Dakshin
- Farhan
- Yusha

All four are credited as developers.

## Important data note

The main `data/incidents.csv` file starts with headers only. **No fabricated records are loaded as official data.** To use genuine data, download the Dubai Police traffic-incidents CSV from the [Data.Dubai dataset page](https://data.dubai/en/l/469979), then use **Import CSV** in REDLINE.

The portal page could not be downloaded automatically while this project was being prepared, so an official dataset file is not bundled in this ZIP. The application is designed to import the official CSV and recognises common column names found in Data.Dubai / Dubai Police exports, including:

- `Acc_Time`, `acci_time`, `timestamp`, `occurredAt`, or split `ACD_DATE` + `ACD_TIME`
- `Acc_Name`, `acci_name` (incident-label/type fallback), `Acc Location`, `location`, `COMM_NAME_EN`
- `Severity`, `Severity_Ar`, `severity`
- `Category`, `Category_Ar`, `Type`, `Type_Ar`, `ACC Type`, `ACC Cause`, `incidentType`
- `Street_Name`, `Route_Name`, `Street_ID`
- `Latitude`, `Longitude`, and older `acci_x` / `acci_y` style coordinate fields

When an official file has `High` / `Serious` and `Low` / `Minor` values, REDLINE normalises these to `Critical` and `Low`. Missing or unrecognised severities remain **Unclassified** and are not included in the score. The importer converts recognised Web Mercator X/Y pairs to geographic coordinates, checks for reversed latitude/longitude pairs, and ignores coordinates outside the Dubai/UAE bounds. Some exports use `Acc_Name` / `acci_name` as an incident label; REDLINE treats it as an incident-type fallback, not as a road name. Where no street or route name is present, available community/location fields are used instead. If the source has no usable severity field, records remain Unclassified and are excluded from the risk formula rather than receiving invented severity values.

No synthetic incident rows are bundled. The dashboard starts empty until a genuine CSV is imported.

## Run in Eclipse

1. Extract `REDLINE_Dubai_Traffic_Intelligence.zip`.
2. In Eclipse select **File → Import → Maven → Existing Maven Projects**.
3. Select the extracted `REDLINE_Dubai_Traffic_Intelligence` folder (the folder containing `pom.xml`).
4. Wait for Maven dependencies to resolve.
5. Confirm that JDK 17 or newer is selected in Eclipse.
6. Open `src/main/java/ae/redline/RedlineApplication.java`.
7. Right-click → **Run As → Java Application**.
8. Open `http://localhost:8080`.

If port 8080 is already in use, stop the other REDLINE/Spring Boot process or change `server.port=8081` in `src/main/resources/application.properties` and use `http://localhost:8081`.

## Main features

1. **Central interactive road map** — OpenStreetMap street/highway basemap with numbered road-risk markers, with satellite imagery and transportation overlays available. Click a marker to see the road name, road identifier (when supplied), score and severity counts.
2. **Edge-triggered workspace** — the left navigation panel slides out on hover/focus and can be pinned with its tab.
3. **Road-level risk scoring** — `R = 3C + 2M + L`, where C is Critical, M is Medium and L is Low incidents.
4. **Automatic hotspot detection** — aggregate incidents by road name; flag roads with at least three records that fall in the top quartile of the custom risk score among eligible roads.
5. **Interactive analytics** — severity doughnut charts, incident-type comparisons, hourly and monthly trends, and top-road risk scores.
6. **Data-quality indicators** — severity classification, coordinate coverage, location-label coverage and unclassified-record counts help users assess dataset completeness.
7. **Optional admin protection** — when `REDLINE_ADMIN_KEY` is configured, CSV import, record creation and deletion require the shared key; read-only dashboard access remains public.
8. **CSV workflow** — import, export, add and delete records. The imported file is normalised into `data/incidents.csv`.
9. **Large-file handling** — CSV data is read as a stream for dashboard aggregation and the incident table is paginated server-side.
10. **Team and methodology page** — developer credits, technology stack, data source, formula and limitations. Custom SVG navigation icons identify each workspace.

## Risk formula and interpretation

`R = 3C + 2M + L`

- `C` = number of Critical incidents for that road
- `M` = number of Medium-severity incidents for that road
- `L` = number of Low-severity incidents for that road

This is a custom, transparent prioritisation indicator for the project. It is **not** an official road-safety rating. It is not adjusted for traffic volume, road length, kilometres travelled, reporting bias or exposure.

## Hotspot method

REDLINE groups imported records by their road name (using street/route name where available). It calculates each road's score and marks eligible roads that have at least three records and fall in the top quartile of scores. This is a descriptive rule-based method, not DBSCAN, machine learning, a causal explanation or a future forecast. Road markers are placed at the average coordinates of the records for that road; roads without usable coordinates remain in the tables and charts but cannot be mapped.

## Map and external libraries

- Leaflet 1.9.4 for the interactive map.
- OpenStreetMap tiles for road/highway basemap detail; Esri World Imagery with a transportation overlay for satellite viewing; a Carto dark basemap option is also available.
- Chart.js 4.4.7 for interactive charts.
- Google Fonts for typography.

These browser resources require an internet connection. The Java backend and CSV processing run locally. Map tiles and third-party map/chart libraries are not part of the official incident dataset.

## CSV format

REDLINE stores imported data in this normalised format:

`id,location,roadName,roadId,type,severity,occurredAt,latitude,longitude,description`

The importer also accepts common source field variants and does not require a `Medium` class to exist in the source. Unclassified rows are retained, but the formula uses only Critical, Medium and Low.

## REST API

- `GET /api/dashboard` — severity/time/type summaries, top roads, hotspot list, map aggregates and data-quality coverage.
- `GET /api/config` — indicates whether admin-key protection is enabled.
- `GET /api/incidents?page=0&size=50&sort=latest&q=` — paginated record search. Sort options: `latest`, `severity`, `earliest`, `type`.
- `POST /api/incidents` — add a record (requires `X-REDLINE-ADMIN-KEY` when configured).
- `DELETE /api/incidents/{id}` — delete a record (requires `X-REDLINE-ADMIN-KEY` when configured).
- `POST /api/import` — multipart CSV import (`file` field; requires `X-REDLINE-ADMIN-KEY` when configured).
- `GET /api/export` — download the normalised CSV.

## Project limitations

- The dataset is an imported snapshot, not a live traffic feed.
- The source dataset is Dubai-focused; charts should be labelled Dubai rather than all seven UAE emirates unless additional emirate datasets are added. Some official traffic-incident inventory records provide only a time, incident label and coordinates; if the imported CSV has no real severity field, REDLINE leaves those rows Unclassified and cannot produce severity-based road scores from them. Named-road rankings exclude rows without a reliable road or area label.
- Incident counts are not vehicle counts, speed readings or congestion measurements.
- The map depends on internet tile access and coordinate fields.
- Risk scores are a custom severity-weighted indicator; they should not be interpreted as an official assessment or a prediction.

## Suggested live demo

1. Open the command centre and point out the central road network map.
2. Import the genuine Data.Dubai CSV.
3. Show road markers and click a high-scoring road.
4. Explain `R = 3C + 2M + L` and enter sample values in the calculator.
5. Open analytics and switch between severity, category, hour and road-risk charts.
6. Open the risk table to explain the hotspot rule and the limits of the score.

---

REDLINE is an independent student prototype and is not affiliated with or endorsed by Dubai Police, RTA or the Government of Dubai.


## Public deployment security and persistent storage

For a public Render deployment, set an environment variable named `REDLINE_ADMIN_KEY` to a long, unique secret. The application will then protect CSV import, record creation and deletion. Do not put the key in GitHub, source code, screenshots or this README. The browser asks for the key only when a protected action is attempted; the key is held in page memory and is not written to local storage.

The CSV location is configurable through `REDLINE_CSV_PATH`. If the hosting plan supports a persistent disk, mount it at `/var/data` and set `REDLINE_CSV_PATH=/var/data/incidents.csv`. Without persistent storage, uploaded or edited CSV data may be lost when the hosting instance is replaced or restarted. The project remains CSV-based; a PostgreSQL migration is a separate future enhancement.

## Data quality indicators

The dashboard reports the percentage of records with a recognised severity, usable coordinates and a road/area label, plus the count of unclassified records. These checks make limitations visible and help users avoid interpreting incomplete records as complete coverage.

## Improvements requiring additional verified data

Traffic-volume normalisation, multi-emirate comparisons, live traffic feeds and machine-learning models are not enabled by default. They require compatible, reliable datasets or authorised APIs and evaluation against real observations. REDLINE does not fabricate these inputs.
