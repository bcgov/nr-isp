package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;

class IspUserTest {

  private static Jwt.Builder token(String identityProvider) {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .claim("identity_provider", identityProvider);
  }

  private static IspUser user(Jwt.Builder token) {
    return IspUser.from(token.build(), List.of());
  }

  @Test
  void recordsIdirAndAzureIdirUsersUnderTheIdirDomain() {
    assertThat(user(token("idir").claim("idir_username", "jsmith")).requiredAuditUserId())
        .isEqualTo("IDIR\\JSMITH");
    assertThat(user(token("azureidir").claim("idir_username", "JSMITH")).requiredAuditUserId())
        .isEqualTo("IDIR\\JSMITH");
  }

  @Test
  void recordsBusinessBceidUsersUnderTheBceidDomain() {
    IspUser user =
        user(
            token("bceidbusiness")
                .claim("bceid_username", "Clerk1")
                // Not this provider's username claim, so never recorded.
                .claim("idir_username", "JSMITH"));

    assertThat(user.username()).isEqualTo("Clerk1");
    assertThat(user.requiredAuditUserId()).isEqualTo("BCEID\\CLERK1");
  }

  @Test
  void refusesToRecordAChangeWithoutTheProvidersUsername() {
    IspUser withoutUsername = user(token("bceidbusiness").claim("idir_username", "JSMITH"));
    IspUser withoutProvider =
        IspUser.from(
            Jwt.withTokenValue("token").header("alg", "RS256").claim("idir_username", "JSMITH").build(),
            List.of());

    assertThatThrownBy(withoutUsername::requiredAuditUserId)
        .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    assertThatThrownBy(withoutProvider::requiredAuditUserId)
        .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
  }

  /** Dropping the spaces would record two different claims as one user. */
  @Test
  void refusesToRecordAUsernameWithSurroundingSpaces() {
    for (String username : List.of(" JSMITH", "JSMITH\t", "JSMITH\u2003")) {
      IspUser user = user(token("idir").claim("idir_username", username));

      assertThat(user.username()).isEqualTo(username);
      assertThatThrownBy(user::requiredAuditUserId).isInstanceOf(AccessDeniedException.class);
    }
  }

  @Test
  void refusesToRecordAChangeWhoseUserIdWouldNotFit() {
    IspUser user = user(token("bceidbusiness").claim("bceid_username", "A".repeat(25)));

    assertThatThrownBy(user::requiredAuditUserId).isInstanceOf(AccessDeniedException.class);
  }
}
