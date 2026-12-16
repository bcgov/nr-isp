package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Provider-bound role mapping, including every case of the ISP_SUBMITTER grant contract. */
class FamRoleAuthoritiesConverterTest {

  private final FamRoleAuthoritiesConverter converter = new FamRoleAuthoritiesConverter("isp-client");

  private static Jwt.Builder token(String identityProvider) {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .subject("user")
        .claim("identity_provider", identityProvider);
  }

  private List<String> authorities(Jwt jwt) {
    return converter.convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
  }

  private List<String> authorities(String identityProvider, List<?> clientRoles) {
    return authorities(token(identityProvider).claim("client_roles", clientRoles).build());
  }

  private List<String> businessBceidAuthorities(Object... clientRoles) {
    return authorities("bceidbusiness", Arrays.asList(clientRoles));
  }

  // IDIR staff

  @ParameterizedTest
  @ValueSource(strings = {"idir", "azureidir"})
  void grantsStaffRolesToIdirSignIns(String identityProvider) {
    assertThat(authorities(identityProvider, List.of("ISP_ADMIN", "ISP_APPROVER")))
        .containsExactly("ISP_ADMIN", "ISP_APPROVER");
  }

  @Test
  void normalizesStaffRoleCaseAndPaddingAndDropsDuplicates() {
    assertThat(authorities("idir", List.of(" isp_approver ", "ISP_APPROVER")))
        .containsExactly("ISP_APPROVER");
  }

