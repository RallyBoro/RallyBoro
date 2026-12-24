package org.rallyboro;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Synthetic members in the disposable integration and browser test databases. */
final class TestAccounts {
  private final JdbcTemplate db;
  private final UUID organization;

  TestAccounts(JdbcTemplate db, UUID organization) {
    this.db = db;
    this.organization = organization;
    db.update("INSERT INTO organization(id,name) VALUES (?, 'RallyBoro Pilot')", organization);
  }

  void add(UUID id, String username, String name, String password, boolean organizer) {
    db.update("INSERT INTO app_user(id, display_name) VALUES (?, ?)", id, name);
    db.update("INSERT INTO participant(id, managing_user_id) VALUES (?, ?)", id, id);
    db.update(
        "INSERT INTO membership(user_id, organization_id, can_manage, can_organize) VALUES (?, ?,"
            + " ?, ?)",
        id,
        organization,
        organizer,
        organizer);
    db.update(
        "INSERT INTO local_credential(user_id, username, password_hash) VALUES (?, ?, ?)",
        id,
        username,
        new BCryptPasswordEncoder(4).encode(password));
  }
}
