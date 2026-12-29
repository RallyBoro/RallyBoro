package org.rallyboro.security;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class ContactController {
  private final Contacts contacts;
  private final Access access;

  public ContactController(Contacts contacts, Access access) {
    this.contacts = contacts;
    this.access = access;
  }

  @QueryMapping
  public Contacts.Profile contactProfile(Principal principal) {
    return contacts.profile(access.actor(principal));
  }

  @MutationMapping
  public boolean saveContact(
      Principal principal,
      @Argument int revision,
      @Argument String phone,
      @Argument String email,
      @Argument List<UUID> sharePhone,
      @Argument List<UUID> shareEmail,
      @Argument List<UUID> eventPhone,
      @Argument List<UUID> eventEmail) {
    return contacts.save(
        access.actor(principal), revision, phone, email, sharePhone, shareEmail, eventPhone, eventEmail);
  }

  @QueryMapping
  public Contacts.Contact memberContact(Principal principal, @Argument UUID organizationId, @Argument UUID userId) {
    return contacts.member(access.actor(principal), organizationId, userId);
  }

  @QueryMapping
  public Contacts.Contact assignmentContact(Principal principal, @Argument UUID registrationId) {
    return contacts.assignment(access.actor(principal), registrationId);
  }
}
