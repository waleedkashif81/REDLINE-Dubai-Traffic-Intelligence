package ae.redline;

import java.time.LocalDateTime;

public class TrafficIncident {
    private Long id;
    private String location;
    private String roadName;
    private String roadId;
    private String type;
    private String severity;
    private LocalDateTime occurredAt;
    private Double latitude;
    private Double longitude;
    private String description;

    public TrafficIncident() { }

    public TrafficIncident(Long id, String location, String roadName, String roadId, String type,
                           String severity, LocalDateTime occurredAt, Double latitude,
                           Double longitude, String description) {
        this.id = id;
        this.location = location;
        this.roadName = roadName;
        this.roadId = roadId;
        this.type = type;
        setSeverity(severity);
        this.occurredAt = occurredAt;
        this.latitude = latitude;
        this.longitude = longitude;
        this.description = description;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getRoadName() { return roadName; }
    public void setRoadName(String roadName) { this.roadName = roadName; }
    public String getRoadId() { return roadId; }
    public void setRoadId(String roadId) { this.roadId = roadId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) {
        if (severity == null || severity.isBlank()) { this.severity = "Unclassified"; return; }
        String value = severity.trim();
        String lower = value.toLowerCase();
        if (lower.equals("high") || lower.equals("critical") || lower.equals("serious") || lower.equals("severe") || lower.equals("major")) this.severity = "Critical";
        else if (lower.equals("medium") || lower.equals("moderate")) this.severity = "Medium";
        else if (lower.equals("low") || lower.equals("minor") || lower.equals("slight")) this.severity = "Low";
        else this.severity = "Unclassified";
    }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
