package rs.sep.bank.account;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class MobileUserDetailsService implements UserDetailsService {

    private final MobileUserRepository users;

    public MobileUserDetailsService(MobileUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return users.findByUsername(username)
                .map(user -> new MobilePrincipal(user.getUsername(), user.getPasswordHash(),
                        user.getAccount().getId()))
                .orElseThrow(() -> new UsernameNotFoundException("Korisnik nije pronadjen"));
    }
}
