package ca.bc.gov.nrs.isp.security;

import java.util.Collection;
import java.util.List;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.GrantedAuthority;

/**
 * The forest clients whose data a user may see or submit for: every client for staff, the granted
 * clients for a submitter. Unrestricted is its own state, never an empty list, so "no clients" can
 * never be read as "all clients".
 */
public final class ClientScope {

  private static final ClientScope ALL_CLIENTS = new ClientScope(null);

  /** Sorted and never empty for a submitter; {@code null} for staff. */
  private final List<String> clientNumbers;

  private ClientScope(List<String> clientNumbers) {
    this.clientNumbers = clientNumbers;
  }

  /**
   * Staff without a submitter grant see every client and a submitter without a staff role sees its
   * clients. Anyone else is refused with a 403: a user with no role, and a user holding both kinds
   * of authority, which provider binding never issues and which has no safe reading.
   */
  public static ClientScope from(Collection<? extends GrantedAuthority> authorities) {
    List<String> names = authorities.stream().map(GrantedAuthority::getAuthority).toList();
    boolean staff = names.stream().anyMatch(IspRoles.STAFF_ROLES::contains);
    boolean submitter = names.contains(IspRoles.ISP_SUBMITTER);
    List<String> grantedClientNumbers = grantedClientNumbers(authorities);
    if (staff && !submitter && grantedClientNumbers.isEmpty()) {
      return ALL_CLIENTS;
    }
    if (submitter && !staff && !grantedClientNumbers.isEmpty()) {
      return new ClientScope(grantedClientNumbers);
    }
    throw new AuthorizationDeniedException("The signed-in user has no forest-client scope.");
  }

  /** The client numbers of the user's forest-client authorities, sorted; empty for staff. */
  static List<String> grantedClientNumbers(Collection<? extends GrantedAuthority> authorities) {
    return authorities.stream()
        .map(GrantedAuthority::getAuthority)
        .filter(name -> name.startsWith(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX))
        .map(name -> name.substring(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX.length()))
        .distinct()
        .sorted()
        .toList();
  }

  public boolean isUnrestricted() {
    return clientNumbers == null;
  }

  /** The submitter's clients, sorted and never empty. A staff scope has no list to return. */
  public List<String> clientNumbers() {
    if (clientNumbers == null) {
      throw new IllegalStateException("An unrestricted scope has no client list.");
    }
    return clientNumbers;
  }

  /** Whether the scope covers this client number, compared as the eight-digit string. */
  public boolean permits(String clientNumber) {
    return clientNumbers == null || (clientNumber != null && clientNumbers.contains(clientNumber));
  }
}
