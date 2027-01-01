package org.rallyboro;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.billing.BillingPolicy.Product;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.BillingService;
import org.rallyboro.billing.BillingService.GrantInput;
import org.rallyboro.security.Access.Actor;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Isolated browser-test host; deliberately absent from the packaged production JAR. */
public class PilotUiServer {
  public static void main(String[] args) throws Exception {
    PostgreSQLContainer database = new PostgreSQLContainer("postgres:18.7-bookworm");
    database.start();
    Runtime.getRuntime().addShutdownHook(new Thread(database::stop));
    Path directory = Path.of("target");
    Files.createDirectories(directory);
    var users = new LinkedHashMap<String, String>();
    var credentials = new StringBuilder();
    for (String username : new String[] {"organizer", "volunteer", "helper"}) {
      byte[] bytes = new byte[24];
      new SecureRandom().nextBytes(bytes);
      String password = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
      credentials.append(username).append('=').append(password).append('\n');
      users.put(username, password);
    }
    Path secret = directory.resolve("ui-credentials");
    Files.writeString(secret, credentials);
    Files.setPosixFilePermissions(secret, PosixFilePermissions.fromString("rw-------"));
    System.setProperty("spring.datasource.url", database.getJdbcUrl());
    System.setProperty("spring.datasource.username", database.getUsername());
    System.setProperty("spring.datasource.password", database.getPassword());
    System.setProperty(
        "rallyboro.public-discovery", System.getenv().getOrDefault("RALLYBORO_TEST_PUBLIC_DISCOVERY", "true"));
    System.setProperty("rallyboro.managed-guests-enabled", "true");
    System.setProperty("rallyboro.templates-enabled", System.getenv().getOrDefault("RALLYBORO_TEST_TEMPLATES", "true"));
    System.setProperty("rallyboro.approvals-enabled", "true");
    System.setProperty("rallyboro.waitlists-enabled", "true");
    System.setProperty("rallyboro.api-key-lifetimes", "7,30,90,never");
    System.setProperty("rallyboro.api-key-default-lifetime", "never");
    // All Playwright contexts share loopback. One viewport alone makes over 600
    // GraphQL requests, and a fast runner can finish it within one minute.
    System.setProperty("rallyboro.graphql-requests-per-minute", "2400");
    // The three viewport projects also sign in independently from the same address.
    System.setProperty("rallyboro.login-requests-per-minute", "240");
    System.setProperty("rallyboro.account-attempts-per-minute", "100");
    System.setProperty("server.port", "18080");
    System.setProperty("server.address", "127.0.0.1");
    String smtp = System.getenv("RALLYBORO_TEST_SMTP");
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    if (smtp == null) {
      System.setProperty("rallyboro.contact.key", Base64.getEncoder().encodeToString(key));
    } else {
      System.setProperty("spring.mail.host", "127.0.0.1");
      System.setProperty("spring.mail.port", smtp);
      System.setProperty("spring.mail.properties.mail.smtp.starttls.required", "false");
      System.setProperty("spring.mail.properties.mail.smtp.starttls.enable", "false");
      System.setProperty("rallyboro.email.key", Base64.getEncoder().encodeToString(key));
      System.setProperty("rallyboro.email.from", "noreply@example.test");
      System.setProperty("rallyboro.email.origin", "http://127.0.0.1:18080");
    }
    var administrators = new LinkedHashMap<String, UUID>();
    for (String viewport : new String[] {"desktop", "tablet", "mobile"}) {
      administrators.put(viewport, UUID.randomUUID());
    }
    System.setProperty(
        "rallyboro.system-administrators",
        administrators.values().stream().map(UUID::toString).collect(Collectors.joining(",")));
    System.setProperty("rallyboro.staffing-mail-delay-ms", "500");
    String mode = System.getenv().getOrDefault("RALLYBORO_TEST_BILLING_MODE", smtp == null ? "ENABLED" : "DISABLED");
    boolean testBilling = "ENABLED".equals(mode);
    System.setProperty("rallyboro.billing-mode", mode);
    System.setProperty("rallyboro.stripe-status", testBilling ? "ACTIVE" : "DISABLED");
    System.setProperty("rallyboro.paypal-status", testBilling ? "ACTIVE" : "DISABLED");
    var application = new SpringApplication(RallyBoroApplication.class, TestPasswords.class);
    application.setAdditionalProfiles("synthetic-payments");
    application.addInitializers(context -> {
      if (testBilling) {
        context.getBeanFactory().registerSingleton("testPayPalProvider", new TestPaymentProvider(Provider.PAYPAL));
        context.getBeanFactory().registerSingleton("testPaymentProvider", new TestPaymentProvider(Provider.STRIPE));
      }
      ApplicationRunner seed =
          ignored ->
              administrators.forEach((viewport, systemAdmin) -> {
                UUID organization = UUID.randomUUID();
                var fixtures =
                    new TestAccounts(context.getBean(JdbcTemplate.class), organization, "RallyBoro Pilot " + viewport);
                users.forEach((name, password) ->
                    fixtures.add(
                        name.equals("helper") ? systemAdmin : UUID.randomUUID(),
                        name + "_" + viewport,
                        "Synthetic " + name,
                        password,
                        name.equals("organizer")));
                if (testBilling) {
                  var billing = context.getBean(BillingService.class);
                  var admin = new Actor(systemAdmin, null, false, true);
                  billing.grant(
                      admin, new GrantInput(organization, Product.PASS, 366, "Browser fixture", UUID.randomUUID()));
                  billing.grant(
                      admin,
                      new GrantInput(organization, Product.EVENT_CREDITS, 1, "Browser fixture", UUID.randomUUID()));
                }
              });
      context.getBeanFactory().registerSingleton("browserTestAccounts", seed);
    });
    application.run(args);
  }
}
