package rs.sep.bank.card;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface CardRepository extends JpaRepository<Card, Long> {

    Optional<Card> findByPanHmac(String panHmac);

    /**
     * Zakljucava karticu dok se proveravaju podaci, pa istovremeni pokusaji sa vise formi ne mogu da
     * zaobidju brojac pogresnih pokusaja.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Card c join fetch c.account where c.panHmac = :panHmac")
    Optional<Card> findByPanHmacForUpdate(String panHmac);
}
