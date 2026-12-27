package rs.sep.parking.zone;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalTime;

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

    @Column(name = "extension_allowed", nullable = false)
    private boolean extensionAllowed;

    @Column(name = "max_extensions", nullable = false)
    private int maxExtensions;

    /** Najduze ukupno trajanje sesije, zajedno sa svim produzenjima. */
    @Column(name = "max_total_minutes", nullable = false)
    private int maxTotalMinutes;

    /** Radno vreme naplate; oba polja su null ako se parking naplacuje 0-24. */
    @Column(name = "charging_from")
    private LocalTime chargingFrom;

    @Column(name = "charging_to")
    private LocalTime chargingTo;

    protected ParkingZone() {
    }

    /** Zona bez mogucnosti produzenja, sa naplatom 0-24. */
    public ParkingZone(String code, String name, BigDecimal hourlyRate, int maxDurationMinutes, boolean active) {
        this(code, name, hourlyRate, maxDurationMinutes, active, false, 0, maxDurationMinutes, null, null);
    }

    public ParkingZone(String code, String name, BigDecimal hourlyRate, int maxDurationMinutes, boolean active,
                       boolean extensionAllowed, int maxExtensions, int maxTotalMinutes,
                       LocalTime chargingFrom, LocalTime chargingTo) {
        this.code = code;
        this.name = name;
        this.hourlyRate = hourlyRate;
        this.maxDurationMinutes = maxDurationMinutes;
        this.active = active;
        this.extensionAllowed = extensionAllowed;
        this.maxExtensions = maxExtensions;
        this.maxTotalMinutes = maxTotalMinutes;
        this.chargingFrom = chargingFrom;
        this.chargingTo = chargingTo;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public BigDecimal getHourlyRate() { return hourlyRate; }
    public int getMaxDurationMinutes() { return maxDurationMinutes; }
    public boolean isActive() { return active; }
    public boolean isExtensionAllowed() { return extensionAllowed; }
    public int getMaxExtensions() { return maxExtensions; }
    public int getMaxTotalMinutes() { return maxTotalMinutes; }
    public LocalTime getChargingFrom() { return chargingFrom; }
    public LocalTime getChargingTo() { return chargingTo; }
}
