package ae.redline;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Consumer;

@Component
public class CsvIncidentStore {
    public static final String HEADER = "id,location,roadName,roadId,type,severity,occurredAt,latitude,longitude,description";
    private final Path csvPath;

    public CsvIncidentStore(@Value("${redline.csv.path:data/incidents.csv}") String path) {
        this.csvPath = Paths.get(path).toAbsolutePath().normalize();
        initialise();
    }

    private void initialise() {
        try {
            Path parent = csvPath.getParent();
            if (parent != null) Files.createDirectories(parent);
            if (!Files.exists(csvPath)) Files.writeString(csvPath, HEADER + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            migrateExistingCsvIfNeeded();
        } catch (IOException e) {
            throw new IllegalStateException("Could not initialise the CSV dataset at " + csvPath, e);
        }
    }


    /** Converts older REDLINE CSV files and common source exports into the current normalised layout. */
    private void migrateExistingCsvIfNeeded() throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) return;
            Map<String, Integer> cols = headerMap(parseLine(stripBom(headerLine)));
            boolean current = index(cols, "id") >= 0 && index(cols, "location") >= 0 && index(cols, "roadname") >= 0
                && index(cols, "roadid") >= 0 && index(cols, "type") >= 0 && index(cols, "severity") >= 0
                && index(cols, "occurredat") >= 0 && index(cols, "latitude") >= 0 && index(cols, "longitude") >= 0;
            if (current) return;
            if (!hasDateColumns(cols)) return;
            Path temp = csvPath.resolveSibling(csvPath.getFileName() + ".migrating");
            long[] id = {0};
            try (BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                writer.write(HEADER); writer.newLine();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) continue;
                    try {
                        TrafficIncident item = fromExternalRow(parseLine(line), cols, ++id[0]);
                        if (item != null) { writer.write(toCsvRow(item)); writer.newLine(); }
                    } catch (RuntimeException ignored) { }
                }
            }
            try { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException e) { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING); }
        }
    }

    public Path getCsvPath() { return csvPath; }

    /** Streams records from disk so a large official CSV does not have to be loaded all at once. */
    public synchronized void forEachIncident(Consumer<TrafficIncident> consumer) {
        try (BufferedReader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) return;
            Map<String, Integer> columns = headerMap(parseLine(stripBom(headerLine)));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                TrafficIncident incident;
                try {
                    incident = parseNormalised(parseLine(line), columns);
                } catch (RuntimeException ignored) {
                    // A malformed individual row is skipped; the rest of the dataset remains usable.
                    continue;
                }
                if (incident != null) consumer.accept(incident);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not read CSV dataset: " + e.getMessage(), e);
        }
    }

    public synchronized PageResult findPage(String query, String sort, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(200, size));
        int limit = (int)Math.min(Integer.MAX_VALUE, (long)(safePage + 1) * safeSize);
        Comparator<TrafficIncident> comparator = comparatorFor(sort);
        PriorityQueue<TrafficIncident> heap = new PriorityQueue<>(Math.max(1, Math.min(limit, 1024)), comparator.reversed());
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        long[] total = {0};
        forEachIncident(i -> {
            String searchable = String.join(" ", nullSafe(i.getLocation()), nullSafe(i.getRoadName()), nullSafe(i.getRoadId()), nullSafe(i.getType()), nullSafe(i.getSeverity()), nullSafe(i.getDescription())).toLowerCase(Locale.ROOT);
            if (!q.isBlank() && !searchable.contains(q)) return;
            total[0]++;
            if (heap.size() < limit) heap.add(i);
            else if (comparator.compare(i, heap.peek()) < 0) { heap.poll(); heap.add(i); }
        });
        List<TrafficIncident> ordered = new ArrayList<>(heap);
        ordered.sort(comparator);
        int from = Math.min(safePage * safeSize, ordered.size());
        int to = Math.min(from + safeSize, ordered.size());
        return new PageResult(total[0], safePage, safeSize, ordered.subList(from, to));
    }

    public record PageResult(long total, int page, int size, List<TrafficIncident> items) { }

    private Comparator<TrafficIncident> comparatorFor(String sort) {
        String mode = sort == null ? "latest" : sort.toLowerCase(Locale.ROOT);
        return switch (mode) {
            case "severity" -> Comparator.comparingInt((TrafficIncident i) -> severityRank(i.getSeverity()))
                .thenComparing(TrafficIncident::getOccurredAt, Comparator.nullsLast(Comparator.reverseOrder()));
            case "earliest" -> Comparator.comparing(TrafficIncident::getOccurredAt, Comparator.nullsLast(Comparator.naturalOrder()));
            case "type" -> Comparator.comparing(TrafficIncident::getType, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(TrafficIncident::getOccurredAt, Comparator.nullsLast(Comparator.reverseOrder()));
            default -> Comparator.comparing(TrafficIncident::getOccurredAt, Comparator.nullsLast(Comparator.reverseOrder()));
        };
    }

    private int severityRank(String value) {
        if ("Critical".equalsIgnoreCase(value)) return 0;
        if ("Medium".equalsIgnoreCase(value)) return 1;
        if ("Low".equalsIgnoreCase(value)) return 2;
        return 3;
    }

    public synchronized TrafficIncident add(TrafficIncident incident) {
        final long[] maxId = {0};
        forEachIncident(i -> { if (i.getId() != null) maxId[0] = Math.max(maxId[0], i.getId()); });
        incident.setId(maxId[0] + 1);
        if (incident.getRoadName() == null || incident.getRoadName().isBlank()) incident.setRoadName(incident.getLocation());
        try (BufferedWriter writer = Files.newBufferedWriter(csvPath, StandardCharsets.UTF_8, StandardOpenOption.APPEND)) {
            writer.write(toCsvRow(incident)); writer.newLine();
        } catch (IOException e) { throw new IllegalStateException("Could not save incident: " + e.getMessage(), e); }
        return incident;
    }

    public synchronized boolean delete(long id) {
        Path temp = csvPath.resolveSibling(csvPath.getFileName() + ".tmp");
        boolean[] removed = {false};
        try (BufferedReader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            String header = reader.readLine();
            if (header == null) return false;
            writer.write(header); writer.newLine();
            Map<String, Integer> cols = headerMap(parseLine(stripBom(header)));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> f = parseLine(line);
                int idx = index(cols, "id");
                long rowId = parseLong(value(f, idx), -1);
                if (rowId == id) { removed[0] = true; continue; }
                writer.write(line); writer.newLine();
            }
        } catch (IOException e) { throw new IllegalStateException("Could not update CSV file: " + e.getMessage(), e); }
        if (removed[0]) {
            try { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException e) {
                try { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING); }
                catch (IOException ex) { throw new IllegalStateException("Could not replace CSV file.", ex); }
            }
        } else {
            try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
        return removed[0];
    }

    public synchronized ImportResult importCsv(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Choose a CSV file first.");
        Path temp = csvPath.resolveSibling(csvPath.getFileName() + ".importing");
        long count = 0, mapped = 0, unclassified = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
             BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            String headerLine = reader.readLine();
            if (headerLine == null) throw new IllegalArgumentException("The CSV file is empty.");
            Map<String, Integer> cols = headerMap(parseLine(stripBom(headerLine)));
            if (!hasDateColumns(cols)) throw new IllegalArgumentException("Could not find a date/time column. Expected Acc_Time, acci_time, occurredAt, timestamp, or a date/time pair such as ACD_DATE + ACD_TIME.");
            writer.write(HEADER); writer.newLine();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> f = parseLine(line);
                try {
                    TrafficIncident item = fromExternalRow(f, cols, ++count);
                    if (item == null) { count--; continue; }
                    writer.write(toCsvRow(item)); writer.newLine();
                    if (item.getLatitude() != null && item.getLongitude() != null) mapped++;
                    if ("Unclassified".equals(item.getSeverity())) unclassified++;
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("Could not read CSV row " + (count + 1) + ": " + ex.getMessage());
                }
            }
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        } catch (RuntimeException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        try { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (IOException e) { Files.move(temp, csvPath, StandardCopyOption.REPLACE_EXISTING); }
        return new ImportResult(count, mapped, unclassified, file.getOriginalFilename() == null ? "uploaded CSV" : file.getOriginalFilename());
    }

    public record ImportResult(long count, long mapped, long unclassified, String filename) { }

    private TrafficIncident fromExternalRow(List<String> f, Map<String, Integer> c, long generatedId) {
        // Prefer explicit road/route fields. Acc_Name / acci_name is an incident label
        // in some Dubai Police exports, so it must not be mistaken for a road name.
        String road = firstValue(f, c, "streetname", "streetnameen", "routename", "routenameen", "roadname", "road", "street", "acclocation", "acdlocation", "accloc");
        String location = firstValue(f, c, "location", "commnameen", "commfullnameen", "community", "areaname", "area", "address", "acclocation", "acdlocation");
        String routeName = firstValue(f, c, "routename", "routenameen", "streetname", "streetnameen", "roadname", "road", "street", "acclocation", "acdlocation", "accloc");
        if (routeName.isBlank()) routeName = road;
        if (location.isBlank()) location = routeName;
        if (routeName.isBlank()) routeName = location;
        if (routeName.isBlank()) routeName = "Unlabelled location";
        if (location.isBlank()) location = routeName;
        String type = firstValue(f, c, "type", "incidenttype", "accidenttype", "acci_type", "acctype", "accause", "category", "categoryen", "categoryar", "typeen", "typear");
        if (type.isBlank()) type = firstValue(f, c, "acciname", "accname");
        if (type.isBlank()) type = "Traffic incident";
        String severity = firstValue(f, c, "severity", "severitylevel", "severityen", "severityar", "severitylabel");
        LocalDateTime time = parseExternalDate(f, c);
        if (time == null) throw new IllegalArgumentException("date/time value is missing or unsupported");
        Double lat = parseDouble(firstValue(f, c, "latitude", "lat", "acci_y", "y_coor", "ycoord", "y"));
        Double lon = parseDouble(firstValue(f, c, "longitude", "lon", "long", "acci_x", "x_coor", "xcoord", "x"));
        double[] point = normaliseCoordinates(lat, lon);
        String roadId = firstValue(f, c, "streetid", "routeid", "roadid", "street_id");
        String description = firstValue(f, c, "description", "details", "incidentdescription", "accdescription");
        if (description.isBlank()) description = type + (location.isBlank() ? "" : " near " + location);
        if (location.isBlank()) location = "Unlabelled location";
        String sourceId = firstValue(f, c, "id", "acciid", "accid", "accidentid", "objectid");
        long id = parseLong(sourceId, generatedId);
        return new TrafficIncident(id, location, routeName, roadId, type, severity, time, point[0] == 0.0 && point[1] == 0.0 ? null : point[0], point[0] == 0.0 && point[1] == 0.0 ? null : point[1], description);
    }


    private boolean hasDateColumns(Map<String,Integer> c) {
        return firstIndex(c, "occurredat", "acctime", "accitime", "timestamp", "datetime", "incidenttime", "acci_time") >= 0
            || firstIndex(c, "acddate", "accdate", "incidentdate", "date", "accidentdate") >= 0;
    }

    private LocalDateTime parseExternalDate(List<String> f, Map<String,Integer> c) {
        int combinedIdx = firstIndex(c, "occurredat", "acctime", "accitime", "timestamp", "datetime", "incidenttime", "acci_time");
        if (combinedIdx >= 0) {
            LocalDateTime parsed = parseDate(value(f, combinedIdx));
            if (parsed != null) return parsed;
        }
        int dateIdx = firstIndex(c, "acddate", "accdate", "incidentdate", "date", "accidentdate");
        if (dateIdx >= 0) {
            int timeIdx = firstIndex(c, "acdtime", "acctime", "accidenttime", "time", "timeofincident");
            String date = value(f, dateIdx);
            String time = timeIdx >= 0 ? value(f, timeIdx) : "00:00:00";
            return parseDate((date + " " + time).trim());
        }
        return null;
    }

    private double[] normaliseCoordinates(Double latitude, Double longitude) {
        if (latitude == null || longitude == null) return new double[]{0,0};
        double lat = latitude, lon = longitude;
        // Some exports use X/Y order rather than longitude/latitude labels.
        if (Math.abs(lat) > 90 && Math.abs(lon) <= 90 && Math.abs(lat) <= 180) { double swap = lat; lat = lon; lon = swap; }
        // Dubai geographic coordinates can also arrive reversed as X=latitude, Y=longitude.
        if (lat >= 51.0 && lat <= 57.0 && lon >= 22.0 && lon <= 27.0) { double swap = lat; lat = lon; lon = swap; }
        // Convert Web Mercator metres when the file exports projected X/Y values.
        if (Math.abs(lat) > 90 || Math.abs(lon) > 180) {
            double x = longitude, y = latitude;
            if (Math.abs(x) <= 20037508.34 && Math.abs(y) <= 20037508.34 && Math.abs(x) > 1000 && Math.abs(y) > 1000) {
                lon = x / 20037508.34 * 180.0;
                lat = Math.toDegrees(2.0 * Math.atan(Math.exp(y / 6378137.0)) - Math.PI / 2.0);
            } else return new double[]{0,0};
        }
        if (lat < 22.0 || lat > 27.0 || lon < 51.0 || lon > 57.0) return new double[]{0,0};
        return new double[]{lat, lon};
    }

    private TrafficIncident parseNormalised(List<String> f, Map<String, Integer> c) {
        String loc = value(f, index(c, "location"));
        String road = value(f, index(c, "roadname"));
        if (road.isBlank()) road = loc;
        String id = value(f, index(c, "id"));
        String type = value(f, index(c, "type"));
        String severity = value(f, index(c, "severity"));
        LocalDateTime date = parseDate(value(f, index(c, "occurredat")));
        if (loc.isBlank() || date == null) return null;
        Double lat = parseDouble(value(f, index(c, "latitude")));
        Double lon = parseDouble(value(f, index(c, "longitude")));
        double[] point = normaliseCoordinates(lat, lon);
        return new TrafficIncident(parseLong(id, 0), loc, road, value(f, index(c, "roadid")), type, severity, date,
            point[0] == 0 && point[1] == 0 ? null : point[0], point[0] == 0 && point[1] == 0 ? null : point[1], value(f, index(c, "description")));
    }

    private LocalDateTime parseDate(String text) {
        if (text == null || text.isBlank()) return null;
        String s = text.trim();
        try {
            if (s.matches("\\d{10,13}")) {
                long raw = Long.parseLong(s);
                Instant instant = s.length() <= 10 ? Instant.ofEpochSecond(raw) : Instant.ofEpochMilli(raw);
                return LocalDateTime.ofInstant(instant, ZoneId.of("Asia/Dubai"));
            }
        } catch (Exception ignored) { }
        try { return OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.of("Asia/Dubai")).toLocalDateTime(); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(s); } catch (Exception ignored) { }
        try {
            DateTimeFormatter fractional = new java.time.format.DateTimeFormatterBuilder()
                .appendPattern("yyyy-MM-dd HH:mm:ss")
                .appendFraction(java.time.temporal.ChronoField.NANO_OF_SECOND, 0, 9, true)
                .toFormatter(Locale.ENGLISH);
            return LocalDateTime.parse(s, fractional);
        } catch (Exception ignored) { }
        String[] patterns = {"yyyy-MM-dd HH:mm:ss.SSS", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "MM/dd/yyyy HH:mm:ss", "MM/dd/yyyy HH:mm", "M/d/yyyy H:mm", "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm"};
        for (String pattern : patterns) {
            try { return LocalDateTime.parse(s, DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)); }
            catch (DateTimeParseException ignored) { }
        }
        try { return LocalDate.parse(s).atStartOfDay(); } catch (Exception ignored) { }
        return null;
    }

    private String toCsvRow(TrafficIncident i) {
        return String.join(",", csv(i.getId()), csv(i.getLocation()), csv(i.getRoadName()), csv(i.getRoadId()), csv(i.getType()), csv(i.getSeverity()),
            csv(i.getOccurredAt() == null ? "" : i.getOccurredAt()), csv(i.getLatitude() == null ? "" : i.getLatitude()),
            csv(i.getLongitude() == null ? "" : i.getLongitude()), csv(i.getDescription()));
    }
    private String csv(Object value) { String s = value == null ? "" : String.valueOf(value); return "\"" + s.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + "\""; }
    private String stripBom(String line) { return line != null && line.startsWith("\uFEFF") ? line.substring(1) : line; }
    private String nullSafe(String s) { return s == null ? "" : s; }
    private String value(List<String> fields, int index) { return index >= 0 && index < fields.size() ? fields.get(index).trim() : ""; }
    private long parseLong(String s, long fallback) { try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; } }
    private Double parseDouble(String s) { try { if (s == null || s.isBlank()) return null; return Double.parseDouble(s.trim().replace(",", "")); } catch (Exception e) { return null; } }
    private String firstValue(List<String> f, Map<String,Integer> c, String... names) { for (String n : names) { int idx = index(c, n); String v = value(f, idx); if (!v.isBlank()) return v; } return ""; }
    private int firstIndex(Map<String,Integer> c, String... names) { for (String n : names) { int i = index(c, n); if (i >= 0) return i; } return -1; }
    private int index(Map<String,Integer> c, String name) { return c.getOrDefault(normaliseHeader(name), -1); }
    private Map<String,Integer> headerMap(List<String> headers) { Map<String,Integer> map = new HashMap<>(); for (int i=0;i<headers.size();i++) map.put(normaliseHeader(headers.get(i)), i); return map; }
    private String normaliseHeader(String value) { return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    private List<String> parseLine(String line) {
        List<String> values = new ArrayList<>(); StringBuilder value = new StringBuilder(); boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { value.append('"'); i++; }
                else quoted = !quoted;
            } else if (ch == ',' && !quoted) { values.add(value.toString()); value.setLength(0); }
            else value.append(ch);
        }
        values.add(value.toString()); return values;
    }
}
