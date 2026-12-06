package rs.sep.parking.vehicle;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import rs.sep.parking.account.ParkingAccount;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parking_vehicles", uniqueConstraints = {
        @UniqueConstraint(name = "uq_parking_vehicle_account_plate", columnNames = {"account_id", "license_plate"})
})
public class ParkingVehicle {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private ParkingAccount account;

    @Column(name = "license_plate", nullable = false, length = 12)
    private String licensePlate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ParkingVehicle() {
    }

    public ParkingVehicle(ParkingAccount account, String licensePlate, Instant createdAt) {
        this.account = account;
        this.licensePlate = licensePlate;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public ParkingAccount getAccount() { return account; }
    public String getLicensePlate() { return licensePlate; }
    public Instant getCreatedAt() { return createdAt; }
}
