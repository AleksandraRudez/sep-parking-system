package rs.sep.bank.account;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByAccountNumber(String accountNumber);

    /**
     * Rezervise sredstva jednim atomskim upitom: uspeva samo ako ima dovoljno raspolozivog novca.
     * Zbog toga ni istovremena placanja sa istog racuna ne mogu da odu u minus.
     *
     * @return 1 ako je rezervacija uspela, 0 ako nema dovoljno sredstava
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Account a
               set a.availableBalance = a.availableBalance - :amount,
                   a.reservedBalance = a.reservedBalance + :amount
             where a.id = :id and a.availableBalance >= :amount
            """)
    int reserve(Long id, BigDecimal amount);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Account a
               set a.availableBalance = a.availableBalance - :amount
             where a.id = :id and a.availableBalance >= :amount
            """)
    int debit(Long id, BigDecimal amount);

    @Modifying(flushAutomatically = true)
    @Query("update Account a set a.availableBalance = a.availableBalance + :amount where a.id = :id")
    int credit(Long id, BigDecimal amount);
}
