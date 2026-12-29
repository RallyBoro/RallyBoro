package org.rallyboro.security;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.rallyboro.security.Access.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class SystemAdministrators {
  private final Set<UUID> users;

  public SystemAdministrators(@Value("${rallyboro.system-administrators:}") String setting) {
    var ids = new HashSet<UUID>();
    if (!setting.isBlank()) {
      for (String item : setting.split(",", -1)) {
        String value = item.strip();
        try {
          UUID id = UUID.fromString(value);
          if (!id.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException();
          }
          ids.add(id);
        } catch (IllegalArgumentException invalid) {
          throw new IllegalArgumentException(
              "RALLYBORO_SYSTEM_ADMINISTRATORS must contain comma-separated account UUIDs.");
        }
      }
    }
    users = Set.copyOf(ids);
  }

  // Browser accounts only. Guests have an organization scope and API keys are agents.
  public boolean allows(Actor actor) {
    return !actor.agent() && actor.organizationId() == null && users.contains(actor.id());
  }

  public void require(Actor actor) {
    if (!allows(actor)) {
      Access.denied();
    }
  }
}
