package rs.sep.psp.plugin.crypto;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import rs.sep.psp.common.BusinessException;
import rs.sep.psp.payment.CheckoutView;
import rs.sep.psp.payment.PaymentService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

/** Stranica na kojoj kupac placa iz svog novcanika (MetaMask u browseru ili QR kod za telefon). */
@Controller
@RequestMapping("/checkout/crypto")
public class CryptoCheckoutController {

    private final CryptoPaymentRepository payments;
    private final PaymentService paymentService;
    private final CryptoProperties props;

    public CryptoCheckoutController(CryptoPaymentRepository payments, PaymentService paymentService,
                                    CryptoProperties props) {
        this.payments = payments;
        this.paymentService = paymentService;
        this.props = props;
    }

    @GetMapping("/{id}")
    public String page(@PathVariable UUID id, Model model) {
        CryptoPayment payment = find(id);
        if (payment.getStatus() != CryptoPaymentStatus.WAITING) {
            return "redirect:" + returnUrl(id);
        }
        CheckoutView checkout = paymentService.checkout(id);
        model.addAttribute("checkout", checkout);
        model.addAttribute("payment", payment);
        model.addAttribute("network", props);
        model.addAttribute("chainIdHex", "0x" + Long.toHexString(props.chainId()));
        model.addAttribute("amountHex", "0x" + payment.getAmountWei().toString(16));
        return "checkout-crypto";
    }

    @GetMapping("/{id}/status")
    @ResponseBody
    public ResponseEntity<StatusResponse> status(@PathVariable UUID id) {
        CryptoPaymentStatus status = find(id).getStatus();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new StatusResponse(status, status == CryptoPaymentStatus.WAITING ? null : returnUrl(id)));
    }

    /** Standardni link za placanje (EIP-681): novcanik iz njega cita mrezu, primaoca i iznos. */
    @GetMapping(value = "/{id}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    @ResponseBody
    public byte[] qr(@PathVariable UUID id) throws WriterException, IOException {
        CryptoPayment p = find(id);
        String uri = "ethereum:" + p.getWalletAddress() + "@" + props.chainId() + "?value=" + p.getAmountWei();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 240, 240), "PNG", png);
        return png.toByteArray();
    }

    private CryptoPayment find(UUID id) {
        return payments.findById(id).orElseThrow(() -> BusinessException.notFound("Placanje ne postoji"));
    }

    private static String returnUrl(UUID id) {
        return "/checkout/return/crypto?paymentId=" + id;
    }

    public record StatusResponse(CryptoPaymentStatus status, String returnUrl) {
    }
}
