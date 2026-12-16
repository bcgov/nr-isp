package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ClientScopeTest {

  private static List<GrantedAuthority> authorities(String... names) {
    return Arrays.stream(names)
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList();
  }

  @Test
  void staffSeeEveryClient() {
    ClientScope scope = ClientScope.from(authorities(IspRoles.ISP_APPROVER));

    assertThat(scope.isUnrestricted()).isTrue();
    assertThat(scope.permits("00012345")).isTrue();
    assertThatThrownBy(scope::clientNumbers).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aSubmitterSeesOnlyItsClients() {
    ClientScope scope =
        ClientScope.from(
            authorities(
                IspRoles.ISP_SUBMITTER, "FOREST_CLIENT-00067890", "FOREST_CLIENT-00012345"));

    assertThat(scope.isUnrestricted()).isFalse();
    assertThat(scope.clientNumbers()).containsExactly("00012345", "00067890");
    assertThat(scope.permits("00012345")).isTrue();
    assertThat(scope.permits("00099999")).isFalse();
    // Client numbers are compared as the eight-digit string, never as numbers.
    assertThat(scope.permits("12345")).isFalse();
    assertThat(scope.permits(null)).isFalse();
  }

  @Test
  void refusesAUserWithoutAnyRole() {
    assertThatThrownBy(() -> ClientScope.from(authorities()))
        .isInstanceOf(AuthorizationDeniedException.class);
  }

  @Test
  void refusesASubmitterWithoutClientsAndClientsWithoutTheSubmitterRole() {
    assertThatThrownBy(() -> ClientScope.from(authorities(IspRoles.ISP_SUBMITTER)))
        .isInstanceOf(AuthorizationDeniedException.class);
    assertThatThrownBy(() -> ClientScope.from(authorities("FOREST_CLIENT-00012345")))
        .isInstanceOf(AuthorizationDeniedException.class);
  }

  @Test
  void refusesAUserHoldingStaffAndSubmitterAuthoritiesAtOnce() {
    assertThatThrownBy(
            () ->
                ClientScope.from(
                    authorities(
                        IspRoles.ISP_ADMIN, IspRoles.ISP_SUBMITTER, "FOREST_CLIENT-00012345")))
        .isInstanceOf(AuthorizationDeniedException.class);
    assertThatThrownBy(
            () -> ClientScope.from(authorities(IspRoles.ISP_ADMIN, "FOREST_CLIENT-00012345")))
        .isInstanceOf(AuthorizationDeniedException.class);
  }
}
