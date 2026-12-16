package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.configuration.IspAuthProperties;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

class IspJwtConfigurationTest {

  private final IspJwtConfiguration configuration = new IspJwtConfiguration();

  @Test
  void requiresTheIssuer() {
    assertThatThrownBy(() -> configuration.jwtDecoder(new IspAuthProperties("", null, "isp")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("isp.auth.oidc.issuer-uri");
    assertThatThrownBy(() -> configuration.jwtDecoder(new IspAuthProperties("/relative", null, "isp")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("absolute");
  }

  @Test
  void requiresTheClientId() {
    assertThatThrownBy(
            () ->
                configuration.jwtDecoder(
                    new IspAuthProperties("https://sso.example.test/realms/standard", null, " ")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("isp.auth.oidc.client-id");
  }

  @Test
  void buildsADecoderFromTheIssuer() {
    assertThat(
            configuration.jwtDecoder(
                new IspAuthProperties("https://sso.example.test/realms/standard/", null, "isp")))
        .isNotNull();
  }

  @Test
  void normalizesTrailingSlashes() {
    assertThat(IspJwtConfiguration.normalizeIssuerUri(" https://sso.example.test/realms/standard// "))
        .isEqualTo("https://sso.example.test/realms/standard");
  }

  /** The decoder's whole validator chain: Spring's issuer and expiry checks plus ISP's own. */
  private final OAuth2TokenValidator<Jwt> accessTokenValidator =
      IspJwtConfiguration.accessTokenValidator("https://sso.example.test/realms/standard", "isp");

  private static Jwt.Builder businessBceidAccessToken() {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .issuer("https://sso.example.test/realms/standard")
        .claim("azp", "isp")
        .claim("typ", "Bearer")
        .claim("identity_provider", "bceidbusiness")
        .claim("bceid_username", "ACME_CLERK")
        .claim("client_roles", List.of("ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .issuedAt(Instant.now().minusSeconds(60))
        .expiresAt(Instant.now().plusSeconds(300));
  }

  @Test
  void decoderAcceptsAValidBusinessBceidAccessToken() {
    assertThat(accessTokenValidator.validate(businessBceidAccessToken().build()).hasErrors())
        .isFalse();
  }

  @Test
  void decoderRejectsAnotherIssuer() {
    Jwt token = businessBceidAccessToken().issuer("https://sso.example.test/realms/other").build();

    assertThat(accessTokenValidator.validate(token).hasErrors()).isTrue();
  }

  @Test
  void decoderRejectsAnExpiredToken() {
    // Past Spring's default 60-second clock skew.
    Jwt token =
        businessBceidAccessToken()
            .issuedAt(Instant.now().minusSeconds(900))
            .expiresAt(Instant.now().minusSeconds(120))
            .build();

    assertThat(accessTokenValidator.validate(token).hasErrors()).isTrue();
  }

  @Test
  void decoderAppliesIspsOwnChecks() {
    Jwt anotherClient = businessBceidAccessToken().claim("azp", "lexis").build();
    Jwt withoutAuditUsername =
        businessBceidAccessToken().claims(claims -> claims.remove("bceid_username")).build();

    assertThat(accessTokenValidator.validate(anotherClient).hasErrors()).isTrue();
    assertThat(accessTokenValidator.validate(withoutAuditUsername).hasErrors()).isTrue();
  }
}
