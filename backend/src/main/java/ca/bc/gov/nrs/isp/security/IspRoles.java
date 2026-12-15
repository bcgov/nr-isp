package ca.bc.gov.nrs.isp.security;

import java.util.List;

/**
 * ISP's Spring Security authorities. Staff role names match the FAM client roles exactly.
 *
 * <ul>
 *   <li>{@link #ISP_ADMIN}: every read and write, including reference-table maintenance.
 *   <li>{@link #ISP_APPROVER}: every read, report generation and the sales-summary approval
 *       workflow; no other writes.
 *   <li>{@link #ISP_SUBMITTER}: an industry user holding at least one forest-client grant, with one
 *       {@link #FOREST_CLIENT_AUTHORITY_PREFIX} authority per granted client. No staff resource
 *       accepts it.
 * </ul>
 */
public final class IspRoles {

  public static final String ISP_ADMIN = "ISP_ADMIN";
  public static final String ISP_APPROVER = "ISP_APPROVER";

  /** Granted only to IDIR sign-ins. */
  public static final List<String> STAFF_ROLES = List.of(ISP_ADMIN, ISP_APPROVER);

  /** Granted only to Business BCeID sign-ins, and only alongside a forest-client authority. */
  public static final String ISP_SUBMITTER = "ISP_SUBMITTER";

  /** Followed by an eight-digit client number, for example {@code FOREST_CLIENT-00012345}. */
  public static final String FOREST_CLIENT_AUTHORITY_PREFIX = "FOREST_CLIENT-";

  private IspRoles() {}
}
