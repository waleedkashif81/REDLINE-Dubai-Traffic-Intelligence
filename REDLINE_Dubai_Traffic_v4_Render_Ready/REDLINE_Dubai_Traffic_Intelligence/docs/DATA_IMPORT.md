# Official dataset import guide

## Dataset source

REDLINE is designed around Dubai Police traffic-incident records published through the [Data.Dubai traffic dataset page](https://data.dubai/en/l/469979). The dataset is Dubai-focused. It should not be described as an all-UAE dataset unless additional emirate-level sources are added.

## Import steps

1. Open the Data.Dubai dataset page.
2. Download/export the traffic-incidents resource as CSV.
3. Start REDLINE in Eclipse and open `http://localhost:8080`.
4. Select **Import CSV** in the top toolbar and choose the downloaded file.
5. Wait for the import confirmation. REDLINE reports the number of records read, records with coordinates and records without a recognised severity.
6. Inspect the map, charts and risk table. If many records are not mapped or are unclassified, inspect the source headers and sample rows before presenting results.

The Data.Dubai portal rejected automated file retrieval during this project build, so the official bulk file is not bundled in this ZIP. The main dataset starts empty by design. No synthetic incident records are bundled.

## Fields recognised by the importer

| REDLINE field | Common source headers | Use |
|---|---|---|
| Incident time | `Acc_Time`, `acci_time`, `occurredAt`, `timestamp`; split `ACD_DATE` + `ACD_TIME` / `ACC_DATE` + `ACC_TIME` | Required to retain a row and plot time patterns |
| Road / route | `Street_Name`, `Route_Name`, `Road_Name`, `Acc Location`, `location` when it contains a road name | Road grouping and ranking |
| Area / community | `COMM_NAME_EN`, `COMM_FULL_NAME_EN`, `community`, `area` | Location fallback when a road name is not supplied |
| Type | `Type`, `Type_Ar`, `Category`, `Category_Ar`, `ACC Type`, `ACC Cause`, `incidentType`; `Acc_Name` / `acci_name` is a fallback incident label | Incident type chart |
| Severity | `Severity`, `Severity_Ar`, `severityLevel` | Formula score; unknown values are unclassified |
| Latitude | `Latitude`, `lat`, `acci_y`, `Y_Coor` | Map placement |
| Longitude | `Longitude`, `lon`, `acci_x`, `X_Coor` | Map placement |
| Road ID | `Street_ID`, `Road_ID`, `Route_ID` | Identifier shown in road details when available |
| Description | `Description`, `Details` | Incident table and popups |

Header matching is case-insensitive and ignores spaces/underscores. The importer accepts ISO-style timestamps and several common date/time formats. It also normalises recognised Web Mercator X/Y values; coordinate pairs that do not resolve to the Dubai/UAE bounds are left unmapped rather than plotted in an incorrect location.

## Severity normalisation

- High / Serious / Severe / Major → Critical
- Medium / Moderate → Medium
- Low / Minor / Slight → Low
- Missing or unrecognised value → Unclassified

Unclassified records remain in the dataset and charts but do not contribute to `R = 3C + 2M + L`. Some older incident exports provide incident IDs, timestamps, incident labels and coordinates but no severity field. In that case REDLINE correctly marks severity as Unclassified and cannot calculate a meaningful severity-based score from that file alone. Do not invent severity labels; use a source export with a genuine severity field or document a separately validated classification method.

