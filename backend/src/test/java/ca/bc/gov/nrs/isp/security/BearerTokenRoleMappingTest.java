package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Sends real bearer tokens through the resource-server filter chain. Only signature checking is
 * replaced, so this proves the chain uses the FAM role converter rather than Spring's default
 * scope-based one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BearerTokenRoleMappingTest {

  @Autowired private MockMvc mvc;

  @MockitoBean private JwtDecoder jwtDecoder;

  /** A synthetic SSO user GUID, which the session must never return. */
  private static final String USER_GUID = "0123456789ABCDEF0123456789ABCDEF";

  private void tokenWithClientRoles(String identityProvider, String... roles) {
    boolean businessBceid = "bceidbusiness".equals(identityProvider);
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject(USER_GUID.toLowerCase() + "@" + identityProvider)
            .claim(businessBceid ? "bceid_username" : "idir_username", "JSMITH")
            .claim(businessBceid ? "bceid_user_guid" : "idir_user_guid", USER_GUID)
            .claim("display_name", "Smith, Jo")
            .claim("identity_provider", identityProvider)
            .claim("scope", "openid profile email")
            .claim("client_roles", List.of(roles))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .build();
    given(jwtDecoder.decode(anyString())).willReturn(jwt);
  }

  private static String bearer() {
    return "Bearer token";
  }

  @Test
  void fam_client_roles_become_isp_authorities() throws Exception {
    tokenWithClientRoles("idir", "ISP_APPROVER");

    mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("JSMITH"))
        .andExpect(jsonPath("$.identityProvider").value("idir"))
        .andExpect(jsonPath("$.roles", contains(IspRoles.ISP_APPROVER)))
        .andExpect(jsonPath("$.clientNumbers", empty()));
    // Security lets the approver through; without Oracle the mills endpoint itself answers 503.
    mvc.perform(get("/api/mills").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403));
  }

  @Test
  void scopes_and_unknown_roles_grant_nothing() throws Exception {
    tokenWithClientRoles("idir", "ISP_ADMIN_EXTRA");

    mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", empty()));
    mvc.perform(get("/api/mills").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isForbidden());
  }

  @Test
  void a_staff_role_on_a_business_bceid_account_grants_nothing() throws Exception {
    tokenWithClientRoles("bceidbusiness", "ISP_ADMIN");

    mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", empty()));
    mvc.perform(get("/api/mills").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isForbidden());
  }

  @Test
  void a_submitter_grant_on_an_idir_account_grants_nothing() throws Exception {
    tokenWithClientRoles("azureidir", "ISP_SUBMITTER_FOREST_CLIENT-00012345");

    mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", empty()));
    mvc.perform(get("/api/mills").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isForbidden());
  }

  @Test
  void a_business_bceid_submitter_sees_its_clients_and_no_staff_resource() throws Exception {
    tokenWithClientRoles(
        "bceidbusiness",
        "ISP_SUBMITTER_FOREST_CLIENT-00067890",
        "ISP_SUBMITTER_FOREST_CLIENT-00012345",
        "ISP_SUBMITTER_FOREST_CLIENT-12345");

    mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("JSMITH"))
        .andExpect(jsonPath("$.identityProvider").value("bceidbusiness"))
        .andExpect(jsonPath("$.roles", empty()))
        .andExpect(jsonPath("$.clientNumbers", contains("00012345", "00067890")));
    mvc.perform(get("/api/mills").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/R10").header(HttpHeaders.AUTHORIZATION, bearer()))
        .andExpect(status().isForbidden());
  }

  @Test
  void the_session_returns_only_its_documented_fields() throws Exception {
    for (String identityProvider : List.of("azureidir", "bceidbusiness")) {
      tokenWithClientRoles(identityProvider, "ISP_ADMIN", "ISP_SUBMITTER_FOREST_CLIENT-00012345");

      mvc.perform(get("/api/session/me").header(HttpHeaders.AUTHORIZATION, bearer()))
          .andExpect(status().isOk())
          .andExpect(
              jsonPath(
                  "$.keys()",
                  containsInAnyOrder(
                      "username",
                      "displayName",
                      "email",
                      "identityProvider",
                      "roles",
                      "clientNumbers")))
          .andExpect(content().string(not(containsStringIgnoringCase(USER_GUID))));
    }
  }
}
