package ca.bc.gov.nrs.isp.security;

import java.util.Locale;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

/**
 * The user id ISP writes to {@code ENTRY_USERID} and {@code UPDATE_USERID}: the identity domain, a
 * backslash and the upper-cased username, for example {@code IDIR\JSMITH} or {@code BCEID\CLERK1}.
 * The domain keeps an IDIR and a BCeID account with the same name apart, and upper case makes one
 * account one id whatever case the token carries.
 */
public final class AuditUserId {

  private static final Logger log = LoggerFactory.getLogger(AuditUserId.class);

  /** {@code ENTRY_USERID} and {@code UPDATE_USERID} are {@code VARCHAR2(30 BYTE)} on ISP tables. */
  static final int MAX_BYTES = 30;

  /**
   * Visible ASCII other than the backslash. One byte per character in any database character set
   * makes the length check exact, and upper-casing cannot change the length. Excluding the
   * backslash keeps the domain separator unambiguous.
   */
  private static final Pattern RECORDABLE_USERNAME = Pattern.compile("[\\x21-\\x5B\\x5D-\\x7E]+");

  private AuditUserId() {}

  /**
   * Builds the audit user id, refusing with a 403 any username that cannot be stored whole.
   * Truncating would let two accounts share one id and defeat the same-user check.
   */
  static String of(IspIdentityProvider provider, String username) {
    String auditUserId = provider.auditDomain() + "\\" + username.toUpperCase(Locale.ROOT);
    if (!RECORDABLE_USERNAME.matcher(username).matches() || auditUserId.length() > MAX_BYTES) {
      log.warn(
          "Refused a change by a {} user: a recordable user id is at most {} visible ASCII"
              + " characters without a backslash, and this one has {} characters.",
          provider.auditDomain(),
          MAX_BYTES,
          auditUserId.length());
      throw new AccessDeniedException(
          "This user id cannot be recorded in ISP's audit columns, so the change was refused.");
    }
    return auditUserId;
  }

  /**
   * Whether a recorded {@code ENTRY_USERID} or {@code UPDATE_USERID} names the same account as an
   * audit user id, for refusing to let someone approve their own work. Case and surrounding spaces
   * are ignored. A value without a domain is read as IDIR, because only IDIR sign-ins ever wrote
   * bare usernames. A blank value names nobody.
   */
  public static boolean isSameUser(String recordedUserId, String auditUserId) {
    String recorded = comparable(recordedUserId);
    return recorded != null && recorded.equals(comparable(auditUserId));
  }

  private static String comparable(String userId) {
    if (userId == null || userId.isBlank()) {
      return null;
    }
    String upperCase = userId.strip().toUpperCase(Locale.ROOT);
    return upperCase.contains("\\") ? upperCase : "IDIR\\" + upperCase;
  }
}
