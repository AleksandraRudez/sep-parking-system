package rs.sep.bank.account;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "bank_account")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String accountNumber;

    @Column(nullable = false)
    private String ownerName;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false)
    private BigDecimal availableBalance;

    @Column(nullable = false)
    private BigDecimal reservedBalance = BigDecimal.ZERO;

    /** Korisnik mobilnog bankarstva koji je vlasnik racuna (null za racune prodavaca). */
    private Long mobileUserId;

    protected Account() {
    }

    public Account(String accountNumber, String ownerName, String currency, BigDecimal availableBalance) {
        this.accountNumber = accountNumber;
        this.ownerName = ownerName;
        this.currency = currency;
        this.availableBalance = availableBalance;
    }

    public void assignToMobileUser(Long mobileUserId) {
        this.mobileUserId = mobileUserId;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
    }

    public Long getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public String getOwnerName() { return ownerName; }
    public String getCurrency() { return currency; }
    public BigDecimal getAvailableBalance() { return availableBalance; }
    public BigDecimal getReservedBalance() { return reservedBalance; }
    public Long getMobileUserId() { return mobileUserId; }
}
