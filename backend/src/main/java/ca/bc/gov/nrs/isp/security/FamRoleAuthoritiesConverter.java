package ca.bc.gov.nrs.isp.security;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps the FAM client roles in a BC Gov SSO access token to ISP authorities, bound to the identity
 * provider the user signed in with:
 *
 * <ul>
 *   <li>IDIR and Azure IDIR: the {@link IspRoles#STAFF_ROLES} the token names exactly.
 *   <li>Business BCeID: {@link IspRoles#ISP_SUBMITTER} plus one forest-client authority per
 *       {@code ISP_SUBMITTER_FOREST_CLIENT-<client>} grant, or nothing without such a grant.
 *   <li>Any other provider: nothing.
 * </ul>
 *
 * A role assigned to the wrong kind of account therefore grants nothing: a staff role on a BCeID
 * account, or a submitter grant on an IDIR account.
 */
public class FamRoleAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

  /**
   * FAM names a forest-client grant {@code <base role>_FOREST_CLIENT-<client number>}. Matching the
   * whole name accepts only the {@code ISP_SUBMITTER} base with exactly one forest-client scope;
   * another base, another or a second scope, a suffix after the client and FAM's {@code FAM:}
   * bookkeeping roles all fail. {@code [0-9]} is ASCII only, and the client number stays a string,
   * so its leading zeros are kept.
   */
  private static final Pattern SUBMITTER_GRANT =
      Pattern.compile("ISP_SUBMITTER_FOREST_CLIENT-([0-9]{8})");

  private final String clientId;

  public FamRoleAuthoritiesConverter(String clientId) {
    this.clientId = clientId;
  }

  @Override
  public Collection<GrantedAuthority> convert(Jwt jwt) {
    List<String> roles = clientRoles(jwt);
    return IspIdentityProvider.of(jwt)
        .map(provider -> provider.isStaff() ? staffAuthorities(roles) : submitterAuthorities(roles))
        .orElse(List.of());
  }

  private static List<GrantedAuthority> staffAuthorities(List<String> roles) {
    return IspRoles.STAFF_ROLES.stream()
        .filter(roles::contains)
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList();
  }

  private static List<GrantedAuthority> submitterAuthorities(List<String> roles) {
    List<String> clientNumbers =
        roles.stream()
            .map(SUBMITTER_GRANT::matcher)
            .filter(Matcher::matches)
            .map(grant -> grant.group(1))
            .distinct()
            .sorted()
            .toList();
    if (clientNumbers.isEmpty()) {
      return List.of();
    }
    return Stream.concat(
            Stream.of(IspRoles.ISP_SUBMITTER),
            clientNumbers.stream()
                .map(clientNumber -> IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + clientNumber))
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList();
  }

  /**
   * BC Gov SSO flattens client roles into {@code client_roles}; fall back to Keycloak's standard
   * {@code resource_access} claim for the ISP client.
   */
  List<String> clientRoles(Jwt jwt) {
    List<String> roles = stringRoles(jwt.getClaim("client_roles"));
    if (!roles.isEmpty()) {
      return roles;
    }
    Object resourceAccess = jwt.getClaim("resource_access");
    if (resourceAccess instanceof Map<?, ?> byClient
        && byClient.get(clientId) instanceof Map<?, ?> client) {
      return stringRoles(client.get("roles"));
    }
    return List.of();
  }

  private static List<String> stringRoles(Object claim) {
    // Case and padding are normalized so a role's spelling cannot change what it grants.
    return claim instanceof List<?> values
        ? values.stream()
            .filter(String.class::isInstance)
            .map(value -> ((String) value).trim().toUpperCase(Locale.ROOT))
            .filter(role -> !role.isEmpty())
            .toList()
        : List.of();
  }
}
