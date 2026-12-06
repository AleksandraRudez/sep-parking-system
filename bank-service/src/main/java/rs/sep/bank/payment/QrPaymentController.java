package rs.sep.bank.payment;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Controller
@RequestMapping("/pay/qr")
public class QrPaymentController {

    private final QrPaymentService service;

    public QrPaymentController(QrPaymentService service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    public String page(@PathVariable UUID id, Model model) {
        return service.page(id)
                .map(page -> {
                    model.addAttribute("qr", page);
                    return "qr-payment";
                })
                .orElseGet(() -> {
                    model.addAttribute("message", "QR nalog je istekao ili je vec iskoriscen.");
                    model.addAttribute("returnUrl", null);
                    return "payment-message";
                });
    }

    @GetMapping("/{id}/status")
    @ResponseBody
    public QrPaymentService.QrStatus status(@PathVariable UUID id) {
        return service.status(id);
    }
}
