package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

class IspAccessTokenValidatorTest {

  private final IspAccessTokenValidator validator = new IspAccessTokenValidator("isp-client");

  private static Jwt.Builder idirAccessToken() {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .claim("azp", "isp-client")
        .claim("typ", "Bearer")
        .claim("identity_provider", "azureidir")
        .claim("idir_username", "JSMITH")
        .issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(300));
  }

  private static Jwt.Builder businessBceidAccessToken() {
    return idirAccessToken()
        .claims(claims -> claims.remove("idir_username"))
        .claim("identity_provider", "bceidbusiness")
        .claim("bceid_username", "ACME_CLERK");
  }

  private boolean accepts(Jwt.Builder token) {
    return !validator.validate(token.build()).hasErrors();
  }

  @Test
  void acceptsIdirAndAzureIdirAccessTokensForTheIspClient() {
    assertThat(accepts(idirAccessToken())).isTrue();
    assertThat(accepts(idirAccessToken().claim("identity_provider", "idir"))).isTrue();
  }

  @Test
  void acceptsABusinessBceidAccessTokenForTheIspClient() {
    assertThat(accepts(businessBceidAccessToken())).isTrue();
  }

  @Test
  void rejectsAnotherClientsToken() {
    assertThat(accepts(idirAccessToken().claim("azp", "lexis"))).isFalse();
    assertThat(accepts(businessBceidAccessToken().claim("azp", "lexis"))).isFalse();
  }

  @Test
  void rejectsIdAndRefreshTokens() {
    assertThat(accepts(idirAccessToken().claim("typ", "ID"))).isFalse();
    assertThat(accepts(businessBceidAccessToken().claim("typ", "Refresh"))).isFalse();
  }

  @Test
  void rejectsATokenWithoutAnExpiry() {
    assertThat(accepts(businessBceidAccessToken().claims(claims -> claims.remove("exp"))))
        .isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"BCEIDBUSINESS", "bceidboth", "bceidbasic", "IDIR", " idir", "github"})
  void rejectsAnyOtherIdentityProviderSpelling(String identityProvider) {
    assertThat(accepts(businessBceidAccessToken().claim("identity_provider", identityProvider)))
        .isFalse();
  }

  @Test
  void rejectsATokenWithoutAnIdentityProvider() {
    assertThat(accepts(idirAccessToken().claims(claims -> claims.remove("identity_provider"))))
        .isFalse();
  }

  @Test
  void rejectsAnIdirTokenWithoutAnIdirUsername() {
    assertThat(accepts(idirAccessToken().claims(claims -> claims.remove("idir_username"))))
        .isFalse();
    assertThat(accepts(idirAccessToken().claim("idir_username", " "))).isFalse();
    // Another provider's username is not this user's audit identity.
    assertThat(
            accepts(
                idirAccessToken()
                    .claims(claims -> claims.remove("idir_username"))
                    .claim("bceid_username", "JSMITH")))
        .isFalse();
  }

  @Test
  void rejectsABusinessBceidTokenWithoutABceidUsername() {
    assertThat(accepts(businessBceidAccessToken().claims(claims -> claims.remove("bceid_username"))))
        .isFalse();
    assertThat(accepts(businessBceidAccessToken().claim("bceid_username", " "))).isFalse();
    assertThat(accepts(businessBceidAccessToken().claim("bceid_username", 42))).isFalse();
    assertThat(
            accepts(
                businessBceidAccessToken()
                    .claims(claims -> claims.remove("bceid_username"))
                    .claim("idir_username", "ACME_CLERK")))
        .isFalse();
  }
}
