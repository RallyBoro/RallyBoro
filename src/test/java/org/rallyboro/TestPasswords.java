package org.rallyboro;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Keep real hashing and verification, with a low work factor only for synthetic credentials. */
@TestConfiguration
class TestPasswords {
  static final PasswordEncoder ENCODER = new BCryptPasswordEncoder(4);

  @Bean
  @Primary
  PasswordEncoder testPasswordEncoder() {
    return ENCODER;
  }
}
