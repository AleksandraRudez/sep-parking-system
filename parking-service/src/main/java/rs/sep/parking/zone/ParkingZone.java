package rs.sep.parking.zone;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "parking_zones")
public class ParkingZone {

    @Id
    @Column(length = 12)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "hourly_rate", nullable = false, precision = 12, scale = 2)
    private BigDecimal hourlyRate;

    @Column(name = "max_duration_minutes", nullable = false)
    private int maxDurationMinutes;

    @Column(nullable = false)
    private boolean active;

    protected ParkingZone() {
    }

    public ParkingZone(String code, String name, BigDecimal hourlyRate, int maxDurationMinutes, boolean active) {
        this.code = code;
        this.name = name;
        this.hourlyRate = hourlyRate;
        this.maxDurationMinutes = maxDurationMinutes;
        this.active = active;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public BigDecimal getHourlyRate() { return hourlyRate; }
    public int getMaxDurationMinutes() { return maxDurationMinutes; }
    public boolean isActive() { return active; }
}
