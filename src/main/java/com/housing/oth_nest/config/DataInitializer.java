package com.housing.oth_nest.config;

import com.housing.oth_nest.model.User;
import com.housing.oth_nest.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

//the login compares BCrypt hashes, but data.sql (and older databases) store plain text passwords:
//those are hashed once at startup, so the seed users can log in with the passwords written in data.sql
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    //$2a$/$2b$/$2y$, two digit cost, 53 characters salt + hash
    private static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<User> plainText = userRepository.findAll().stream()
                .filter(user -> user.getPassword() != null && !isBcryptHash(user.getPassword()))
                .toList();

        for (User user : plainText) {
            user.setPassword(passwordEncoder.encode(user.getPassword()));
        }
        userRepository.saveAll(plainText);

        if (!plainText.isEmpty()) {
            log.info("Hashed the plain text passwords of {} user(s)", plainText.size());
        }
    }

    static boolean isBcryptHash(String password) {
        return BCRYPT.matcher(password).matches();
    }
}
