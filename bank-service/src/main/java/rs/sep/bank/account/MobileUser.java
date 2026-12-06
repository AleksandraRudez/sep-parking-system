package rs.sep.bank.account;

import jakarta.persistence.*;

@Entity
@Table(name = "bank_mobile_user")
public class MobileUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "account_id", nullable = false, unique = true)
    private Account account;

    protected MobileUser() {
    }

    public MobileUser(String username, String passwordHash, Account account) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.account = account;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public Account getAccount() { return account; }
}
