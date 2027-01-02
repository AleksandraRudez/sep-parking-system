package rs.sep.parking.session;

public enum ParkingExtensionStatus {
    WAITING_FOR_PAYMENT("Čeka uplatu"),
    APPLIED("Produženo"),
    PAYMENT_FAILED("Plaćanje nije uspelo"),
    /** Plaćeno, ali sesija nije mogla da se produži; novac treba vratiti kupcu. */
    REFUND_REQUIRED("Plaćeno, čeka povraćaj novca");

    private final String displayName;

    ParkingExtensionStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
