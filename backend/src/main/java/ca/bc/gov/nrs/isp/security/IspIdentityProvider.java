package ca.bc.gov.nrs.isp.security;

import java.util.Arrays;
import java.util.Optional;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The BC Gov SSO identity providers ISP accepts, matched exactly against the access token's
 * {@code identity_provider} claim. Each names the claim that holds the user's username and the
 * domain written before that username in audit columns.
 */
public enum IspIdentityProvider {
  IDIR("idir", "idir_username", "IDIR", true),
  /** The same IDIR accounts signed in through Entra ID, so the same username and audit domain. */
  AZURE_IDIR("azureidir", "idir_username", "IDIR", true),
  /** Industry users. They never hold staff roles, whatever FAM assigns to the account. */
  BUSINESS_BCEID("bceidbusiness", "bceid_username", "BCEID", false);

  private final String identityProviderClaimValue;
  private final String usernameClaimName;
  private final String auditDomain;
  private final boolean staff;

  IspIdentityProvider(
      String identityProviderClaimValue,
      String usernameClaimName,
      String auditDomain,
      boolean staff) {
    this.identityProviderClaimValue = identityProviderClaimValue;
    this.usernameClaimName = usernameClaimName;
    this.auditDomain = auditDomain;
    this.staff = staff;
  }

  /**
   * The token's provider. Case-sensitive and untrimmed on purpose: SSO issues these exact values,
   * so a variant such as {@code BCEIDBUSINESS} or {@code bceidboth} is not one ISP accepts.
   */
  public static Optional<IspIdentityProvider> of(Jwt token) {
    return token.getClaims().get("identity_provider") instanceof String claimValue
        ? fromClaimValue(claimValue)
        : Optional.empty();
  }

  /** The provider an {@code identity_provider} claim value names, matched exactly. */
  public static Optional<IspIdentityProvider> fromClaimValue(String identityProviderClaimValue) {
    return Arrays.stream(values())
        .filter(provider -> provider.identityProviderClaimValue.equals(identityProviderClaimValue))
        .findFirst();
  }

  /** The {@code identity_provider} value SSO issues for this provider, for example {@code idir}. */
  public String claimValue() {
    return identityProviderClaimValue;
  }

  /**
   * The username this provider puts in the token, exactly as written, or empty when the claim is
   * missing, not a string or blank. Surrounding spaces are kept so that {@link AuditUserId} refuses
   * them instead of recording two different claims as one user.
   */
  public Optional<String> username(Jwt token) {
    return token.getClaims().get(usernameClaimName) instanceof String value
            && !value.isBlank()
        ? Optional.of(value)
        : Optional.empty();
  }

  /** Staff providers may hold staff roles; any other may hold only scoped submitter grants. */
  public boolean isStaff() {
    return staff;
  }

  String auditDomain() {
    return auditDomain;
  }
}
