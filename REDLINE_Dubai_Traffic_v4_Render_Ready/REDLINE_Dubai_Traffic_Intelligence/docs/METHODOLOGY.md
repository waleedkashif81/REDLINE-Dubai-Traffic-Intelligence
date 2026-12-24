# REDLINE methodology

## 1. Processing pipeline

1. Read the selected CSV row by row.
2. Match source fields to REDLINE's normalised fields.
3. Parse date/time, severity, road name and coordinates.
4. Normalise known severity labels.
5. Store the imported snapshot in `data/incidents.csv`.
6. Stream the stored records to compute dashboard summaries and road-level aggregates.
7. Display the resulting summaries on the map, charts and ranked tables.

## 2. Road risk score

For each road group:

`R = 3C + 2M + L`

- `C` = count of Critical records on that road.
- `M` = count of Medium records on that road.
- `L` = count of Low records on that road.

Critical records are weighted three times as much as Low records; Medium records are weighted twice as much as Low records. These weights are the team's chosen project heuristic. They are not a published government formula.

## 3. Automatic hotspot rule

1. Group records by road ID when supplied; otherwise group by a named street/route or available area/location label. Incident-label fields such as `Acc_Name` are not treated as road names.
2. Calculate the severity counts and risk score for each road.
3. Consider roads with at least three records and a non-zero classified score.
4. Calculate the 75th percentile (upper quartile) of eligible road scores.
5. Flag roads whose score is at or above that threshold.

The threshold is recalculated from the imported snapshot. This is rule-based road ranking, not a spatial clustering model, causal analysis or future prediction. Named roads/areas with no coordinates can still be flagged in the table but cannot receive map markers. Rows without a meaningful road or area label remain in the overall incident counts and charts but are excluded from road rankings so they do not create a fictitious single-road hotspot.

## 4. Map aggregation

For each road group, REDLINE averages the valid incident coordinates and places one numbered marker at that mean position. The marker number is the current map display order/rank, not an official road identifier. If the source includes a street/road ID, it is displayed in the marker popup.

The basemap displays the wider road and highway network from OpenStreetMap; the satellite option uses Esri imagery with a transportation-label overlay. The risk markers themselves come from the imported incident CSV.

## 5. Analytics

- Severity distribution: number of records in each severity class.
- Incident type: number of records for each source incident type/category.
- Hourly distribution: records grouped by the hour in the stored timestamp.
- Road risk: top road groups sorted by the custom risk score.

These are counts of reported records. They are not counts of all vehicles, speed measurements or direct measures of congestion.

## 6. Limitations

- The chosen Data.Dubai source concerns Dubai traffic incidents, not every emirate in the UAE.
- It is an exported dataset snapshot, not a live traffic feed.
- The score is not adjusted for traffic exposure, road length, traffic volume, distance travelled, or reporting bias.
- The hotspot rule may rank busy roads higher because they naturally have more records.
- Averages of incident coordinates are approximate map indicators, not surveyed road-segment centrelines.
- Results are descriptive and should support investigation, not be used alone for operational decisions.
