package rs.sep.parking.web;

import rs.sep.parking.session.ParkingPricing;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.bind.annotation.PathVariable;
import rs.sep.parking.account.ParkingAccountService;
import rs.sep.parking.payment.PaymentStatusRecorder;
import rs.sep.parking.payment.PspClient;
import rs.sep.parking.session.ParkingExtension;
import rs.sep.parking.session.ParkingExtensionService;
import rs.sep.parking.session.ParkingSession;
import rs.sep.parking.session.ParkingSessionService;
import rs.sep.parking.zone.ParkingZoneRepository;

import java.util.UUID;

@Controller
public class ParkingController {

    private final ParkingAccountService accounts;
    private final ParkingSessionService sessions;
    private final ParkingZoneRepository zones;
    private final PspClient psp;
    private final ParkingExtensionService extensions;
    private final PaymentStatusRecorder payments;

    public ParkingController(ParkingAccountService accounts, ParkingSessionService sessions,
                             ParkingZoneRepository zones, PspClient psp,
                             ParkingExtensionService extensions, PaymentStatusRecorder payments) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.zones = zones;
        this.psp = psp;
        this.extensions = extensions;
        this.payments = payments;
    }

    private static final String PSP_UNAVAILABLE = "Servis za plaćanje trenutno nije dostupan. Parking nalog je "
            + "sačuvan, pokušajte ponovo sa plaćanjem za koji trenutak.";

    /** Broj parking sesija po stranici istorije. */
    private static final int PAGE_SIZE = 10;

    @GetMapping("/")
    public String home(@AuthenticationPrincipal UserDetails user, @RequestParam(defaultValue = "0") int page,
                       Model model) {
        model.addAttribute("email", user.getUsername());
        model.addAttribute("zones", zones.findAllByActiveTrueOrderByCode());
        model.addAttribute("vehicles", sessions.vehiclesFor(user.getUsername()));
        Page<ParkingSession> sessionPage = sessions.sessionsFor(user.getUsername(), page, PAGE_SIZE);
        model.addAttribute("sessionPage", sessionPage);
        model.addAttribute("sessions", sessionPage.getContent());
        model.addAttribute("extensions", extensions.forSessions(sessionPage.getContent()));
        return "index";
    }

    @GetMapping("/api/parking/quote")
    @ResponseBody
    public QuoteResponse quote(@RequestParam String zoneCode, @RequestParam int durationMinutes) {
        try {
            return new QuoteResponse(sessions.quote(zoneCode, durationMinutes), ParkingPricing.CURRENCY);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        if (!model.containsAttribute("email")) {
            model.addAttribute("email", "");
        }
        return "register";
    }

    @PostMapping("/register")
    public String register(@RequestParam(required = false) String email,
                           @RequestParam(required = false) String password,
                           @RequestParam String confirmPassword,
                           RedirectAttributes redirect) {
        if (email == null || !email.trim().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
                || email.trim().length() > 254) {
            redirect.addFlashAttribute("error", "Unesite ispravnu email adresu.");
            redirect.addFlashAttribute("email", email == null ? "" : email);
            return "redirect:/register";
        }
        if (password == null || password.length() < 10 || password.length() > 72) {
            redirect.addFlashAttribute("error", "Lozinka mora imati između 10 i 72 karaktera.");
            redirect.addFlashAttribute("email", email);
            return "redirect:/register";
        }
        if (!password.equals(confirmPassword)) {
            redirect.addFlashAttribute("error", "Lozinke se ne poklapaju.");
            redirect.addFlashAttribute("email", email);
            return "redirect:/register";
        }
        try {
            accounts.register(email, password);
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            redirect.addFlashAttribute("email", email);
            return "redirect:/register";
        }
        redirect.addFlashAttribute("registered", true);
        return "redirect:/login";
    }

    @PostMapping("/vehicles")
    public String addVehicle(@AuthenticationPrincipal UserDetails user, @RequestParam String licensePlate,
                             RedirectAttributes redirect) {
        try {
            sessions.addVehicle(user.getUsername(), licensePlate);
            redirect.addFlashAttribute("message", "Vozilo je dodato.");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/parking-sessions")
    public String createSession(@AuthenticationPrincipal UserDetails user,
                                @RequestParam String licensePlate,
                                @RequestParam String zoneCode,
                                @RequestParam int durationMinutes,
                                RedirectAttributes redirect) {
        try {
            ParkingSession session = sessions.createPendingSession(user.getUsername(), licensePlate, zoneCode,
                    durationMinutes);
            ParkingSession initialized = sessions.initializePayment(session.getId(), user.getUsername(), psp);
            return "redirect:" + initialized.getPaymentUrl();
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (RestClientException e) {
            redirect.addFlashAttribute("error", PSP_UNAVAILABLE);
        }
        return "redirect:/";
    }

    @PostMapping("/parking-sessions/{sessionId}/payment")
    public String retryPayment(@AuthenticationPrincipal UserDetails user, @PathVariable UUID sessionId,
                               RedirectAttributes redirect) {
        try {
            ParkingSession session = sessions.findById(sessionId, user.getUsername());
            if (session.getStatus() != rs.sep.parking.session.ParkingSessionStatus.WAITING_FOR_PAYMENT) {
                throw new IllegalArgumentException("Plaćanje za ovaj parking nalog više nije moguće.");
            }
            try {
                sessions.recordPaymentStatus(psp.statusByOrder(session.getMerchantOrderId()));
            } catch (HttpClientErrorException.NotFound e) {
                // PSP nije bio dostupan pri kupovini, pa transakcija i ne postoji; pokrece se ispod
            }
            session = sessions.findById(sessionId, user.getUsername());
            if (session.getStatus() != rs.sep.parking.session.ParkingSessionStatus.WAITING_FOR_PAYMENT) {
                redirect.addFlashAttribute("message", "Status parking naloga je ažuriran.");
                return "redirect:/";
            }
            ParkingSession initialized = sessions.initializePayment(sessionId, user.getUsername(), psp);
            return "redirect:" + initialized.getPaymentUrl();
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (RestClientException e) {
            redirect.addFlashAttribute("error", PSP_UNAVAILABLE);
        }
        return "redirect:/";
    }

    @GetMapping("/payment/result")
    public String paymentResult(@AuthenticationPrincipal UserDetails user,
                                @RequestParam String merchantOrderId,
                                Model model) {
        if (ParkingExtension.isExtensionOrder(merchantOrderId)) {
            return extensionResult(user, merchantOrderId, model);
        }
        ParkingSession session;
        try {
            session = sessions.findByOrderId(merchantOrderId, user.getUsername());
            PspClient.PaymentStatus payment = psp.statusByOrder(merchantOrderId);
            sessions.recordPaymentStatus(payment);
            session = sessions.findByOrderId(merchantOrderId, user.getUsername());
        } catch (RestClientException e) {
            model.addAttribute("error", "Status plaćanja trenutno nije dostupan. Parking sesija će se aktivirati "
                    + "tek nakon potvrde PSP-a.");
            session = sessions.findByOrderId(merchantOrderId, user.getUsername());
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return "payment-result";
        }
        model.addAttribute("parkingSession", session);
        return "payment-result";
    }

    private String extensionResult(UserDetails user, String merchantOrderId, Model model) {
        try {
            extensions.findByOrderId(merchantOrderId, user.getUsername());
            try {
                payments.record(psp.statusByOrder(merchantOrderId));
            } catch (RestClientException e) {
                model.addAttribute("error", "Status plaćanja trenutno nije dostupan. Sesija će se produžiti "
                        + "tek nakon potvrde PSP-a.");
            }
            model.addAttribute("extension", extensions.findByOrderId(merchantOrderId, user.getUsername()));
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
        }
        return "payment-result";
    }

    public record QuoteResponse(java.math.BigDecimal amount, String currency) {
    }
}
