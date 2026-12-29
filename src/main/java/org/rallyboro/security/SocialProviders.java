package org.rallyboro.security;

import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.rallyboro.persistence.ExternalIdentityId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.util.ConcurrentLruCache;

@Configuration(proxyBeanMethods = false)
public class SocialProviders {
  private static final Pattern FACEBOOK_SUBJECT = Pattern.compile("[0-9]{1,255}");

  private static final String GOOGLE = "https://accounts.google.com";
  private static final String FACEBOOK = "https://www.facebook.com/";
  private static final String MICROSOFT = "https://login.microsoftonline.com/";
  private static final Pattern TENANT = Pattern.compile("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}");
  private static final List<String> SUPPORTED = List.of("google", "microsoft", "facebook");
  private static final Map<String, String> LABELS =
      Map.of("google", "Google", "microsoft", "Microsoft", "facebook", "Facebook");

  public record Provider(String id, String name) {}

  private final ClientRegistrationRepository clients;

  public SocialProviders(ObjectProvider<ClientRegistrationRepository> registrations) {
    clients = registrations.getIfAvailable();
  }

  List<Provider> enabled() {
    return SUPPORTED.stream()
        .filter(id -> clients != null && clients.findByRegistrationId(id) != null)
        .map(id -> new Provider(id, LABELS.get(id)))
        .toList();
  }

  static String label(ExternalIdentityId id) {
    if (id.getIssuer().equals(GOOGLE)) {
      return "Google";
    }
    if (id.getIssuer().startsWith(MICROSOFT)) {
      return "Microsoft";
    }
    if (id.getIssuer().startsWith(FACEBOOK)) {
      return "Facebook";
    }
    return "Other";
  }

  ExternalIdentityId identity(OAuth2AuthenticationToken token) {
    String provider = token.getAuthorizedClientRegistrationId();
    if ("facebook".equals(provider)) {
      String subject = token.getPrincipal().getAttribute("id");
      if (subject != null && FACEBOOK_SUBJECT.matcher(subject).matches()) {
        return new ExternalIdentityId(FACEBOOK + clients.findByRegistrationId(provider).getClientId(), subject);
      }
    } else if (token.getPrincipal() instanceof OidcUser user) {
      var jwt = user.getIdToken();
      String issuer = jwt.getIssuer().toString();
      if (("google".equals(provider) && GOOGLE.equals(issuer))
          || ("microsoft".equals(provider) && issuer.equals(microsoftIssuer(jwt.getClaimAsString("tid"))))) {
        return new ExternalIdentityId(issuer, jwt.getSubject());
      }
    }
    throw new BadJwtException("Unexpected provider identity");
  }

  static String microsoftIssuer(String tenant) {
    if (tenant == null || !TENANT.matcher(tenant).matches()) {
      throw new BadJwtException("Invalid Microsoft tenant");
    }
    return MICROSOFT + tenant + "/v2.0";
  }

  @Bean
  static JwtDecoderFactory<ClientRegistration> socialIdTokens() {
    var defaults = new OidcIdTokenDecoderFactory();
    return client -> {
      if (!"microsoft".equals(client.getRegistrationId())) {
        return defaults.createDecoder(client);
      }
      // The common endpoint issues tenant-specific tokens. Only use the unverified
      // tenant to select a fixed-host decoder, then validate signature, issuer and audience.
      var tenants =
          new ConcurrentLruCache<String, JwtDecoder>(
              64,
              tenant -> {
                var scoped =
                    ClientRegistration.withClientRegistration(client)
                        .issuerUri(microsoftIssuer(tenant))
                        .jwkSetUri(MICROSOFT + tenant + "/discovery/v2.0/keys")
                        .build();
                return new OidcIdTokenDecoderFactory().createDecoder(scoped);
              });
      return encoded -> {
        try {
          var claims = SignedJWT.parse(encoded).getJWTClaimsSet();
          String tenant = claims.getStringClaim("tid");
          if (!microsoftIssuer(tenant).equals(claims.getIssuer())) {
            throw new BadJwtException("Unexpected Microsoft issuer");
          }
          return tenants.get(tenant).decode(encoded);
        } catch (ParseException e) {
          throw new BadJwtException("Invalid Microsoft ID token", e);
        }
      };
    };
  }
}