  @Test
  void ignoresUnknownAndMetadataRolesForStaff() {
    assertThat(
            authorities(
                "idir",
                Arrays.asList(
                    "FAM:ADMIN", "ISP_ADMIN_EXTRA", "LEXIS_ADMIN", "FAM:EXPIRES:2027-03-31:ISP_ADMIN", 42)))
        .isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"idir", "azureidir"})
  void grantsNothingForASubmitterGrantOnAnIdirAccount(String identityProvider) {
    assertThat(authorities(identityProvider, List.of("ISP_SUBMITTER_FOREST_CLIENT-00012345")))
        .isEmpty();
  }

  @Test
  void grantsAnIdirAccountOnlyItsStaffRoleWhenItAlsoHasASubmitterGrant() {
    assertThat(authorities("idir", List.of("ISP_ADMIN", "ISP_SUBMITTER_FOREST_CLIENT-00012345")))
        .containsExactly("ISP_ADMIN");
  }

  // Business BCeID submitters

  @Test
  void grantsTheSubmitterAndItsClientForOneGrant() {
    assertThat(businessBceidAuthorities("ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @Test
  void grantsEveryClientOfMultipleGrantsInClientOrder() {
    assertThat(
            businessBceidAuthorities(
                "ISP_SUBMITTER_FOREST_CLIENT-00067890", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345", "FOREST_CLIENT-00067890");
  }

  @Test
  void normalizesGrantCaseAndPadding() {
    assertThat(businessBceidAuthorities(" isp_submitter_forest_client-00012345 "))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @Test
  void grantsARepeatedClientOnce() {
    assertThat(
            businessBceidAuthorities(
                "ISP_SUBMITTER_FOREST_CLIENT-00012345", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @Test
  void ignoresFamExpirySidecars() {
    assertThat(
            businessBceidAuthorities(
                "ISP_SUBMITTER_FOREST_CLIENT-00012345",
                "FAM:EXPIRES:2027-03-31:ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
    assertThat(businessBceidAuthorities("FAM:EXPIRES:2027-03-31:ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .isEmpty();
  }

  @Test
  void keepsLeadingZerosInClientNumbers() {
    assertThat(businessBceidAuthorities("ISP_SUBMITTER_FOREST_CLIENT-00000001"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00000001");
  }

  @Test
  void ignoresMalformedGrantsBesideAValidOne() {
    assertThat(
            businessBceidAuthorities(
                "ISP_SUBMITTER_FOREST_CLIENT-12345", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        // Bare base role
        "ISP_SUBMITTER",
        // Not exactly eight ASCII digits
        "ISP_SUBMITTER_FOREST_CLIENT-12345",
        "ISP_SUBMITTER_FOREST_CLIENT-000123456",
        "ISP_SUBMITTER_FOREST_CLIENT-0001234A",
        "ISP_SUBMITTER_FOREST_CLIENT-",
        "ISP_SUBMITTER_FOREST_CLIENT-０００１２３４５",
        // A location suffix after the client
        "ISP_SUBMITTER_FOREST_CLIENT-00012345-01",
        // Underscore instead of the scope's hyphen
        "ISP_SUBMITTER_FOREST_CLIENT_00012345",
        // Wrong scope type, or two scopes
        "ISP_SUBMITTER_DISTRICT-DCC",
        "ISP_SUBMITTER_DISTRICT-DCC_FOREST_CLIENT-00012345",
        // Another application's or a lookalike base role
        "CSP_SUBMITTER_FOREST_CLIENT-00012345",
        "XISP_SUBMITTER_FOREST_CLIENT-00012345",
        "ISP_SUBMITTERS_FOREST_CLIENT-00012345",
        // FAM's scope marker and label sidecar
        "HAS_FOREST_CLIENT",
        "FAM:LABEL:ISP_SUBMITTER:Submitter",
        // Staff roles are IDIR-bound
        "ISP_ADMIN",
        "ISP_APPROVER"
      })
  void grantsABusinessBceidAccountNothingForAnythingButAWellFormedGrant(String clientRole) {
    assertThat(businessBceidAuthorities(clientRole)).isEmpty();
  }

  @Test
  void grantsABusinessBceidAccountOnlyItsSubmitterScopeWhenItAlsoHasAStaffRole() {
    assertThat(businessBceidAuthorities("ISP_ADMIN", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @Test
  void ignoresNonStringAndBlankRolesWithoutFailing() {
    assertThat(businessBceidAuthorities(42, null, "")).isEmpty();
    assertThat(businessBceidAuthorities(42, null, "", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
        .containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  // Other providers and claim shapes

  @ParameterizedTest
  @ValueSource(strings = {"bceidbasic", "bceidboth", "BCEIDBUSINESS", "IDIR", "github"})
  void grantsNothingToAnyOtherIdentityProvider(String identityProvider) {
    assertThat(
            authorities(
                identityProvider, List.of("ISP_ADMIN", "ISP_SUBMITTER_FOREST_CLIENT-00012345")))
        .isEmpty();
  }

  @Test
  void grantsNothingWithoutAnIdentityProvider() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .claim("client_roles", List.of("ISP_ADMIN", "ISP_SUBMITTER_FOREST_CLIENT-00012345"))
            .build();

    assertThat(authorities(jwt)).isEmpty();
  }

  @Test
  void fallsBackToResourceAccessForTheIspClient() {
    Jwt idir =
        token("idir")
            .claim(
                "resource_access",
                Map.of(
                    "isp-client", Map.of("roles", List.of("ISP_ADMIN")),
                    "other-client", Map.of("roles", List.of("ISP_APPROVER"))))
            .build();
    Jwt businessBceid =
        token("bceidbusiness")
            .claim(
                "resource_access",
                Map.of(
                    "isp-client", Map.of("roles", List.of("ISP_SUBMITTER_FOREST_CLIENT-00012345")),
                    "other-client", Map.of("roles", List.of("ISP_SUBMITTER_FOREST_CLIENT-00067890"))))
            .build();

    assertThat(authorities(idir)).containsExactly("ISP_ADMIN");
    assertThat(authorities(businessBceid)).containsExactly("ISP_SUBMITTER", "FOREST_CLIENT-00012345");
  }

  @Test
  void grantsNothingWithoutRoles() {
    assertThat(authorities(token("idir").build())).isEmpty();
    assertThat(authorities(token("bceidbusiness").build())).isEmpty();
  }
}
