package rs.sep.parking.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ParkingAccountRepository extends JpaRepository<ParkingAccount, UUID> {

    Optional<ParkingAccount> findByEmail(String email);

    boolean existsByEmail(String email);
}
