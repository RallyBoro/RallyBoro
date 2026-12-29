package org.rallyboro.security;

import java.util.Locale;
import org.rallyboro.persistence.PersistenceRepositories;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class LocalUserDetailsService implements UserDetailsService {
  private final PersistenceRepositories data;
  private final boolean localEnabled;

  public LocalUserDetailsService(
      PersistenceRepositories data, @Value("${rallyboro.local-accounts:true}") boolean localEnabled) {
    this.data = data;
    this.localEnabled = localEnabled;
  }

  @Override
  @Transactional(readOnly = true)
  public UserDetails loadUserByUsername(String username) {
    if (!localEnabled || username == null || username.length() > 40) {
      throw new UsernameNotFoundException("Invalid credentials");
    }
    var credential =
        data.credentials()
            .findByUsername(username.toLowerCase(Locale.ROOT))
            .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    return new AccountUser(
        credential.getId(),
        credential.getUser().getAuthVersion(),
        credential.getUsername(),
        credential.getPasswordHash());
  }
}
