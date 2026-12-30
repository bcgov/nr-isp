package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.IspSellPriceZoneCode;
import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.repository.SellPriceZoneCodeRepository;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

/**
 * The mills or zones a report covers, checked and written the way the report procedures and the
 * report heading need them.
 */
@Component
@Profile("oracle")
public class ReportMillOrZoneSelection {

  /** The report procedures copy the list into a variable this long and fail on a longer list. */
  static final int MAX_PROCEDURE_LIST_LENGTH = 1500;

  /** The heading has room for this many names. */
  static final int MAX_NAMES_IN_HEADING = 5;

  private final MillRepository millRepository;
  private final SellPriceZoneCodeRepository sellPriceZoneCodeRepository;

  public ReportMillOrZoneSelection(
      MillRepository millRepository, SellPriceZoneCodeRepository sellPriceZoneCodeRepository) {
    this.millRepository = millRepository;
    this.sellPriceZoneCodeRepository = sellPriceZoneCodeRepository;
  }

  /**
   * One of {@code millIds} and {@code sellPriceZoneCodes} is null, which a report procedure reads
   * as no restriction.
   *
   * @param millIds comma-separated {@code MILL_ID}s
   * @param sellPriceZoneCodes comma-separated zone codes
   * @param names the mills or zones for the report heading, one a line
   */
  public record MillsOrZones(String millIds, String sellPriceZoneCodes, String names) {}

  public MillsOrZones of(List<Long> millIds, List<String> sellPriceZoneCodes) {
    if (CollectionUtils.isEmpty(millIds) == CollectionUtils.isEmpty(sellPriceZoneCodes)) {
      throw new ValidationConstraintViolationException("Choose mills or zones, but not both.");
    }
    if (CollectionUtils.isEmpty(millIds)) {
      Set<String> chosenZoneCodes = new LinkedHashSet<>(sellPriceZoneCodes);
      return new MillsOrZones(
          null, procedureList(chosenZoneCodes), headingNames(zoneNames(chosenZoneCodes)));
    }
    Set<Long> chosenMillIds = new LinkedHashSet<>(millIds);
    return new MillsOrZones(
        procedureList(chosenMillIds), null, headingNames(millNames(chosenMillIds)));
  }

  private static String procedureList(Set<?> values) {
    String list = values.stream().map(String::valueOf).collect(Collectors.joining(","));
    if (list.length() > MAX_PROCEDURE_LIST_LENGTH) {
      throw new ValidationConstraintViolationException(
          "Too many mills for one report. Choose fewer mills, or choose zones instead.");
    }
    return list;
  }

  private List<String> millNames(Set<Long> millIds) {
    List<Mill> mills =
        millRepository.findAll().stream()
            .filter(mill -> millIds.contains(mill.millId()))
            .sorted(Comparator.comparing(Mill::millNumber))
            .toList();
    requireAllFound(millIds, mills);
    return mills.stream().map(mill -> mill.millNumber() + " - " + mill.millName()).toList();
  }

  private List<String> zoneNames(Set<String> sellPriceZoneCodes) {
    List<IspSellPriceZoneCode> zones =
        sellPriceZoneCodeRepository.findAll().stream()
            .filter(zone -> sellPriceZoneCodes.contains(zone.ispSellPriceZoneCode()))
            .toList();
    requireAllFound(sellPriceZoneCodes, zones);
    return zones.stream()
        .map(zone -> zone.ispSellPriceZoneCode() + " - " + zone.description())
        .toList();
  }

  /**
   * Keeps every other value from the procedures, which read an empty list or the word "all" as no
   * restriction and would report on every mill.
   */
  private static void requireAllFound(Set<?> chosen, List<?> found) {
    if (found.size() != chosen.size()) {
      throw new ValidationConstraintViolationException(
          "A mill or zone you chose does not exist. Reload the page and choose again.");
    }
  }

  private static String headingNames(List<String> names) {
    int namesLeftOut = names.size() - MAX_NAMES_IN_HEADING;
    return Stream.concat(
            names.stream().limit(MAX_NAMES_IN_HEADING),
            namesLeftOut > 0 ? Stream.of("and " + namesLeftOut + " more") : Stream.empty())
        .collect(Collectors.joining("\n"));
  }
}
