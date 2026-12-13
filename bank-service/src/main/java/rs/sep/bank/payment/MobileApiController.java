package rs.sep.bank.payment;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import rs.sep.bank.account.Account;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.account.MobilePrincipal;
import rs.sep.bank.common.BankException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/mobile")
public class MobileApiController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final AccountRepository accounts;
    private final QrPaymentService qrPayments;

    public MobileApiController(AuthenticationManager authenticationManager,
                               SecurityContextRepository securityContextRepository,
                               AccountRepository accounts, QrPaymentService qrPayments) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.accounts = accounts;
        this.qrPayments = qrPayments;
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @PostMapping("/login")
    public MobileAccountResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest,
                                       HttpServletResponse servletResponse) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (BadCredentialsException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Korisnicko ime ili lozinka nisu ispravni");
        }
        if (servletRequest.getSession(false) != null) {
            servletRequest.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, servletRequest, servletResponse);
        return accountResponse((MobilePrincipal) authentication.getPrincipal());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        new SecurityContextLogoutHandler().logout(request, response, authentication);
    }

    @GetMapping("/me")
    public MobileAccountResponse me(@AuthenticationPrincipal MobilePrincipal principal) {
        return accountResponse(principal);
    }

    @PostMapping("/qr/validate")
    public QrPaymentService.QrPreview validateQr(@Valid @RequestBody QrRequest request) {
        return qrPayments.preview(request.payload());
    }

    @PostMapping("/qr/pay")
    public QrPaymentService.QrPaymentResponse payQr(@Valid @RequestBody QrRequest request,
                                                    @AuthenticationPrincipal MobilePrincipal principal) {
        return qrPayments.pay(request.payload(), principal.userId(), request.accountId());
    }

    @ExceptionHandler(BankException.class)
    public ProblemDetail handleBankException(BankException exception) {
        return ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
    }

    /** Prvi (dinarski) racun je osnovni; lista sadrzi sve racune korisnika, i devizne. */
    private MobileAccountResponse accountResponse(MobilePrincipal principal) {
        List<Account> owned = accounts.findAllOfMobileUser(principal.userId());
        if (owned.isEmpty()) {
            throw new IllegalStateException("Prijavljeni korisnik nema nijedan racun");
        }
        Account primary = owned.get(0);
        List<AccountSummary> summaries = owned.stream()
                .map(a -> new AccountSummary(a.getId(), a.getAccountNumber(), a.getCurrency(), a.getAvailableBalance(),
                        "RSD".equals(a.getCurrency())))
                .toList();
        return new MobileAccountResponse(principal.username(), primary.getOwnerName(), primary.getAccountNumber(),
                primary.getCurrency(), primary.getAvailableBalance(), summaries);
    }

    public record LoginRequest(@NotBlank @Size(max = 50) String username,
                               @NotBlank @Size(max = 100) String password) {
    }

    /** @param accountId racun sa kog se placa; ako nije naveden, koristi se prvi dinarski racun korisnika */
    public record QrRequest(@NotBlank @Size(max = 512) String payload, Long accountId) {
    }

    public record MobileAccountResponse(String username, String ownerName, String accountNumber, String currency,
                                        BigDecimal availableBalance, List<AccountSummary> accounts) {
    }

    /** @param qrPayable da li sa ovog racuna moze da se plati IPS QR kodom (samo dinarski racuni) */
    public record AccountSummary(Long id, String accountNumber, String currency, BigDecimal availableBalance,
                                 boolean qrPayable) {
    }
}
