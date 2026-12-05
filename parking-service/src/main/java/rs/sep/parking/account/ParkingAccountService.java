package rs.sep.parking.account;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

@Service
public class ParkingAccountService {

    private final ParkingAccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public ParkingAccountService(ParkingAccountRepository accounts, PasswordEncoder passwordEncoder, Clock clock) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public void register(String email, String password) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (accounts.existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("Nalog sa ovom email adresom već postoji.");
        }
        accounts.save(new ParkingAccount(normalizedEmail, passwordEncoder.encode(password), clock.instant()));
    }

}
