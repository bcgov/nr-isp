package ca.bc.gov.nrs.isp.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;

class AuditUserIdTest {

  @Test
  void prefixesTheDomainAndUpperCasesTheUsername() {
    assertThat(AuditUserId.of(IspIdentityProvider.IDIR, "jsmith")).isEqualTo("IDIR\\JSMITH");
    assertThat(AuditUserId.of(IspIdentityProvider.AZURE_IDIR, "JSmith")).isEqualTo("IDIR\\JSMITH");
    assertThat(AuditUserId.of(IspIdentityProvider.BUSINESS_BCEID, "clerk.one"))
        .isEqualTo("BCEID\\CLERK.ONE");
  }

  @Test
  void acceptsAnIdOfExactlyThirtyBytes() {
    String username = "A".repeat(24);

    assertThat(AuditUserId.of(IspIdentityProvider.BUSINESS_BCEID, username))
        .hasSize(AuditUserId.MAX_BYTES)
        .isEqualTo("BCEID\\" + username);
  }

  @Test
  void refusesAnIdLongerThanThirtyBytesRatherThanTruncatingIt() {
    assertThatThrownBy(() -> AuditUserId.of(IspIdentityProvider.BUSINESS_BCEID, "A".repeat(25)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> AuditUserId.of(IspIdentityProvider.IDIR, "A".repeat(26)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"JOSÉ", "J SMITH", "IDIR\\JSMITH", "JSMITH\t", "ＪＳＭＩＴＨ"})
  void refusesUsernamesThatAreNotVisibleAsciiWithoutABackslash(String username) {
    assertThatThrownBy(() -> AuditUserId.of(IspIdentityProvider.BUSINESS_BCEID, username))
        .isInstanceOf(AccessDeniedException.class);
  }

  @ParameterizedTest(name = "\"{0}\" and \"{1}\" are the same user")
  @CsvSource(
      delimiter = '|',
      value = {
        "IDIR\\JSMITH | IDIR\\JSMITH",
        "idir\\jsmith | IDIR\\JSMITH",
        // Bare usernames were written by IDIR sign-ins.
        "JSMITH | IDIR\\JSMITH",
        "jsmith | IDIR\\JSMITH",
        "' IDIR\\JSMITH ' | IDIR\\JSMITH",
        "BCEID\\CLERK1 | BCEID\\CLERK1"
      })
  void matchesTheSameUserAcrossCaseSpacingAndBareIdirNames(String recorded, String current) {
    assertThat(AuditUserId.isSameUser(recorded, current)).isTrue();
  }

  @ParameterizedTest(name = "\"{0}\" and \"{1}\" are different users")
  @CsvSource(
      delimiter = '|',
      value = {
        "IDIR\\JSMITH | IDIR\\BJONES",
        "BCEID\\JSMITH | IDIR\\JSMITH",
        "JSMITH | BCEID\\JSMITH",
        "IDIR\\JSMITH | IDIR\\JSMITH2"
      })
  void distinguishesDifferentUsersAndDomains(String recorded, String current) {
    assertThat(AuditUserId.isSameUser(recorded, current)).isFalse();
  }

  @Test
  void aBlankRecordedIdNamesNobody() {
    assertThat(AuditUserId.isSameUser(null, "IDIR\\JSMITH")).isFalse();
    assertThat(AuditUserId.isSameUser(" ", "IDIR\\JSMITH")).isFalse();
    assertThat(AuditUserId.isSameUser(null, null)).isFalse();
    assertThat(AuditUserId.isSameUser("", "")).isFalse();
  }
}
