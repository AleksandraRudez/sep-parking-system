package rs.sep.parking.payment;

import org.springframework.stereotype.Component;
import rs.sep.parking.session.ParkingExtension;
import rs.sep.parking.session.ParkingExtensionService;
import rs.sep.parking.session.ParkingSessionService;

/** Ishod PSP-a prosledjuje pocetnoj kupovini ili produzenju, zavisno od toga ciji je nalog. */
@Component
public class PaymentStatusRecorder {

    private final ParkingSessionService sessions;
    private final ParkingExtensionService extensions;

    public PaymentStatusRecorder(ParkingSessionService sessions, ParkingExtensionService extensions) {
        this.sessions = sessions;
        this.extensions = extensions;
    }

    /** @return true ako je status naloga promenjen */
    public boolean record(PspClient.PaymentStatus payment) {
        return ParkingExtension.isExtensionOrder(payment.merchantOrderId())
                ? extensions.recordPaymentStatus(payment)
                : sessions.recordPaymentStatus(payment);
    }
}
