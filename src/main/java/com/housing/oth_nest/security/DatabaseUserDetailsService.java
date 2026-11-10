package com.housing.oth_nest.security;

import com.housing.oth_nest.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

//loads the account for a login from the users table, the email is the user name
@Service
public class DatabaseUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public DatabaseUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    //DaoAuthenticationProvider turns UsernameNotFoundException into the same "bad credentials" as a wrong password,
    //so a failed login doesn't reveal whether the email is registered
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        String normalized = email == null ? "" : email.trim();
        return userRepository.findByEmail(normalized)
                .map(AuthenticatedUser::from)
                .orElseThrow(() -> new UsernameNotFoundException("No user with email " + normalized));
    }
}
