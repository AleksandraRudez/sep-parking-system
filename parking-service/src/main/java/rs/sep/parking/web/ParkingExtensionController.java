package rs.sep.parking.web;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClientException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import rs.sep.parking.session.ParkingExtensionService;

import java.util.UUID;
import java.util.function.Supplier;

@Controller
@RequestMapping("/parking-sessions/{sessionId}/extension")
public class ParkingExtensionController {

    private final ParkingExtensionService extensions;

    public ParkingExtensionController(ParkingExtensionService extensions) {
        this.extensions = extensions;
    }

    @GetMapping
    public String page(@AuthenticationPrincipal UserDetails user, @PathVariable UUID sessionId, Model model,
                       RedirectAttributes redirect) {
        try {
            model.addAttribute("offer", extensions.offer(sessionId, user.getUsername()));
            return "extend";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/";
        }
    }

    @PostMapping
    public String start(@AuthenticationPrincipal UserDetails user, @PathVariable UUID sessionId,
                        @RequestParam int durationMinutes, RedirectAttributes redirect) {
        return toPayment(() -> extensions.start(sessionId, user.getUsername(), durationMinutes), redirect);
    }

    @PostMapping("/payment")
    public String resume(@AuthenticationPrincipal UserDetails user, @PathVariable UUID sessionId,
                         RedirectAttributes redirect) {
        return toPayment(() -> extensions.resume(sessionId, user.getUsername()), redirect);
    }

    private static String toPayment(Supplier<String> paymentUrl, RedirectAttributes redirect) {
        try {
            return "redirect:" + paymentUrl.get();
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (RestClientException e) {
            redirect.addFlashAttribute("error", "Servis za plaćanje trenutno nije dostupan. Pokušajte ponovo.");
        }
        return "redirect:/";
    }
}
