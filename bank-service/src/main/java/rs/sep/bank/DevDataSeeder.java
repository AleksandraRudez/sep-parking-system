package rs.sep.bank;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import rs.sep.bank.account.Account;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.account.MobileUser;
import rs.sep.bank.account.MobileUserRepository;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.card.Card;
import rs.sep.bank.card.CardBrand;
import rs.sep.bank.card.CardRepository;
import rs.sep.bank.card.CardSecrets;
import rs.sep.bank.merchant.AcquirerMerchant;
import rs.sep.bank.merchant.AcquirerMerchantRepository;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Map;

/**
 * Test podaci za lokalni razvoj (upisuju se samo u praznu bazu). Brojevi kartica su javni test
 * brojevi koji prolaze Lunovu proveru; spisak je u README.md.
 */
@Component
public class DevDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);

    private final AccountRepository accounts;
    private final CardRepository cards;
    private final AcquirerMerchantRepository merchants;
    private final CardSecrets secrets;
    private final MobileUserRepository mobileUsers;
    private final PasswordEncoder passwordEncoder;
    private final String pspId;

    public DevDataSeeder(AccountRepository accounts, CardRepository cards, AcquirerMerchantRepository merchants,
                         CardSecrets secrets, MobileUserRepository mobileUsers, PasswordEncoder passwordEncoder,
                         BankProperties props) {
        this.pspId = props.psp().id();
        this.accounts = accounts;
        this.cards = cards;
        this.merchants = merchants;
        this.secrets = secrets;
        this.mobileUsers = mobileUsers;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        migrateLegacyAccountNumbers();
        if (cards.count() == 0) {
            seedCardsAndMerchants();
        }
        seedMobileUser("petar", "petar123", "265-0000000000001-04");
        seedMobileUser("ana", "ana123", "265-0000000000002-98");
        seedMobileUser("marko", "marko123", "265-0000000000003-95");
        // Petar ima i devizni (EUR) racun: QR placanje je moguce samo sa dinarskog
        seedExtraAccount("petar", "265-0000000000011-71", "Petar Petrovic", "EUR", "500.00");
    }

    private void seedCardsAndMerchants() {
        card("4242424242424242", "Petar Petrovic", YearMonth.of(2029, 12), "123",
                account("265-0000000000001-04", "Petar Petrovic", "100000.00"));
        card("5555555555554444", "Ana Anic", YearMonth.of(2028, 6), "456",
                account("265-0000000000002-98", "Ana Anic", "500.00"));
        card("4000056655665556", "Marko Markovic", YearMonth.of(2030, 3), "789",
                account("265-0000000000003-95", "Marko Markovic", "20000.00"));

        merchants.save(new AcquirerMerchant("ACQ-1001", "Parking Servis d.o.o.",
                account("265-0000000001001-11", "Parking Servis d.o.o.", "0.00"), pspId));
        merchants.save(new AcquirerMerchant("ACQ-1002", "Demo Shop d.o.o.",
                account("265-0000000001002-08", "Demo Shop d.o.o.", "0.00"), pspId));
        log.info("Upisani test racuni, kartice i prodavci");
    }

    private void seedMobileUser(String username, String password, String accountNumber) {
        if (mobileUsers.findByUsername(username).isPresent()) {
            return;
        }
        Account account = accounts.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new IllegalStateException("Test racun za mobilno bankarstvo ne postoji"));
        MobileUser user = mobileUsers.save(new MobileUser(username, passwordEncoder.encode(password)));
        account.assignToMobileUser(user.getId());
    }

    private void seedExtraAccount(String username, String number, String owner, String currency, String balance) {
        if (accounts.findByAccountNumber(number).isPresent()) {
            return;
        }
        mobileUsers.findByUsername(username).ifPresent(user -> {
            Account account = accounts.save(new Account(number, owner, currency, new BigDecimal(balance)));
            account.assignToMobileUser(user.getId());
        });
    }

    private Account account(String number, String owner, String balance) {
        return accounts.save(new Account(number, owner, "RSD", new BigDecimal(balance)));
    }

    private void migrateLegacyAccountNumbers() {
        Map.of(
                "265-0000000000001-11", "265-0000000000001-04",
                "265-0000000000002-22", "265-0000000000002-98",
                "265-0000000000003-33", "265-0000000000003-95",
                "265-0000000000011-81", "265-0000000000011-71",
                "265-0000000001001-44", "265-0000000001001-11",
                "265-0000000001002-55", "265-0000000001002-08"
        ).forEach((oldNumber, newNumber) ->
                accounts.findByAccountNumber(oldNumber)
                        .ifPresent(account -> account.setAccountNumber(newNumber)));
    }

    private void card(String pan, String holder, YearMonth expiry, String cvv, Account account) {
        cards.save(new Card(secrets.panHmac(pan), pan.substring(pan.length() - 4), CardBrand.detect(pan).orElseThrow(),
                holder, expiry, secrets.cvvHmac(pan, cvv), account));
    }
}
