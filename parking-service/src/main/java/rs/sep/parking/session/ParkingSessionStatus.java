package rs.sep.parking.session;

public enum ParkingSessionStatus {
    WAITING_FOR_PAYMENT("Čeka uplatu"),
    ACTIVE("Aktivna"),
    PAYMENT_FAILED("Plaćanje nije uspelo"),
    EXPIRED("Istekla");

    private final String displayName;

    ParkingSessionStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
