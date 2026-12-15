package ca.bc.gov.nrs.isp.security;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;

/**
 * The signed-in ISP user.
 *
 * @param username the IDIR or BCeID username, as the user's identity provider spells it
 * @param identityProvider the {@link IspIdentityProvider} the user signed in with, as its
 *     {@code identity_provider} claim value, for example {@code idir}
 * @param roles granted {@link IspRoles#STAFF_ROLES}; never the submitter authority, so a client
 *     that treats any role as staff access cannot mistake an industry user for staff
 * @param clientNumbers a submitter's forest clients as eight-digit strings, sorted; empty for
 *     staff and for users without a role
 */
public record IspUser(
    String username,
    String displayName,
    String email,
    String identityProvider,
    List<String> roles,
    List<String> clientNumbers) {

  public static IspUser from(Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
    Optional<IspIdentityProvider> provider = IspIdentityProvider.of(jwt);
    return new IspUser(
        provider.flatMap(signedInWith -> signedInWith.username(jwt)).orElse(null),
        claim(jwt, "display_name"),
        claim(jwt, "email"),
        provider.map(IspIdentityProvider::claimValue).orElse(null),
        authorities.stream()
            .map(GrantedAuthority::getAuthority)
            .filter(IspRoles.STAFF_ROLES::contains)
            .toList(),
        ClientScope.grantedClientNumbers(authorities));
  }

  public static IspUser from(JwtAuthenticationToken authentication) {
    return from(authentication.getToken(), authentication.getAuthorities());
  }

  /**
   * The {@link AuditUserId} to write to {@code entry_userid} and {@code update_userid}. A write
   * without a username is refused with a 401 rather than recorded against nobody, and one whose id
   * cannot be stored whole with a 403.
   */
  public String requiredAuditUserId() {
    IspIdentityProvider provider =
        IspIdentityProvider.fromClaimValue(identityProvider).orElseThrow(IspUser::noUsernameToRecord);
    if (username == null) {
      throw noUsernameToRecord();
    }
    return AuditUserId.of(provider, username);
  }

  private static AuthenticationCredentialsNotFoundException noUsernameToRecord() {
    return new AuthenticationCredentialsNotFoundException(
        "The access token has no username to record against this change.");
  }

  private static String claim(Jwt jwt, String name) {
    String value = jwt.getClaimAsString(name);
    return StringUtils.hasText(value) ? value.trim() : null;
  }
}
