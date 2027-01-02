package rs.sep.parking.session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import rs.sep.parking.account.ParkingAccount;
import rs.sep.parking.account.ParkingAccountRepository;
import rs.sep.parking.account.ParkingAccountService;
import rs.sep.parking.payment.PaymentStatusPoller;
import rs.sep.parking.payment.PaymentStatusRecorder;
import rs.sep.parking.payment.PspClient;
import rs.sep.parking.vehicle.ParkingVehicle;
import rs.sep.parking.vehicle.ParkingVehicleRepository;
import rs.sep.parking.web.ParkingController;
import rs.sep.parking.zone.ParkingZone;
import rs.sep.parking.zone.ParkingZoneRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Specijalni slucajevi 2 i 5: PSP nije dostupan ili potvrda kasni, a parking sam uskladjuje stanje. */
class LatePaymentConfirmationTest {

    private static final Instant NOW = Instant.parse("2027-01-02T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UserDetails USER = User.withUsername("test@example.com").password("x").roles("USER").build();

    private final ParkingSessionRepository sessions = mock(ParkingSessionRepository.class);
    private final ParkingExtensionService extensions = mock(ParkingExtensionService.class);
    private final PspClient psp = mock(PspClient.class);
    private ParkingSessionService service;
    private PaymentStatusPoller poller;
    private ParkingController controller;

    @BeforeEach
    void setUp() {
        service = new ParkingSessionService(mock(ParkingAccountRepository.class), mock(ParkingVehicleRepository.class),
                mock(ParkingZoneRepository.class), sessions, mock(ParkingExtensionRepository.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.fixed(NOW, ZoneOffset.UTC));
        PaymentStatusRecorder recorder = new PaymentStatusRecorder(service, extensions);
        poller = new PaymentStatusPoller(service, extensions, recorder, psp, Duration.ofSeconds(30));
        controller = new ParkingController(mock(ParkingAccountService.class), service,
                mock(ParkingZoneRepository.class), psp, extensions, recorder);
    }

    @Test
    void lateSuccessIsFoundWithoutWebhookOrRedirect() {
        ParkingSession session = waitingSince(Duration.ofMinutes(20));
        session.paymentInitialized(PAYMENT_ID, "http://psp/checkout/1");
        when(psp.statusByOrder(session.getMerchantOrderId())).thenReturn(status(session, "SUCCESS"));

        poller.checkWaitingPayments();

        assertEquals(ParkingSessionStatus.ACTIVE, session.getStatus());
        // Parking krece od potvrde, pa kupac zbog kasnjenja ne gubi placeno vreme
        assertEquals(NOW, session.getStartedAt());
        assertEquals(NOW.plusSeconds(3600), session.getExpiresAt());
    }

    @Test
    void outcomeIsFoundEvenIfInitializationResponseWasLost() {
        ParkingSession session = waitingSince(Duration.ofMinutes(20));
        when(psp.statusByOrder(session.getMerchantOrderId())).thenReturn(status(session, "EXPIRED"));

        poller.checkWaitingPayments();

        assertEquals(ParkingSessionStatus.PAYMENT_FAILED, session.getStatus());
    }

    @Test
    void unavailablePspNeverClosesTheOrder() {
        ParkingSession session = waitingSince(Duration.ofHours(5));
        when(psp.statusByOrder(any())).thenThrow(new ResourceAccessException("PSP ne radi"));

        poller.checkWaitingPayments();

        assertEquals(ParkingSessionStatus.WAITING_FOR_PAYMENT, session.getStatus());
    }

    @Test
    void orderUnknownToPspReleasesTheVehicleOnlyAfterTwoMinutes() {
        when(psp.statusByOrder(any())).thenThrow(notFound());

        ParkingSession recent = waitingSince(Duration.ofMinutes(1));
        poller.checkWaitingPayments();
        assertEquals(ParkingSessionStatus.WAITING_FOR_PAYMENT, recent.getStatus());

        ParkingSession old = waitingSince(Duration.ofMinutes(3));
        poller.checkWaitingPayments();
        assertEquals(ParkingSessionStatus.PAYMENT_FAILED, old.getStatus());
    }

    @Test
    void paymentCanBeRetriedWhenPspWasDownDuringPurchase() {
        ParkingSession session = waitingSince(Duration.ofMinutes(1));
        when(psp.statusByOrder(any())).thenThrow(notFound());
        when(psp.initialize(session)).thenReturn(
                new PspClient.InitResponse(PAYMENT_ID.toString(), "http://psp/checkout/1", "CREATED"));

        String view = controller.retryPayment(USER, SESSION_ID, new RedirectAttributesModelMap());

        assertEquals("redirect:http://psp/checkout/1", view);
        assertEquals(PAYMENT_ID, session.getPspPaymentId());
    }

    @Test
    void initializationDoesNotOverwriteOutcomeThatArrivedMeanwhile() {
        ParkingSession stale = waitingSince(Duration.ofMinutes(1));
        ParkingSession current = session(NOW.minusSeconds(60));
        current.recordPayment("SUCCESS", "GT-1", NOW);
        when(sessions.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(current));
        when(psp.initialize(stale)).thenReturn(
                new PspClient.InitResponse(PAYMENT_ID.toString(), "http://psp/checkout/1", "CREATED"));

        assertThrows(IllegalArgumentException.class,
                () -> service.initializePayment(SESSION_ID, USER.getUsername(), psp));
        assertEquals(ParkingSessionStatus.ACTIVE, current.getStatus());
    }

    private ParkingSession waitingSince(Duration age) {
        ParkingSession session = session(NOW.minus(age));
        when(sessions.findWaitingOrderIdsCreatedBefore(NOW.minusSeconds(30)))
                .thenReturn(List.of(session.getMerchantOrderId()));
        when(sessions.findByMerchantOrderIdForUpdate(session.getMerchantOrderId())).thenReturn(Optional.of(session));
        when(sessions.findByIdAndAccountEmail(SESSION_ID, USER.getUsername())).thenReturn(Optional.of(session));
        when(sessions.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(session));
        return session;
    }

    private static ParkingSession session(Instant createdAt) {
        ParkingAccount account = new ParkingAccount(USER.getUsername(), "hash", createdAt);
        return new ParkingSession(account, new ParkingVehicle(account, "NS123AB", createdAt),
                new ParkingZone("A", "Zona A", new BigDecimal("80.00"), 120, true),
                "PARK-" + UUID.randomUUID(), 60, new BigDecimal("80.00"), createdAt);
    }

    private static PspClient.PaymentStatus status(ParkingSession session, String status) {
        return new PspClient.PaymentStatus(PAYMENT_ID.toString(), session.getMerchantOrderId(), status,
                session.getAmount(), session.getCurrency(), "CARD", "SUCCESS".equals(status) ? "GT-1" : null);
    }

    private static HttpClientErrorException notFound() {
        return HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], null);
    }
}
