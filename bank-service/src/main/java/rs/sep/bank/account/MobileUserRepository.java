package rs.sep.bank.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MobileUserRepository extends JpaRepository<MobileUser, Long> {

    Optional<MobileUser> findByUsername(String username);
}
