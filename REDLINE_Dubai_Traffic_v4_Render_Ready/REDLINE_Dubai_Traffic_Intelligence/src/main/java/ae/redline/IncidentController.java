package ae.redline;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RequestHeader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class IncidentController {
    private final CsvIncidentStore store;
    @Value("${redline.admin-key:}")
    private String adminKey;

    public IncidentController(CsvIncidentStore store) { this.store = store; }

    private void requireAdmin(String suppliedKey) {
        if (adminKey == null || adminKey.isBlank()) return; // Local development mode.
        byte[] expected = adminKey.getBytes(StandardCharsets.UTF_8);
        byte[] supplied = (suppliedKey == null ? "" : suppliedKey).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, supplied)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Admin key required for data changes.");
        }
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of("adminProtectionEnabled", adminKey != null && !adminKey.isBlank());
    }

    @GetMapping("/incidents")
    public CsvIncidentStore.PageResult incidents(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "latest") String sort) {
        return store.findPage(q, sort, page, size);
    }

    @PostMapping("/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public TrafficIncident create(@RequestBody TrafficIncident incident, @RequestHeader(value = "X-REDLINE-ADMIN-KEY", required = false) String adminHeader) {
        requireAdmin(adminHeader);
        if (blank(incident.getLocation()) || blank(incident.getType()) || incident.getOccurredAt() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Road/location, incident type and date/time are required.");
        if (blank(incident.getSeverity())) incident.setSeverity("Unclassified");
        if (!List.of("Critical", "Medium", "Low", "Unclassified").contains(incident.getSeverity()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Severity must be Critical, Medium, Low or Unclassified.");
        if (blank(incident.getRoadName())) incident.setRoadName(incident.getLocation());
        if (incident.getLatitude() != null && (incident.getLatitude() < 22 || incident.getLatitude() > 27))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Latitude is outside the Dubai/UAE map range.");
        if (incident.getLongitude() != null && (incident.getLongitude() < 51 || incident.getLongitude() > 57))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Longitude is outside the Dubai/UAE map range.");
        return store.add(incident);
    }

    @DeleteMapping("/incidents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, @RequestHeader(value = "X-REDLINE-ADMIN-KEY", required = false) String adminHeader) {
        requireAdmin(adminHeader);
        if (!store.delete(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident record not found.");
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> importCsv(@RequestParam("file") MultipartFile file, @RequestHeader(value = "X-REDLINE-ADMIN-KEY", required = false) String adminHeader) {
        requireAdmin(adminHeader);
        try {
            CsvIncidentStore.ImportResult result = store.importCsv(file);
            return Map.of("message", "CSV imported successfully", "count", result.count(), "mapped", result.mapped(),
                "unclassified", result.unclassified(), "filename", result.filename());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not import CSV: " + e.getMessage());
        }
    }

    @GetMapping("/export")
    public ResponseEntity<FileSystemResource> exportCsv() {
        FileSystemResource resource = new FileSystemResource(store.getCsvPath());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=redline_incidents.csv").body(resource);
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        Map<String, Long> byType = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        bySeverity.put("Critical", 0L); bySeverity.put("Medium", 0L); bySeverity.put("Low", 0L); bySeverity.put("Unclassified", 0L);
        long[] hours = new long[24];
        Map<String, Long> byMonth = new TreeMap<>();
        Map<String, RoadAccumulator> roads = new HashMap<>();
        long[] total = {0}, mapped = {0}, classified = {0}, labelled = {0};
        LocalDateTime[] dates = {null, null};

        store.forEachIncident(i -> {
            total[0]++;
            String severity = normalSeverity(i.getSeverity());
            bySeverity.put(severity, bySeverity.getOrDefault(severity, 0L) + 1);
            if (!"Unclassified".equals(severity)) classified[0]++;
            byType.merge(blank(i.getType()) ? "Other" : i.getType(), 1L, Long::sum);
            if (i.getOccurredAt() != null) {
                hours[i.getOccurredAt().getHour()]++;
                String month = i.getOccurredAt().format(DateTimeFormatter.ofPattern("yyyy-MM"));
                byMonth.merge(month, 1L, Long::sum);
                if (dates[0] == null || i.getOccurredAt().isBefore(dates[0])) dates[0] = i.getOccurredAt();
                if (dates[1] == null || i.getOccurredAt().isAfter(dates[1])) dates[1] = i.getOccurredAt();
            }
            String roadLabel = !blank(i.getRoadName()) ? i.getRoadName().trim() : (!blank(i.getLocation()) ? i.getLocation().trim() : "");
            boolean hasUsableLabel = !roadLabel.isBlank()
                && !roadLabel.equalsIgnoreCase("Unlabelled location")
                && !roadLabel.equalsIgnoreCase("Unlabelled road");
            // Do not merge unnamed source rows into one fictitious road or hotspot.
            // Such rows remain in totals/charts, but only named roads/areas are ranked.
            if (hasUsableLabel) {
                labelled[0]++;
                String roadKey = !blank(i.getRoadId()) ? "id:" + i.getRoadId().trim() : "name:" + roadLabel.toLowerCase(Locale.ROOT);
                RoadAccumulator road = roads.computeIfAbsent(roadKey, k -> new RoadAccumulator(roadLabel));
                road.add(i, severity);
            }
            if (i.getLatitude() != null && i.getLongitude() != null) mapped[0]++;
        });

        List<RoadAccumulator> sorted = new ArrayList<>(roads.values());
        sorted.sort(Comparator.comparingLong(RoadAccumulator::riskScore).reversed().thenComparing(Comparator.comparingLong(RoadAccumulator::total).reversed()));
        List<Map<String, Object>> roadRows = sorted.stream().limit(30).map(RoadAccumulator::toMap).collect(Collectors.toList());
        List<RoadAccumulator> eligible = sorted.stream().filter(r -> r.total() >= 3 && r.riskScore() > 0).toList();
        long threshold = 0;
        if (!eligible.isEmpty()) {
            List<Long> scores = eligible.stream().map(RoadAccumulator::riskScore).sorted().toList();
            int index = (int)Math.floor((scores.size() - 1) * 0.75);
            threshold = scores.get(index);
        }
        final long hotspotThreshold = threshold;
        List<Map<String,Object>> hotspots = eligible.stream().filter(r -> r.riskScore() >= hotspotThreshold)
            .sorted(Comparator.comparingLong(RoadAccumulator::riskScore).reversed()).limit(30).map(RoadAccumulator::toMap).collect(Collectors.toList());
        List<Map<String,Object>> mapRoads = sorted.stream().filter(RoadAccumulator::hasCoordinates).limit(120).map(RoadAccumulator::toMap).collect(Collectors.toList());
        List<Map<String,Object>> hourly = new ArrayList<>();
        for (int h=0; h<24; h++) hourly.add(Map.of("hour", String.format("%02d:00", h), "count", hours[h]));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("total", total[0]); response.put("critical", bySeverity.get("Critical"));
        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("classifiedRecords", classified[0]);
        quality.put("unclassifiedRecords", bySeverity.get("Unclassified"));
        quality.put("recordsWithCoordinates", mapped[0]);
        quality.put("recordsWithRoadOrArea", labelled[0]);
        quality.put("severityCoveragePercent", total[0] == 0 ? 0 : Math.round(classified[0] * 100.0 / total[0]));
        quality.put("coordinateCoveragePercent", total[0] == 0 ? 0 : Math.round(mapped[0] * 100.0 / total[0]));
        quality.put("locationCoveragePercent", total[0] == 0 ? 0 : Math.round(labelled[0] * 100.0 / total[0]));
        response.put("dataQuality", quality);
        response.put("medium", bySeverity.get("Medium")); response.put("low", bySeverity.get("Low"));
        response.put("unclassified", bySeverity.get("Unclassified")); response.put("mappedIncidents", mapped[0]);
        response.put("roads", roads.size()); response.put("mappedRoads", mapRoads.size());
        response.put("bySeverity", bySeverity); response.put("byType", byType); response.put("byMonth", byMonth);
        response.put("byHour", hourly); response.put("topRoads", roadRows); response.put("hotspots", hotspots);
        response.put("mapRoads", mapRoads); response.put("hotspotThreshold", hotspotThreshold);
        response.put("fromDate", dates[0] == null ? "—" : dates[0].toLocalDate().toString());
        response.put("toDate", dates[1] == null ? "—" : dates[1].toLocalDate().toString());
        response.put("datasetSource", "Dubai Police Traffic Incidents — Data.Dubai (CSV import)");
        response.put("riskFormula", "R = 3C + 2M + L");
        response.put("hotspotMethod", "Road-level grouping; roads with at least 3 records in the top quartile of the custom severity score are flagged.");
        return response;
    }

    private String normalSeverity(String s) {
        if (s == null) return "Unclassified";
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "high", "critical", "serious", "severe", "major" -> "Critical";
            case "medium", "moderate" -> "Medium";
            case "low", "minor", "slight" -> "Low";
            default -> "Unclassified";
        };
    }
    private boolean blank(String s) { return s == null || s.isBlank(); }

    private static class RoadAccumulator {
        private final String name;
        private String roadId = "";
        private long total, critical, medium, low, unclassified, mapped;
        private double latSum, lonSum;
        RoadAccumulator(String name) { this.name = name; }
        void add(TrafficIncident i, String severity) {
            total++;
            switch (severity) { case "Critical" -> critical++; case "Medium" -> medium++; case "Low" -> low++; default -> unclassified++; }
            if (roadId.isBlank() && i.getRoadId() != null) roadId = i.getRoadId();
            if (i.getLatitude() != null && i.getLongitude() != null) { mapped++; latSum += i.getLatitude(); lonSum += i.getLongitude(); }
        }
        long riskScore() { return 3 * critical + 2 * medium + low; }
        long total() { return total; }
        boolean hasCoordinates() { return mapped > 0; }
        Map<String,Object> toMap() {
            Map<String,Object> m = new LinkedHashMap<>(); m.put("roadName", name); m.put("roadId", roadId); m.put("total", total);
            m.put("critical", critical); m.put("medium", medium); m.put("low", low); m.put("unclassified", unclassified);
            m.put("riskScore", riskScore()); m.put("mapped", mapped);
            m.put("latitude", mapped == 0 ? null : latSum / mapped); m.put("longitude", mapped == 0 ? null : lonSum / mapped);
            return m;
        }
    }
}
