package rs.sep.shop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.UUID;

@Controller
public class ShopController {

    private static final Logger log = LoggerFactory.getLogger(ShopController.class);

    private final OrderStore orders;
    private final PspClient psp;
    private final Catalog catalog;

    public ShopController(OrderStore orders, PspClient psp, Catalog catalog) {
        this.orders = orders;
        this.psp = psp;
        this.catalog = catalog;
    }

    @GetMapping("/")
    public String index(Model model) {
        model.addAttribute("orders", orders.all());
        model.addAttribute("products", catalog.all());
        return "index";
    }

    /** Kupac bira samo proizvod; iznos i valuta se uzimaju iz kataloga na serveru. */
    @PostMapping("/orders")
    public String order(@RequestParam String productCode, Model model) {
        var product = catalog.find(productCode).orElse(null);
        if (product == null) {
            model.addAttribute("error", "Nepoznat proizvod.");
            return index(model);
        }
        ShopOrder order = orders.save(new ShopOrder("ORD-" + UUID.randomUUID().toString().substring(0, 8),
                product.name(), product.price(), product.currency()));
        try {
            PspClient.InitResponse response = psp.initialize(order);
            order.paymentStarted(response.paymentId());
            return "redirect:" + response.paymentUrl();
        } catch (RestClientResponseException e) {
            order.confirmed("GRESKA", null);
            model.addAttribute("error", "PSP je odbio zahtev: " + e.getResponseBodyAsString());
            return index(model);
        }
    }

    /**
     * SUCCESS_URL / FAILED_URL / ERROR_URL. Adresu (i parametre u njoj) kupac moze sam da izmeni, pa se
     * ishod ne cita iz nje: prodavnica pita PSP za status (ne oslanja se ni samo na webhook).
     */
    @GetMapping("/payment/{result}")
    public String result(@PathVariable String result, @RequestParam(required = false) String merchantOrderId,
                         Model model) {
        ShopOrder order = merchantOrderId == null ? null : orders.find(merchantOrderId).orElse(null);
        if (order != null && !order.isFinal()) {
            try {
                PspClient.PaymentStatus status = psp.statusByOrder(order.getOrderId());
                if (order.matches(status.paymentId(), status.amount(), status.currency())) {
                    if (isFinal(status.status())) {
                        order.confirmed(status.status(), status.globalTransactionId());
                    }
                } else {
                    log.warn("Status PSP-a za narudzbinu {} ne odgovara iznosu/valuti narudzbine", order.getOrderId());
                }
            } catch (RestClientException e) {
                log.warn("Provera statusa narudzbine {} nije uspela: {}", order.getOrderId(), e.getMessage());
            }
        }
        model.addAttribute("order", order);
        return "result";
    }

    private static boolean isFinal(String status) {
        return switch (status) {
            case "SUCCESS", "FAILED", "ERROR", "EXPIRED" -> true;
            default -> false;
        };
    }
}
